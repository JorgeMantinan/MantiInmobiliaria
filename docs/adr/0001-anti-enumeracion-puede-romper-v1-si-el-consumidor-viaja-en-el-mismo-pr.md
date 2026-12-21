# ADR 0001: Anti-enumeración puede romper v1 si el consumidor viaja en el mismo PR

- **Estado**: Aceptado (2026-12-22)
- **Precedentes**: #133 (registro de profesionales), #167 (registro de usuarios)

## Contexto

`AGENTS.md` prohíbe romper compatibilidad de la API sin subir a `/api/v2`
("No romper compatibilidad de la API sin subir a `/api/v2`"). Al mismo tiempo,
la skill `seguridad` trata la enumeración de emails como un fallo de diseño
(A04) y el login/registro ya invierten esfuerzo en respuestas indistinguibles
(mensaje genérico, hash dummy anti-timing).

El `409 "El email ya está registrado"` de `POST /api/v1/auth/register`
chocaba directamente con esa regla de seguridad: cualquier atacante podía
sondear emails registrados con una petición por email. Cerrarlo exige cambiar
el contrato publicado (`201 AuthResponse` → `202 {mensaje}`, desaparece el
`409` de email), o sea, romper v1.

Precedentes en el repo:

- **#133** (profesionales): `201 {id, estado}` / `409` → siempre `202 {mensaje}`
  idéntico; se eliminó `EmailProfesionalYaRegistradoException`.
- **#167** (usuarios): `201 AuthResponse` / `409` → siempre `202 {mensaje}`
  idéntico; se eliminó `EmailYaRegistradoException`.

## Decisión

Se permite un **cambio rompedor de v1 sin subir a `/api/v2`** cuando se dan
las tres condiciones a la vez:

1. el cambio **cierra un fallo de seguridad** (oráculo de enumeración u
   otro de severidad equivalente), no es una mejora cosmética;
2. **el consumidor viaja en el mismo PR**: en este monorepo el frontend es el
   único cliente conocido y se actualiza en el mismo commit/PR, así que no
   existe ventana desincronizada entre backend y cliente;
3. la ruptura queda **documentada** en el cuerpo del PR (checkbox de breaking
   change) y en el spec/PDF regenerados en el mismo PR.

Si aparece un cliente externo que no pueda viajar en el mismo PR, la regla
general vuelve a aplicar: versión `/api/v2` en paralelo.

## Consecuencias

- **Positivas**: los endpoints dejan de ser oráculos de emails sin duplicar
  rutas ni mantener dos versiones; el contrato y el PDF quedan sincronizados
  en el mismo PR; rollback simple (revert del PR, backend y frontend juntos).
- **Negativas**: cualquier cliente que esperara `201`/`409` del registro debe
  migrar a `202` + `POST /auth/login`; el oráculo se cierra **a nivel
  endpoint**, no a nivel flujo (register→login sigue distinguiendo en dos
  peticiones — ver [issue #168](https://github.com/JorgeMantinan/MantiInmobiliaria/issues/168)); los reviewers deben prestar
  atención al checkbox de breaking change en cada PR de seguridad.
