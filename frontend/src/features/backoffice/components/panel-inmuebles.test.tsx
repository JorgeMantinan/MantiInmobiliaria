import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { PanelInmuebles } from '@/features/backoffice/components/panel-inmuebles';
import type { InmuebleAdminResumen } from '@/features/backoffice/types';
import { apiFetch } from '@/lib/api';

const navegacion = vi.hoisted(() => ({ replace: vi.fn() }));
const url = vi.hoisted(() => ({ actual: '' }));

vi.mock('next/navigation', () => ({
  useRouter: () => ({ replace: navegacion.replace, push: vi.fn() }),
  useSearchParams: () => new URLSearchParams(url.actual),
}));

vi.mock('@/lib/api', async (importOriginal) => {
  const real = await importOriginal<typeof import('@/lib/api')>();
  return { ...real, apiFetch: vi.fn() };
});

function inmueble(id: number, titulo: string, destacado = false): InmuebleAdminResumen {
  return {
    id,
    titulo,
    precio: 245000,
    tipo: 'PISO',
    estado: 'VENTA',
    superficieM2: 96,
    habitaciones: 3,
    banios: 1,
    municipio: 'Madrid',
    provincia: 'Madrid',
    imagenUrl: null,
    totalFotos: 12,
    destacado,
    lat: 40.4168,
    lng: -3.7038,
    createdAt: '2026-10-01T10:00:00Z',
    eliminadoEn: null,
  };
}

/** Página del envelope `CursorPage` del endpoint ADMIN (issues #21 y #79). */
function pagina(
  filas: readonly InmuebleAdminResumen[],
  extras: { page?: number; totalElements?: number; totalPages?: number | null } = {},
) {
  return {
    content: filas,
    page: extras.page ?? 0,
    totalElements: extras.totalElements ?? filas.length,
    totalPages: extras.totalPages ?? (filas.length > 0 ? 1 : 0),
    nextCursor: null,
  };
}

/** Elemento `<li>` que contiene la fila de un inmueble concreto. */
function filaDe(titulo: string): HTMLElement {
  const encabezado = screen.getByRole('heading', { name: titulo });
  const item = encabezado.closest('li');
  if (item === null) throw new Error(`no se encontró la fila de ${titulo}`);
  return item;
}

beforeEach(() => {
  vi.clearAllMocks();
  url.actual = '';
});

describe('PanelInmuebles — listado', () => {
  it('carga_y_pinta_los_inmuebles_con_sus_badges', async () => {
    vi.mocked(apiFetch).mockResolvedValue(
      pagina([inmueble(1, 'Piso A'), inmueble(2, 'Ático B', true)]),
    );

    render(<PanelInmuebles />);

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles?page=0&size=20');
    expect(await screen.findByRole('heading', { name: 'Piso A' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Ático B' })).toBeInTheDocument();
    expect(within(filaDe('Ático B')).getByText('Destacado')).toBeInTheDocument();
    expect(within(filaDe('Piso A')).getByText('En venta')).toBeInTheDocument();
    expect(screen.getByText('2 inmuebles.')).toBeInTheDocument();
  });

  it('muestra_el_vacio_cuando_no_hay_resultados', async () => {
    vi.mocked(apiFetch).mockResolvedValue(pagina([]));

    render(<PanelInmuebles />);

    expect(await screen.findByText('Sin inmuebles')).toBeInTheDocument();
  });

  it('si_la_carga_falla_muestra_el_error_y_permite_reintentar', async () => {
    vi.mocked(apiFetch)
      .mockRejectedValueOnce(new Error('la API está caída'))
      .mockResolvedValueOnce(pagina([inmueble(1, 'Piso A')]));

    render(<PanelInmuebles />);

    expect(await screen.findByRole('alert')).toHaveTextContent('la API está caída');
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar' }));
    expect(await screen.findByRole('heading', { name: 'Piso A' })).toBeInTheDocument();
    expect(apiFetch).toHaveBeenCalledTimes(2);
  });
});

describe('PanelInmuebles — filtros', () => {
  it('la_pestana_de_estado_reemplaza_la_url_y_recarga_con_el_filtro', async () => {
    vi.mocked(apiFetch).mockResolvedValue(pagina([]));
    const vista = render(<PanelInmuebles />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(1));

    await userEvent.click(screen.getByRole('button', { name: 'En alquiler' }));

    expect(navegacion.replace).toHaveBeenCalledWith('/admin/inmuebles?estado=ALQUILER', {
      scroll: false,
    });

    // La URL cambia (como hace el router) y el panel recarga.
    url.actual = 'estado=ALQUILER';
    vista.rerender(<PanelInmuebles />);

    await waitFor(() =>
      expect(apiFetch).toHaveBeenLastCalledWith(
        '/api/v1/admin/inmuebles?estado=ALQUILER&page=0&size=20',
      ),
    );
    expect(screen.getByRole('button', { name: 'En alquiler' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
  });

  it('el_buscador_de_municipio_y_el_filtro_de_destacados_se_sincronizan_en_la_url', async () => {
    vi.mocked(apiFetch).mockResolvedValue(pagina([]));
    render(<PanelInmuebles />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(1));

    const usuario = userEvent.setup();
    await usuario.type(screen.getByLabelText('Municipio'), 'Gijón');
    await usuario.click(screen.getByLabelText('Sólo destacados'));
    await usuario.click(screen.getByRole('button', { name: 'Buscar' }));

    expect(navegacion.replace).toHaveBeenCalledWith(
      '/admin/inmuebles?municipio=Gij%C3%B3n&destacado=true',
      { scroll: false },
    );
  });

  it('el_toggle_de_incluir_eliminados_viaja_en_la_url_y_en_la_llamada', async () => {
    vi.mocked(apiFetch).mockResolvedValue(pagina([]));
    const vista = render(<PanelInmuebles />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(1));

    await userEvent.click(screen.getByLabelText('Incluir eliminados'));
    await userEvent.click(screen.getByRole('button', { name: 'Buscar' }));

    expect(navegacion.replace).toHaveBeenCalledWith('/admin/inmuebles?incluyeEliminados=true', {
      scroll: false,
    });

    url.actual = 'incluyeEliminados=true';
    vista.rerender(<PanelInmuebles />);

    await waitFor(() =>
      expect(apiFetch).toHaveBeenLastCalledWith(
        '/api/v1/admin/inmuebles?incluyeEliminados=true&page=0&size=20',
      ),
    );
    expect(screen.getByLabelText('Incluir eliminados')).toBeChecked();
  });

  it('al_cambiar_de_pestana_se_preservan_el_municipio_el_destacado_y_los_borrados', async () => {
    url.actual = 'municipio=Gij%C3%B3n&destacado=true&incluyeEliminados=true';
    vi.mocked(apiFetch).mockResolvedValue(pagina([]));
    render(<PanelInmuebles />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(1));

    await userEvent.click(screen.getByRole('button', { name: 'En alquiler' }));

    // El cambio de pestaña sólo toca `estado`: el resto de filtros siguen.
    expect(navegacion.replace).toHaveBeenCalledWith(
      '/admin/inmuebles?estado=ALQUILER&municipio=Gij%C3%B3n&destacado=true&incluyeEliminados=true',
      { scroll: false },
    );
  });
});

describe('PanelInmuebles — incluir eliminados (auditoría, issues #21/#79)', () => {
  it('pinta_la_fila_borrada_con_su_badge_y_sin_acciones', async () => {
    url.actual = 'incluyeEliminados=true';
    vi.mocked(apiFetch).mockResolvedValue(
      pagina([inmueble(1, 'Piso A'), { ...inmueble(2, 'Piso Borrado'), eliminadoEn: '2026-11-02T09:30:00Z' }]),
    );

    render(<PanelInmuebles />);

    expect(await screen.findByRole('heading', { name: 'Piso Borrado' })).toBeInTheDocument();
    expect(within(filaDe('Piso Borrado')).getByText('Eliminado')).toBeInTheDocument();
    expect(within(filaDe('Piso Borrado')).queryByRole('link', { name: 'Editar' })).not.toBeInTheDocument();
    expect(within(filaDe('Piso Borrado')).queryByRole('button', { name: 'Eliminar' })).not.toBeInTheDocument();
    // La fila vigente conserva sus acciones.
    expect(within(filaDe('Piso A')).getByRole('button', { name: 'Eliminar' })).toBeInTheDocument();
  });
});

describe('PanelInmuebles — borrado optimista', () => {
  it('al_confirmar_la_fila_sale_ya_y_el_delete_se_envia', async () => {
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(pagina([inmueble(1, 'Piso A'), inmueble(2, 'Ático B')]))
      .mockResolvedValueOnce(undefined); // DELETE 204

    render(<PanelInmuebles />);
    expect(await screen.findByRole('heading', { name: 'Piso A' })).toBeInTheDocument();

    const usuario = userEvent.setup();
    await usuario.click(within(filaDe('Piso A')).getByRole('button', { name: 'Eliminar' }));
    expect(screen.getByRole('group', { name: 'Confirmar: Eliminar' })).toBeInTheDocument();
    await usuario.click(screen.getByRole('button', { name: 'Sí, eliminar' }));

    // Optimista: la fila ya no está mientras el DELETE sigue en vuelo.
    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/1', { method: 'DELETE' });
    expect(screen.queryByRole('heading', { name: 'Piso A' })).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Ático B' })).toBeInTheDocument();

    expect(
      await screen.findByText('«Piso A» se ha eliminado del portal.'),
    ).toBeInTheDocument();
  });

  it('si_el_delete_falla_la_fila_vuelve_a_su_sitio_y_se_ve_el_error', async () => {
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(pagina([inmueble(1, 'Piso A'), inmueble(2, 'Ático B')]))
      .mockRejectedValueOnce(new Error('sin permisos'));

    render(<PanelInmuebles />);
    expect(await screen.findByRole('heading', { name: 'Piso A' })).toBeInTheDocument();

    const usuario = userEvent.setup();
    await usuario.click(within(filaDe('Piso A')).getByRole('button', { name: 'Eliminar' }));
    await usuario.click(screen.getByRole('button', { name: 'Sí, eliminar' }));

    const error = await screen.findByRole('alert');
    expect(error).toHaveTextContent('sin permisos');
    // Rollback: la fila vuelve (al final: no se conoce el índice exacto tras el filtro).
    expect(screen.getByRole('heading', { name: 'Piso A' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Ático B' })).toBeInTheDocument();
  });
});

describe('PanelInmuebles — cargar más (OFFSET)', () => {
  it('pide_la_pagina_siguiente_del_endpoint_admin_y_quita_el_boton_al_acabar', async () => {
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(
        pagina([inmueble(1, 'Piso A')], { page: 0, totalElements: 3, totalPages: 2 }),
      )
      .mockResolvedValueOnce(
        pagina([inmueble(2, 'Ático B')], { page: 1, totalElements: 3, totalPages: 2 }),
      );

    render(<PanelInmuebles />);
    expect(await screen.findByRole('heading', { name: 'Piso A' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Cargar más' }));

    expect(apiFetch).toHaveBeenLastCalledWith('/api/v1/admin/inmuebles?page=1&size=20');
    expect(await screen.findByRole('heading', { name: 'Ático B' })).toBeInTheDocument();
    // No hay más páginas (page 1 de 2): el botón desaparece.
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument();
    expect(screen.getByText('3 inmuebles.')).toBeInTheDocument();
  });
});

describe('PanelInmuebles — carrera entre "cargar más" y filtros', () => {
  it('la_respuesta_vieja_del_cargar_mas_no_pisa_la_pagina_de_los_filtros_nuevos', async () => {
    /**
     * Orden de llamadas: (1) primera página sin filtros con página siguiente,
     * (2) "cargar más" de la página 1, (3) primera página de los filtros
     * nuevos (`?estado=ALQUILER`). Se resuelve PRIMERO la nueva y DESPUÉS la
     * vieja: sin invalidar la generación en el effect, la vieja pisaría la
     * página y dejaría el esqueleto (pagina.filtros ≠ filtros actuales).
     */
    let resolverVieja!: (valor: unknown) => void;
    let resolverNueva!: (valor: unknown) => void;
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(
        pagina([inmueble(1, 'Piso A')], { page: 0, totalElements: 5, totalPages: 3 }),
      )
      .mockImplementationOnce(
        () =>
          new Promise((resolver) => {
            resolverVieja = resolver;
          }),
      )
      .mockImplementationOnce(
        () =>
          new Promise((resolver) => {
            resolverNueva = resolver;
          }),
      );

    const vista = render(<PanelInmuebles />);
    expect(await screen.findByRole('heading', { name: 'Piso A' })).toBeInTheDocument();

    // "Cargar más" en vuelo…
    await userEvent.click(screen.getByRole('button', { name: 'Cargar más' }));
    expect(apiFetch).toHaveBeenCalledTimes(2);

    // …y cambio de filtros mientras sigue en vuelo: fetch pendiente ⇒ esqueleto.
    url.actual = 'estado=ALQUILER';
    vista.rerender(<PanelInmuebles />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(3));
    expect(screen.getByText('Cargando listado…')).toBeInTheDocument();

    // Llega primero la página NUEVA (filtros ALQUILER).
    await act(async () => {
      resolverNueva(pagina([inmueble(2, 'Piso Alquiler')]));
    });
    expect(await screen.findByRole('heading', { name: 'Piso Alquiler' })).toBeInTheDocument();

    // …y DESPUÉS la respuesta VIEJA del "cargar más": debe descartarse.
    await act(async () => {
      resolverVieja(pagina([inmueble(9, 'Fila vieja')], { page: 1, totalElements: 5 }));
    });

    // Sigue la página de los filtros nuevos: sin filas viejas ni esqueleto
    // infinito (pagina.filtros sigue siendo el de ALQUILER).
    expect(screen.getByRole('heading', { name: 'Piso Alquiler' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Fila vieja' })).not.toBeInTheDocument();
    expect(screen.queryByText('Cargando listado…')).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Piso A' })).not.toBeInTheDocument();
  });
});
