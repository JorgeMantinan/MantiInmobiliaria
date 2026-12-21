import { act, render, renderHook, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ListaSolicitudes } from '@/features/backoffice/components/lista-solicitudes';
import { useSolicitudesAdmin } from '@/features/backoffice/hooks/use-solicitudes-admin';
import type { SolicitudAdmin } from '@/features/backoffice/types';
import { apiFetch } from '@/lib/api';

vi.mock('@/lib/api', async (importOriginal) => {
  const real = await importOriginal<typeof import('@/lib/api')>();
  return { ...real, apiFetch: vi.fn() };
});

function solicitud(
  id: number,
  nombreContacto: string,
  descripcion = 'Se ha roto el grifo del baño y pierde agua constante.',
): SolicitudAdmin {
  return {
    id,
    nombreContacto,
    emailContacto: 'ana@ejemplo.com',
    telefono: '600000002',
    municipio: 'Gijón',
    descripcion,
    estado: 'NUEVA',
    gremios: ['fontanero'],
    creadoEn: '2026-10-01T10:00:00Z',
  };
}

/** Envelope `CursorPage` del listado admin (issue #150). */
function pagina<T>(content: readonly T[], extra: Readonly<Record<string, unknown>> = {}) {
  return {
    content,
    page: 0,
    totalElements: content.length,
    totalPages: content.length > 0 ? 1 : 0,
    nextCursor: null,
    ...extra,
  };
}

beforeEach(() => {
  vi.clearAllMocks();
});

describe('ListaSolicitudes', () => {
  it('renderiza_las_filas_con_contacto_municipio_gremios_y_estado', async () => {
    vi.mocked(apiFetch).mockResolvedValue(pagina([solicitud(1, 'Ana Pérez')]));

    const { container } = render(<ListaSolicitudes />);

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/solicitudes?page=0&size=20');
    const fila = (await screen.findByRole('heading', { name: 'Ana Pérez' })).closest('li');
    expect(fila).not.toBeNull();
    if (fila === null) return;

    expect(within(fila).getByRole('link', { name: 'ana@ejemplo.com' })).toHaveAttribute(
      'href',
      'mailto:ana@ejemplo.com',
    );
    expect(within(fila).getByText('Gijón')).toBeInTheDocument();
    expect(within(fila).getByText('Fontanero')).toBeInTheDocument();
    expect(within(fila).getByText('Nueva')).toBeInTheDocument();
    expect(within(fila).getByText(/Se ha roto el grifo del baño/)).toBeInTheDocument();
    expect(container.querySelector('time')).toHaveAttribute('datetime', '2026-10-01T10:00:00Z');
    // Sólo lectura: la única acción es expandir la descripción.
    expect(within(fila).queryByRole('button', { name: 'Cerrar' })).not.toBeInTheDocument();
  });

  it('trunca_la_descripcion_larga_y_la_expande_al_pulsar_el_boton', async () => {
    const descripcion = `${'Trabajo '.repeat(20)}FINAL_MARCA`;
    vi.mocked(apiFetch).mockResolvedValue(pagina([solicitud(2, 'Ana Pérez', descripcion)]));

    render(<ListaSolicitudes />);
    expect(await screen.findByRole('heading', { name: 'Ana Pérez' })).toBeInTheDocument();

    const desplegar = screen.getByRole('button', { name: 'Ver descripción completa' });
    expect(desplegar).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByText(/FINAL_MARCA/)).not.toBeInTheDocument();

    await userEvent.click(desplegar);

    expect(screen.getByText(/FINAL_MARCA/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Ver menos' })).toHaveAttribute(
      'aria-expanded',
      'true',
    );
  });

  it('muestra_el_vacio_cuando_no_hay_solicitudes', async () => {
    vi.mocked(apiFetch).mockResolvedValue(pagina([]));

    render(<ListaSolicitudes />);

    expect(await screen.findByText('Sin solicitudes')).toBeInTheDocument();
    expect(
      screen.getByText('Todavía no ha llegado ninguna solicitud de presupuesto.'),
    ).toBeInTheDocument();
  });

  it('muestra_el_error_de_carga_y_permite_reintentar', async () => {
    vi.mocked(apiFetch)
      .mockRejectedValueOnce(new Error('la API está caída'))
      .mockResolvedValueOnce(pagina([solicitud(3, 'Ana Pérez')]));

    render(<ListaSolicitudes />);

    expect(await screen.findByRole('alert')).toHaveTextContent('la API está caída');
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar' }));
    expect(await screen.findByRole('heading', { name: 'Ana Pérez' })).toBeInTheDocument();
  });

  it('cargar_mas_append_la_siguiente_pagina', async () => {
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(
        pagina([solicitud(1, 'Ana Pérez')], { totalElements: 3, totalPages: 2 }),
      )
      .mockResolvedValueOnce(
        pagina([solicitud(2, 'Luis Pérez')], { page: 1, totalElements: 3, totalPages: 2 }),
      );

    render(<ListaSolicitudes />);
    expect(await screen.findByRole('heading', { name: 'Ana Pérez' })).toBeInTheDocument();
    expect(screen.getByText('3 solicitudes. Hay más resultados por cargar.')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Cargar más' }));

    expect(await screen.findByRole('heading', { name: 'Luis Pérez' })).toBeInTheDocument();
    expect(apiFetch).toHaveBeenLastCalledWith('/api/v1/admin/solicitudes?page=1&size=20');
  });

  it('cargar_mas_no_repite_filas_si_la_pagina_siguiente_solapa', async () => {
    // Página 2 solapada (p. ej. se insertó una fila entre llamadas): sólo
    // se añaden las filas nuevas, la repetida no se pinta dos veces.
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(
        pagina([solicitud(1, 'Ana Pérez')], { totalElements: 3, totalPages: 2 }),
      )
      .mockResolvedValueOnce(
        pagina([solicitud(1, 'Ana Pérez'), solicitud(2, 'Luis Pérez')], {
          page: 1,
          totalElements: 3,
          totalPages: 2,
        }),
      );

    render(<ListaSolicitudes />);
    expect(await screen.findByRole('heading', { name: 'Ana Pérez' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Cargar más' }));

    expect(await screen.findByRole('heading', { name: 'Luis Pérez' })).toBeInTheDocument();
    // Sólo 2 filas pintadas: la solapada NO se duplica.
    expect(screen.getAllByRole('heading', { name: 'Ana Pérez' })).toHaveLength(1);
    expect(screen.getAllByRole('heading', { name: 'Luis Pérez' })).toHaveLength(1);
    // El total lo manda el backend (3), aunque esta página solapada sólo aportó 1 fila nueva.
    expect(screen.getByText('3 solicitudes.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument();
  });
});

describe('useSolicitudesAdmin — carrera entre "cargar más" y la recarga', () => {
  it('la_respuesta_vieja_del_cargar_mas_no_pisa_la_pagina_de_la_recarga', async () => {
    /**
     * Orden de llamadas: (1) primera página con página siguiente, (2)
     * "cargar más" de la página 1, (3) recarga del listado. Se resuelve
     * PRIMERO la nueva y DESPUÉS la vieja: sin invalidar la generación en
     * el effect, la respuesta vieja pisaría la página de la recarga.
     */
    let resolverVieja!: (valor: unknown) => void;
    let resolverNueva!: (valor: unknown) => void;
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(
        pagina([solicitud(1, 'Ana Pérez')], { totalElements: 5, totalPages: 3 }),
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

    const { result } = renderHook(() => useSolicitudesAdmin());
    await waitFor(() => expect(result.current.cargando).toBe(false));

    // "Cargar más" en vuelo…
    act(() => {
      void result.current.cargarMas();
    });
    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(2));

    // …y recarga mientras sigue en vuelo.
    act(() => {
      result.current.reintentar();
    });
    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(3));
    expect(result.current.cargando).toBe(true);

    // Llega primero la página NUEVA de la recarga…
    await act(async () => {
      resolverNueva(pagina([solicitud(5, 'Nueva Recarga')]));
    });
    await waitFor(() => expect(result.current.solicitudes.map((fila) => fila.id)).toEqual([5]));

    // …y DESPUÉS la respuesta VIEJA del "cargar más": debe descartarse.
    await act(async () => {
      resolverVieja(pagina([solicitud(9, 'Vieja')], { page: 1, totalElements: 5 }));
    });

    expect(result.current.solicitudes.map((fila) => fila.id)).toEqual([5]);
    expect(result.current.total).toBe(1);
    expect(result.current.hayMas).toBe(false);
    expect(result.current.cargando).toBe(false);
    expect(result.current.error).toBeNull();
  });
});
