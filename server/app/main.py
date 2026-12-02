import os
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from typing import Optional
import jwt
from argon2 import PasswordHasher
from argon2.exceptions import VerifyMismatchError
from fastapi import FastAPI, Depends, HTTPException, status\nfrom fastapi.responses import HTMLResponse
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


@app.get("/admin-panel", response_class=HTMLResponse)
async def admin_panel():
    return HTMLResponse("""<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>ETUZA • Admin</title><style>
:root{color-scheme:dark;--bg:#080d18;--panel:#111a2b;--line:#26344c;--muted:#91a1bb;--gold:#f3c746;--blue:#2688ff}
*{box-sizing:border-box}body{margin:0;background:radial-gradient(ellipse at 80% 0,#172d4b 0,transparent 45%),var(--bg);color:#f4f7fc;font:15px Inter,system-ui,sans-serif}
main{max-width:1180px;margin:auto;padding:28px 18px}.top{display:flex;justify-content:space-between;align-items:center;gap:12px;margin-bottom:26px}
.brand{font-size:22px;font-weight:900;letter-spacing:1px}.brand b{color:var(--gold)}.muted{color:var(--muted)}
.card{background:linear-gradient(145deg,#152239,#101827);border:1px solid var(--line);border-radius:18px;padding:20px;box-shadow:0 12px 35px #0005}
.grid{display:grid;grid-template-columns:repeat(4,1fr);gap:14px;margin:18px 0}.metric strong{display:block;font-size:30px;margin-top:8px}
.layout{display:grid;grid-template-columns:1fr 1.7fr;gap:16px}.field{width:100%;padding:12px;margin:7px 0 12px;border-radius:10px;border:1px solid var(--line);background:#091222;color:white}
button{border:0;border-radius:10px;padding:11px 15px;background:var(--gold);color:#111827;font-weight:800;cursor:pointer}button.secondary{background:#233653;color:#eaf2ff}button.danger{background:#672c37;color:white}
table{width:100%;border-collapse:collapse}th,td{text-align:left;padding:12px 8px;border-bottom:1px solid var(--line);font-size:13px;overflow-wrap:anywhere}th{color:var(--muted)}
#app{display:none}.row{display:flex;gap:8px;align-items:center;flex-wrap:wrap}.row input{flex:1;min-width:120px}.status{margin:12px 0;color:var(--gold);min-height:20px}
@media(max-width:760px){.grid{grid-template-columns:repeat(2,1fr)}.layout{grid-template-columns:1fr}main{padding:18px 12px}.card{padding:15px}}
</style></head><body><main>
<header class="top"><div><div class="brand">ETUZA <b>ADMIN</b></div><div class="muted">Self-hosted media control centre</div></div><button id="logout" class="secondary" style="display:none">Sign out</button></header>
<section id="login" class="card" style="max-width:440px;margin:8vh auto"><h2>Admin sign in</h2><p class="muted">Use the owner credentials configured on your server.</p>
<input id="username" class="field" placeholder="Admin username" autocomplete="username"><input id="password" class="field" type="password" placeholder="Password" autocomplete="current-password"><button id="loginBtn">Sign in securely</button><div id="loginMsg" class="status"></div></section>
<section id="app"><div class="grid">
<div class="card metric"><span class="muted">All media</span><strong id="total">0</strong></div><div class="card metric"><span class="muted">Published</span><strong id="published">0</strong></div><div class="card metric"><span class="muted">Downloads</span><strong id="downloads">0</strong></div><div class="card metric"><span class="muted">Devices seen</span><strong id="devices">0</strong></div></div>
<div class="layout"><section class="card"><h2 id="formTitle">Add media</h2><form id="mediaForm"><input id="mediaId" type="hidden"><label>Title</label><input id="title" class="field" required maxlength="240" placeholder="Media title">
<label>Type</label><select id="type" class="field"><option value="movie">Movie</option><option value="series">Series</option><option value="music">Music</option><option value="game">Game</option></select>
<label>Telegram or media source URL</label><input id="source" class="field" required placeholder="https://t.me/... or HTTPS media URL">
<label>Poster URL</label><input id="poster" class="field" placeholder="https://...">
<label>Description</label><textarea id="description" class="field" rows="3" placeholder="Description"></textarea>
<label><input id="publishedFlag" type="checkbox" checked> Published to all devices</label><div class="row"><button type="submit">Save media</button><button type="button" class="secondary" id="clearBtn">Clear</button></div></form><div id="msg" class="status"></div></section>
<section class="card"><div class="row" style="justify-content:space-between"><h2>Media library</h2><button class="secondary" id="refresh">Refresh</button></div><div style="overflow:auto"><table><thead><tr><th>Title</th><th>Type</th><th>Status</th><th>Actions</th></tr></thead><tbody id="mediaRows"></tbody></table></div></section></div></section>
</main><script>
const $=id=>document.getElementById(id);let token=sessionStorage.getItem('etuza_admin_token')||'';
function message(id,text){$(id).textContent=text}
async function api(path,opts={}){const headers={'Content-Type':'application/json',...(opts.headers||{})};if(token)headers.Authorization='Bearer '+token;const res=await fetch(path,{...opts,headers});let data={};try{data=await res.json()}catch{}if(!res.ok)throw Error(data.detail||('HTTP '+res.status));return data}
function showApp(){ $('login').style.display=token?'none':'block';$('app').style.display=token?'block':'none';$('logout').style.display=token?'block':'none';if(token)refreshAll()}
$('loginBtn').onclick=async()=>{try{const d=await api('/auth/login',{method:'POST',body:JSON.stringify({username:$('username').value,password:$('password').value})});token=d.access_token;sessionStorage.setItem('etuza_admin_token',token);message('loginMsg','');showApp()}catch(e){message('loginMsg',e.message)}};
$('logout').onclick=()=>{token='';sessionStorage.removeItem('etuza_admin_token');showApp()};
async function refreshAll(){try{const [s,items]=await Promise.all([api('/admin/stats'),api('/admin/media')]);$('total').textContent=s.media_total;$('published').textContent=s.media_published;$('downloads').textContent=s.downloads;$('devices').textContent=s.devices_seen;$('mediaRows').replaceChildren();items.forEach(item=>{const tr=document.createElement('tr');for(const val of [item.title,item.media_type,item.published?'Live':'Hidden']){const td=document.createElement('td');td.textContent=val;tr.appendChild(td)}const actions=document.createElement('td');const edit=document.createElement('button');edit.textContent='Edit';edit.className='secondary';edit.onclick=()=>fill(item);const del=document.createElement('button');del.textContent='Delete';del.className='danger';del.style.marginLeft='6px';del.onclick=()=>removeItem(item.id);actions.append(edit,del);tr.appendChild(actions);$('mediaRows').appendChild(tr)})}catch(e){message('msg',e.message)}}
function fill(x){$('mediaId').value=x.id;$('title').value=x.title;$('type').value=x.media_type;$('source').value=x.source_url;$('poster').value=x.poster_url||'';$('description').value=x.description||'';$('publishedFlag').checked=x.published;$('formTitle').textContent='Edit media #'+x.id;window.scrollTo({top:0,behavior:'smooth'})}
function clearForm(){$('mediaForm').reset();$('mediaId').value='';$('publishedFlag').checked=true;$('formTitle').textContent='Add media'}
$('clearBtn').onclick=clearForm;$('refresh').onclick=refreshAll;
$('mediaForm').onsubmit=async e=>{e.preventDefault();const id=$('mediaId').value;const body={title:$('title').value,media_type:$('type').value,source_url:$('source').value,poster_url:$('poster').value||null,description:$('description').value||null,published:$('publishedFlag').checked};try{await api(id?'/admin/media/'+id:'/admin/media',{method:id?'PUT':'POST',body:JSON.stringify(body)});message('msg','Saved successfully');clearForm();refreshAll()}catch(err){message('msg',err.message)}};
async function removeItem(id){if(!confirm('Delete this media item?'))return;try{await api('/admin/media/'+id,{method:'DELETE'});refreshAll()}catch(e){message('msg',e.message)}}
showApp();
</script></body></html>""")
