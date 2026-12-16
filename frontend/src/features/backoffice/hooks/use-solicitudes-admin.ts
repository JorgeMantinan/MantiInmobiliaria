'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import { listarSolicitudes } from '../api';
import { MENSAJES, mensajeDeError } from '../mensajes';
import type { SolicitudAdmin } from '../types';

/** Página vigente (recarga actual) o `null` mientras carga. */
type ResultadoCarga = Readonly<{
  /** Valor del contador `recarga` con el que se lanzó la carga. */
  recarga: number;
  filas: readonly SolicitudAdmin[];
  /** Índice de la última página cargada (0-based). */
  indice: number;
  /** Total de páginas que devolvió el backend; null mientras no se sabe. */
  totalPaginas: number | null;
  /** Total de filas del listado (envelope `CursorPage`, issue #150). */
  total: number | null;
  error: string | null;
  errorMas: string | null;
}>;

/** Estado del listado de solicitudes (sólo lectura). */
export type EstadoSolicitudes = Readonly<{
  cargando: boolean;
  solicitudes: readonly SolicitudAdmin[];
  /** Total de solicitudes del backend (envelope `CursorPage`). */
  total: number | null;
  /** true si queda alguna página por cargar. */
  hayMas: boolean;
  cargandoMas: boolean;
  error: string | null;
  errorMas: string | null;
}>;

async function traerPrimeraPagina(recarga: number): Promise<ResultadoCarga> {
  try {
    const pagina = await listarSolicitudes();
    return {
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
      recarga,
      filas: [],
      indice: 0,
      totalPaginas: null,
      total: null,
      error: mensajeDeError(causa, MENSAJES.solicitudes),
      errorMas: null,
    };
  }
}

/**
 * Listado paginado de solicitudes sobre `GET /api/v1/admin/solicitudes`
 * (envelope `CursorPage` + OFFSET, issue #150). Sólo lectura: el backend
 * todavía no expone el cierre de una solicitud (TODO de issue aparte).
 */
export function useSolicitudesAdmin(): EstadoSolicitudes & {
  reintentar: () => void;
  cargarMas: () => void;
} {
  /** `null` = todavía no hay página (⇒ cargando). */
  const [resultado, setResultado] = useState<ResultadoCarga | null>(null);
  const [cargandoMas, setCargandoMas] = useState(false);
  const [recarga, setRecarga] = useState(0);
  /**
   * Contador de generaciones: una página siguiente lanzada con una recarga
   * antigua se descarta al llegar (mismo patrón que `use-inmuebles-admin`).
   */
  const generacion = useRef(0);

  useEffect(() => {
    let vigente = true;
    // Invalida cualquier "cargar más" en vuelo con la generación ANTERIOR.
    ++generacion.current;
    traerPrimeraPagina(recarga).then((nueva) => {
      if (!vigente) return;
      setCargandoMas(false);
      setResultado(nueva);
    });
    return () => {
      vigente = false;
    };
  }, [recarga]);

  const reintentar = useCallback(() => setRecarga((anterior) => anterior + 1), []);

  const vigente = resultado !== null && resultado.recarga === recarga;

  const cargarMas = useCallback(async () => {
    if (!vigente || resultado === null || cargandoMas) return;
    const siguiente = resultado.indice + 1;
    if (resultado.totalPaginas !== null && siguiente >= resultado.totalPaginas) return;
    const anteriores = resultado;
    const generacionAlLanzar = ++generacion.current;
    const sigueVigente = () => generacionAlLanzar === generacion.current;

    setCargandoMas(true);
    try {
      const nueva = await listarSolicitudes(siguiente);
      if (!sigueVigente()) return;
      // OFFSET estable: sólo se añaden filas aún no pintadas (una página
      // solapada —p. ej. tras insertar filas nuevas— no duplica filas).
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
      setResultado({ ...anteriores, errorMas: mensajeDeError(causa, MENSAJES.solicitudesMas) });
    } finally {
      // Sólo el "cargar más" vigente apaga su indicador; si la generación
      // cambió, el effect de recarga ya lo apagó al empezar.
      if (sigueVigente()) setCargandoMas(false);
    }
  }, [vigente, resultado, cargandoMas]);

  return {
    cargando: !vigente,
    solicitudes: vigente ? resultado.filas : [],
    total: vigente ? resultado.total : null,
    hayMas: vigente && resultado.indice + 1 < (resultado.totalPaginas ?? 0),
    cargandoMas,
    error: vigente ? resultado.error : null,
    errorMas: vigente ? resultado.errorMas : null,
    reintentar,
    cargarMas,
  };
}
