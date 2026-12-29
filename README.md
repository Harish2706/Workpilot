# WorkPilot

**Live app:** [https://workpilotwp.in](https://workpilotwp.in) — Free, zero-login PDF, photo resizer, form autofill, and Quick Drop tools.

**One workspace. Any file. Any task.**

WorkPilot is an open-source, zero-login AI workflow and file processing platform built on **Java 21**, **Spring Boot 3**, **PostgreSQL (Neon)**, **Flyway**, and **React + TypeScript + Vite + Tailwind CSS**.

### Direct Free Tools on [workpilotwp.in](https://workpilotwp.in)
- [Passport Photo Resizer (200×230 px, Under 50KB)](https://workpilotwp.in/passport-photo-resizer)
- [Signature Resizer & White Background Cleaner (Under 20KB)](https://workpilotwp.in/signature-resizer)
- [Compress PDF to Under 200KB](https://workpilotwp.in/compress-pdf-to-200kb) · [500KB](https://workpilotwp.in/compress-pdf-to-500kb) · [1MB](https://workpilotwp.in/compress-pdf-to-1mb)
- [Scan to Clean PDF (Camera & B&W Cleanup)](https://workpilotwp.in/scan-to-pdf)
- [Instant Print-Shop File Drop (6-Digit Code & QR)](https://workpilotwp.in/print-shop-drop)
- [Sign PDF Online Free](https://workpilotwp.in/sign-pdf)
- [Google Form Autofill from Resume](https://workpilotwp.in/google-form-autofill)
- [Convert & Merge Excel, Word, Images & PDF](https://workpilotwp.in/merge-excel-and-pdf)

> Historical migrations (`V1__init.sql`, `V2__update_systems_lab_capacity.sql`) remain strictly for Flyway checksum history compatibility on existing Neon databases, and `V4__drop_legacy_labslot_tables.sql` drops legacy tables.

## Capabilities (All Real & Tested)

- **Zero-login anonymous workspace**: Browser generates a UUID stored in `localStorage` and sends `X-Workspace-Id` on every request — files, workflows, artifacts, and history are isolated per workspace with zero signup wall.
- **Universal upload & magic-byte detection**: `PDF`, `DOCX`, `DOC`, `XLSX`, `XLS`, `PPTX`, `PPT`, `CSV`, `TSV`, `PNG`, `JPG`, `JPEG`, `WEBP`, `TXT`, `MD`, `ZIP` (max 25 MB/file, 10 files/request, spoofed extensions rejected, auto-expire after 2 hours on ephemeral storage).
- **19 modular tools (`GET /api/tools`)**:
  - **Convert (Hybrid engine — `APP_OFFICE_ENGINE=auto|java|libreoffice`)**: `spreadsheet_to_pdf`, `document_to_pdf`, `presentation_to_pdf`, `images_to_pdf`. Uses LibreOffice headless automatically when `soffice` is installed, and falls back seamlessly to pure-Java Apache POI + PDFBox on Render's 512 MB free tier.
  - **PDF (Apache PDFBox)**: `validate_pdf`, `merge_pdf`, `split_pdf`, `reorder_pdf`, `rotate_pdf`, `extract_pdf_text`, `pdf_to_images`, `compress_pdf` (lossless/best-effort; reports honestly when a size limit isn't met).
  - **Data (Apache POI & Commons CSV)**: `csv_to_excel`, `excel_to_csv`, `merge_excel`, `remove_duplicates`.
  - **Archives (`java.util.zip`)**: `create_zip`, `extract_zip` (Zip-Slip & ZIP-bomb guards), `list_archive_contents`.
- **Universal artifact chaining & typed DAG validation**: `PlanValidator` propagates MIME types across `step:<nodeId>.output[i]` edges so mixed pipelines (`report.xlsx → spreadsheet_to_pdf → merge_pdf`) validate cleanly before Step 1 runs. `DeterministicPlanner` automatically inserts conversion steps in your exact UI drag-and-drop order. Intermediate artifacts are auto-cleaned right after each run finishes, and final outputs can be downloaded or promoted (`POST /api/artifacts/{id}/promote`) straight into the next task without re-uploading.

## Local Development

### Backend (Docker Compose with PostgreSQL 16)

```powershell
docker compose --env-file e:\labslot\.env.example up --build -d
curl.exe -i http://localhost:8080/actuator/health
```

### Frontend (Vite dev server)

```powershell
cd frontend
Copy-Item .env.example .env
npm install
npm run dev
```

Open `http://localhost:5173`.

## API Quick Test (PowerShell 5.1)

```powershell
$ws = [guid]::NewGuid().ToString()

# Health & tool registry
curl.exe -i http://localhost:8080/actuator/health
curl.exe -i http://localhost:8080/api/tools

# Upload a file
curl.exe -i -H "X-Workspace-Id: $ws" -F "files=@sample.pdf" http://localhost:8080/api/files/upload

# Plan a workflow
curl.exe -i -X POST http://localhost:8080/api/workflows/plan `
  -H "Content-Type: application/json" `
  -H "X-Workspace-Id: $ws" `
  -d '{\"prompt\":\"Extract text from this PDF\",\"fileIds\":[1]}'

# Execute & poll status
curl.exe -i -X POST -H "X-Workspace-Id: $ws" http://localhost:8080/api/workflows/1/execute
curl.exe -i -H "X-Workspace-Id: $ws" http://localhost:8080/api/workflows/1/status
```

## Deployment (Neon + Render + Vercel + GitHub Actions)

- **Neon Postgres**: Flyway automatically applies `V3__workpilot_schema.sql` on first boot with `ddl-auto: validate`. Never commit `.env`, `.env.local`, or `.neon`.
- **Render (Docker Web Service, Free)**: Uses root `Dockerfile`. Auto-Deploy is **OFF**; GitHub Actions (`.github/workflows/ci-cd.yml`) runs `backend-ci` + `frontend-ci` and triggers `RENDER_DEPLOY_HOOK_URL` on push to `main`. Required env vars: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `APP_CORS_ALLOWED_ORIGINS=https://workpilotwp.in`.
- **Vercel**: Root directory `frontend`, output `dist`, env var `VITE_API_BASE_URL=https://labslot-h9x1.onrender.com`.
- Note: On Render's free tier, local disk (`/tmp/workpilot`) is ephemeral and sleeps after inactivity. The frontend uses a 75s timeout and wake-up banner, and `StorageService` is ready to swap to Cloudflare R2 / S3 when persistent storage is needed.

### Keep-Alive (No Neon Compute Burn)

Configure UptimeRobot or cron-job.org to send `GET` or `HEAD` every 10–14 minutes to:

```text
https://labslot-h9x1.onrender.com/api/ping
```

`/api/ping` returns `200 OK` with `{"status":"ok"}` (`Cache-Control: no-store`) and **never** touches PostgreSQL, Hibernate, Flyway, or disk — keeping Render awake without waking or burning compute on Neon. Keep `/actuator/health` for Render's internal health checks.

### Production Notes
- **PWA, SEO & Headers:** Includes `frontend/public/manifest.json`, `robots.txt`, `og-image.png` (1200×630), global `ErrorBoundary` for stale chunk recovery after deploys, and security/cache headers in `frontend/vercel.json`.
- **Rate Limits:** Per-IP sliding windows guard `/api/files/upload` (`20/min`), `/api/workflows/*` runs (`30/min`), `/api/drops` (`20/min`), and `/api/feedback` (`5/10min`).
- **Shareable Links:** `/?tool=form-agent&preset=internship`, `/?preset=lab`, `/?preset=scholarship`, `/?tab=drop&code=WP-XXXX-XX`.
- **Dependency Maintenance:** Spring Boot `3.4.x` approaches end-of-support at the end of December 2026 — schedule an upgrade to `3.5.x` (or current supported line) after launch stabilizes.
