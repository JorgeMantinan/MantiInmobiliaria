# MantiInmobiliaria

> 🇬🇧 English · 🇪🇸 [Español](README.md)

[![CI](https://github.com/JorgeMantinan/MantiInmobiliaria/actions/workflows/ci.yml/badge.svg?branch=master)](https://github.com/JorgeMantinan/MantiInmobiliaria/actions/workflows/ci.yml)

Real estate webapp: public property portal with geolocated map, Tinder-style swipe mode, Google login and connection with tradespeople (plumbers, bricklayers, etc.) through job requests notified by email/Telegram. Monorepo with Spring Boot backend (Java 25) and Next.js frontend.

## Features

- Public property portal with listing, detail, map (Leaflet/React-Leaflet) and swipe mode with favorites
- Login with Google OAuth2 and email/password registration; JWT with in-memory access token and httpOnly refresh cookie
- Admin backoffice for properties (`ADMIN` profile)
- Job requests to tradespeople with transactional notifications (outbox) via email (Brevo) and Telegram
- Versioned REST API at `/api/v1` with RFC 9457 errors (`application/problem+json`) and OpenAPI documentation
- Rate limiting per endpoint, login hardening (backoff, HIBP) and `__Host-` cookies in production
- Daily job to purge refresh tokens

## Stack

| Layer | Technology |
|---|---|
| Backend | Java 25 LTS · Spring Boot 4.2.0 (MVC) · Maven wrapper · Spring Security 7 (OAuth2 Google + JWT) · MapStruct · Lombok |
| Database | PostgreSQL 18 · Flyway · Spring Data JPA |
| Frontend | Next.js (App Router) · TypeScript · Tailwind CSS · React Leaflet · framer-motion |
| Docs | springdoc-openapi 3.2.1 → `openapi.yaml` → PDF |
| Observability | Actuator + Micrometer + Prometheus (`/actuator/health`, `/actuator/prometheus`) |
| Tests | JUnit · Vitest · Playwright |
| CI/CD | GitHub Actions · Vercel (frontend + backend in container) · Neon (PostgreSQL in production) |
| Architecture | Modular monolith (`es.manti.<module>.{api,application,domain,infra}`), isolated modules verified with ArchUnit |

## Structure

```
MantiInmobiliaria/
├── backend/               Spring Boot API
│   └── src/main/java/es/manti/   modules: usuarios, inmuebles, swipes, profesionales, mercado, config, shared
├── frontend/              Next.js (public portal + backoffice)
│   └── src/app/           routes: inmuebles, swipe, favoritos, login, registro, profesionales, admin, alertas, auth, recuperar...
├── docs/                  openapi/ (spec + PDF), adr/ (decisions), guias/
├── docker/                Compose files and Docker utilities
├── docker-compose.yml     local PostgreSQL 18 on :5433
└── .opencode/             skills/, agents/, commands/ (project AI team)
```

## Requirements

- Java 25 (JDK) and Maven wrapper (`backend/mvnw.cmd`; no Maven installation required)
- Node.js and npm (frontend)
- Docker (local PostgreSQL 18 on `localhost:5433`; note: port 5432 may be taken by another instance)
- Google Cloud account with OAuth2 credentials
- Optional accounts: Brevo (email), Telegram bot

On Windows, before using `java` or `mvnw` in a new shell you may need to refresh `PATH` and `JAVA_HOME`:

```powershell
$env:Path = [System.Environment]::GetEnvironmentVariable('Path','Machine') + ';' + [System.Environment]::GetEnvironmentVariable('Path','User')
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\<jdk-25.x>'   # see real folder
```

## Getting started

Windows shortcut (starts the DB + backend on :8080 + frontend in production on :3000, all detached, and only what is not already running):

```powershell
powershell -ExecutionPolicy Bypass -File scripts\arrancar-local.ps1   # start everything
powershell -ExecutionPolicy Bypass -File scripts\parar-local.ps1      # stop everything
```

Manual step by step:

```bash
docker compose up -d                          # PostgreSQL 18 on :5433 (manti/manti_dev/manti)
cd backend && ./mvnw.cmd spring-boot:run      # API on :8080
cd frontend && npm ci && npm run dev          # Next.js on :3000
```

To load the development seed (35 sample properties and an admin user), start the backend with the `dev` profile:

```bash
cd backend && ./mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

The seed lives in `backend/src/main/resources/db/dev/` and only runs with that profile; it does not run in production. In addition, the deployment artifact is built with the Maven `-Pprod` profile (enabled in `backend/Dockerfile` **and** in `backend/Dockerfile.vercel`, the one Vercel uses), which does not even package `db/dev/**` or `spring-boot-devtools` in the jar (issues #23 and #12). The development admin user's password is not in the repo (only its BCrypt hash in the seed); the team provides it.

## Tests

```bash
# Backend
cd backend && ./mvnw.cmd test

# Frontend (unit)
cd frontend && npm run test

# E2E (Playwright, portal smoke test; servers are started externally)
cd frontend && E2E_BASE_URL=http://localhost:3010 npm run test:e2e
```

For local E2E: backend with the `dev` profile and CORS including the frontend origin on :3010, and the production frontend on that port (see the recipe in `AGENTS.md`). In CI the `e2e` job of `.github/workflows/ci.yml` does everything (postgres service, dev jar, `next start`, chromium). Backend coverage target: ≥ 80 %.

## Environment variables

Backend (`.env` at the monorepo root; see `.env.example`):

| Group | Variables |
|---|---|
| Required | `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `JWT_SECRET`, `FRONTEND_URL`, `ALLOWED_ORIGINS` |
| Database | `DB_URL`, `DB_USER`, `DB_PASSWORD` |
| Cookies / HSTS | `COOKIE_SAMESITE`, `COOKIE_SECURE`, `HSTS_ENABLED`, `HSTS_MAX_AGE_SEGUNDOS` |
| Login rate limiting | `AUTH_RATE_LOGIN_PER_MINUTE`, `AUTH_RATE_REGISTER_PER_MINUTE`, `AUTH_LOGIN_FALSOS_BACKOFF`, `AUTH_LOGIN_PARES_POR_MINUTO` |
| Notifications | `NOTIFICACIONES_ENABLED`, `TELEGRAM_BOT_TOKEN`, `TELEGRAM_CHAT_ID`, `BREVO_API_KEY`, `NOTIF_EMAIL_FROM` |
| Operations | `SPRINGDOC_ENABLED`, `PURGAS_ENABLED`, `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE`, `HIKARI_MAXIMUM_POOL_SIZE`, `FORWARD_HEADERS_STRATEGY` |

Frontend (`frontend/.env.example`):

| Variable | Description |
|---|---|
| `NEXT_PUBLIC_API_URL` | Base URL of the API (local: `http://localhost:8080`) |
| `NEXT_PUBLIC_CARTO_KEY` (optional) | Public CARTO tile key for maps |

`.env` is in `.gitignore`: it is never committed. Real values do not go in the repo.

## Deployment

- Frontend and backend on Vercel (projects `mantiinmobiliaria` and `mantiinmobiliaria-api`); the backend is packaged in a container (`backend/Dockerfile.vercel`)
- Production database on Neon (PostgreSQL)
- The `master`/`develop` branches and the release flow are described below; `master` is tagged production (`vX.Y.Z`)

### CI

`.github/workflows/ci.yml` (push and PR to `develop`/`master`; badge above): `secret-scan` (gitleaks), `backend` (JUnit tests against the `manti_test` database), `frontend` (lint, tests with coverage, audits and build), `openapi-lint` (spec), `e2e` (Playwright smoke test) and `docker-sync`.

`.github/workflows/keep-alive.yml` (`keep-alive-api`): a cron every 2 min that pings `https://mantiinmobiliaria-api.vercel.app/actuator/health` so that the backend container on Vercel does not scale to zero (~5 min without traffic; the cold start of `/actuator/health` takes ~40 s and is felt as a very slow site at first). As an extra safety net, UptimeRobot (free) pointing at the same endpoint is also recommended.

### Branches (Git Flow)

- `master` — production, always tagged (`vX.Y.Z`), only merges of `release/*` or `hotfix/*`
- `develop` — daily integration; base for all features
- Every change: branch from `develop` → conventional commit → PR → AI review → green CI → merge

## API documentation

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- Spec (OpenAPI 3.1): `GET /v3/api-docs` → [`docs/openapi/openapi.yaml`](docs/openapi/openapi.yaml)
- Reference PDF: [`docs/openapi/api-reference.pdf`](docs/openapi/api-reference.pdf) — currently 49 pages (the figure grows with the spec); the generator also leaves an extra **orphan page object** (declared but not mounted in the page root tree): it does not render, it is cosmetic and is the known issue observed in the review of PR #50
- The PDF is generated with the `reproducible` attribute (Maven `docs` profile): no dates or IDs, so its hash **only changes if the spec changes** (no binary churn in PRs)

### Regenerating the spec and PDF (pinned versions)

Supply chain (issue #52): `@redocly/cli` and `@openapitools/openapi-generator-cli` are pinned in the commands, the specific generator jar in [`openapitools.json`](openapitools.json) (7.26.0) and the Maven plugins with version in `backend/pom.xml`.

```bash
# 1) Spec (with the backend running on :8080)
curl -s http://localhost:8080/v3/api-docs -o docs/openapi/openapi.yaml

# 2) Lint (also runs in CI: job `openapi-lint`; exceptions in redocly.yaml)
npx --yes @redocly/cli@2.91.0 lint docs/openapi/openapi.yaml

# 3) AsciiDoc from the spec
npx --yes @openapitools/openapi-generator-cli@2.44.1 generate \
  -i docs/openapi/openapi.yaml -g asciidoc -o docs/openapi/gen

# 4) PDF (Maven docs profile → docs/openapi/api-reference.pdf)
cd backend && ./mvnw.cmd -Pdocs -DskipTests package
```

Known issue of the asciidoc generator: it emits crosses `<<String>>`/`<<AnyType>>` to types that do not exist in the document; Asciidoctor prints them as plain text without a link (it does not block the build).

## Status

- Actively developed under Git Flow (`develop`); CI with gitleaks, backend and frontend tests and E2E smoke test
- Notification phases (outbox, email/Telegram), per-endpoint rate limiting and login hardening already implemented
- Quality gates: `./mvnw.cmd -q test` and `npm run lint && npm run build` green; schema changes with a new Flyway migration; API changes with `openapi.yaml` updated in the same PR

## License

MIT — see [LICENSE](LICENSE).
