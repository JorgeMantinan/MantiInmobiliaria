'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import { cambiarEstadoProfesional, listarProfesionales } from '../api';
import { etiquetaEstado } from '../formato';
import { MENSAJES, mensajeDeError } from '../mensajes';
import type { EstadoModeracion, EstadoProfesional, ProfesionalAdmin } from '../types';

/** Página vigente (pestaña + recarga actuales) o `null` mientras carga. */
type ResultadoCarga = Readonly<{
  estado: EstadoProfesional;
  /** Valor del contador `recarga` con el que se lanzó la carga. */
  recarga: number;
  filas: readonly ProfesionalAdmin[];
  /** Índice de la última página cargada (0-based). */
  indice: number;
  /** Total de páginas que devolvió el backend; null mientras no se sabe. */
  totalPaginas: number | null;
  /**
   * Total de filas de la pestaña (envelope `CursorPage`, issue #150):
   * se decrementa al moderar en optimista y vuelve al hacer rollback.
   */
  total: number | null;
  error: string | null;
  errorMas: string | null;
}>;

/** Aviso de acción asociado a la pestaña en la que se produjo. */
type AvisoAccion = Readonly<{ estado: EstadoProfesional; texto: string }>;

/** Estado de la lista de moderación (carga, errores y avisos de acción). */
export type EstadoPanelProfesionales = Readonly<{
  cargando: boolean;
  /** Filas de ESTA pestaña; las moderadas fuera del estado ya no aparecen. */
  profesionales: readonly ProfesionalAdmin[];
  /** Total de la pestaña según el backend (envelope `CursorPage`). */
  total: number | null;
  /** true si queda alguna página por cargar. */
  hayMas: boolean;
  cargandoMas: boolean;
  /** Error de la carga de la pestaña (`role="alert"` + reintento). */
  error: string | null;
  /** Error del último "cargar más" (`role="alert"`). */
  errorMas: string | null;
  /** Éxito de la última moderación (`aria-live="polite"`). */
  aviso: string | null;
  /** Fallo del último PATCH, tras deshacer el cambio optimista (`role="alert"`). */
  errorAccion: string | null;
  /** ids con un PATCH en vuelo: sus botones quedan deshabilitados. */
  enVuelo: readonly number[];
}>;

export type AccionesModeracion = Readonly<{
  /** Cambio optimista de estado con rollback y avisos si el PATCH falla. */
  moderar: (profesional: ProfesionalAdmin, destino: EstadoModeracion) => Promise<void>;
  reintentar: () => void;
  /** Carga y añade la página siguiente de la pestaña actual. */
  cargarMas: () => void;
}>;

async function traerPrimeraPagina(
  estado: EstadoProfesional,
  recarga: number,
): Promise<ResultadoCarga> {
  try {
    const pagina = await listarProfesionales(estado);
    return {
      estado,
      recarga,
      filas: pagina.content,
      indice: pagina.page,
      totalPaginas: pagina.totalPages,
      total: pagina.totalElements,
      error: null,
      errorMas: null,
    };
  } catch (causa: unknown) {
    return {
      estado,
      recarga,
      filas: [],
      indice: 0,
      totalPaginas: null,
      total: null,
      error: mensajeDeError(causa, MENSAJES.profesionales),
      errorMas: null,
    };
  }
}

/**
 * Página del listado de profesionales de una pestaña + moderación optimista.
 *
 * - Carga por `estado` (cambia al cambiar de pestaña), paginada por OFFSET
 *   dentro del envelope `CursorPage` (issue #150). El resultado sólo se
 *   pinta si coincide con la pestaña y el contador de recarga ACTUALES, así
 *   que las respuestas obsoletas se descartan sin estado extra.
 * - `moderar` pinta el nuevo estado ANTES de esperar al servidor y descuenta
 *   el total de la pestaña (la fila sale de ella); si el PATCH falla, la
 *   fila vuelve a su estado anterior, el total se repone y el error queda
 *   visible en `errorAccion`.
 */
export function useProfesionalesAdmin(
  estado: EstadoProfesional,
): EstadoPanelProfesionales & AccionesModeracion {
  /** `null` = todavía no hay resultado para ESTA pestaña (⇒ cargando). */
  const [resultado, setResultado] = useState<ResultadoCarga | null>(null);
  const [aviso, setAviso] = useState<AvisoAccion | null>(null);
  const [errorAccion, setErrorAccion] = useState<AvisoAccion | null>(null);
  const [enVuelo, setEnVuelo] = useState<readonly number[]>([]);
  const [cargandoMas, setCargandoMas] = useState(false);
  const [recarga, setRecarga] = useState(0);
  /**
   * Contador de generaciones: una página siguiente lanzada con una pestaña
   * o recarga antiguas se descarta al llegar (mismo patrón que
   * `use-inmuebles-admin`).
   */
  const generacion = useRef(0);

  useEffect(() => {
    let vigente = true;
    // Invalida cualquier "cargar más" en vuelo con la generación ANTERIOR.
    ++generacion.current;
    traerPrimeraPagina(estado, recarga).then((nueva) => {
      if (!vigente) return;
      setCargandoMas(false);
      setResultado(nueva);
    });
    return () => {
      vigente = false;
    };
  }, [estado, recarga]);

  const moderar = useCallback(
    async (profesional: ProfesionalAdmin, destino: EstadoModeracion): Promise<void> => {
      const estadoAnterior = profesional.estado;
      const pestanaActual = estado;
      /** El resultado en pantalla es ESTE (pestaña y recarga actuales). */
      const esEsteResultado = (prev: ResultadoCarga | null): prev is ResultadoCarga =>
        prev !== null && prev.estado === pestanaActual && prev.recarga === recarga;
      setAviso(null);
      setErrorAccion(null);
      setEnVuelo((actual) => [...actual, profesional.id]);
      // Optimista: la fila cambia de badge y sale del contador de la pestaña
      // sin esperar al servidor (siempre cambia a un estado distinto).
      setResultado((prev) =>
        esEsteResultado(prev) ? cambiarFila(prev, profesional.id, destino, -1) : prev,
      );
      try {
        await cambiarEstadoProfesional(profesional.id, destino);
        setAviso({
          estado: pestanaActual,
          texto: `${profesional.nombre} ahora está en estado ${etiquetaEstado(destino)}.`,
        });
      } catch (causa: unknown) {
        // Rollback: la fila recupera su estado anterior, el total se repone
        // y el fallo se ve.
        setResultado((prev) =>
          esEsteResultado(prev) ? cambiarFila(prev, profesional.id, estadoAnterior, 1) : prev,
        );
        setErrorAccion({
          estado: pestanaActual,
          texto: mensajeDeError(causa, MENSAJES.cambioEstado),
        });
      } finally {
        setEnVuelo((actual) => actual.filter((id) => id !== profesional.id));
      }
    },
    [estado, recarga],
  );

  const reintentar = useCallback(() => setRecarga((anterior) => anterior + 1), []);

  const vigente =
    resultado !== null && resultado.estado === estado && resultado.recarga === recarga;

  const cargarMas = useCallback(async () => {
    if (!vigente || resultado === null || cargandoMas) return;
    const pestanaActual = resultado.estado;
    const siguiente = resultado.indice + 1;
    if (resultado.totalPaginas !== null && siguiente >= resultado.totalPaginas) return;
    const anteriores = resultado;
    const generacionAlLanzar = ++generacion.current;
    const sigueVigente = () => generacionAlLanzar === generacion.current;

    setCargandoMas(true);
    try {
      const nueva = await listarProfesionales(pestanaActual, siguiente);
      if (!sigueVigente()) return;
      // OFFSET estable: sólo se añaden filas aún no pintadas.
      const idsCargados = new Set(anteriores.filas.map((fila) => fila.id));
      const nuevas = nueva.content.filter((fila) => !idsCargados.has(fila.id));
      setResultado({
        ...anteriores,
        filas: [...anteriores.filas, ...nuevas],
        indice: siguiente,
        totalPaginas: nueva.totalPages,
        total: nueva.totalElements,
        errorMas: null,
      });
    } catch (causa: unknown) {
      if (!sigueVigente()) return;
      setResultado({ ...anteriores, errorMas: mensajeDeError(causa, MENSAJES.profesionalesMas) });
    } finally {
      // Sólo el "cargar más" vigente apaga su indicador; si la generación
      // cambió, el effect de pestaña ya lo apagó al empezar.
      if (sigueVigente()) setCargandoMas(false);
    }
  }, [vigente, resultado, cargandoMas]);

  /**
   * Filas visibles de la pestaña: una fila cuya moderación ya ha terminado
   * con destino fuera de ESTE estado se cae del listado (y del contador) sin
   * esperar a una recarga; mientras su PATCH sigue en vuelo se conserva para
   * que se vea el badge optimista y sus botones deshabilitados.
   */
  const filas = vigente
    ? resultado.filas.filter((fila) => fila.estado === estado || enVuelo.includes(fila.id))
    : [];

  return {
    cargando: !vigente,
    profesionales: filas,
    total: vigente ? resultado.total : null,
    hayMas: vigente && resultado.indice + 1 < (resultado.totalPaginas ?? 0),
    cargandoMas,
    error: vigente ? resultado.error : null,
    errorMas: vigente ? resultado.errorMas : null,
    aviso: aviso?.estado === estado ? aviso.texto : null,
    errorAccion: errorAccion?.estado === estado ? errorAccion.texto : null,
    enVuelo,
    moderar,
    reintentar,
    cargarMas,
  };
}

/**
 * Sustituye una fila por su versión con `estado` cambiado (optimismo/rollback)
 * y ajusta el total de la pestaña con `delta` (−1 al salir, +1 al volver).
 */
function cambiarFila(
  resultado: ResultadoCarga,
  id: number,
  estado: EstadoProfesional,
  delta: number,
): ResultadoCarga {
  return {
    ...resultado,
    total: resultado.total === null ? null : Math.max(0, resultado.total + delta),
    filas: resultado.filas.map((fila) => (fila.id === id ? { ...fila, estado } : fila)),
  };
}
