import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
  actualizarInmueble,
  actualizarMedia,
  añadirMedia,
  cambiarEstadoProfesional,
  crearInmueble,
  eliminarInmueble,
  eliminarMedia,
  listarInmueblesAdmin,
  listarProfesionales,
  listarSolicitudes,
  subirMedia,
} from '@/features/backoffice/api';
import type { InmuebleEnvio, ProfesionalAdmin } from '@/features/backoffice/types';
import type { MediaInmueble } from '@/features/inmuebles/types';
import { apiFetch } from '@/lib/api';

vi.mock('@/lib/api', async (importOriginal) => {
  const real = await importOriginal<typeof import('@/lib/api')>();
  return { ...real, apiFetch: vi.fn() };
});

const PROFESIONAL: ProfesionalAdmin = {
  id: 7,
  nombre: 'Luis Fontanero',
  email: 'luis@ejemplo.com',
  telefono: '600000001',
  municipio: 'Oviedo',
  gremios: ['fontanero'],
  estado: 'PENDIENTE',
  creadoEn: '2026-10-01T10:00:00Z',
};

/** Página vacía del envelope `CursorPage` del listado admin. */
const PAGINA_ADMIN_VACIA = {
  content: [],
  page: 0,
  totalElements: 0,
  totalPages: 0,
  nextCursor: null,
};

const INMUEBLE_ENVIO: InmuebleEnvio = {
  titulo: 'Piso céntrico',
  descripcion: null,
  precio: 245000,
  superficieM2: 96,
  habitaciones: 3,
  banios: 1,
  tipo: 'PISO',
  estado: 'VENTA',
  direccion: 'Calle Mayor 1',
  codigoPostal: '28013',
  municipio: 'Madrid',
  provincia: 'Madrid',
  lat: 40.4168,
  lng: -3.7038,
  imagenUrl: null,
  destacado: false,
};

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(apiFetch).mockResolvedValue(PAGINA_ADMIN_VACIA);
});

describe('api del backoffice', () => {
  it('listar_profesionales_pide_la_primera_pagina_del_envelope', async () => {
    const pagina = {
      ...PAGINA_ADMIN_VACIA,
      content: [PROFESIONAL],
      totalElements: 1,
      totalPages: 1,
    };
    vi.mocked(apiFetch).mockResolvedValue(pagina);

    const resultado = await listarProfesionales();

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/profesionales?page=0&size=20');
    expect(resultado).toEqual(pagina);
  });

  it('listar_profesionales_serializa_estado_pagina_y_tamano', async () => {
    await listarProfesionales('ACTIVO', 2, 50);

    expect(apiFetch).toHaveBeenCalledWith(
      '/api/v1/admin/profesionales?estado=ACTIVO&page=2&size=50',
    );
  });

  it('cambiar_estado_hace_un_patch_al_id_con_el_body_del_contrato', async () => {
    vi.mocked(apiFetch).mockResolvedValue({ id: 7, estado: 'ACTIVO' });

    const respuesta = await cambiarEstadoProfesional(7, 'ACTIVO');

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/profesionales/7', {
      method: 'PATCH',
      body: { estado: 'ACTIVO' },
    });
    expect(respuesta).toEqual({ id: 7, estado: 'ACTIVO' });
  });

  it('listar_solicitudes_pide_la_primera_pagina_del_envelope', async () => {
    const resultado = await listarSolicitudes();

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/solicitudes?page=0&size=20');
    expect(resultado).toEqual(PAGINA_ADMIN_VACIA);
  });

  it('listar_solicitudes_serializa_pagina_y_tamano', async () => {
    await listarSolicitudes(1, 50);

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/solicitudes?page=1&size=50');
  });

  it('crear_inmueble_hace_un_post_a_la_ruta_admin_con_el_payload', async () => {
    vi.mocked(apiFetch).mockResolvedValue({ id: 42, ...INMUEBLE_ENVIO });

    const respuesta = await crearInmueble(INMUEBLE_ENVIO);

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles', {
      method: 'POST',
      body: INMUEBLE_ENVIO,
    });
    expect(respuesta).toEqual({ id: 42, ...INMUEBLE_ENVIO });
  });

  it('actualizar_inmueble_hace_un_put_al_id_con_el_payload', async () => {
    vi.mocked(apiFetch).mockResolvedValue({ id: 7, ...INMUEBLE_ENVIO });

    await actualizarInmueble(7, INMUEBLE_ENVIO);

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/7', {
      method: 'PUT',
      body: INMUEBLE_ENVIO,
    });
  });

  it('eliminar_inmueble_hace_un_delete_al_id', async () => {
    vi.mocked(apiFetch).mockResolvedValue(undefined);

    await eliminarInmueble(7);

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/7', { method: 'DELETE' });
  });

  it('listar_inmuebles_admin_pide_la_primera_pagina_del_endpoint_admin', async () => {
    vi.mocked(apiFetch).mockResolvedValue(PAGINA_ADMIN_VACIA);

    await listarInmueblesAdmin();

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles?page=0&size=20');
  });

  it('listar_inmuebles_admin_serializa_filtros_pagina_y_tamano', async () => {
    vi.mocked(apiFetch).mockResolvedValue(PAGINA_ADMIN_VACIA);

    await listarInmueblesAdmin(
      { estado: 'VENTA', municipio: 'Gijón', destacado: true },
      2,
      50,
    );

    expect(apiFetch).toHaveBeenCalledWith(
      '/api/v1/admin/inmuebles?estado=VENTA&municipio=Gij%C3%B3n&destacado=true&page=2&size=50',
    );
  });

  it('listar_inmuebles_admin_con_incluir_eliminados_anaade_el_parametro', async () => {
    vi.mocked(apiFetch).mockResolvedValue(PAGINA_ADMIN_VACIA);

    await listarInmueblesAdmin({ destacado: false, incluyeEliminados: true });

    expect(apiFetch).toHaveBeenCalledWith(
      '/api/v1/admin/inmuebles?destacado=false&incluyeEliminados=true&page=0&size=20',
    );
  });

  it('anadir_media_hace_un_post_al_prefijo_con_el_body_del_contrato', async () => {
    const fila: MediaInmueble = {
      id: 13,
      tipo: 'FOTO',
      ruta: '/media/inmuebles/7/13.webp',
      orden: 13,
      titulo: null,
    };
    vi.mocked(apiFetch).mockResolvedValue(fila);

    const respuesta = await añadirMedia(7, { tipo: 'FOTO', ruta: '/media/inmuebles/7/13.webp' });

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/7/media', {
      method: 'POST',
      body: { tipo: 'FOTO', ruta: '/media/inmuebles/7/13.webp' },
    });
    expect(respuesta).toEqual(fila);
  });

  it('actualizar_media_hace_un_patch_al_id_de_la_fila', async () => {
    vi.mocked(apiFetch).mockResolvedValue({} as MediaInmueble);

    await actualizarMedia(7, 13, { orden: 3, titulo: 'Salón' });

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/7/media/13', {
      method: 'PATCH',
      body: { orden: 3, titulo: 'Salón' },
    });
  });

  it('eliminar_media_hace_un_delete_al_id_de_la_fila', async () => {
    vi.mocked(apiFetch).mockResolvedValue(undefined);

    await eliminarMedia(7, 13);

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/7/media/13', {
      method: 'DELETE',
    });
  });

  it('subir_media_monta_un_formdata_con_el_campo_file_y_los_opcionales', async () => {
    vi.mocked(apiFetch).mockResolvedValue({} as MediaInmueble);
    const archivo = new File(['bytes'], '13.webp', { type: 'image/webp' });

    await subirMedia(7, archivo, { titulo: 'Salón', orden: 13 });

    expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/7/media/upload', {
      method: 'POST',
      formData: expect.any(FormData),
    });
    const formData = vi.mocked(apiFetch).mock.calls[0][1]?.formData;
    expect(formData?.get('file')).toBe(archivo);
    expect(formData?.get('titulo')).toBe('Salón');
    expect(formData?.get('orden')).toBe('13');
  });
});
