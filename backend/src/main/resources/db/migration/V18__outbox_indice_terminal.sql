-- Retención del outbox de notificaciones (revisión del PR #165): índice del
-- barrido diario de NotificacionOutboxPurgaJob.
--
-- El DELETE sólo toca filas TERMINADAS (estado <> 'PENDIENTE'), y el índice
-- que ya existe sobre esa columna —idx_outbox_pendiente— es PARCIAL sobre
-- estado='PENDIENTE': sirve al despachador y a este barrido NO le sirve en
-- absoluto. Sin este índice la purga diaria barrería la tabla entera cada
-- mañana.
--
-- Cubre de forma exacta la rama FALLIDA (filtro sobre creado_en) y cualquier
-- futuro barrido por antigüedad de las filas terminales. La rama ENVIADA
-- filtra COALESCE(enviado_en, creado_en), una expresión que el planner no
-- puede resolver con este índice; se acepta a propósito porque el volumen de
-- filas terminales está acotado por la propia retención (30 días ENVIADA /
-- 60 FALLIDA) y el barrido corre una vez al día.
CREATE INDEX idx_outbox_terminal ON notificaciones_outbox (creado_en)
    WHERE estado <> 'PENDIENTE';
