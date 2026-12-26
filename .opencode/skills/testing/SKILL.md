---
name: testing
description: Use when escribiendo o revisando tests: pirámide, JUnit 6 con Testcontainers, MockMvc, ArchUnit, JaCoCo, Vitest/RTL, Playwright, nomenclatura y comandos de ejecución.
---

# Testing en este proyecto

## Reglas

1. **Pirámide y alcance.**
   - Backend: unidades de servicio (sin red), integración de repositorios/services con PostgreSQL real, tests de API con MockMvc, tests de seguridad, ArchUnit.
   - Frontend: Vitest + React Testing Library (hooks/componentes/validaciones); Playwright sólo para e2e de flujos críticos: login, buscar inmueble, enviar formulario de profesional, swipe.

2. **Backend: JUnit 6 + starters de Spring Boot test** (`spring-boot-starter-test`, `spring-boot-starter-webmvc-test`, etc.). Mockito SOLO para unidades de aislamiento; no mockear lo que no sea externo real (no mockear repositorios internos ni clases del dominio).

3. **Testcontainers PostgreSQL con `@ServiceConnection`** para tests de integración de repositorios y services (la H2 nunca: no es PostgreSQL).

```java
@SpringBootTest
class InmuebleRepositoryIT {
  @Container
  @ServiceConnection
  static PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17");

  @Test
  void buscar_porPrecioMax_devuelveSóloInmueblesDebajoDelMaximo() { ... }
}
```

4. **Tests de API con MockMvc** (estado, cuerpo, cabeceras) y **tests de seguridad**: quién puede llamar a qué con `@WithMockUser(roles = "ADMIN")` y verificación de 401/403.

```java
@Test @WithMockUser(roles = "ADMIN")
void crearInmueble_comoAdmin_devuelve201() throws Exception {
  mockMvc.perform(post("/api/v1/inmuebles").contentType(APPLICATION_JSON).content(body))
         .andExpect(status().isCreated()).andExpect(header().exists("Location"));
}

@Test
void listar_inmuebles_sinToken_devuelve401() throws Exception {
  mockMvc.perform(get("/api/v1/inmuebles")).andExpect(status().isUnauthorized());
}
```

5. **ArchUnit como test de arquitectura** (reglas de capa y de módulo, ver skill estructura-spring-boot). Las reglas fallan el build igual que cualquier test.

6. **Coverage: JaCoCo mínimo 80% líneas globales en backend.** Regla dura: código nuevo sin test NO entra en `develop`. No perseguir el % con tests triviales (getters, `equals`) que sólo suben la métrica.

7. **Frontend: Vitest + RTL.** Qué testear: interacciones (click/submit → efecto), estados (loading/error/vacío), validaciones de formularios y lógica de hooks (`useApi`). No snapshot-tests de árboles grandes ni tests de estilos Tailwind.

```tsx
it('muestra error cuando la API devuelve 500', async () => {
  server.use(http.get('/api/v1/inmuebles', () => HttpResponse.json({ title: 'Error' }, { status: 500 })));
  render(<InmueblesList />);
  expect(await screen.findByText(/error/i)).toBeInTheDocument();
});
```

8. **Playwright e2e** sólo para los 4 flujos críticos; usar datos de prueba propios y `webServer` apuntando al entorno de test.

9. **Nomenclatura.** `metodoCondicionResultado` o Given-When-Then en español descriptivo: `buscarInmuebles_porPrecio_devuelveSoloDebajoDelMaximo`, `login_conPasswordInvalida_devuelve401`.

10. **Higiene.** Tests independientes (sin orden), sin datos compartidos, aislados por transacción/rollback o esquema por test; unidades < 5s. Prohibido: `Thread.sleep`, tests contra red real, tests comentados o `@Disabled` sin issue.

11. **Cómo ejecutar.**

```bash
./mvnw test                              # backend, todo
./mvnw test -Dtest=InmuebleServiceIT     # un test/clase
./mvnw verify                             # + JaCoCo
npm test                                  # frontend (Vitest)
npm run test:watch
npx playwright test                       # e2e
npx playwright test --grep "login"        # e2e concreto
```

## Agentes en paralelo: BD de tests propia por worktree

Varios agentes pueden correr `./mvnw verify` a la vez sobre worktrees embebidos (`worktrees/`). Sin aislamiento se pisan: **"too many connection slots"** en el PostgreSQL del docker-compose y **suites que borran los datos de otra** (DROP/CREATE de `backend/scripts/reset-test-db.ps1`).

Solución: cada worktree declara su propio sufijo con la variable de entorno **`MANTI_TEST_DB_SUFFIX`** (también vale la propiedad `manti.test.db.suffix` o `-Dmanti.test.db.suffix=...`). La BD de tests pasa a ser `manti_test` + sufijo:

```powershell
# RECOMENDADO: una sola línea; la variable vive en el MISMO proceso que el verify
$env:MANTI_TEST_DB_SUFFIX='-wt1' ; cd backend ; .\mvnw.cmd verify   # -> BD manti_test_wt1

# Alternativa: el script con -Comando (el proceso del verify hereda la variable)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Suffix -wt1 -Comando 'cd backend; .\mvnw.cmd verify'

# -Auto deriva el sufijo del nombre de la carpeta del worktree (también con -Comando)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Auto -Comando 'cd backend; .\mvnw.cmd verify'

# SIN -Comando: -File lanza un proceso HIJO y la variable NO persiste; sólo
# sirve para imprimir la BD calculada o como prefijo de -Comando.
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Suffix -wt1

# Volver a la BD clásica
powershell -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Clear
```

Reglas:

- **Sin la variable, nada cambia**: la suite usa `manti_test` clásico. En CI sólo el job `backend` la define a propósito (`MANTI_TEST_DB_SUFFIX=-wt1`) para ejercitar este wiring en cada PR. Gate local: `verify` debe pasar **con y sin** la variable.
- El sufijo se normaliza como en Java: minúsculas (cultura invariante) y todo lo que no sea `[a-z0-9_]` pasa a `_`; `-wt1` → `manti_test_wt1`, `-wt-x` → `manti_test_wt_x`. **Máx. 52 caracteres**: más allá se lanza error claro en Java y en los scripts (evita que dos sufijos largos colisionen por truncado a 63).
- La BD nueva la **crea y migra la propia suite** (`TestDatabaseBootstrap` + Flyway): la primera corrida de ese worktree tarda un poco más.
- El rol `manti_test` es **compartido** entre worktrees (mismo password de test, no un secreto real): sólo cambia la BD, que es donde viven los datos.
- `backend/scripts/reset-test-db.ps1` **respeta el sufijo**: sólo borra TU BD, así un reset ya no pisa la suite de otro agente.
- Cada JVM de suite manti ~30-45 conexiones (pools de 3 × ~10-15 contextos): `docker-compose.yml` sube `max_connections` a 200 para que quepan varias suites a la vez. El aislamiento de BD resuelve el choque de **datos**; el techo de conexiones resuelve el de **slots**.
- Verificación automática: `TestDatabaseIsolationTest` comprueba que la conexión activa es exactamente `manti_test` (o `manti_test` + sufijo con la variable) y jamás la dev `manti`.

### Grupos de contexto: cómo diferenciarlos y cuándo hace falta

Dos clases `@SpringBootTest` con la **misma clave de contexto** comparten el contexto Spring (y TODOS sus beans) de punta a punta. La clave la forman: las `properties` de `@SpringBootTest`, `@ActiveProfiles`, `@AutoConfigureMockMvc` (cambia el `ImportsContextCustomizer` — con y sin MockMvc son contextos DIFERENTES) y el conjunto de `@MockitoBean`/`@MockitoSpyBean` (cambia el `BeanOverrideContextCustomizer`). `@DirtiesContext` NO forma parte de la clave: sólo vacía la caché.

- **Cómo detectar un grupo**: cada contexto nuevo imprime en el log `Started <Clase> in N seconds`; una clase que **no** imprime la línea heredó el contexto cacheado de otra. Confirma el agrupamiento igualando anotaciones (barrido de deuda técnica #8: 66 clases `@SpringBootTest`, ~35 claves distintas).
- **Sólo se aisla el estado mutable demostrable**: beans con estado en memoria que una clase MUTA y otra del mismo grupo LEE — colas/executors de email (`passwordResetEmail`, issue #149), gate `noEnviarAntesDe` del dispatcher, contadores Caffeine de rate-limit, flags de espera. Datos sólo en BD con fixtures por test, mocks reseteados por método o límites a 100000 en `application-test.yml` (rate-limit/login apagados) NO son motivo de aislamiento.
- **Estrategia, de menor a mayor coste**:
  1. Si sólo **una** clase del grupo toca el bean mutable → nada que hacer.
  2. Si **2+** clases lo tocan → property inocua en **una** de ellas: `@SpringBootTest(properties = {"...", "manti.test.grupo=outbox-dispatcher-canal"})`. Cada grupo obtiene SU contexto, creado una vez y cacheado: más barato que recrearlo en cada corrida. La property no la lee nadie; sólo diferencia la clave.
  3. Último recurso: `@DirtiesContext(BEFORE_CLASS)` (patrón del fix del issue #149) sólo cuando una property no basta — obliga a re crear el contexto compartido en cada corrida (~1,3 s extra).
- **Coste y techo**: cada contexto nuevo ~1-1,5 s + 3 conexiones Hikari (`minimum-idle: 3` en `application-test.yml`). La caché de contextos (máx. 32 por defecto) acota el pico a ~96 conexiones: respeta ese techo al añadir grupos (el Postgres del CI admite 100; el de `docker-compose.yml`, 200).
- **Javadoc obligatorio** en cada clase cambiada: qué bean mutable comparte y por qué la property (o el `@DirtiesContext`).

### Checklist antes de PR

- [ ] Código nuevo con tests (unidad + integración API donde aplique); sin ellos no pasa a develop
- [ ] Testcontainers/`@ServiceConnection` para BD, sin H2 ni red real
- [ ] Tests de seguridad (401/403 con `@WithMockUser`) en endpoints con auth
- [ ] ArchUnit verde
- [ ] JaCoCo global ≥ 80% líneas en backend; sin tests triviales
- [ ] Vitest+RTL para componentes/hooks nuevos; Playwright sólo en flujos críticos
- [ ] Nomenclatura descriptiva; sin `Thread.sleep`, sin tests comentados, <5s por unidad
- [ ] `./mvnw test` y `npm test` en verde localmente
- [ ] Si corres en un worktree en paralelo a otros agentes: `MANTI_TEST_DB_SUFFIX` propia (sección "agentes en paralelo")
