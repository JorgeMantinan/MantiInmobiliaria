-- V14__inmueble_media.sql — galería multimedia de inmuebles (fotos locales y vídeo).
--
-- Cada inmueble tiene N fotos (12 en el seed dev) y opcionalmente vídeos
-- (tour virtual), servidos en local desde frontend/public/media/ y referenciados
-- por ruta relativa (/media/inmuebles/<id>/01.webp). Sustituye al patrón
-- "una sola imagen_url" para la galería de la ficha; imagen_url se mantiene
-- como imagen principal de cartas y listados (fallback y compatibilidad).
--
-- DDL puro: los datos de dev los pone R02__inmueble_media_dev.sql (sólo db/dev);
-- en producción las filas las crea el backoffice (upload o ruta).

CREATE TABLE inmueble_media (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    inmueble_id bigint       NOT NULL REFERENCES inmuebles (id) ON DELETE CASCADE,
    tipo        varchar(8)   NOT NULL,
    ruta        varchar(300) NOT NULL,
    orden       smallint     NOT NULL DEFAULT 0,
    titulo      varchar(120),
    created_at  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ck_inmueble_media_tipo    CHECK (tipo IN ('FOTO', 'VIDEO')),
    CONSTRAINT ck_inmueble_media_orden   CHECK (orden >= 0),
    CONSTRAINT uq_inmueble_media_orden   UNIQUE (inmueble_id, orden)
);

-- La galería de la ficha siempre se lee por inmueble en orden.
CREATE INDEX idx_inmueble_media_inmueble ON inmueble_media (inmueble_id, orden);
