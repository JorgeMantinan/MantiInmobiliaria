-- R02__inmueble_media_dev.sql — galería de las35 viviendas del seed (sólo dev).
--
-- Inserta las12 fotos por inmueble (rutas locales /media/inmuebles/<id>/NN.webp,
-- generadas por scripts/generar-media-inmuebles.mjs con la IA local) y apunta
-- imagen_url a la foto principal para que cartas, swipes y listados usen ya la
-- imagen local. Idempotente: ON CONFLICT sobre (inmueble_id, orden) y sólo
-- reescribe imagen_url si aún no apunta a /media/. Los vídeos los añade el
-- backoffice (no hay modelo de vídeo local).

-- 1) Fotos1..12 de cada inmueble del seed.
INSERT INTO inmueble_media (inmueble_id, tipo, ruta, orden, titulo)
SELECT i.id,
       'FOTO',
       '/media/inmuebles/' || i.id || '/' || lpad(s.n::text, 2, '0') || '.webp',
       s.n::smallint,
       (CASE s.n
            WHEN 1  THEN 'Fachada'
            WHEN 2  THEN 'Salón'
            WHEN 3  THEN 'Cocina'
            WHEN 4  THEN 'Dormitorio principal'
            WHEN 5  THEN 'Dormitorio'
            WHEN 6  THEN 'Baño'
            WHEN 7  THEN 'Terraza o balcón'
            WHEN 8  THEN 'Vistas'
            WHEN 9  THEN 'Comedor o zona de trabajo'
            WHEN 10 THEN 'Portal y zonas comunes'
            WHEN 11 THEN 'Garaje o jardín'
            ELSE 'Fachada nocturna'
        END)
FROM inmuebles i
CROSS JOIN generate_series(1, 12) AS s (n)
WHERE i.id BETWEEN 1 AND 35
ON CONFLICT (inmueble_id, orden) DO NOTHING;

-- 2) Imagen principal local (idempotente: sólo toca las que no estén ya en /media/).
UPDATE inmuebles
SET imagen_url = '/media/inmuebles/' || id || '/01.webp'
WHERE id BETWEEN 1 AND 35
  AND (imagen_url IS NULL OR imagen_url NOT LIKE '/media/%');
