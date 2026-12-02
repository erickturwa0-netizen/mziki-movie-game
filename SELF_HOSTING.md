# ETUZA Downloader — self-hosted server

This stack runs on your own Linux Mint PC or Docker-capable home server. Floot is not used.

## Included in this first server foundation
- PostgreSQL database persisted in a Docker volume.
- FastAPI backend with health check.
- Bootstrap owner account created from environment variables (no public admin registration).
- Argon2 password hashing and expiring JWT admin sessions.
- Authenticated admin media create/edit/delete/list endpoints.
- Public published-media endpoint for Android clients.
- Download-event and admin statistics endpoints.
- Basic security response headers.

## Run on Linux Mint
1. Install Docker Engine and the Docker Compose plugin.
2. Clone this repository and switch to branch `self-hosted-backend`.
3. Copy environment template: `cp .env.example .env`.
4. Edit `.env`; set unique long random values for POSTGRES_PASSWORD, JWT_SECRET (48+ chars), and ADMIN_PASSWORD (12+ chars).
5. Start: `docker compose up -d --build`.
6. Check: `curl http://localhost:8080/health`.
7. Admin API docs: `http://localhost:8080/docs`. Sign in at `POST /auth/login`.

## API endpoints
- `GET /admin-panel` (responsive web Admin Panel)\n- `GET /health`
- `POST /auth/login`
- `GET /media?media_type=movie|series|music|game`
- `POST /admin/media` (Bearer token)
- `GET /admin/media` (Bearer token)
- `PUT /admin/media/{id}` (Bearer token)
- `DELETE /admin/media/{id}` (Bearer token)
- `GET /admin/stats` (Bearer token)
- `POST /events/download`

## Important deployment security
- Keep `.env` private; never commit it.
- Do not expose port 8080 directly to the public internet without HTTPS and a reverse proxy/firewall.
- For remote access, configure a domain and TLS reverse proxy, or a private VPN. On the home LAN, use the PC's LAN IP and port 8080.
- PostgreSQL is not published to the host network.
- The API currently tracks download events and media metadata. Telegram MTProto resolver, resumable transfer service, local HTTP streaming, the visual admin dashboard, and Android API integration are the next implementation stages; they are not claimed complete by this commit.
