'use client';

import { useState } from 'react';
import type { KeyboardEvent } from 'react';
import { Boton } from '@/components/ui/boton';
import type { MediaInmueble } from '../types';
import { esRutaFotoSegura, FotoInmueble } from './foto-inmueble';

type GaleriaInmuebleProps = Readonly<{
  /** Medias del detalle (FOTO ordenadas + opcional VIDEO). */
  media: readonly MediaInmueble[];
  /** Portada del listado: fallback cuando la galería no tiene fotos. */
  imagenUrl: string | null;
  /** Alt base (`título en dirección`); cada foto puede traer su propio `titulo`. */
  alt: string;
}>;

type MiniaturaProps = Readonly<{
  /** `aria-label` completo del botón (`Ver foto N: …`). */
  etiqueta: string;
  ruta: string;
  activa: boolean;
  onSeleccionar: () => void;
}>;

const CLASE_FOCO = 'rounded-lg outline-none focus-visible:ring-2 focus-visible:ring-acento-nogal';
const CLASE_MINIATURA =
  'block border transition-colors focus-visible:ring-2 focus-visible:ring-acento-nogal';

function porOrden(a: MediaInmueble, b: MediaInmueble): number {
  return a.orden - b.orden;
}

/**
 * Galería de la ficha: foto principal + tira de miniaturas con contador
 * accesible (`role="status"`), navegación por botones ←/→ y flechas del
 * teclado — el `role="group"` envuelve TAMBIÉN la tira, así que tras clicar
 * una miniatura las flechas siguen funcionando — y, DESPUÉS de las fotos,
 * la sección "Tour en vídeo". Sin `media` (o sin fotos seguras) se degrada
 * a la portada `imagenUrl`, que es el comportamiento anterior de la ficha.
 */
export function GaleriaInmueble({ media, imagenUrl, alt }: GaleriaInmuebleProps) {
  const [indice, setIndice] = useState(0);

  const fotos = media
    .filter((elemento) => elemento.tipo === 'FOTO' && esRutaFotoSegura(elemento.ruta))
    .sort(porOrden);
  const videos = media
    .filter((elemento) => elemento.tipo === 'VIDEO' && esRutaFotoSegura(elemento.ruta))
    .sort(porOrden);

  const total = fotos.length;
  const posicion = total > 0 ? Math.min(indice, total - 1) : 0;

  function cambiar(paso: number): void {
    setIndice((anterior) => (anterior + paso + total) % total);
  }

  function alTeclear(evento: KeyboardEvent<HTMLDivElement>): void {
    if (total < 2) return;
    if (evento.key === 'ArrowLeft') {
      evento.preventDefault();
      cambiar(-1);
    } else if (evento.key === 'ArrowRight') {
      evento.preventDefault();
      cambiar(1);
    }
  }

  function altDe(foto: MediaInmueble): string {
    return foto.titulo ?? alt;
  }

  if (total === 0) {
    return (
      <>
        <FotoInmueble src={imagenUrl} alt={alt} />
        <SeccionVideo videos={videos} />
      </>
    );
  }

  const actual = fotos[posicion];

  return (
    <>
      {/*
        El group envuelve foto + contador + miniaturas: el foco de una
        miniatura queda DENTRO y las flechas del teclado burbujean hasta
        `alTeclear` (si la tira quedara fuera, al clicar dejarían de funcionar).
      */}
      <div
        role="group"
        aria-label="Galería de fotos del inmueble"
        tabIndex={0}
        onKeyDown={alTeclear}
        className={CLASE_FOCO}
      >
        {/* Principal: eager para que aparezca sin scroll; el resto es lazy. */}
        <FotoInmueble src={actual.ruta} alt={altDe(actual)} carga="eager" />

        <div className="mt-3 flex items-center justify-between gap-4">
          <Boton
            variante="secundario"
            aria-label="Foto anterior"
            disabled={total < 2}
            onClick={() => cambiar(-1)}
          >
            ←
          </Boton>
          <p role="status" aria-live="polite" className="text-sm text-texto-suave">
            Foto {posicion + 1} de {total}
          </p>
          <Boton
            variante="secundario"
            aria-label="Foto siguiente"
            disabled={total < 2}
            onClick={() => cambiar(1)}
          >
            →
          </Boton>
        </div>

        {total > 1 ? (
          <ul
            aria-label="Miniaturas de la galería"
            className="mt-3 grid list-none grid-cols-6 gap-2 sm:grid-cols-12"
          >
            {fotos.map((foto, i) => (
              <li key={`${foto.orden}-${foto.ruta}`}>
                <Miniatura
                  etiqueta={`Ver foto ${i + 1}: ${altDe(foto)}`}
                  ruta={foto.ruta}
                  activa={i === posicion}
                  onSeleccionar={() => setIndice(i)}
                />
              </li>
            ))}
          </ul>
        ) : null}
      </div>

      <SeccionVideo videos={videos} />
    </>
  );
}

/**
 * Miniatura de la tira: si la imagen falla se sustituye por una superficie
 * neutra (`bg-superficie-alta`, mismo patrón que `FotoInmueble`) en vez del
 * icono roto del navegador.
 */
function Miniatura({ etiqueta, ruta, activa, onSeleccionar }: MiniaturaProps) {
  const [falla, setFalla] = useState(false);

  return (
    <button
      type="button"
      aria-label={etiqueta}
      aria-current={activa}
      onClick={onSeleccionar}
      className={`${CLASE_MINIATURA} ${activa ? 'border-acento-nogal' : 'border-borde'}`}
    >
      {falla ? (
        <span aria-hidden="true" className="aspect-square w-full rounded-md bg-superficie-alta" />
      ) : (
        // eslint-disable-next-line @next/next/no-img-element
        <img
          src={ruta}
          alt=""
          loading="lazy"
          decoding="async"
          onError={() => setFalla(true)}
          className="aspect-square w-full rounded-md object-cover"
        />
      )}
    </button>
  );
}

/** Sección "Tour en vídeo" tras las fotos (diseño madera: título serif + figura). */
function SeccionVideo({ videos }: Readonly<{ videos: readonly MediaInmueble[] }>) {
  if (videos.length === 0) return null;

  return (
    <section className="mt-6" aria-labelledby="titulo-tour-video">
      <h2 id="titulo-tour-video" className="font-display text-xl text-texto">
        Tour en vídeo
      </h2>
      <div className="mt-3 flex flex-col gap-4">
        {videos.map((video) => (
          <figure key={`${video.orden}-${video.ruta}`} className="m-0">
            <video
              controls
              preload="metadata"
              src={video.ruta}
              className="aspect-video w-full rounded-lg border border-borde bg-superficie-alta"
            >
              Tu navegador no soporta la reproducción de este vídeo.
            </video>
            {video.titulo !== null ? (
              <figcaption className="mt-2 text-sm text-texto-suave">{video.titulo}</figcaption>
            ) : null}
          </figure>
        ))}
      </div>
    </section>
  );
}
