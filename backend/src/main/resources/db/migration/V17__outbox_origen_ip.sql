-- issue #143 — techo por ORIGEN del tope global de notificaciones.
--
-- Sin techo por IP, ~3 IPs con solicitudes (10/h por IP ya limitadas en el
-- borde) pueden llenar el tope global de 500 envíos/h y retrasar las
-- notificaciones legítimas de los demás (no se pierden: quedan PENDIENTE,
-- pero el backlog crece). La IP del solicitante se guarda en la fila del
-- outbox para contar los envíos por IP y cortar a cada IP en SU cupo.
--
-- NULL en las filas de ALERTAS (se generan desde el sistema, sin IP) y en
-- las filas anteriores a esta migración: a esas filas sólo les aplica el
-- tope global. La IP se guarda en crudo (misma forma que ve el rate limit,
-- remoteAddr) y sólo se usa como clave de conteo: NUNCA se escribe en un
-- log ni en ultimo_error.
ALTER TABLE notificaciones_outbox ADD COLUMN origen_ip varchar(45);

-- Conteo del tope por origen (origen_ip = X AND enviado_en >= ventana) que
-- hace el despachador en cada pasada: la tabla es pequeña, pero el índice
-- evita barrer el outbox entero cada 15 s.
CREATE INDEX idx_outbox_origen_envio ON notificaciones_outbox (origen_ip, enviado_en);
