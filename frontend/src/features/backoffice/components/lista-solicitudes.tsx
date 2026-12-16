'use client';

import { Boton } from '@/components/ui/boton';
import { useSolicitudesAdmin } from '../hooks/use-solicitudes-admin';
import { AVISO_ERROR } from '@/components/ui/avisos';
import { FilasCargando, FilasError, FilasVacias } from './estados-listado';
import { FilaSolicitud } from './fila-solicitud';

/**
 * Listado paginado de solicitudes (sólo lectura, envelope `CursorPage` con
 * "cargar más", issue #150).
 *
 * TODO: el backend todavía no expone el cierre de una solicitud
 * (`PATCH /api/v1/admin/solicitudes/{id}` no existe) — issue pendiente;
 * mientras tanto aquí NO se pintan acciones de estado.
 */
export function ListaSolicitudes() {
  const { cargando, solicitudes, total, hayMas, cargandoMas, error, errorMas, reintentar, cargarMas } =
    useSolicitudesAdmin();

  /** Contador: el total del backend; sin él, sólo lo ya cargado. */
  const contador =
    total !== null
      ? total === 1
        ? '1 solicitud'
        : `${total} solicitudes`
      : `${solicitudes.length} solicitudes cargadas`;

  return (
    <section aria-labelledby="titulo-solicitudes">
      <h1 id="titulo-solicitudes" className="font-display text-3xl text-texto">
        Solicitudes
      </h1>
      <p className="mt-2 text-texto-suave">
        Solicitudes de presupuesto recibidas, más recientes primero. Sólo lectura: el cierre de
        solicitudes aún no está disponible.
      </p>

      <div className="mt-6">
        {cargando ? (
          <FilasCargando />
        ) : error !== null ? (
          <FilasError
            titulo="No se han podido cargar las solicitudes"
            mensaje={error}
            onReintentar={reintentar}
          />
        ) : solicitudes.length === 0 ? (
          <FilasVacias
            titulo="Sin solicitudes"
            mensaje="Todavía no ha llegado ninguna solicitud de presupuesto."
          />
        ) : (
          <>
            <p className="text-sm text-texto-suave">
              {`${contador}.${hayMas ? ' Hay más resultados por cargar.' : ''}`}
            </p>
            <ul className="mt-4 flex list-none flex-col gap-4">
              {solicitudes.map((solicitud) => (
                <FilaSolicitud key={solicitud.id} solicitud={solicitud} />
              ))}
            </ul>
            {errorMas !== null ? (
              <p role="alert" className={`mt-4 ${AVISO_ERROR}`}>
                {errorMas}
              </p>
            ) : null}
            {hayMas ? (
              <div className="mt-6 flex justify-center">
                <Boton variante="secundario" disabled={cargandoMas} onClick={() => void cargarMas()}>
                  {cargandoMas ? 'Cargando…' : 'Cargar más'}
                </Boton>
              </div>
            ) : null}
          </>
        )}
      </div>
    </section>
  );
}
