# CloudVault — Unified Multi-Cloud Storage Management Platform

CloudVault is a Bring-Your-Own-Storage (BYOS) multi-cloud file manager that unifies **Backblaze B2** and **Tigris Object Storage** behind a Drive-like interface with **strict, default-deny cost protection**.

---

## Key Features

- **BYOS Architecture:** Users connect their own Backblaze B2 and Tigris buckets using restricted S3-compatible API credentials. CloudVault never purchases storage or creates cloud accounts on your behalf.
- **Strict Zero-Overage Cost Protection:**
  - `COST_PROTECTION_ENABLED = true`, `ZERO_OVERAGE_MODE = true`, `UNKNOWN_USAGE_POLICY = BLOCK`, `BUDGET_EXCEEDED_POLICY = BLOCK`.
  - Independent budgets per storage connection for **Storage**, **Bandwidth/Egress**, and **Provider Request Classes** (`B2_CLASS_A/B/C`, `TIGRIS_CLASS_A/B`, `TIGRIS_DELETE_OP`).
  - Atomic reservations using PostgreSQL pessimistic row locking (`SELECT ... FOR UPDATE`), idempotency keys, expiration reaping, and server-side `CountingLimitInputStream` byte enforcement.
  - Fail-closed behavior: DB outages, stale/unknown usage, or unverified entitlements automatically block billable operations before any SDK call.
- **Multi-Cloud File Operations:** Upload (single & multipart), download, HTTP `Range` video/PDF/image preview, folders & breadcrumbs, safe copy-and-delete rename, star, trash/restore, bulk delete, and streaming cross-provider Copy/Move with destination integrity verification.
- **Security:** BCrypt password hashing, JWT access tokens + rotated refresh tokens, auth endpoint rate limiting, AES-256-GCM encryption at rest for provider credentials, and strict per-user ownership checks.

---

## Honest Cost-Protection Disclosure

CloudVault makes the strongest practical engineering effort to prevent overages via default-deny authorization, conservative safety reserves, bucket inventorying, and usage reconciliation. However, CloudVault cannot control external activity performed directly against your bucket outside CloudVault, provider-side metering/billing delays, or changes in provider pricing and free-tier terms. **Always use a dedicated bucket with restricted permissions.** Free-tier storage is never unlimited.

---

## Local Tools & Environment Setup (Windows / `D:` Drive)

Installed tools in this workspace:
- **JDK 21:** `C:\Program Files\Java\jdk-21.0.11`
- **Apache Maven 3.9.16:** `D:\tools\maven\apache-maven-3.9.16` (repo cache: `D:\tools\m2`)
- **Node.js v22.24.0 LTS:** `D:\tools\node\node-v22.24.0-win-x64` (npm cache: `D:\tools\npm-cache`)
- **PostgreSQL 17.12:** `D:\tools\pgsql\pgsql` (data dir: `D:\tools\pgdata`, port `5433`)

### 1. Environment Variables
Copy `.env.example` to `.env` (never commit `.env`):
```powershell
Copy-Item D:\CloudVault\.env.example D:\CloudVault\.env
```
Key variables:
- `CLOUDVAULT_DB_URL` (default `jdbc:postgresql://127.0.0.1:5433/cloudvault`)
- `CLOUDVAULT_DB_USER` / `CLOUDVAULT_DB_PASSWORD`
- `CLOUDVAULT_MASTER_KEY` (Base64-encoded 32-byte AES-256-GCM key)
- `CLOUDVAULT_JWT_SECRET` (minimum 32-byte secret; 64+ chars recommended)
- `CLOUDVAULT_CORS_ORIGINS` (default `http://localhost:5173`)

### 2. Start PostgreSQL (port 5433)
```powershell
& "D:\tools\pgsql\pgsql\bin\postgres.exe" -D "D:\tools\pgdata" -p 5433
```

### 3. Run Backend (Spring Boot)
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.11"
Set-Location D:\CloudVault\backend
& "D:\tools\maven\apache-maven-3.9.16\bin\mvn.cmd" "-Dmaven.repo.local=D:\tools\m2" spring-boot:run
```
Flyway automatically applies `V1__init_schema.sql` on startup. Backend runs on `http://localhost:8080`.

### 4. Run Frontend (Vite + React)
```powershell
$env:PATH = "D:\tools\node\node-v22.24.0-win-x64;$env:PATH"
Set-Location D:\CloudVault\frontend
& "D:\tools\node\node-v22.24.0-win-x64\npm.cmd" run dev
```
Frontend runs on `http://localhost:5173` (proxying `/api` to `http://localhost:8080`).

---

## Connecting Storage Providers

### Backblaze B2
1. Create a dedicated private bucket (e.g., `c1test`) in Backblaze B2.
2. Generate an Application Key restricted to that single bucket.
3. In CloudVault → **Storage Connections**, enter:
   - Endpoint: `https://s3.us-east-005.backblazeb2.com` (match your bucket region)
   - Region: `us-east-005`
   - Bucket, Application Key ID, Application Key, and your verified free-tier limits.
4. Click **Test & Inventory** to verify connectivity and account for any existing objects.

### Tigris Object Storage
1. Create a dedicated bucket (e.g., `cloudvault-test-tigris`) in Tigris.
2. Generate an Access Key pair scoped to that bucket.
3. In CloudVault → **Storage Connections**, enter:
   - Endpoint: `https://t3.storage.dev`
   - Region: `auto`
   - Bucket, Access Key ID, Secret Access Key, and your verified free-tier limits.
4. Click **Test & Inventory**.

---

## Running Automated Tests

### Backend (JUnit 5 + Mockito + Spring Boot Test + PostgreSQL)
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.11"
Set-Location D:\CloudVault\backend
& "D:\tools\maven\apache-maven-3.9.16\bin\mvn.cmd" "-Dmaven.repo.local=D:\tools\m2" test
```

### Frontend (Vitest + React Testing Library + Production Build)
```powershell
$env:PATH = "D:\tools\node\node-v22.24.0-win-x64;$env:PATH"
Set-Location D:\CloudVault\frontend
& "D:\tools\node\node-v22.24.0-win-x64\npm.cmd" test
& "D:\tools\node\node-v22.24.0-win-x64\npm.cmd" run build
```

---

## Production Deployment Checklist

1. Serve behind HTTPS/TLS (reverse proxy such as Nginx, Caddy, or cloud load balancer).
2. Provide a freshly generated 256-bit `CLOUDVAULT_MASTER_KEY` and `CLOUDVAULT_JWT_SECRET` via secrets manager (never `.env` in Git).
3. Restrict `CLOUDVAULT_CORS_ORIGINS` to your production domain.
4. Build backend JAR (`mvn package`) and static frontend (`npm run build` → `frontend/dist/`).
