'use client';

import { useCallback, useEffect, useState } from 'react';
import { obtenerMetricas } from '../api';
import { MENSAJES, mensajeDeError } from '../mensajes';
import type { MetricasAdmin } from '../types';

/** Última carga lanzada: su `recarga` indica si sigue vigente. */
type ResultadoCarga = Readonly<{
  recarga: number;
  datos: MetricasAdmin | null;
  error: string | null;
}>;

/** Estado de la carga de métricas (una sola llamada, con refresco manual). */
export type EstadoMetricas = Readonly<{
  /** true mientras se calculan los conteos (también durante un refresco). */
  cargando: boolean;
  /** Últimas métricas recibidas; null antes de la primera carga. */
  metricas: MetricasAdmin | null;
  error: string | null;
}>;

/**
 * Métricas del panel sobre `GET /api/v1/admin/metricas`. El estado se DERIVA
 * del resultado vigente (sin `setState` síncrono en el effect, como el resto
 * de hooks del backoffice): un refresco muestra las cifras ya cargadas hasta
 * que llegan las nuevas; si la carga falla, el error sustituye al contenido
 * y el reintento vuelve a lanzar la petición.
 */
export function useMetricasAdmin(): EstadoMetricas & { recargar: () => void } {
  const [recarga, setRecarga] = useState(0);
  /** `null` = todavía no hay ninguna carga (la primera, en curso). */
  const [resultado, setResultado] = useState<ResultadoCarga | null>(null);

  useEffect(() => {
    let vigente = true;
    obtenerMetricas()
      .then((datos) => {
        if (vigente) setResultado({ recarga, datos, error: null });
      })
      .catch((causa: unknown) => {
        if (vigente) {
          setResultado({ recarga, datos: null, error: mensajeDeError(causa, MENSAJES.metricas) });
        }
      });
    return () => {
      vigente = false;
    };
  }, [recarga]);

  const recargar = useCallback(() => setRecarga((anterior) => anterior + 1), []);

  /** Sólo el resultado de la recarga ACTUAL manda (la vieja queda obsoleta). */
  const vigente = resultado?.recarga === recarga ? resultado : null;

  return {
    cargando: vigente === null,
    metricas: resultado?.datos ?? null,
    error: vigente?.error ?? null,
    recargar,
  };
}
