'use client';

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { construirQueryInmuebles, leerFiltros } from '@/features/inmuebles/filtros';
import type { FiltrosInmuebles } from '@/features/inmuebles/types';
import { eliminarInmueble, listarInmueblesAdmin } from '../api';
import { MENSAJES, mensajeDeError } from '../mensajes';
import type { FiltrosAdmin, InmuebleAdminResumen } from '../types';

/** Página vigente (filtros + recarga actuales) o `null` mientras carga. */
type PaginaVigente = Readonly<{
  filtros: FiltrosAdmin;
  recarga: number;
  filas: readonly InmuebleAdminResumen[];
  /** Índice de la última página cargada (0-based). */
  indice: number;
  /** Total de páginas que devolvió el backend; null mientras no se sabe. */
  totalPaginas: number | null;
  /** Total de filas del filtro (siempre presente en el listado admin). */
  total: number | null;
  error: string | null;
  errorMas: string | null;
}>;

/** Aviso de borrado ligado a la página (filtros+recarga) en la que ocurrió. */
type AvisoBorrado = Readonly<{ filtros: FiltrosAdmin; recarga: number; texto: string }>;

export type EstadoPanelInmuebles = Readonly<{
  cargando: boolean;
  inmuebles: readonly InmuebleAdminResumen[];
  total: number | null;
  hayMas: boolean;
  cargandoMas: boolean;
  error: string | null;
  errorMas: string | null;
  /** Éxito del último borrado (`aria-live="polite"`). */
  aviso: string | null;
  /** Fallo del último DELETE, tras deshacer el borrado optimista. */
  errorAccion: string | null;
  /** ids con un DELETE en vuelo (fila con botones deshabilitados). */
  enVuelo: readonly number[];
}>;

export type AccionesAdminInmuebles = Readonly<{
  aplicar: (filtros: FiltrosAdmin) => void;
  limpiar: () => void;
  reintentar: () => void;
  cargarMas: () => void;
  /** Borrado optimista: la fila sale ya; si el DELETE falla, vuelve. */
  eliminar: (inmueble: InmuebleAdminResumen) => Promise<void>;
}>;

/**
 * Filtros del backoffice leídos de la URL: el subconjunto que entiende
 * `GET /api/v1/admin/inmuebles` (issues #21 y #79). `incluyeEliminados` viaja
 * como parámetro propio porque no es un filtro de la API pública.
 */
function leerFiltrosAdmin(consulta: string): FiltrosAdmin {
  const params = new URLSearchParams(consulta);
  const base = leerFiltros(params);
  const incluyeEliminados = params.get('incluyeEliminados') === 'true';
  return {
    ...(base.estado !== undefined ? { estado: base.estado } : {}),
    ...(base.municipio !== undefined ? { municipio: base.municipio } : {}),
    ...(base.destacado !== undefined ? { destacado: base.destacado } : {}),
    ...(incluyeEliminados ? { incluyeEliminados: true } : {}),
  };
}

/** Query de la URL admin: filtros públicos + el propio `incluyeEliminados`. */
function queryAdmin(filtros: FiltrosAdmin): string {
  const publicos: FiltrosInmuebles = {
    ...(filtros.estado !== undefined ? { estado: filtros.estado } : {}),
    ...(filtros.municipio !== undefined ? { municipio: filtros.municipio } : {}),
    ...(filtros.destacado !== undefined ? { destacado: filtros.destacado } : {}),
  };
  const query = construirQueryInmuebles(publicos);
  if (!filtros.incluyeEliminados) return query;
  return `${query}${query === '' ? '?' : '&'}incluyeEliminados=true`;
}

async function traerPrimeraPagina(
  filtros: FiltrosAdmin,
  recarga: number,
): Promise<PaginaVigente> {
  try {
    const pagina = await listarInmueblesAdmin(filtros);
    return {
      filtros,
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
      filtros,
      recarga,
      filas: [],
      indice: 0,
      totalPaginas: null,
      total: null,
      error: mensajeDeError(causa, MENSAJES.inmuebles),
      errorMas: null,
    };
  }
}

/**
 * Listado del backoffice sobre el endpoint ADMIN
 * `GET /api/v1/admin/inmuebles` (issues #21 y #79): filtros enlazables en la
 * URL, paginación OFFSET con "cargar más" y borrado optimista con rollback
 * (patrón de la moderación de profesionales). Con `incluyeEliminados=true` la
 * URL audita los borrados lógicos que el endpoint público nunca devuelve.
 */
export function useInmueblesAdmin(): EstadoPanelInmuebles & AccionesAdminInmuebles {
  const router = useRouter();
  const searchParams = useSearchParams();
  const consulta = searchParams.toString();
  const filtros = useMemo(() => leerFiltrosAdmin(consulta), [consulta]);

  /** `null` = todavía no hay página para ESTOS filtros (⇒ cargando). */
  const [pagina, setPagina] = useState<PaginaVigente | null>(null);
  const [aviso, setAviso] = useState<AvisoBorrado | null>(null);
  const [errorAccion, setErrorAccion] = useState<AvisoBorrado | null>(null);
  const [enVuelo, setEnVuelo] = useState<readonly number[]>([]);
  const [cargandoMas, setCargandoMas] = useState(false);
  const [recarga, setRecarga] = useState(0);
  /**
   * Contador de generaciones de "cargar más": una página siguiente lanzada
   * con filtros o recarga antiguos se descarta al llegar.
   */
  const generacion = useRef(0);
  /** ids ya pintados: el OFFSET es estable, pero un borrado desplaza páginas. */
  const idsCargados = useRef<ReadonlySet<number>>(new Set());

  useEffect(() => {
    let vigente = true;
    // Invalida cualquier "cargar más" en vuelo con la generación ANTERIOR:
    // su respuesta se descartará al llegar (mismo patrón que
    // `use-listado-inmuebles`). Sin esto, una página siguiente vieja pisaría
    // esta página y dejaría `pagina.filtros ≠ filtros actuales`.
    ++generacion.current;
    idsCargados.current = new Set();
    traerPrimeraPagina(filtros, recarga).then((nueva) => {
      if (!vigente) return;
      idsCargados.current = new Set(nueva.filas.map((fila) => fila.id));
      setCargandoMas(false);
      setPagina(nueva);
    });
    return () => {
      vigente = false;
    };
  }, [filtros, recarga]);

  const vigente = pagina !== null && pagina.filtros === filtros && pagina.recarga === recarga;

  const aplicar = useCallback(
    (nuevos: FiltrosAdmin) => {
      router.replace(`/admin/inmuebles${queryAdmin(nuevos)}`, { scroll: false });
    },
    [router],
  );

  const limpiar = useCallback(() => {
    router.replace('/admin/inmuebles', { scroll: false });
  }, [router]);

  const reintentar = useCallback(() => setRecarga((anterior) => anterior + 1), []);

  const cargarMas = useCallback(async () => {
    if (!vigente || pagina === null || cargandoMas) return;
    const siguiente = pagina.indice + 1;
    if (pagina.totalPaginas !== null && siguiente >= pagina.totalPaginas) return;
    const anteriores = pagina;
    const filtrosAlLanzar = filtros;
    const generacionAlLanzar = ++generacion.current;
    const sigueVigente = () => generacionAlLanzar === generacion.current;

    setCargandoMas(true);
    try {
      const nueva = await listarInmueblesAdmin(filtrosAlLanzar, siguiente);
      if (!sigueVigente()) return;
      const nuevos = nueva.content.filter((i) => !idsCargados.current.has(i.id));
      const acumulados = new Set(idsCargados.current);
      for (const inmueble of nuevos) {
        acumulados.add(inmueble.id);
      }
      idsCargados.current = acumulados;
      setPagina({
        ...anteriores,
        filas: [...anteriores.filas, ...nuevos],
        indice: siguiente,
        totalPaginas: nueva.totalPages,
        total: nueva.totalElements,
        errorMas: null,
      });
    } catch (causa: unknown) {
      if (!sigueVigente()) return;
      setPagina({ ...anteriores, errorMas: mensajeDeError(causa, MENSAJES.inmueblesMas) });
    } finally {
      // Sólo el "cargar más" vigente apaga su indicador; si la generación
      // cambió, el effect de filtros ya lo apagó al empezar.
      if (sigueVigente()) setCargandoMas(false);
    }
  }, [vigente, pagina, cargandoMas, filtros]);

  const eliminar = useCallback(
    async (inmueble: InmuebleAdminResumen): Promise<void> => {
      const filtrosActuales = filtros;
      const recargaActual = recarga;
      const esEsta = (prev: PaginaVigente | null): prev is PaginaVigente =>
        prev !== null && prev.filtros === filtrosActuales && prev.recarga === recargaActual;
      /** Posición original de la fila, para recolocarla en el rollback. */
      const indice = pagina?.filas.findIndex((fila) => fila.id === inmueble.id) ?? -1;

      setAviso(null);
      setErrorAccion(null);
      setEnVuelo((actual) => [...actual, inmueble.id]);
      // Optimista: la fila sale de la lista sin esperar al 204.
      setPagina((prev) => (esEsta(prev) ? quitarFila(prev, inmueble.id) : prev));
      try {
        await eliminarInmueble(inmueble.id);
        setAviso({
          filtros: filtrosActuales,
          recarga: recargaActual,
          texto: `«${inmueble.titulo}» se ha eliminado del portal.`,
        });
      } catch (causa: unknown) {
        // Rollback: la fila vuelve a su sitio y el fallo se ve.
        setPagina((prev) => (esEsta(prev) ? devolverFila(prev, inmueble, indice) : prev));
        setErrorAccion({
          filtros: filtrosActuales,
          recarga: recargaActual,
          texto: mensajeDeError(causa, MENSAJES.borrarInmueble),
        });
      } finally {
        setEnVuelo((actual) => actual.filter((id) => id !== inmueble.id));
      }
    },
    [filtros, recarga, pagina],
  );

  return {
    cargando: !vigente,
    inmuebles: vigente ? pagina.filas : [],
    total: vigente ? pagina.total : null,
    hayMas: vigente && pagina.indice + 1 < (pagina.totalPaginas ?? 0),
    cargandoMas,
    error: vigente ? pagina.error : null,
    errorMas: vigente ? pagina.errorMas : null,
    aviso:
      aviso !== null && aviso.filtros === filtros && aviso.recarga === recarga ? aviso.texto : null,
    errorAccion:
      errorAccion !== null && errorAccion.filtros === filtros && errorAccion.recarga === recarga
        ? errorAccion.texto
        : null,
    enVuelo,
    aplicar,
    limpiar,
    reintentar,
    cargarMas,
    eliminar,
  };
}

/** Quita la fila del listado y descuenta el total (borrado optimista). */
function quitarFila(pagina: PaginaVigente, id: number): PaginaVigente {
  return {
    ...pagina,
    filas: pagina.filas.filter((fila) => fila.id !== id),
    total: pagina.total === null ? null : Math.max(0, pagina.total - 1),
  };
}

/** Recoloca la fila en su posición original (rollback del optimismo). */
function devolverFila(
  pagina: PaginaVigente,
  inmueble: InmuebleAdminResumen,
  indice: number,
): PaginaVigente {
  const posicion = indice < 0 || indice > pagina.filas.length ? pagina.filas.length : indice;
  return {
    ...pagina,
    filas: [...pagina.filas.slice(0, posicion), inmueble, ...pagina.filas.slice(posicion)],
    total: pagina.total === null ? pagina.total : pagina.total + 1,
  };
}
