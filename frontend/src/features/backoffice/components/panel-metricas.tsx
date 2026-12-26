'use client';

import { Boton } from '@/components/ui/boton';
import { formatoFecha } from '../formato';
import { useMetricasAdmin } from '../hooks/use-metricas-admin';
import type { MetricasAdmin } from '../types';
import { FilasError, FilasVacias } from './estados-listado';
import { TarjetaMetrica } from './tarjeta-metrica';
import type { FilaMetrica } from './tarjeta-metrica';

/** Agrupación de las tarjetas del panel (presentación, sin datos crudos). */
type Tarjeta = Readonly<{
  titulo: string;
  filas: readonly FilaMetrica[];
}>;

/** Esqueleto de las tarjetas mientras se calculan los conteos. */
function MetricasCargando() {
  return (
    <div role="status">
      <span className="sr-only">Cargando métricas…</span>
      <ul
        aria-hidden="true"
        className="grid list-none gap-6 sm:grid-cols-2 lg:grid-cols-3"
      >
        {Array.from({ length: 5 }, (_, indice) => (
          <li
            key={indice}
            className="h-32 animate-pulse rounded-lg border border-borde bg-superficie-alta"
          />
        ))}
      </ul>
    </div>
  );
}

/**
 * true cuando no queda NADA de actividad operativa (notificaciones,
 * solicitudes, alertas ni inmuebles). Los usuarios NO cuentan: la propia
 * sesión del ADMIN ya garantiza ≥ 1, así que sólo un portal recién montado
 * puede cumplirlo.
 */
function sinActividad(metricas: MetricasAdmin): boolean {
  return (
    metricas.notificacionesPendientes === 0 &&
    metricas.notificacionesEnviadas === 0 &&
    metricas.notificacionesFallidas === 0 &&
    metricas.solicitudesNuevas === 0 &&
    metricas.solicitudesCerradas === 0 &&
    metricas.alertasActivas === 0 &&
    metricas.inmueblesTotales === 0 &&
    metricas.inmueblesEliminados === 0
  );
}

/** Las cinco tarjetas del panel a partir de las métricas ya cargadas. */
function tarjetasDe(metricas: MetricasAdmin): readonly Tarjeta[] {
  return [
    {
      titulo: 'Notificaciones',
      filas: [
        { etiqueta: 'Pendientes', valor: metricas.notificacionesPendientes },
        { etiqueta: 'Enviadas', valor: metricas.notificacionesEnviadas },
        { etiqueta: 'Fallidas', valor: metricas.notificacionesFallidas },
      ],
    },
    {
      titulo: 'Solicitudes',
      filas: [
        { etiqueta: 'Nuevas', valor: metricas.solicitudesNuevas },
        { etiqueta: 'Cerradas', valor: metricas.solicitudesCerradas },
      ],
    },
    {
      titulo: 'Inmuebles',
      filas: [
        { etiqueta: 'Totales', valor: metricas.inmueblesTotales },
        { etiqueta: 'Eliminados', valor: metricas.inmueblesEliminados },
      ],
    },
    {
      titulo: 'Alertas',
      filas: [{ etiqueta: 'Activas', valor: metricas.alertasActivas }],
    },
    {
      titulo: 'Usuarios',
      filas: [{ etiqueta: 'Totales', valor: metricas.usuariosTotales }],
    },
  ];
}

/**
 * Panel "Estado del sistema" del backoffice: tarjetas con los conteos de
 * `GET /api/v1/admin/metricas`, estados de carga/error/vacío y botón de
 * refresco. Los datos viven en el hook; aquí sólo se presentan.
 */
export function PanelMetricas() {
  const { cargando, metricas, error, recargar } = useMetricasAdmin();
  /** Refresco en vuelo: se pinta "Actualizando…" sin ocultar las cifras. */
  const refrescando = cargando && metricas !== null;

  return (
    <section aria-labelledby="titulo-metricas">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h2 id="titulo-metricas" className="font-display text-2xl text-texto">
          Estado del sistema
        </h2>
        <Boton
          variante="secundario"
          onClick={recargar}
          disabled={cargando}
          aria-busy={cargando}
        >
          {refrescando ? 'Actualizando…' : 'Actualizar'}
        </Boton>
      </div>

      <div className="mt-4">
        {error !== null ? (
          <FilasError
            titulo="No se han podido cargar las métricas"
            mensaje={error}
            onReintentar={recargar}
          />
        ) : metricas === null ? (
          <MetricasCargando />
        ) : sinActividad(metricas) ? (
          <FilasVacias
            titulo="Sin actividad en el sistema"
            mensaje="Todavía no hay notificaciones, solicitudes, alertas ni inmuebles registrados."
          />
        ) : (
          <>
            <p className="text-sm text-texto-suave">
              {`Último cómputo: ${formatoFecha(metricas.generadoEn)}.`}
            </p>
            <ul className="mt-4 grid list-none gap-6 sm:grid-cols-2 lg:grid-cols-3">
              {tarjetasDe(metricas).map((tarjeta) => (
                <li key={tarjeta.titulo}>
                  <TarjetaMetrica titulo={tarjeta.titulo} filas={tarjeta.filas} />
                </li>
              ))}
            </ul>
          </>
        )}
      </div>
    </section>
  );
}
