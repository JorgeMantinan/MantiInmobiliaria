import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { PanelProfesionales } from '@/features/backoffice/components/panel-profesionales';
import type { EstadoProfesional, EstadoProfesionalRespuesta, ProfesionalAdmin } from '@/features/backoffice/types';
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

function profesional(
  id: number,
  nombre: string,
  estado: EstadoProfesional = 'PENDIENTE',
): ProfesionalAdmin {
  return {
    id,
    nombre,
    email: `${nombre.toLowerCase().split(' ')[0]}@ejemplo.com`,
    telefono: '600000001',
    municipio: 'Oviedo',
    gremios: ['fontanero', 'electricista'],
    estado,
    creadoEn: '2026-10-01T10:00:00Z',
  };
}

/** Elemento `<li>` que contiene la fila de un profesional concreto. */
function filaDe(nombre: string): HTMLElement {
  const encabezado = screen.getByRole('heading', { name: nombre });
  const item = encabezado.closest('li');
  if (item === null) throw new Error(`no se encontró la fila de ${nombre}`);
  return item;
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
  url.actual = '';
});

describe('PanelProfesionales', () => {
  it('por_defecto_pide_la_pestana_pendiente_y_la_marca_activa', async () => {
    vi.mocked(apiFetch).mockResolvedValue(pagina([profesional(1, 'Luis Fontanero')]));

    render(<PanelProfesionales />);

    expect(apiFetch).toHaveBeenCalledWith(
      '/api/v1/admin/profesionales?estado=PENDIENTE&page=0&size=20',
    );
    expect(await screen.findByRole('heading', { name: 'Luis Fontanero' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Pendiente' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    expect(screen.getByRole('button', { name: 'Activo' })).toHaveAttribute(
      'aria-pressed',
      'false',
    );
  });

  it('al_cambiar_de_pestana_reemplaza_la_url_y_recarga_con_el_nuevo_estado', async () => {
    vi.mocked(apiFetch).mockResolvedValue(pagina([]));
    const vista = render(<PanelProfesionales />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(1));

    await userEvent.click(screen.getByRole('button', { name: 'Activo' }));

    expect(navegacion.replace).toHaveBeenCalledWith(
      '/admin/profesionales?estado=ACTIVO',
      expect.objectContaining({ scroll: false }),
    );

    // La URL cambia (como hace el router) y el panel recarga la pestaña.
    url.actual = 'estado=ACTIVO';
    vista.rerender(<PanelProfesionales />);

    await waitFor(() =>
      expect(apiFetch).toHaveBeenLastCalledWith(
        '/api/v1/admin/profesionales?estado=ACTIVO&page=0&size=20',
      ),
    );
    expect(await screen.findByText('Sin profesionales en esta pestaña')).toBeInTheDocument();
    expect(screen.getByText('No hay profesionales con estado activo.')).toBeInTheDocument();
  });

  it('aprobar_hace_el_patch_y_pinta_el_estado_nuevo_en_optimista', async () => {
    const luis = profesional(7, 'Luis Fontanero');
    let confirmarPatch!: (valor: EstadoProfesionalRespuesta) => void;
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(pagina([luis]))
      .mockReturnValueOnce(
        new Promise<EstadoProfesionalRespuesta>((resolver) => {
          confirmarPatch = resolver;
        }),
      );

    render(<PanelProfesionales />);
    expect(await screen.findByRole('heading', { name: 'Luis Fontanero' })).toBeInTheDocument();

    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Aprobar' }));
    expect(screen.getByRole('group', { name: 'Confirmar: Aprobar' })).toBeInTheDocument();
    await usuario.click(screen.getByRole('button', { name: 'Sí, aprobar' }));

    // Optimista: el badge ya está ACTIVO mientras el PATCH sigue en vuelo.
    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/profesionales/7', {
      method: 'PATCH',
      body: { estado: 'ACTIVO' },
    });
    expect(within(filaDe('Luis Fontanero')).getByText('Activo')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Rechazar' })).toBeDisabled();

    confirmarPatch({ id: 7, estado: 'ACTIVO' });
    expect(await screen.findByText('Luis Fontanero ahora está en estado Activo.')).toBeInTheDocument();
  });

  it('si_el_patch_falla_la_fila_vuelve_a_pendiente_y_el_total_se_repone', async () => {
    const luis = profesional(7, 'Luis Fontanero');
    const marta = profesional(8, 'Marta Reparadora');
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(pagina([luis, marta]))
      .mockRejectedValueOnce(new Error('la API está caída'));

    render(<PanelProfesionales />);
    expect(await screen.findByRole('heading', { name: 'Luis Fontanero' })).toBeInTheDocument();
    // Total inicial de la pestaña: 2 (el optimismo lo descuenta al moderar).
    expect(screen.getByText('2 profesionales con estado pendiente.')).toBeInTheDocument();

    const usuario = userEvent.setup();
    await usuario.click(
      within(filaDe('Luis Fontanero')).getByRole('button', { name: 'Rechazar' }),
    );
    await usuario.click(screen.getByRole('button', { name: 'Sí, rechazar' }));

    const error = await screen.findByRole('alert');
    expect(error).toHaveTextContent('la API está caída');
    expect(within(filaDe('Luis Fontanero')).getByText('Pendiente')).toBeInTheDocument();
    expect(within(filaDe('Luis Fontanero')).queryByText('Rechazado')).not.toBeInTheDocument();
    // Rollback del optimismo: el contador de la pestaña vuelve a su valor inicial.
    expect(screen.getByText('2 profesionales con estado pendiente.')).toBeInTheDocument();
  });

  it('muestra_el_vacio_de_la_pestana_cuando_no_hay_profesionales', async () => {
    url.actual = 'estado=RECHAZADO';
    vi.mocked(apiFetch).mockResolvedValue(pagina([]));

    render(<PanelProfesionales />);

    expect(await screen.findByText('Sin profesionales en esta pestaña')).toBeInTheDocument();
    expect(screen.getByText('No hay profesionales con estado rechazado.')).toBeInTheDocument();
  });

  it('si_la_carga_falla_muestra_el_error_y_permite_reintentar', async () => {
    vi.mocked(apiFetch)
      .mockRejectedValueOnce(new Error('la API está caída'))
      .mockResolvedValueOnce(pagina([profesional(1, 'Luis Fontanero')]));

    render(<PanelProfesionales />);

    expect(await screen.findByRole('alert')).toHaveTextContent('la API está caída');
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar' }));
    expect(await screen.findByRole('heading', { name: 'Luis Fontanero' })).toBeInTheDocument();
    expect(apiFetch).toHaveBeenCalledTimes(2);
  });

  it('al_moderar_con_exito_la_fila_abandona_la_pestana_y_el_contador_no_la_cuenta', async () => {
    vi.mocked(apiFetch).mockImplementation((ruta: string) =>
      ruta.startsWith('/api/v1/admin/profesionales/7')
        ? Promise.resolve({ id: 7, estado: 'ACTIVO' })
        : Promise.resolve(pagina([profesional(7, 'Luis Fontanero'), profesional(8, 'Marta Reparadora')])),
    );

    render(<PanelProfesionales />);
    expect(await screen.findByRole('heading', { name: 'Luis Fontanero' })).toBeInTheDocument();
    expect(screen.getByText('2 profesionales con estado pendiente.')).toBeInTheDocument();

    const usuario = userEvent.setup();
    const aprobado = within(filaDe('Luis Fontanero')).getByRole('button', { name: 'Aprobar' });
    await usuario.click(aprobado);
    await usuario.click(screen.getByRole('button', { name: 'Sí, aprobar' }));
    expect(
      await screen.findByText('Luis Fontanero ahora está en estado Activo.'),
    ).toBeInTheDocument();

    // La aprobada ya NO pertenece a la pestaña: ni se pinta ni se cuenta.
    expect(screen.queryByRole('heading', { name: 'Luis Fontanero' })).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Marta Reparadora' })).toBeInTheDocument();
    expect(screen.getByText('1 profesional con estado pendiente.')).toBeInTheDocument();
  });

  it('mientras_hay_un_moderacion_en_vuelo_las_pestanas_y_el_reintento_quedan_bloqueados', async () => {
    let confirmarPatch!: (valor: EstadoProfesionalRespuesta) => void;
    vi.mocked(apiFetch).mockImplementation((ruta: string) => {
      if (ruta === '/api/v1/admin/profesionales/7') {
        return new Promise<EstadoProfesionalRespuesta>((resolver) => {
          confirmarPatch = resolver;
        });
      }
      return Promise.resolve(pagina([profesional(7, 'Luis Fontanero')]));
    });

    render(<PanelProfesionales />);
    expect(await screen.findByRole('heading', { name: 'Luis Fontanero' })).toBeInTheDocument();

    const usuario = userEvent.setup();
    await usuario.click(screen.getByRole('button', { name: 'Aprobar' }));
    await usuario.click(screen.getByRole('button', { name: 'Sí, aprobar' }));

    // PATCH en vuelo: cambiar de pestaña dispararía una carga con fila a medias.
    expect(screen.getByRole('button', { name: 'Pendiente' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Activo' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Rechazado' })).toBeDisabled();

    await act(async () => {
      confirmarPatch({ id: 7, estado: 'ACTIVO' });
    });
    expect(
      await screen.findByText('Luis Fontanero ahora está en estado Activo.'),
    ).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Activo' })).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Rechazado' })).toBeEnabled();
  });

  it('al_abrir_la_confirmacion_lleva_el_foco_a_sus_botones_y_al_cancelar_lo_devuelve', async () => {
    vi.mocked(apiFetch).mockResolvedValue(pagina([profesional(7, 'Luis Fontanero')]));

    render(<PanelProfesionales />);
    expect(await screen.findByRole('heading', { name: 'Luis Fontanero' })).toBeInTheDocument();

    const usuario = userEvent.setup();
    const gatillo = screen.getByRole('button', { name: 'Aprobar' });
    await usuario.click(gatillo);

    // El foco SALE del gatillo y entra en la confirmación recién abierta.
    const confirmacion = screen.getByRole('group', { name: 'Confirmar: Aprobar' });
    expect(document.activeElement).not.toBe(gatillo);
    expect(confirmacion.contains(document.activeElement)).toBe(true);

    await usuario.click(screen.getByRole('button', { name: 'Cancelar' }));
    expect(screen.queryByRole('group', { name: 'Confirmar: Aprobar' })).not.toBeInTheDocument();
    // Cancelar devuelve el foco al botón que abrió la confirmación.
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Aprobar' }));
  });

  it('un_profesional_rechazado_solo_ofrece_aprobar', async () => {
    url.actual = 'estado=RECHAZADO';
    vi.mocked(apiFetch).mockResolvedValue(
      pagina([profesional(9, 'Marta Rechazada', 'RECHAZADO')]),
    );

    render(<PanelProfesionales />);
    expect(await screen.findByRole('heading', { name: 'Marta Rechazada' })).toBeInTheDocument();

    expect(screen.getByRole('button', { name: 'Aprobar' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Rechazar' })).not.toBeInTheDocument();
  });

  it('cargar_mas_append_la_siguiente_pagina_de_la_pestana', async () => {
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(
        pagina([profesional(1, 'Luis Fontanero')], { totalElements: 3, totalPages: 2 }),
      )
      .mockResolvedValueOnce(
        pagina([profesional(8, 'Marta Reparadora')], {
          page: 1,
          totalElements: 3,
          totalPages: 2,
        }),
      );

    render(<PanelProfesionales />);
    expect(await screen.findByRole('heading', { name: 'Luis Fontanero' })).toBeInTheDocument();
    expect(
      screen.getByText('3 profesionales con estado pendiente. Hay más resultados por cargar.'),
    ).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Cargar más' }));

    expect(await screen.findByRole('heading', { name: 'Marta Reparadora' })).toBeInTheDocument();
    expect(apiFetch).toHaveBeenLastCalledWith(
      '/api/v1/admin/profesionales?estado=PENDIENTE&page=1&size=20',
    );
  });
});

describe('PanelProfesionales — carrera entre "cargar más" y la pestaña', () => {
  it('la_respuesta_vieja_del_cargar_mas_no_pisa_la_pagina_de_la_pestana_nueva', async () => {
    /**
     * Orden de llamadas: (1) primera página de PENDIENTE con página
     * siguiente, (2) "cargar más" de la página 1, (3) primera página de la
     * pestaña ACTIVO. Se resuelve PRIMERO la nueva y DESPUÉS la vieja: sin
     * invalidar la generación en el effect, la vieja pisaría la página y
     * dejaría el esqueleto (resultado.estado ≠ estado actual).
     */
    let resolverVieja!: (valor: unknown) => void;
    let resolverNueva!: (valor: unknown) => void;
    vi.mocked(apiFetch)
      .mockResolvedValueOnce(
        pagina([profesional(1, 'Luis Fontanero')], { totalElements: 5, totalPages: 3 }),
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

    const vista = render(<PanelProfesionales />);
    expect(await screen.findByRole('heading', { name: 'Luis Fontanero' })).toBeInTheDocument();

    // "Cargar más" en vuelo…
    await userEvent.click(screen.getByRole('button', { name: 'Cargar más' }));
    expect(apiFetch).toHaveBeenCalledTimes(2);

    // …y cambio de pestaña mientras sigue en vuelo: fetch pendiente ⇒ esqueleto.
    url.actual = 'estado=ACTIVO';
    vista.rerender(<PanelProfesionales />);
    await waitFor(() => expect(apiFetch).toHaveBeenCalledTimes(3));
    expect(screen.getByText('Cargando listado…')).toBeInTheDocument();

    // Llega primero la página NUEVA (pestaña ACTIVO).
    await act(async () => {
      resolverNueva(pagina([profesional(2, 'Marta Activa', 'ACTIVO')]));
    });
    expect(await screen.findByRole('heading', { name: 'Marta Activa' })).toBeInTheDocument();

    // …y DESPUÉS la respuesta VIEJA del "cargar más": debe descartarse.
    await act(async () => {
      resolverVieja(pagina([profesional(9, 'Fila vieja')], { page: 1, totalElements: 5 }));
    });

    // Sigue la página de la pestaña nueva: sin filas viejas ni esqueleto
    // infinito (resultado.estado sigue siendo el de ACTIVO).
    expect(screen.getByRole('heading', { name: 'Marta Activa' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Fila vieja' })).not.toBeInTheDocument();
    expect(screen.queryByText('Cargando listado…')).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Luis Fontanero' })).not.toBeInTheDocument();
  });
});
