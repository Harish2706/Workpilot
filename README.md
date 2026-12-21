# LabSlot V1

Modular monolith REST API for college room and seat bookings built with **Java 21**, **Spring Boot 3**, **PostgreSQL 16**, and **Flyway**.

## Project Layout

```text
src/main/java/com/labslot/
├── LabSlotApplication.java
├── common/      # ApiErrorResponse, exceptions, GlobalExceptionHandler
├── facility/    # Facility entity, repository, DTO, service, controller
└── booking/     # Booking entity, repository, DTOs, service, controller
src/main/resources/
├── application.yml
└── db/migration/V1__init.sql
```

## Quick Start (Docker Compose)

1. Copy the env template and adjust credentials if desired:

```bash
cp .env.example .env
```

2. Start PostgreSQL 16 and build/run the API:

```bash
docker compose up --build -d
```

3. Verify health:

```bash
curl http://localhost:8080/actuator/health
```

4. Stop everything (add `-v` to wipe the database volume):

```bash
docker compose down
```

## Running Locally Without Docker for the API

Start only PostgreSQL, export the datasource variables with `localhost`, and run with Maven:

```bash
docker compose up -d db
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/labslot
export SPRING_DATASOURCE_USERNAME=labslot
export SPRING_DATASOURCE_PASSWORD=change_me_local_only
mvn spring-boot:run
```

## API Examples

### macOS / Linux / Git Bash

List seeded facilities and health:

```bash
curl http://localhost:8080/actuator/health
curl http://localhost:8080/api/facilities
```

Create a booking (timestamps must be in the future; overlapping active slots return `409 Conflict`):

```bash
curl -i -X POST http://localhost:8080/api/bookings \
  -H "Content-Type: application/json" \
  -d '{
    "facilityId": 1,
    "userEmail": "student@college.edu",
    "startTime": "2027-03-01T10:00:00Z",
    "endTime": "2027-03-01T11:00:00Z"
  }'
```

Cancel a booking:

```bash
curl -i -X DELETE http://localhost:8080/api/bookings/1
```

### Windows PowerShell 5.1 (`curl.exe`)

PowerShell 5.1 strips unescaped `"` inside single quotes when calling native executables, so escape inner quotes with `\"`:

```powershell
# Health & facilities
curl.exe -i http://localhost:8080/actuator/health
curl.exe -i http://localhost:8080/api/facilities

# Create booking (201 Created)
curl.exe -i -X POST http://localhost:8080/api/bookings -H "Content-Type: application/json" -d '{\"facilityId\":1,\"userEmail\":\"alice@college.edu\",\"startTime\":\"2027-04-01T10:00:00Z\",\"endTime\":\"2027-04-01T11:00:00Z\"}'

# Overlapping booking (409 Conflict)
curl.exe -i -X POST http://localhost:8080/api/bookings -H "Content-Type: application/json" -d '{\"facilityId\":1,\"userEmail\":\"bob@college.edu\",\"startTime\":\"2027-04-01T10:30:00Z\",\"endTime\":\"2027-04-01T11:30:00Z\"}'

# Cancel booking (200 OK, status: CANCELLED)
curl.exe -i -X DELETE http://localhost:8080/api/bookings/1
```

## Frontend (React + Vite + Tailwind)

```bash
cd frontend
cp .env.example .env
npm install
npm run dev
```

Opens at `http://localhost:5173` and connects to `VITE_API_BASE_URL` (default `http://localhost:8080`). On the backend, configure allowed origins via `APP_CORS_ALLOWED_ORIGINS` (comma-separated, e.g. `http://localhost:5173,https://your-app.vercel.app`).

## Free Deployment Checklist (Neon → Render → Vercel + GitHub Actions)

1. **Database — Neon (Serverless Postgres)**
   - Create/use a Neon project (free tier) and copy the **direct (unpooled)** connection string so Flyway migrations and JPA both work reliably.
   - Convert it to JDBC format for Spring Boot:
     - `SPRING_DATASOURCE_URL`: `jdbc:postgresql://<host>:5432/<db>?sslmode=require`
     - `SPRING_DATASOURCE_USERNAME`: `<neon-user>`
     - `SPRING_DATASOURCE_PASSWORD`: `<neon-password>`
   - Flyway (`V1__init.sql`) runs automatically on first app boot with `ddl-auto: validate`. Never commit `.env`, `.env.local`, or `.neon`.

2. **Backend — Render (Docker Web Service, Free Tier)**
   - Push this repo to GitHub (make sure `git status` shows no `.env`, `.env.local`, or `.neon` files).
   - In Render → **New +** → **Web Service** → connect your GitHub repo.
   - Runtime: **Docker** (uses root `Dockerfile`).
   - Instance type: **Free**.
   - Set **Auto-Deploy** to **No** so GitHub Actions controls deployments after CI passes.
   - Add **Environment Variables** in Render:
     - `SPRING_DATASOURCE_URL`
     - `SPRING_DATASOURCE_USERNAME`
     - `SPRING_DATASOURCE_PASSWORD`
     - `APP_CORS_ALLOWED_ORIGINS` (temporarily `http://localhost:5173`; update with your Vercel URL in step 4)
   - Copy the **Deploy Hook** URL from Render (**Settings → Deploy Hook**) and save it in GitHub → **Settings → Secrets and variables → Actions** as `RENDER_DEPLOY_HOOK_URL`.
   - Note: Render injects `PORT`; `application.yml` already binds `server.port: ${PORT:8080}`.

3. **Frontend — Vercel (Free Tier)**
   - In Vercel → **Add New Project** → import the same GitHub repo.
   - Set **Root Directory** to `frontend` (Framework Preset: **Vite**).
   - Add Environment Variable:
     - `VITE_API_BASE_URL` = `https://<your-render-service>.onrender.com` (no trailing slash).
   - Deploy and copy the live Vercel URL (`https://<your-app>.vercel.app`).

4. **Finish CORS Wiring & Verify**
   - In Render → **Environment**, set `APP_CORS_ALLOWED_ORIGINS` to:
     `https://<your-app>.vercel.app,http://localhost:5173`
   - Trigger a deploy (or push to `main` to run `.github/workflows/ci-cd.yml`).
   - Verify `https://<your-render-service>.onrender.com/actuator/health` returns `{"status":"UP"}`, then open your Vercel URL and create + cancel a test booking.
