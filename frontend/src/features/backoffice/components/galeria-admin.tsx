'use client';

import { useEffect, useRef, useState } from 'react';
import type { ChangeEvent, KeyboardEvent } from 'react';
import { AVISO_ERROR } from '@/components/ui/avisos';
import { Boton } from '@/components/ui/boton';
import { obtenerInmueble } from '@/features/inmuebles/api';
import type { InmuebleDetalle, MediaInmueble } from '@/features/inmuebles/types';
import { actualizarMedia, añadirMedia, eliminarMedia, subirMedia } from '../api';
import { MENSAJES, mensajeDeError } from '../mensajes';
import type { MediaEdicion } from '../types';

type GaleriaAdminProps = Readonly<{
  /** Inmueble en edición: su `media` es la lista inicial de la galería. */
  inmueble: InmuebleDetalle;
}>;

type AltasMediaProps = Readonly<{
  /** true ⇒ una mutación está en vuelo (inputs y botones deshabilitados). */
  ocupado: boolean;
  /** Alta por ruta `/media/…`; `true` ⇒ creada (el hijo limpia sus inputs). */
  onAnadir: (ruta: string, titulo: string | null) => Promise<boolean>;
  /** Subida de archivo multipart; `true` ⇒ creada. */
  onSubir: (archivo: File) => Promise<boolean>;
}>;

type FilaMediaAdminProps = Readonly<{
  media: MediaInmueble;
  /** true ⇒ hay un DELETE en vuelo para esta fila (acciones deshabilitadas). */
  ocupado: boolean;
  onGuardar: (cambios: MediaEdicion) => void;
  onEliminar: () => void;
}>;

type ListaMediaAdminProps = Readonly<{
  medias: readonly MediaInmueble[];
  /** true ⇒ una mutación está en vuelo (filas deshabilitadas). */
  ocupado: boolean;
  onGuardar: (media: MediaInmueble, cambios: MediaEdicion) => void;
  onEliminar: (media: MediaInmueble) => void;
}>;

const ACEPTADOS = '.webp,.jpg,.jpeg,.png,.mp4,.webm';
const CLASE_CAMPO = 'flex flex-col gap-1.5';
const CLASE_INPUT =
  'rounded-md border border-borde bg-superficie px-3 py-2 text-texto outline-none transition-colors focus:ring-2 focus:ring-acento-nogal disabled:opacity-60';

/**
 * Enter en un input NO debe activar el submit IMPLÍCITO del formulario padre
 * (la galería vive dentro del `<form>` de `FormularioInmueble`: sin este
 * guard, Enter en cualquier campo haría PUT + `router.push` del padre).
 * Los `<button>` quedan fuera: sus handlers de teclado no llevan este guard.
 */
function bloquearEnterEnInput(evento: KeyboardEvent<HTMLInputElement>): void {
  if (evento.key === 'Enter') evento.preventDefault();
}

/**
 * Galería del inmueble en el backoffice: lista las medias con editable
 * orden/título (PATCH), alta por ruta `/media/…` (POST), subida de archivo
 * (multipart `file`) y borrado en dos pasos (patrón del resto del backoffice).
 * Tras CADA mutación se recarga la lista desde el detalle del inmueble.
 */
export function GaleriaAdmin({ inmueble }: GaleriaAdminProps) {
  const [medias, setMedias] = useState<readonly MediaInmueble[]>(() => inmueble.media ?? []);
  const [enCurso, setEnCurso] = useState<string | null>(null);
  const [exito, setExito] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const ocupado = enCurso !== null;
  /** Aviso de éxito: recibe el foco tras un borrado (el gatillo se desmonta). */
  const avisoRef = useRef<HTMLParagraphElement | null>(null);
  const enfocarAviso = useRef(false);

  useEffect(() => {
    if (exito !== null && enfocarAviso.current) {
      enfocarAviso.current = false;
      avisoRef.current?.focus();
    }
  }, [exito]);

  /**
   * Recarga desde el detalle con catch PROPIO: la mutación previa ya se
   * aplicó, así que un fallo aquí NO es un error de la operación (el caller
   * repone la lista en local con `aplicarLocal`). `false` ⇒ sin refrescar.
   */
  async function recargar(): Promise<boolean> {
    try {
      const detalle = await obtenerInmueble(inmueble.id);
      setMedias(detalle.media ?? []);
      return true;
    } catch {
      return false;
    }
  }

  /** Mutación con sus estados; `true` ⇒ éxito. Si la recarga falla, `aplicarLocal` repone la lista. */
  async function ejecutar(
    operacion: () => Promise<MediaInmueble | void>,
    textoEnCurso: string,
    textoExito: string,
    aplicarLocal: (respuesta: MediaInmueble | void) => void,
  ): Promise<boolean> {
    if (ocupado) return false;
    setEnCurso(textoEnCurso);
    setError(null);
    setExito(null);
    try {
      const respuesta = await operacion();
      if (!(await recargar())) aplicarLocal(respuesta);
      setExito(textoExito);
      return true;
    } catch (causa: unknown) {
      setError(mensajeDeError(causa, MENSAJES.gestionarMedia));
      return false;
    } finally {
      setEnCurso(null);
    }
  }

  /** Añadir por ruta o subida: encola la fila creada si la recarga falla. */
  function anadirFila(
    operacion: () => Promise<MediaInmueble>,
    textoEnCurso: string,
    textoExito: string,
  ): Promise<boolean> {
    return ejecutar(operacion, textoEnCurso, textoExito, (respuesta) => {
      if (respuesta) setMedias((prev) => [...prev, respuesta]);
    });
  }

  /** Añade una fila por ruta; el tipo se deduce de la extensión (.mp4/.webm). */
  function anadirPorRuta(ruta: string, titulo: string | null): Promise<boolean> {
    const tipo = /\.(mp4|webm)$/i.test(ruta) ? 'VIDEO' : 'FOTO';
    return anadirFila(
      () => añadirMedia(inmueble.id, { tipo, ruta, titulo }),
      'Añadiendo…',
      'Elemento añadido a la galería.',
    );
  }

  function subirArchivo(archivo: File): Promise<boolean> {
    return anadirFila(
      () => subirMedia(inmueble.id, archivo),
      `Subiendo ${archivo.name}…`,
      `${archivo.name} subido correctamente.`,
    );
  }

  function guardarMedia(media: MediaInmueble, cambios: MediaEdicion): void {
    void ejecutar(
      () => actualizarMedia(inmueble.id, media.id, cambios),
      'Guardando…',
      'Cambios guardados.',
      () =>
        setMedias((prev) =>
          prev.map((fila) => (fila.id === media.id ? { ...fila, ...cambios } : fila)),
        ),
    );
  }

  function borrarMedia(media: MediaInmueble): void {
    // El gatillo ("Sí, borrar") se desmonta con la fila: el foco se lo
    // lleva el aviso de éxito para no caer a `body`.
    enfocarAviso.current = true;
    void ejecutar(
      () => eliminarMedia(inmueble.id, media.id),
      'Eliminando…',
      'Elemento eliminado de la galería.',
      () => setMedias((prev) => prev.filter((fila) => fila.id !== media.id)),
    ).then((ok) => {
      if (!ok) enfocarAviso.current = false;
    });
  }

  return (
    <div className="flex flex-col gap-4">
      <p className="text-sm text-texto-suave">
        {medias.length === 1 ? '1 elemento' : `${medias.length} elementos`} en la galería · máximo
        12 fotos
      </p>

      <ListaMediaAdmin
        medias={medias}
        ocupado={ocupado}
        onGuardar={guardarMedia}
        onEliminar={borrarMedia}
      />

      {/* Altas (ruta + subida): ver `AltasMedia` — nunca un `<form>` anidado. */}
      <AltasMedia ocupado={ocupado} onAnadir={anadirPorRuta} onSubir={subirArchivo} />

      {/* `role="status"` ya implica aria-live: anuncia en curso/éxito/error. */}
      {enCurso !== null && (
        <p role="status" className="text-sm text-texto-suave">{enCurso}</p>
      )}
      {exito !== null && (
        <p ref={avisoRef} tabIndex={-1} role="status" className="text-sm text-texto">
          {exito}
        </p>
      )}
      {error !== null && <p role="alert" className={AVISO_ERROR}>{error}</p>}
    </div>
  );
}

/**
 * Altas de la galería: por ruta `/media/…` y por subida de archivo.
 *
 * Va como `<div>` + botones `type="button"` (NUNCA un `<form>`): el bloque
 * vive dentro del `<form>` del formulario de edición y un form anidado
 * dispararía su submit por clic o por Enter implícito, mandando el PUT del
 * padre. El Enter de los inputs se bloquea en `bloquearEnterEnInput`.
 */
function AltasMedia({ ocupado, onAnadir, onSubir }: AltasMediaProps) {
  const [ruta, setRuta] = useState('');
  const [titulo, setTitulo] = useState('');
  const [errorRuta, setErrorRuta] = useState<string | null>(null);

  function alAnadir(): void {
    const rutaLimpia = ruta.trim();
    const tituloLimpio = titulo.trim();

    if (!rutaLimpia.startsWith('/media/')) {
      setErrorRuta('La ruta debe empezar por /media/ (p. ej. /media/inmuebles/7/13.webp).');
      return;
    }
    setErrorRuta(null);
    void onAnadir(rutaLimpia, tituloLimpio === '' ? null : tituloLimpio).then((ok) => {
      if (ok) {
        setRuta('');
        setTitulo('');
      }
    });
  }

  function alSubir(evento: ChangeEvent<HTMLInputElement>): void {
    const entrada = evento.currentTarget;
    const archivo = entrada.files?.[0];
    if (archivo === undefined) return;
    void onSubir(archivo).then(() => {
      // Se limpia el input para poder volver a subir el mismo archivo.
      entrada.value = '';
    });
  }

  return (
    <>
      <div className="flex flex-wrap items-end gap-3 border-t border-borde pt-4">
        <div className={`${CLASE_CAMPO} min-w-56 flex-1`}>
          <label htmlFor="media-ruta" className="text-sm font-medium text-texto">
            Ruta de la imagen (/media/…)
          </label>
          <input
            id="media-ruta"
            type="text"
            placeholder="/media/inmuebles/7/13.webp"
            value={ruta}
            aria-invalid={errorRuta !== null}
            aria-describedby={errorRuta === null ? undefined : 'media-ruta-error'}
            disabled={ocupado}
            onChange={(evento) => setRuta(evento.target.value)}
            onKeyDown={(evento) => {
              if (evento.key === 'Enter') {
                evento.preventDefault();
                alAnadir();
              }
            }}
            className={CLASE_INPUT}
          />
          {errorRuta !== null ? (
            <p id="media-ruta-error" role="alert" className={AVISO_ERROR}>
              {errorRuta}
            </p>
          ) : null}
        </div>
        <div className={`${CLASE_CAMPO} min-w-40 flex-1`}>
          <label htmlFor="media-titulo-nuevo" className="text-sm font-medium text-texto">
            Título (opcional)
          </label>
          <input
            id="media-titulo-nuevo"
            type="text"
            value={titulo}
            disabled={ocupado}
            onChange={(evento) => setTitulo(evento.target.value)}
            onKeyDown={bloquearEnterEnInput}
            className={CLASE_INPUT}
          />
        </div>
        <Boton type="button" disabled={ocupado} onClick={alAnadir}>
          Añadir
        </Boton>
      </div>

      <div className="flex flex-wrap items-end gap-3 border-t border-borde pt-4">
        <div className={CLASE_CAMPO}>
          <label htmlFor="media-archivo" className="text-sm font-medium text-texto">
            Subir archivo (webp, jpg, png, mp4 o webm)
          </label>
          <input
            id="media-archivo"
            type="file"
            accept={ACEPTADOS}
            disabled={ocupado}
            onChange={alSubir}
            className={CLASE_INPUT}
          />
        </div>
        <p className="text-sm text-texto-suave">Máximo 512 MB por archivo.</p>
      </div>
    </>
  );
}

/** Lista/estado vacío de la galería (mismo patrón de estados que el resto). */
function ListaMediaAdmin({ medias, ocupado, onGuardar, onEliminar }: ListaMediaAdminProps) {
  if (medias.length === 0) {
    return (
      <p className="rounded-md border border-borde bg-superficie-alta p-4 text-center text-sm text-texto-suave">
        Todavía no hay fotos ni vídeo. Añade una ruta /media/… o sube un archivo.
      </p>
    );
  }

  return (
    <ul className="flex list-none flex-col gap-3">
      {medias.map((media) => (
        <FilaMediaAdmin
          key={media.id}
          media={media}
          ocupado={ocupado}
          onGuardar={(cambios) => onGuardar(media, cambios)}
          onEliminar={() => onEliminar(media)}
        />
      ))}
    </ul>
  );
}

/** Fila de la galería: tipo, orden y título editables (PATCH) + borrar en dos pasos. */
function FilaMediaAdmin({ media, ocupado, onGuardar, onEliminar }: FilaMediaAdminProps) {
  const [orden, setOrden] = useState(String(media.orden));
  const [titulo, setTitulo] = useState(media.titulo ?? '');
  const [errorOrden, setErrorOrden] = useState<string | null>(null);
  /** true ⇒ esperando la confirmación de borrado (sin `confirm()` del navegador). */
  const [confirmando, setConfirmando] = useState(false);
  /** Botón que abrió la confirmación: ahí vuelve el foco al cerrarla. */
  const gatillo = useRef<HTMLButtonElement | null>(null);
  /** Última confirmación vista: detecta el cierre sin robar foco al montar. */
  const confirmacionPrevia = useRef(false);

  useEffect(() => {
    if (confirmacionPrevia.current && !confirmando) {
      gatillo.current?.focus();
    }
    confirmacionPrevia.current = confirmando;
  }, [confirmando]);

  const etiqueta = media.tipo === 'VIDEO' ? 'Vídeo' : 'Foto';
  const archivo = media.ruta.split('/').pop() ?? media.ruta;

  /**
   * Edición pendiente de la fila, o `null` si el orden no es un número
   * igual o mayor que 0 (el caller lo traduce en mensaje de campo).
   */
  function cambiosPendientes(): MediaEdicion | null {
    const ordenLimpio = orden.trim();
    const numero = Number(ordenLimpio);
    if (ordenLimpio === '' || !Number.isFinite(numero) || numero < 0) return null;
    return {
      orden: numero,
      titulo: titulo.trim() === '' ? null : titulo.trim(),
    };
  }

  function alGuardar(): void {
    const cambios = cambiosPendientes();
    if (cambios === null) {
      setErrorOrden('El orden debe ser un número igual o mayor que 0.');
      return;
    }
    setErrorOrden(null);
    onGuardar(cambios);
  }

  return (
    <li className="flex flex-wrap items-end gap-3 rounded-md border border-borde bg-superficie p-3">
      <span className="rounded-md border border-borde bg-superficie-alta px-2 py-0.5 text-xs text-texto-suave">
        {etiqueta}
      </span>
      <span className="max-w-40 truncate text-xs text-texto-suave" title={media.ruta}>
        {archivo}
      </span>

      <div className={CLASE_CAMPO}>
        <label htmlFor={`media-orden-${media.id}`} className="text-xs font-medium text-texto">
          Orden
        </label>
        <input
          id={`media-orden-${media.id}`}
          type="number"
          min={0}
          value={orden}
          disabled={ocupado}
          aria-invalid={errorOrden !== null}
          aria-describedby={errorOrden === null ? undefined : `media-orden-${media.id}-error`}
          onChange={(evento) => setOrden(evento.target.value)}
          onKeyDown={bloquearEnterEnInput}
          className={`${CLASE_INPUT} w-24`}
        />
        {errorOrden !== null ? (
          <p id={`media-orden-${media.id}-error`} role="alert" className={AVISO_ERROR}>
            {errorOrden}
          </p>
        ) : null}
      </div>

      <div className={`${CLASE_CAMPO} min-w-44 flex-1`}>
        <label htmlFor={`media-titulo-${media.id}`} className="text-xs font-medium text-texto">
          Título
        </label>
        <input
          id={`media-titulo-${media.id}`}
          type="text"
          value={titulo}
          placeholder="Título opcional"
          disabled={ocupado}
          onChange={(evento) => setTitulo(evento.target.value)}
          onKeyDown={bloquearEnterEnInput}
          className={CLASE_INPUT}
        />
      </div>

      {/*
        Las acciones NO se desmontan al confirmar (sólo se ocultan): así el
        botón que abrió la confirmación conserva su nodo y recupera el foco.
      */}
      <div className={confirmando ? 'hidden' : 'flex gap-2'}>
        <Boton variante="secundario" disabled={ocupado} onClick={alGuardar}>
          Guardar
        </Boton>
        <Boton
          variante="secundario"
          disabled={ocupado}
          onClick={(evento) => {
            gatillo.current = evento.currentTarget;
            setConfirmando(true);
          }}
        >
          Borrar
        </Boton>
      </div>

      {confirmando ? (
        <div
          role="group"
          aria-label={`Confirmar: borrar ${etiqueta.toLowerCase()}`}
          className="flex flex-wrap items-center gap-3 rounded-md border border-acento-nogal bg-superficie-alta p-3"
        >
          <p role="status" aria-live="polite" className="text-sm text-texto">
            ¿Seguro? <strong>{archivo}</strong> dejará de mostrarse en la galería.
          </p>
          <div className="flex gap-2">
            <Boton
              onClick={() => {
                onEliminar();
                setConfirmando(false);
              }}
            >
              Sí, borrar
            </Boton>
            <Boton variante="secundario" autoFocus onClick={() => setConfirmando(false)}>
              Cancelar
            </Boton>
          </div>
        </div>
      ) : null}
    </li>
  );
}
