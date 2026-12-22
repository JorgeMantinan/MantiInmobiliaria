import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { PanelMetricas } from '@/features/backoffice/components/panel-metricas';
import type { MetricasAdmin } from '@/features/backoffice/types';
import { apiFetch } from '@/lib/api';

vi.mock('@/lib/api', async (importOriginal) => {
  const real = await importOriginal<typeof import('@/lib/api')>();
  return { ...real, apiFetch: vi.fn() };
});

function metricas(extra: Partial<MetricasAdmin> = {}): MetricasAdmin {
  return {
    notificacionesPendientes: 2,
    notificacionesEnviadas: 10,
    notificacionesFallidas: 1,
    solicitudesNuevas: 5,
    solicitudesCerradas: 3,
    alertasActivas: 7,
    inmueblesTotales: 35,
    inmueblesEliminados: 2,
    usuariosTotales: 12,
    generadoEn: '2026-12-22T10:00:00Z',
    ...extra,
  };
}

/** Elemento `<article>` que contiene la tarjeta de un título concreto. */
function tarjetaDe(titulo: string): HTMLElement {
  const encabezado = screen.getByRole('heading', { name: titulo });
  const articulo = encabezado.closest('article');
  if (articulo === null) throw new Error(`no se encontró la tarjeta ${titulo}`);
  return articulo;
}

beforeEach(() => {
  vi.clearAllMocks();
});

describe('PanelMetricas', () => {
  it('pinta_las_tarjetas_con_los_conteos_y_la_fecha_del_computo', async () => {
    vi.mocked(apiFetch).mockResolvedValue(metricas());

    render(<PanelMetricas />);

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/metricas');
    expect(
      await screen.findByRole('heading', { name: 'Estado del sistema' }),
    ).toBeInTheDocument();

    expect(tarjetaDe('Notificaciones')).toHaveTextContent('Pendientes');
    expect(tarjetaDe('Notificaciones')).toHaveTextContent('10');
    expect(tarjetaDe('Solicitudes')).toHaveTextContent('Cerradas');
    expect(tarjetaDe('Solicitudes')).toHaveTextContent('3');
    expect(tarjetaDe('Inmuebles')).toHaveTextContent('35');
    expect(tarjetaDe('Inmuebles')).toHaveTextContent('Eliminados');
    expect(tarjetaDe('Alertas')).toHaveTextContent('7');
    expect(tarjetaDe('Usuarios')).toHaveTextContent('12');
    expect(screen.getByText(/Último cómputo:/)).toBeInTheDocument();
  });

  it('mientras_carga_muestra_el_esqueleto_y_bloquea_el_refresco', () => {
    vi.mocked(apiFetch).mockReturnValue(new Promise<MetricasAdmin>(() => {}));

    render(<PanelMetricas />);

    expect(screen.getByText('Cargando métricas…')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Actualizar' })).toBeDisabled();
  });

  it('si_la_carga_falla_muestra_el_error_y_permite_reintentar', async () => {
    vi.mocked(apiFetch)
      .mockRejectedValueOnce(new Error('la API está caída'))
      .mockResolvedValueOnce(metricas());

    render(<PanelMetricas />);

    expect(await screen.findByRole('alert')).toHaveTextContent('la API está caída');
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar' }));

    expect(await screen.findByRole('heading', { name: 'Notificaciones' })).toBeInTheDocument();
    expect(apiFetch).toHaveBeenCalledTimes(2);
  });

  it('el_refresco_vuelve_a_pedir_las_metricas_sin_vaciar_las_tarjetas', async () => {
    vi.mocked(apiFetch).mockResolvedValue(metricas());

    render(<PanelMetricas />);
    expect(await screen.findByRole('heading', { name: 'Notificaciones' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Actualizar' }));

    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(2));
    // Las cifras siguen en pantalla mientras se recalculan.
    expect(screen.getByRole('heading', { name: 'Notificaciones' })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Actualizar' })).toBeEnabled();
  });

  it('sin_ninguna_actividad_muestra_el_estado_vacio', async () => {
    vi.mocked(apiFetch).mockResolvedValue(
      metricas({
        notificacionesPendientes: 0,
        notificacionesEnviadas: 0,
        notificacionesFallidas: 0,
        solicitudesNuevas: 0,
        solicitudesCerradas: 0,
        alertasActivas: 0,
        inmueblesTotales: 0,
        inmueblesEliminados: 0,
      }),
    );

    render(<PanelMetricas />);

    expect(await screen.findByText('Sin actividad en el sistema')).toBeInTheDocument();
    expect(
      screen.getByText(/Todavía no hay notificaciones, solicitudes, alertas ni inmuebles/),
    ).toBeInTheDocument();
  });
});
