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

type FilaMediaAdminProps = Readonly<{
  media: MediaInmueble;
  /** true ⇒ hay una mutación en vuelo (inputs y botones deshabilitados). */
  ocupado: boolean;
  onGuardar: (cambios: MediaEdicion) => void;
  onEliminar: () => void;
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
  const [errorRuta, setErrorRuta] = useState<string | null>(null);
  /** Inputs controlados del alta por ruta (sin `<form>`: el padre ya tiene el suyo). */
  const [rutaNueva, setRutaNueva] = useState('');
  const [tituloNuevo, setTituloNuevo] = useState('');
  const ocupado = enCurso !== null;
  /** Aviso de éxito: recibe el foco tras un borrado (el gatillo se desmonta). */
  const avisoRef = useRef<HTMLParagraphElement | null>(null);
  /** true ⇒ cuando se pinte el aviso de éxito hay que enfocarlo (borrado). */
  const enfocarAviso = useRef(false);

  useEffect(() => {
    if (exito !== null && enfocarAviso.current) {
      enfocarAviso.current = false;
      avisoRef.current?.focus();
    }
  }, [exito]);

  /**
   * Recarga la lista desde el detalle. Lleva SU PROPIO `catch`: la mutación
   * que la precede YA se aplicó, así que un fallo aquí no debe pintarse como
   * error de la operación (el caller repone la lista en local vía
   * `aplicarLocal`). `false` ⇒ no se ha podido refrescar.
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

  /**
   * Ejecuta una mutación con sus estados; `true` ⇒ éxito. Si la recarga
   * posterior falla, `aplicarLocal(respuesta)` deja la lista consistente con
   * el cambio que acaba de aplicarse en el servidor.
   */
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

  function alAnadir(): void {
    const ruta = rutaNueva.trim();
    const titulo = tituloNuevo.trim();

    if (!ruta.startsWith('/media/')) {
      setErrorRuta('La ruta debe empezar por /media/ (p. ej. /media/inmuebles/7/13.webp).');
      return;
    }
    setErrorRuta(null);
    // El tipo se deduce de la extensión: el contrato admite FOTO y VIDEO.
    const tipo = /\.(mp4|webm)$/i.test(ruta) ? 'VIDEO' : 'FOTO';
    void ejecutar(
      () => añadirMedia(inmueble.id, { tipo, ruta, titulo: titulo === '' ? null : titulo }),
      'Añadiendo…',
      'Elemento añadido a la galería.',
      // Recarga caída ⇒ al menos se encola la fila creada (el siguiente
      // refresco exitoso la reordenará con el resto).
      (respuesta) => {
        if (respuesta) setMedias((prev) => [...prev, respuesta]);
      },
    ).then((ok) => {
      if (ok) {
        setRutaNueva('');
        setTituloNuevo('');
      }
    });
  }

  function alSubir(evento: ChangeEvent<HTMLInputElement>): void {
    const entrada = evento.currentTarget;
    const archivo = entrada.files?.[0];
    if (archivo === undefined) return;
    void ejecutar(
      () => subirMedia(inmueble.id, archivo),
      `Subiendo ${archivo.name}…`,
      `${archivo.name} subido correctamente.`,
      (respuesta) => {
        if (respuesta) setMedias((prev) => [...prev, respuesta]);
      },
    ).then(() => {
      // Se limpia el input para poder volver a subir el mismo archivo.
      entrada.value = '';
    });
  }

  return (
    <div className="flex flex-col gap-4">
      <p className="text-sm text-texto-suave">
        {medias.length === 1 ? '1 elemento' : `${medias.length} elementos`} en la galería · máximo
        12 fotos
      </p>

      {medias.length === 0 ? (
        <p className="rounded-md border border-borde bg-superficie-alta p-4 text-center text-sm text-texto-suave">
          Todavía no hay fotos ni vídeo. Añade una ruta /media/… o sube un archivo.
        </p>
      ) : (
        <ul className="flex list-none flex-col gap-3">
          {medias.map((media) => (
            <FilaMediaAdmin
              key={media.id}
              media={media}
              ocupado={ocupado}
              onGuardar={(cambios) =>
                void ejecutar(
                  () => actualizarMedia(inmueble.id, media.id, cambios),
                  'Guardando…',
                  'Cambios guardados.',
                  () =>
                    setMedias((prev) =>
                      prev.map((fila) =>
                        fila.id === media.id ? { ...fila, ...cambios } : fila,
                      ),
                    ),
                )
              }
              onEliminar={() => {
                // El gatillo ("Sí, borrar") se desmonta con la fila: el foco
                // se lo lleva el aviso de éxito para no caer a `body`.
                enfocarAviso.current = true;
                void ejecutar(
                  () => eliminarMedia(inmueble.id, media.id),
                  'Eliminando…',
                  'Elemento eliminado de la galería.',
                  () => setMedias((prev) => prev.filter((fila) => fila.id !== media.id)),
                ).then((ok) => {
                  if (!ok) enfocarAviso.current = false;
                });
              }}
            />
          ))}
        </ul>
      )}

      {/*
        Alta por ruta como `<div>` + botón `type="button"`: un `<form>` aquí
        quedaría ANIDADO dentro del del padre y su submit (clic o Enter
        implícito) burbujearía disparando el PUT del padre. El Enter de los
        inputs se bloquea en `bloquearEnterEnInput`.
      */}
      <div className="flex flex-wrap items-end gap-3 border-t border-borde pt-4">
        <div className={`${CLASE_CAMPO} min-w-56 flex-1`}>
          <label htmlFor="media-ruta" className="text-sm font-medium text-texto">
            Ruta de la imagen (/media/…)
          </label>
          <input
            id="media-ruta"
            type="text"
            placeholder="/media/inmuebles/7/13.webp"
            value={rutaNueva}
            aria-invalid={errorRuta !== null}
            aria-describedby={errorRuta === null ? undefined : 'media-ruta-error'}
            disabled={ocupado}
            onChange={(evento) => setRutaNueva(evento.target.value)}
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
            value={tituloNuevo}
            disabled={ocupado}
            onChange={(evento) => setTituloNuevo(evento.target.value)}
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

      {enCurso !== null ? (
        <p role="status" aria-live="polite" className="text-sm text-texto-suave">
          {enCurso}
        </p>
      ) : null}
      {exito !== null ? (
        <p ref={avisoRef} tabIndex={-1} role="status" aria-live="polite" className="text-sm text-texto">
          {exito}
        </p>
      ) : null}
      {error !== null ? (
        <p role="alert" className={AVISO_ERROR}>
          {error}
        </p>
      ) : null}
    </div>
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
        <label
          htmlFor={`media-orden-${media.id}`}
          className="text-xs font-medium text-texto"
        >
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
          <p
            id={`media-orden-${media.id}-error`}
            role="alert"
            className={AVISO_ERROR}
          >
            {errorOrden}
          </p>
        ) : null}
      </div>

      <div className={`${CLASE_CAMPO} min-w-44 flex-1`}>
        <label
          htmlFor={`media-titulo-${media.id}`}
          className="text-xs font-medium text-texto"
        >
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
        <Boton
          variante="secundario"
          disabled={ocupado}
          onClick={alGuardar}
        >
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
