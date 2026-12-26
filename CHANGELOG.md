# Changelog

All notable changes to this project are documented in this file.
The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.5.0] - 2026-12-26

### Added

- MIT license (`LICENSE`, READMEs, OpenAPI `info.license`, redocly rule enabled) (#162).
- Test database isolation per worktree via `MANTI_TEST_DB_SUFFIX` (parallel agents no longer collide), exercised by the CI backend job; Postgres `max_connections=200` for local suites (#164).
- Daily purge of terminal `notificaciones_outbox` rows (ENVIADA >30d, FALLIDA >60d, PENDIENTE never) closing the `origen_ip` PII retention, plus scan index `V18` (#165).
- CORS origin patterns for Vercel frontend previews, anchored to the unique team scope (`https://mantiinmobiliaria-*-manti.vercel.app`) with a shared-platform denylist, and `CookieEndpointOriginFilter` requiring **exact** origins on `/auth/refresh` + `/logout` (closes session-theft vector) (#166).
- Lighthouse CI job asserting SEO/accessibility/best-practices ≥ 90 on `/`, `/inmuebles` and a property page (performance reported, not gating) (#169).
- Spring test context groups documented and isolated: dispatcher-gate and reset-executor suites no longer share mutable beans (#170).
- Admin system metrics endpoint `GET /api/v1/admin/metricas` and backoffice metrics panel (#171).
- E2E coverage expanded from 9 to 18 specs: registration/login, authenticated swipe, quote request flow and backoffice access with the deleted filter (#174).

### Changed

- User registration responds an indistinguishable `202` (anti-enumeration, mirroring #133) with auto-login on the web form; the enumerable `409` and `EmailYaRegistradoException` are gone; ADR 0001 records the security exception to the no-breaking-v1 rule (#167).
- `ALLOWED_ORIGINS` in Vercel now includes the preview pattern (configuration change, verified against Spring's origin validation).

### Fixed

- `enviadasPorOrigen` no longer crashes the notification dispatcher with two or more origins in the window (Spring Data `Map` required a single row) — now a typed `OrigenConteo` list (#173).

[1.5.0]: https://github.com/JorgeMantinan/MantiInmobiliaria/compare/v1.4.0...v1.5.0

## [1.4.0] - 2026-12-21

### Added

- Media gallery with video support and backoffice media management (#124, #125).
- Server-side rendering/ISR with dynamic `generateMetadata` and JSON-LD (`RealEstateListing`, `ItemList`) for the listing and property pages; real 404 responses (#134).
- Shared `CursorPage` list envelope with `page` and `campo,direccion` sort format; legacy `precio_asc`/`precio_desc` values kept as deprecated aliases until v2 (#147).
- Admin listing endpoint `GET /api/v1/admin/inmuebles` with `incluyeEliminados` audit of soft-deleted rows (#148).
- Admin listings for professionals and requests wrapped in `CursorPage` with bounded OFFSET pagination (#153).
- Global hourly notification send cap, retryable Brevo 429/402 responses and quota alerting (#138).
- Grace window on refresh token rotation for multi-tab sessions, scoped to the token family (`family_id`, migration V16) (#137, #151).
- Per-origin notification ceiling and per-channel backoff gates; Telegram 429 treated as retryable (#152).
- Daily purge of expired idempotency keys (#135).
- Fast local startup scripts and local AI photo generation for property media (#127).
- Docker study guide (PDF) (#130).
- Reproducible API reference PDF pipeline, pinned CLI versions and `redocly` lint job in CI (#144, #146).
- Page ceiling `PAGINA_MAXIMA` (10.000) on all admin OFFSET listings (#153, #156).

### Changed

- Production jar is built with the Maven `prod` profile: no `db/dev` seeds and no devtools, verified by a fail-closed CI gate (#131, #144).
- Municipio `LIKE` escaping moved to `infra` (layer boundaries) (#132).
- Professional registration responds `202` indistinguishable from duplicates (anti-enumeration) and the web form consumes the new contract (#133).
- Auth reset hardening: cooldown TOCTOU closed with a row lock, masked `Jwt` toString, abort policy on the full email executor (#137).
- Idempotency-Key now requires 16–64 non-blank characters; races replay the stored response instead of a generic 409 (#135).
- Per-user alert cap serialized with `pg_advisory_xact_lock` (race fixed, concurrency-tested) (#136).
- Dependency updates: Spring Boot 4.2.1, springdoc 3.3.0, Next 16.5.1, React 19.3.1, ESLint 10, Vitest 5.1, Tailwind tooling, JaCoCo and GitHub Actions (#120–#129, #139–#142, #157–#161).

### Fixed

- PII (emails, requester municipality) masked across backend logs; login filter no longer logs raw body content (#133).
- Flaky `PasswordResetExecutorLlenoTest` caused by a shared Spring test context (#154).
- Local startup script now runs `mvnw` from `backend/` (#128).
- `npm audit` vulnerabilities resolved (eslint-config-next chain, vite critical advisory via dependency updates) (#112, #158).
- Non-ASCII and illegal characters in RFC 9457 `instance` URIs handled safely (#135).

### Security

- Anti-enumeration on professional registration; anti-enumeration and rate limiting preserved on login/reset flows (#133, #137).
- Refresh token grace window only forgives a live successor of the same family created after rotation; logout/reset replays are denied (#137, #151).
- Firewall rejections logged at `warn` with a 60s throttle (telemetry for scanners) instead of `debug` (#135).
- Notification origin IP validated before persisting; never logged (#152).

[1.4.0]: https://github.com/JorgeMantinan/MantiInmobiliaria/compare/v1.3.0...v1.4.0
