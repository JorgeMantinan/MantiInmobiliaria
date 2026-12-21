# Guía de despliegue a producción (FASE 10)

Arquitectura de despliegue de MantiInmobiliaria en Vercel (plan Hobby) + Neon
(PostgreSQL managed). Documentación de la fase `chore/10-vercel-deploy`.

## 1. Arquitectura resultante

**Dos proyectos Vercel en la org `manti`, desde el mismo repo GitHub
`JorgeMantinan/MantiInmobiliaria`:**

| Proyecto | Root Directory | Contenido | URL |
| --- | --- | --- | --- |
| `mantiinmobiliaria` | `frontend/` | Next.js (App Router), integración Git existente | https://mantiinmobiliaria.vercel.app |
| `mantiinmobiliaria-api` | `backend/` | Contenedor OCI del backend Spring Boot (`Dockerfile.vercel` auto-detectado) | https://mantiinmobiliaria-api.vercel.app |

- **Front y API en dominios distinto** ⇒ arquitectura *cross-site*:
  - Cookie de refresh: `COOKIE_SAMESITE=None` + `COOKIE_SECURE=true` (obligatorio
    `None` con `Secure`).
  - CORS en el backend: `ALLOWED_ORIGINS=https://mantiinmobiliaria.vercel.app,https://mantiinmobiliaria-*-manti.vercel.app`
    (allowlist explícita de orígenes exactos y patrones; nunca `*`). El patrón
    está anclado al scope `-manti` (único en Vercel, tomado por el dueño): un
    tercero no puede reclamar ese origen. Cubre los previews del frontend
    (issue #56, ver §8).
  - El frontend llama a la API con `NEXT_PUBLIC_API_URL=https://mantiinmobiliaria-api.vercel.app`.
- **Base de datos**: Neon (PostgreSQL managed). La cadena JDBC completa va en
  `DB_URL` (pooler de Neon); `DB_USER`/`DB_PASSWORD` son las credenciales de
  `neondb_owner`. `DB_NAME` y `NEON_POOLER_URI` NO se configuran en Vercel: la
  app sólo lee `DB_URL`/`DB_USER`/`DB_PASSWORD`.
- Cada push a una rama con preview despliega frontend y contenedor en preview;
  el push a `master` (sólo vía `release/*` o `hotfix/*`, Git Flow) despliega
  producción en ambos proyectos.

### Por qué no un solo proyecto con Services (dominio único)

La doc actual de Vercel ([Services](https://vercel.com/docs/services) +
[Container Images](https://vercel.com/docs/functions/container-images)) permite
meter el contenedor y Next.js en el MISMO proyecto/dominio con `vercel.json`
raíz (`services` + `rewrites` con `destination: {service: ...}`), rutas
`/api/v1/**` al contenedor y el resto a Next, manteniendo cookies Lax. Es la
arquitectura a la que se debe migrar cuando se añada `vercel.json` en la raíz
del repo (lo bloqueó la configuración de permisos del agente de la FASE 10:
sólo podía escribir ficheros `Dockerfile*` y `.github/**`). La variante con
proyecto separado era la alternativa explícitamente prevista en el plan de fase
y funciona igual de bien; su coste es el modo cross-site ya configurado.

Fuentes consultadas (julio–agosto 2026):

- https://vercel.com/blog/dockerfile-on-vercel (30-06-2026)
- https://vercel.com/docs/functions/container-images (últ. act. 07-07-2026)
- https://vercel.com/docs/services y /docs/services/routing, /docs/services/config-reference
- https://vercel.com/changelog/bring-your-dockerfile-to-vercel-functions
- https://github.com/vercel/examples/tree/main/container-images/demo
- https://community.vercel.com/t/dockerfile-vercel-is-not-detected-in-standalone-pro-project/47791.md
  y https://community.vercel.com/t/possibly-missing-steps-on-run-any-dockerfile-on-vercel-blog-post/44957
  (preset Framework=Container obligatorio cuando la auto-detección no corre)

## 2. Cómo se construye y despliega

- El proyecto `mantiinmobiliaria-api` tiene Root Directory `backend/`, **Framework
  Preset = `Container`** y la integración Git de Vercel apunta al mismo repo.
  Con ese preset, `vercel build` usa `backend/Dockerfile.vercel`, construye la
  imagen OCI en cada push y la sirve como Vercel Function en Fluid compute
  (Container Runtime, beta disponible en todos los planes).
  > **OJO**: en proyectos creados vacíos (p. ej. `vercel project add`) la
  > auto-detección NO asigna el preset Container y los builds de Git terminan
  > en 169 ms sin construir nada (404 en el dominio). Hay que fijar el preset a
  > mano: `vercel project update mantiinmobiliaria-api --framework container`.
  > Los overrides de Build/Install/Output Command deben quedar en "None".
- El despliegue "Production" inicial del proyecto (creado por la conexión Git)
  está vacío (404): no sirve nada hasta el primer release real desde `master`;
  la rama de producción de AMBOS proyectos está confirmada en `master`.
- **Región de funciones = `fra1` (Fráncfort)**, la misma región de Neon
  (`eu-central-1`): menos latencia por roundtrip durante el arranque y respuestas
  más rápidas para los usuarios. Configurada vía
  `vercel api /v9/projects/<id> -X PATCH -f serverlessFunctionRegion=fra1`.
- **Arranque y el relay socat**: el Container Runtime exige que algo acepte
  TCP en `$PORT` en ~28 s (startup timeout); el arranque medido de este backend
  en Vercel es de **~35 s** (`Started MantiBackendApplication in 34.5 s`), así
  que sin más, cada invocación en frío devolvía
  `FUNCTION_INVOCATION_FAILED`. La imagen fronta Java con un relay socat:
  escucha en `$PORT` (8080) al instante — el probe de la plataforma pasa — y
  cada petición se RETIENE en `relay.sh` (bucle `nc` + `socat -`) hasta que
  Tomcat escuche en el interno **8081**. Al ser TCP crudo, los `X-Forwarded-*`
  que inyecta el proxy de Vercel viajan intactos. La PRIMERA petición en frío
  tarda ~35-45 s en responder; las siguientes, instantáneas. Con la
  inactividad (`scale-to-zero`: 5 min en prod, 30 s en preview) el ciclo se
  repite. Medido en preview: `GET /actuator/health` ⇒ `UP` (primera petición
  ~43 s) y `GET /api/v1/gremios` ⇒ 200 con el catálogo.
- `HEALTHCHECK` de la imagen contra la APP en `8081` (no contra el relay: si
  Java no arranca, el health del contenedor queda en rojo; sólo afecta a
  Docker local, Vercel no lo usa).
- El CI de GitHub Actions (`.github/workflows/ci.yml`) NO cambia: gitleaks +
  tests backend (JDK 25 + PG 18) + lint/test/build frontend. Los despliegues
  los hace la integración Git de Vercel, no Actions.

### Sincronización de ficheros Docker (deuda conocida)

`backend/Dockerfile` (canónico) y `backend/Dockerfile.vercel` (para Vercel)
comparten cuerpo de build idéntico; sólo difieren en las cabeceras-comentario.
Sus `.dockerignore` gemelos son `Dockerfile.dockerignore` y
`Dockerfile.vercel.dockerignore`. El job `docker-sync` de CI falla si los
cuerpos divergen; al cambiar uno, cambiar los cuatro. Cuando se
migre a Services con `vercel.json` raíz, `Dockerfile.vercel` y sus gemelos se
eliminan y sólo queda `backend/Dockerfile`.

## 3. Variables de entorno (sólo nombres; valores NUNCA en el repo)

### Proyecto `mantiinmobiliaria-api` (producción y preview)

| Nombre | Origen del valor | Notas |
| --- | --- | --- |
| `PORT` | literal `8080` | Puerto del contenedor; el proxy de Vercel apunta aquí. |
| `SPRING_PROFILES_ACTIVE` | literal `prod` | Activa `application-prod.yml` (Flyway sólo `db/migration`, springdoc OFF, actuator recortado). |
| `SERVER_FORWARD_HEADERS_STRATEGY` | literal `framework` | Para que `{baseUrl}` del OAuth2 vea `https://` tras el proxy (redirect-uri correcto). |
| `DB_URL` | `.env.prod` | JDBC del pooler de Neon. |
| `DB_USER` | `.env.prod` | `neondb_owner`. |
| `DB_PASSWORD` | `.env.prod` | Secreto. |
| `JWT_SECRET` | `.env` | Secreto HS256. |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | `.env` | Secreto. |
| `FRONTEND_URL` | literal `https://mantiinmobiliaria.vercel.app` | Redirección tras login con Google. |
| `ALLOWED_ORIGINS` | literal `https://mantiinmobiliaria.vercel.app,https://mantiinmobiliaria-*-manti.vercel.app` | Allowlist CORS (cross-site con el front): origen exacto de prod + patrón de previews del front anclado al scope `-manti` (issue #56). |
| `COOKIE_SAMESITE` | literal `None` | Obligatorio cross-site (con `Secure`). |
| `COOKIE_SECURE` | literal `true` | HTTPS en ambos dominios. |
| `BREVO_API_KEY` | `.env` | Secreto. |
| `TELEGRAM_BOT_TOKEN` | `.env` | Secreto. |
| `TELEGRAM_CHAT_ID` | `.env` | Chat del grupo. |
| `NOTIF_EMAIL_FROM` | `.env` | Remitente. |
| `NOTIFICACIONES_ENABLED` | literal `true` | Activa el despachador de outbox. |
| `SPRING_JPA_PROPERTIES_HIBERNATE_BOOT_ALLOW_JDBC_METADATA_ACCESS` | literal `false` | Hibernate no sondea el `DatabaseMetaData` al arrancar: ahorra varios roundtrips a Neon en el arranque. |

Omitidas a propósito: `SPRINGDOC_ENABLED` (el perfil `prod` ya la apaga),
`DB_NAME` y `NEON_POOLER_URI` (la app no las lee).

### Proyecto `mantiinmobiliaria` (frontend)

| Nombre | Entorno | Notas |
| --- | --- | --- |
| `NEXT_PUBLIC_API_URL` | production y preview | `https://mantiinmobiliaria-api.vercel.app` (build-time: cambiarla exige redeploy). |

Verificación: `vercel env ls` (sólo nombres), jamás imprimir valores.

## 4. Comandos

```bash
# Link local del proyecto API (raíz del repo; .vercel/ está gitignored)
vercel link --yes --project mantiinmobiliaria-api -S manti

# Añadir una variable SIN imprimir el valor (lee de stdin)
Get-Content .env | Where-Object { $_ -like 'JWT_SECRET=*' } |
    ForEach-Object { $_ -replace '^JWT_SECRET=','' } |
    vercel env add JWT_SECRET production   # PowerShell

# Build y smoke local del contenedor
docker build -t manti-backend -f backend/Dockerfile backend/
docker run --rm -p 8080:8080 --env-file <envs de prod> manti-backend

# Salud del backend (la PRIMERA petición en frío tarda ~35-45 s: el relay
# retiene la petición mientras arranca la JVM; las siguientes son instantáneas)
curl https://mantiinmobiliaria-api.vercel.app/actuator/health   # {"status":"UP"}

# Los PREVIEWS del API tienen Deployment Protection (SSO de Vercel):
# para probarlos desde CLI hay que usar el bypass automático del CLI
vercel curl https://mantiinmobiliaria-api-git-<rama>-manti.vercel.app/actuator/health
```

## 5. Checklist de producción (Git Flow)

1. `develop` verde (CI + revisión IA) → rama `release/X.Y.Z`.
2. Smoke en preview: frontend responde y
   `https://mantiinmobiliaria-api.vercel.app/actuator/health` ⇒ `UP`
   (permitirse la primera petición en frío: ~35-45 s; en previews probar con
   `vercel curl`, van protegidos por SSO).
3. PR `release/X.Y.Z` → `master`, CI verde, merge.
4. Vercel despliega ambos proyectos desde `master` (production).
5. Smoke de producción (ver §7) y etiquetado `vX.Y.Z`.

## 6. Pasos manuales del usuario

1. **Google Cloud Console** (credenciales OAuth del cliente de
   `mantiinmobiliaria`): añadir en *Authorized redirect URIs* la URI de
   PRODUCCIÓN de la API:
   `https://mantiinmobiliaria-api.vercel.app/login/oauth2/code/google`
   (la calcula `{baseUrl}` con `SERVER_FORWARD_HEADERS_STRATEGY=framework`).
   Las URIs de preview (`https://mantiinmobiliaria-api-git-*-manti.vercel.app/...`)
   sólo hace falta añadirlas si se quiere probar login con Google desde un
   preview concreto.
2. **Vercel dashboard** → proyecto `mantiinmobiliaria` → Settings → Git:
   confirmar rama de producción = `master`; repetir en `mantiinmobiliaria-api`.
3. Tras el primer release (§5): smoke test completo (§7).
4. **Vercel dashboard** → proyecto `mantiinmobiliaria-api` → Settings →
   Environment Variables → `ALLOWED_ORIGINS` (Production **y** Preview):
   ampliar a
   `https://mantiinmobiliaria.vercel.app,https://mantiinmobiliaria-*-manti.vercel.app`
   para que los previews del frontend entren por CORS (issue #56). El patrón
   DEBE llevar el ancla `-manti` tras el comodín: sin ella el validador
   rechaza el patrón (dominio `vercel.app` compartido por terceros) y el
   backend no arranca (fail-fast, se ve en los logs del deploy).

## 7. Smoke test de producción

1. `GET https://mantiinmobiliaria.vercel.app/` ⇒ 200 (HTML del portal).
2. `GET https://mantiinmobiliaria-api.vercel.app/actuator/health` ⇒ `{"status":"UP"}`
   (si lleva >5 min sin tráfico, la primera petición en frío tarda ~35-45 s).
3. Listado público: `GET https://mantiinmobiliaria-api.vercel.app/api/v1/inmuebles` ⇒ 200/404-vacío (sin error 5xx).
4. Login con Google completo desde el front (callback + cookie + refresh).
5. Una solicitud a profesional ⇒ email/Telegram en los minutos siguientes.

## 8. Riesgos y límites conocidos

- **Plan Hobby**: Container Runtime sigue los límites y la pricing Active CPU
  de Vercel Functions (cuota de CPU-hours incluida; el contenedor escala a
  cero a los 5 min sin tráfico en producción y 30 s en preview; máximo 300 s
  por request).
- **Cold start de ~35-45 s** (medido: `Started MantiBackendApplication in
  34.5 s` en fra1): el arranque en frío se paga en la PRIMERA petición de cada
  ciclo de vida del contenedor (el relay la retiene, no la falla). Mejoras
  futuras, por orden de rentabilidad: Spring AOT (`process-aot` + runtime
  `-Dspring.aot.enabled=true`) o imagen nativa GraalVM para bajar el arranque
  a <10 s; sonda de keep-alive cada <5 min en producción si el tráfico es
  muy esporádico.
- **Cuota de builds de contenedores**: cada push construye la imagen del
  backend (capa de dependencias cacheada por Vercel). Si se agota la cuota de
  builds del plan, los pushes no despliegan hasta el reset.
- **Previews y base de datos**: los previews del API usan las MISMAS variables
  de entorno de producción (incluida Neon): un preview ejecuta el código de la
  rama contra la BD de producción (Flyway no aplica nada nuevo si no hay
  migraciones, pero un PR que borre datos puede hacerlo). Mitigación futura:
  rama de Neon por preview (Neon branching) con API key.
- **Previews del frontend**: `NEXT_PUBLIC_API_URL` es estática y apunta al API
  de producción; las llamadas desde un preview (`*-git-*.vercel.app`) al API
  son cross-origin. El backend ya admite PATRONES de origen (issue #56): con
  `https://mantiinmobiliaria-*-manti.vercel.app` en `ALLOWED_ORIGINS` los
  previews del front quedan dentro del CORS. **Alcance: sólo datos PÚBLICOS**
  — los GET de inmuebles/mercado/gremios funcionan desde un preview, pero
  `/api/v1/auth/refresh` y `/api/v1/auth/logout` sólo admiten orígenes
  EXACTOS (§8, "Origen estricto"): la sesión de un preview dura sólo el TTL
  del access token, sin refresh. Es intencionado y está alineado con #56:
  los previews no deben mantener sesiones autenticadas largas contra datos
  de producción hasta la fase 2 del issue (Neon branching + Deployment
  Protection). Falta un paso manual del dueño: ampliar la variable en Vercel
  (Production Y Preview, §6.4). Alternativa (b): que el frontend soporte base
  relativa (same-origin) en preview. Mientras no se haga, la API es usable
  directamente por URL (health, smoke) sin CORS.
- **Patrones de origen CORS**: la allowlist acepta orígenes exactos y patrones
  con forma `https://<literal>-*.<sufijo literal>`; sólo `https://`, el
  comodín sólo en subdominios (las dos últimas etiquetas del host deben ser
  literales: `https://*.com` se rechaza al arrancar) y `*` suelto sigue
  prohibido (`allowCredentials=true`). En dominios de PLATAFORMA COMPARTIDA
  (`vercel.app`, `netlify.app`, `pages.dev`, `github.io`, `web.app`,
  `herokuapp.com`, `onrender.com`, `fly.dev`, `workers.dev`, `deno.dev`,
  `surge.sh`, `firebaseapp.com`, `appspot.com`, `azurewebsites.net`,
  `railway.app`, `github.dev`, `replit.dev`, `glitch.me`, `ngrok.app`) el
  patrón exige además un segmento literal tras el `*` (ancla):
  `https://*.vercel.app` se rechaza — cualquier tercero con cuenta gratuita
  reclamaría el origen y, con `SameSite=None`, podría leer el access token
  del refresh (review PR #166). Validación fail-fast en `CorsProperties`.
- **Origen SOLO exacto en los endpoints con cookie** (review PR #166,
  Fix A): `/api/v1/auth/refresh` y `/api/v1/auth/logout` rechazan con 403
  cualquier header `Origin` que no sea un origen EXACTO de la allowlist
  (`https://mantiinmobiliaria.vercel.app` en prod), ANTES de procesar. Ningún
  patrón sirve: el dominio por defecto de Vercel (`<proyecto>.vercel.app`) es
  único por PROYECTO, así que con un patrón bastaría crear el proyecto
  `mantiinmobiliaria-evil-manti` para obtener un origen idéntico a un
  preview legítimo — ninguna forma de patrón cierra ese hueco. Efecto
  funcional: **los previews no refrescan sesión** (sesión limitada al TTL
  del access token); las lecturas públicas desde preview siguen funcionando.
  Sin cabecera `Origin` (curl/móvil) no se valida nada. **Opción futura
  (Fix B)** si algún día se necesita login en preview: vincular el refresh
  token al `Origin` de emisión (rotación sólo desde ese origen), junto a la
  fase 2 de #56.
- **Hobby no comercial**: los planes Hobby de Vercel y Neon prohíben el uso
  comercial; migrar a Pro al monetizar.
- **Imagen duplicada** (`Dockerfile`/`Dockerfile.vercel`): deuda de
  sincronización descrita en §2.
