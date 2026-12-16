-- issue #145 — family_id en refresh_tokens: acota la ventana de gracia de la
-- rotación (issue #16, PR #137) a la PROPIA línea de rotación de la sesión.
--
-- Problema: la condición 3 de la gracia exigía "un token activo creado después
-- de rotated_at", es decir CUALQUIER sesión del usuario creada tras la
-- rotación. Distinguía multi-pestaña de logout, pero NO de un "reset + relogin
-- rápido" (o el alta de un dispositivo nuevo) dentro de los 15 s: la sesión
-- nueva contaba como sucesor y el replay de una cookie robada se perdona
-- (residuo conocido y testeado en el PR #137).
--
-- family_id agrupa los tokens de una MISMA línea de rotación: nace en el
-- login/registro (familia nueva) y se HEREDA en cada rotación
-- (RefreshTokenService.emitir / emitirEnFamilia). La condición 3 pasa a exigir
-- un sucesor vivo de la MISMA familia, así que el replay sólo se perdona dentro
-- de la propia línea y el residuo desaparece.
--
-- Tipo uuid (no bigint): la familia no es una entidad con tabla propia ni
-- clave natural, y un self-FK a refresh_tokens(id) impediría purgar la raíz
-- antigua de una familia aún viva (V8/purga de caducados). gen_random_uuid()
-- (nativo en PG18, v4) basta como agrupador interno, jamás expuesto en la API.
--
-- Backfill: cada fila existente recibe su PROPIA familia (un uuid distinto por
-- fila). Alternativa descartada —"sin family = sin gracia"—: dejaría sin
-- ventana de gracia a las sesiones vivas en el momento del despliegue; su
-- primera rotación posterior heredaría NULL, la gracia nunca concedería y la
-- segunda pestaña revocaría la familia entera (logout total tras actualizar).
-- Con backfill por fila, esa primera rotación ya hereda familia y la gracia
-- sigue funcionando nada más desplegar.
--
-- NOT NULL + DEFAULT: los INSERT sin familia (fixtures de test, inserts
-- legados) reciben automáticamente una familia propia, igual que el backfill.
ALTER TABLE refresh_tokens ADD COLUMN family_id uuid;
UPDATE refresh_tokens SET family_id = gen_random_uuid();
ALTER TABLE refresh_tokens ALTER COLUMN family_id SET NOT NULL;
ALTER TABLE refresh_tokens ALTER COLUMN family_id SET DEFAULT gen_random_uuid();

-- Sin índice nuevo para family_id: la única consulta que filtra por familia es
-- RefreshTokenJpaRepository.existsByUsuarioIdAndFamilyIdAndRevokedFalseAndCreatedAtAfter,
-- que SIEMPRE empieza por usuario_id = ? y aprovecha el índice parcial
-- idx_refresh_tokens_usuario_activo (V12); sobre las pocas filas activas de un
-- usuario, el filtro de familia es de coste despreciable. Un índice donde
-- family_id fuera la primera columna no se usaría nunca (la familia no se
-- consulta jamás sin su usuario).
