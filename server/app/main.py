import os
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from typing import Optional
import jwt
from argon2 import PasswordHasher
from argon2.exceptions import VerifyMismatchError
from fastapi import FastAPI, Depends, HTTPException, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import BaseModel, Field, HttpUrl
from sqlalchemy import Boolean, DateTime, Integer, String, Text, select, func
from sqlalchemy.ext.asyncio import create_async_engine, async_sessionmaker, AsyncSession
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column

DATABASE_URL = os.environ["DATABASE_URL"]
JWT_SECRET = os.environ["JWT_SECRET"]
ADMIN_USERNAME = os.environ["ADMIN_USERNAME"]
ADMIN_PASSWORD = os.environ["ADMIN_PASSWORD"]
TOKEN_MINUTES = int(os.getenv("ACCESS_TOKEN_MINUTES", "720"))
if len(JWT_SECRET) < 48:
    raise RuntimeError("JWT_SECRET must contain at least 48 characters")
if len(ADMIN_PASSWORD) < 12:
    raise RuntimeError("ADMIN_PASSWORD must contain at least 12 characters")

engine = create_async_engine(DATABASE_URL, pool_pre_ping=True)
SessionLocal = async_sessionmaker(engine, expire_on_commit=False)
hasher = PasswordHasher()
bearer = HTTPBearer(auto_error=False)

class Base(DeclarativeBase):
    pass

class Admin(Base):
    __tablename__ = "admins"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    username: Mapped[str] = mapped_column(String(80), unique=True, index=True)
    password_hash: Mapped[str] = mapped_column(String(255))
    role: Mapped[str] = mapped_column(String(30), default="owner")
    active: Mapped[bool] = mapped_column(Boolean, default=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=lambda: datetime.now(timezone.utc))

class Media(Base):
    __tablename__ = "media"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    title: Mapped[str] = mapped_column(String(240), index=True)
    media_type: Mapped[str] = mapped_column(String(30), index=True)
    source_url: Mapped[str] = mapped_column(Text)
    poster_url: Mapped[Optional[str]] = mapped_column(Text, nullable=True)
    description: Mapped[Optional[str]] = mapped_column(Text, nullable=True)
    published: Mapped[bool] = mapped_column(Boolean, default=True, index=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=lambda: datetime.now(timezone.utc))
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=lambda: datetime.now(timezone.utc), onupdate=lambda: datetime.now(timezone.utc))

class DownloadEvent(Base):
    __tablename__ = "download_events"
    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    media_id: Mapped[Optional[int]] = mapped_column(Integer, nullable=True, index=True)
    event_type: Mapped[str] = mapped_column(String(20), default="download")
    device_hash: Mapped[Optional[str]] = mapped_column(String(128), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=lambda: datetime.now(timezone.utc), index=True)

class MediaIn(BaseModel):
    title: str = Field(min_length=1, max_length=240)
    media_type: str = Field(pattern="^(movie|series|music|game)$")
    source_url: str = Field(min_length=8, max_length=4000)
    poster_url: Optional[str] = None
    description: Optional[str] = None
    published: bool = True

class LoginIn(BaseModel):
    username: str
    password: str

async def get_db():
    async with SessionLocal() as db:
        yield db

async def require_admin(creds: HTTPAuthorizationCredentials = Depends(bearer), db: AsyncSession = Depends(get_db)):
    if not creds:
        raise HTTPException(status_code=401, detail="Admin authentication required")
    try:
        payload = jwt.decode(creds.credentials, JWT_SECRET, algorithms=["HS256"])
        admin_id = int(payload["sub"])
    except Exception:
        raise HTTPException(status_code=401, detail="Invalid or expired session")
    admin = await db.get(Admin, admin_id)
    if not admin or not admin.active:
        raise HTTPException(status_code=403, detail="Admin account disabled")
    return admin

@asynccontextmanager
async def lifespan(app: FastAPI):
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    async with SessionLocal() as db:
        admin = await db.scalar(select(Admin).where(Admin.username == ADMIN_USERNAME))
        if not admin:
            db.add(Admin(username=ADMIN_USERNAME, password_hash=hasher.hash(ADMIN_PASSWORD), role="owner"))
            await db.commit()
    yield
    await engine.dispose()

app = FastAPI(title="ETUZA Downloader API", version="1.0.0", lifespan=lifespan)
origins = [x.strip() for x in os.getenv("CORS_ORIGINS", "http://localhost:8080").split(",") if x.strip()]
app.add_middleware(CORSMiddleware, allow_origins=origins, allow_credentials=False, allow_methods=["GET","POST","PUT","DELETE"], allow_headers=["Authorization","Content-Type"])

@app.middleware("http")
async def security_headers(request, call_next):
    response = await call_next(request)
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["X-Frame-Options"] = "DENY"
    response.headers["Referrer-Policy"] = "no-referrer"
    response.headers["Cache-Control"] = "no-store" if request.url.path.startswith("/admin") or request.url.path == "/auth/login" else "public, max-age=30"
    return response

@app.get("/health")
async def health():
    return {"ok": True, "service": "etuza-downloader-api"}

@app.post("/auth/login")
async def login(data: LoginIn, db: AsyncSession = Depends(get_db)):
    admin = await db.scalar(select(Admin).where(Admin.username == data.username))
    if not admin or not admin.active:
        raise HTTPException(status_code=401, detail="Invalid credentials")
    try:
        hasher.verify(admin.password_hash, data.password)
    except VerifyMismatchError:
        raise HTTPException(status_code=401, detail="Invalid credentials")
    token = jwt.encode({"sub": str(admin.id), "role": admin.role, "exp": datetime.now(timezone.utc) + timedelta(minutes=TOKEN_MINUTES)}, JWT_SECRET, algorithm="HS256")
    return {"access_token": token, "token_type": "bearer", "expires_in": TOKEN_MINUTES * 60}

@app.get("/media")
async def list_media(media_type: Optional[str] = None, db: AsyncSession = Depends(get_db)):
    query = select(Media).where(Media.published.is_(True)).order_by(Media.created_at.desc())
    if media_type:
        query = query.where(Media.media_type == media_type)
    rows = (await db.scalars(query)).all()
    return [{"id":x.id,"title":x.title,"media_type":x.media_type,"source_url":x.source_url,"poster_url":x.poster_url,"description":x.description} for x in rows]

@app.post("/admin/media")
async def create_media(data: MediaIn, admin: Admin = Depends(require_admin), db: AsyncSession = Depends(get_db)):
    row = Media(**data.model_dump())
    db.add(row)
    await db.commit()
    await db.refresh(row)
    return {"id":row.id,"title":row.title,"published":row.published}

@app.put("/admin/media/{media_id}")
async def update_media(media_id: int, data: MediaIn, admin: Admin = Depends(require_admin), db: AsyncSession = Depends(get_db)):
    row = await db.get(Media, media_id)
    if not row:
        raise HTTPException(status_code=404, detail="Media not found")
    for key, value in data.model_dump().items():
        setattr(row, key, value)
    await db.commit()
    return {"ok":True,"id":row.id}

@app.delete("/admin/media/{media_id}")
async def delete_media(media_id: int, admin: Admin = Depends(require_admin), db: AsyncSession = Depends(get_db)):
    row = await db.get(Media, media_id)
    if not row:
        raise HTTPException(status_code=404, detail="Media not found")
    await db.delete(row)
    await db.commit()
    return {"ok":True}

@app.get("/admin/media")
async def admin_media(admin: Admin = Depends(require_admin), db: AsyncSession = Depends(get_db)):
    rows = (await db.scalars(select(Media).order_by(Media.created_at.desc()))).all()
    return [{"id":x.id,"title":x.title,"media_type":x.media_type,"source_url":x.source_url,"poster_url":x.poster_url,"description":x.description,"published":x.published} for x in rows]

@app.post("/events/download")
async def download_event(media_id: Optional[int] = None, device_hash: Optional[str] = None, db: AsyncSession = Depends(get_db)):
    db.add(DownloadEvent(media_id=media_id, device_hash=device_hash, event_type="download"))
    await db.commit()
    return {"ok":True}

@app.get("/admin/stats")
async def stats(admin: Admin = Depends(require_admin), db: AsyncSession = Depends(get_db)):
    media_count = await db.scalar(select(func.count()).select_from(Media)) or 0
    published_count = await db.scalar(select(func.count()).select_from(Media).where(Media.published.is_(True))) or 0
    downloads = await db.scalar(select(func.count()).select_from(DownloadEvent)) or 0
    unique_devices = await db.scalar(select(func.count(func.distinct(DownloadEvent.device_hash))).where(DownloadEvent.device_hash.is_not(None))) or 0
    return {"media_total":media_count,"media_published":published_count,"downloads":downloads,"devices_seen":unique_devices}

@app.get("/admin/me")
async def admin_me(admin: Admin = Depends(require_admin)):
    return {"id":admin.id,"username":admin.username,"role":admin.role}
