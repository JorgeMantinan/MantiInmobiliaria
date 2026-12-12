import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { GaleriaAdmin } from '@/features/backoffice/components/galeria-admin';
import type { InmuebleDetalle, MediaInmueble } from '@/features/inmuebles/types';
import { ApiError, apiFetch } from '@/lib/api';

vi.mock('@/lib/api', async (importOriginal) => {
  const real = await importOriginal<typeof import('@/lib/api')>();
  return { ...real, apiFetch: vi.fn() };
});

const MEDIA: readonly MediaInmueble[] = [
  { id: 11, tipo: 'FOTO', ruta: '/media/inmuebles/7/01.webp', orden: 1, titulo: 'Salón' },
  { id: 12, tipo: 'VIDEO', ruta: '/media/inmuebles/7/tour.mp4', orden: 2, titulo: null },
];

const INMUEBLE: InmuebleDetalle = {
  id: 7,
  titulo: 'Piso céntrico con ascensor',
  descripcion: null,
  precio: 245000,
  superficieM2: 96,
  habitaciones: 3,
  banios: 1,
  tipo: 'PISO',
  estado: 'VENTA',
  direccion: 'Calle Mayor 1, 3º B',
  codigoPostal: '28013',
  municipio: 'Madrid',
  provincia: 'Madrid',
  codigoIne: null,
  lat: 40.4168,
  lng: -3.7038,
  imagenUrl: 'https://picsum.photos/seed/inm1/800/600',
  destacado: false,
  createdAt: '2026-10-01T10:00:00Z',
  updatedAt: '2026-10-02T10:00:00Z',
  media: MEDIA,
};

beforeEach(() => {
  vi.clearAllMocks();
  // La recarga tras cada mutación vuelve a traer el detalle.
  vi.mocked(apiFetch).mockResolvedValue(INMUEBLE);
});

describe('GaleriaAdmin', () => {
  it('lista_las_medias_con_tipo_archivo_orden_y_titulo', () => {
    render(<GaleriaAdmin inmueble={INMUEBLE} />);

    expect(screen.getByText('2 elementos en la galería · máximo 12 fotos')).toBeInTheDocument();
    expect(screen.getByText('Foto')).toBeInTheDocument();
    expect(screen.getByText('Vídeo')).toBeInTheDocument();
    expect(screen.getByText('01.webp')).toBeInTheDocument();
    expect(screen.getByDisplayValue('Salón')).toBeInTheDocument();
    expect(screen.getByDisplayValue('1')).toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: 'Guardar' })).toHaveLength(2);
    expect(screen.getAllByRole('button', { name: 'Borrar' })).toHaveLength(2);
    // Sin mutaciones todavía: sólo se ha pintado la lista inicial.
    expect(apiFetch).not.toHaveBeenCalled();
  });

  it('sin_media_muestra_el_estado_vacio', () => {
    render(<GaleriaAdmin inmueble={{ ...INMUEBLE, media: [] }} />);

    expect(screen.getByText(/Todavía no hay fotos ni vídeo/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Borrar' })).not.toBeInTheDocument();
    expect(screen.getByLabelText('Ruta de la imagen (/media/…)')).toBeInTheDocument();
  });

  it('borrar_pide_el_delete_en_dos_pasos_y_recarga_la_lista', async () => {
    const usuario = userEvent.setup();
    vi.mocked(apiFetch).mockImplementation(async (ruta: string, opciones = {}) => {
      if (opciones.method === 'DELETE') return undefined;
      return { ...INMUEBLE, media: MEDIA.filter((fila) => fila.id !== 11) } as never;
    });
    render(<GaleriaAdmin inmueble={INMUEBLE} />);

    await usuario.click(screen.getAllByRole('button', { name: 'Borrar' })[0]);
    // Confirmación en dos pasos (patrón del backoffice, sin confirm()).
    expect(screen.getByRole('group', { name: 'Confirmar: borrar foto' })).toBeInTheDocument();
    await usuario.click(screen.getByRole('button', { name: 'Sí, borrar' }));

    await waitFor(() =>
      expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/7/media/11', {
        method: 'DELETE',
      }),
    );
    expect(
      await screen.findByText('1 elemento en la galería · máximo 12 fotos'),
    ).toBeInTheDocument();
    expect(screen.getByText('Elemento eliminado de la galería.')).toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: 'Borrar' })).toHaveLength(1);
  });

  it('una_ruta_que_no_empieza_por_media_no_llama_a_la_api_y_marca_el_error', async () => {
    const usuario = userEvent.setup();
    render(<GaleriaAdmin inmueble={INMUEBLE} />);

    await usuario.type(screen.getByLabelText('Ruta de la imagen (/media/…)'), 'https://x.com/a.jpg');
    await usuario.click(screen.getByRole('button', { name: 'Añadir' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/debe empezar por \/media\//);
    expect(apiFetch).not.toHaveBeenCalled();
  });

  it('anadir_por_ruta_valida_hace_el_post_con_el_tipo_detectado_y_recarga', async () => {
    const usuario = userEvent.setup();
    render(<GaleriaAdmin inmueble={INMUEBLE} />);

    await usuario.type(
      screen.getByLabelText('Ruta de la imagen (/media/…)'),
      '/media/inmuebles/7/13.webp',
    );
    await usuario.click(screen.getByRole('button', { name: 'Añadir' }));

    await waitFor(() =>
      expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/7/media', {
        method: 'POST',
        body: { tipo: 'FOTO', ruta: '/media/inmuebles/7/13.webp', titulo: null },
      }),
    );
    // El éxito sólo se pinta tras la recarga (GET del detalle): POST + GET.
    expect(await screen.findByText('Elemento añadido a la galería.')).toBeInTheDocument();
    expect(apiFetch).toHaveBeenCalledTimes(2);
    // El input de ruta queda limpio tras el éxito.
    expect(screen.getByLabelText('Ruta de la imagen (/media/…)')).toHaveValue('');
  });

  it('guardar_orden_y_titulo_de_la_fila_hace_un_patch_con_los_valores_editados', async () => {
    const usuario = userEvent.setup();
    render(<GaleriaAdmin inmueble={INMUEBLE} />);

    const orden = screen.getAllByLabelText('Orden')[0];
    await usuario.clear(orden);
    await usuario.type(orden, '5');
    const titulo = screen.getAllByLabelText('Título')[0];
    await usuario.clear(titulo);
    await usuario.type(titulo, 'Salón reformado');
    await usuario.click(screen.getAllByRole('button', { name: 'Guardar' })[0]);

    await waitFor(() =>
      expect(apiFetch).toHaveBeenCalledWith('/api/v1/admin/inmuebles/7/media/11', {
        method: 'PATCH',
        body: { orden: 5, titulo: 'Salón reformado' },
      }),
    );
    expect(await screen.findByText('Cambios guardados.')).toBeInTheDocument();
  });

  it.each(['-1', ''])(
    'con_orden_%s_no_se_envia_y_se_muestra_el_error_en_el_campo',
    async (valor) => {
      const usuario = userEvent.setup();
      render(<GaleriaAdmin inmueble={INMUEBLE} />);
      const orden = screen.getAllByLabelText('Orden')[0];

      fireEvent.change(orden, { target: { value: valor } });
      await usuario.click(screen.getAllByRole('button', { name: 'Guardar' })[0]);

      expect(await screen.findByRole('alert')).toHaveTextContent(
        'El orden debe ser un número igual o mayor que 0.',
      );
      expect(orden).toHaveAttribute('aria-invalid', 'true');
      expect(apiFetch).not.toHaveBeenCalled();
    },
  );

  it('subir_archivo_envia_un_formdata_con_el_campo_file', () => {
    render(<GaleriaAdmin inmueble={INMUEBLE} />);
    const archivo = new File(['bytes'], '13.webp', { type: 'image/webp' });

    fireEvent.change(screen.getByLabelText(/Subir archivo/), { target: { files: [archivo] } });

    expect(apiFetch).toHaveBeenCalledTimes(1);
    const [ruta, opciones] = vi.mocked(apiFetch).mock.calls[0];
    expect(ruta).toBe('/api/v1/admin/inmuebles/7/media/upload');
    expect(opciones?.method).toBe('POST');
    expect(opciones?.formData?.get('file')).toBe(archivo);
    expect(opciones?.formData?.get('orden')).toBeNull();
  });

  it('un_error_de_la_api_se_muestra_como_alerta_global', async () => {
    const usuario = userEvent.setup();
    vi.mocked(apiFetch).mockImplementation(async (ruta: string, opciones = {}) => {
      if (opciones.method === 'DELETE') {
        throw new ApiError(403, 'Prohibido', 'Tu cuenta no tiene permisos de administrador.');
      }
      return INMUEBLE as never;
    });
    render(<GaleriaAdmin inmueble={INMUEBLE} />);

    await usuario.click(screen.getAllByRole('button', { name: 'Borrar' })[0]);
    await usuario.click(screen.getByRole('button', { name: 'Sí, borrar' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Tu cuenta no tiene permisos de administrador.',
    );
    // La lista sigue intacta: la recarga no llegó a ejecutarse.
    expect(screen.getAllByRole('button', { name: 'Borrar' })).toHaveLength(2);
  });

  it('si_la_recarga_falla_tras_un_borrado_no_pinta_error_falso_y_la_lista_se_repara_en_local', async () => {
    const usuario = userEvent.setup();
    // El DELETE funciona; la recarga (GET del detalle) se cae después.
    vi.mocked(apiFetch).mockImplementation(async (ruta: string, opciones = {}) => {
      if (opciones.method === 'DELETE') return undefined;
      throw new ApiError(0, 'Error de conexión', 'No se ha podido contactar con el servidor.');
    });
    render(<GaleriaAdmin inmueble={INMUEBLE} />);

    await usuario.click(screen.getAllByRole('button', { name: 'Borrar' })[0]);
    await usuario.click(screen.getByRole('button', { name: 'Sí, borrar' }));

    // Éxito real (el DELETE se aplicó): mensaje de éxito y SIN alerta falsa.
    expect(await screen.findByText('Elemento eliminado de la galería.')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    // La fila borrada desaparece aunque la recarga fallara.
    expect(screen.getAllByRole('button', { name: 'Borrar' })).toHaveLength(1);
    expect(screen.queryByText('01.webp')).not.toBeInTheDocument();
  });

  it('tras_un_borrado_exitoso_el_foco_va_al_aviso_de_estado', async () => {
    const usuario = userEvent.setup();
    render(<GaleriaAdmin inmueble={INMUEBLE} />);

    await usuario.click(screen.getAllByRole('button', { name: 'Borrar' })[0]);
    await usuario.click(screen.getByRole('button', { name: 'Sí, borrar' }));

    // El gatillo se desmonta con la fila: el foco no puede caer a `body`.
    const aviso = await screen.findByText('Elemento eliminado de la galería.');
    expect(aviso).toHaveFocus();
  });

  it('si_el_borrado_falla_el_foco_no_se_mueve_al_aviso', async () => {
    const usuario = userEvent.setup();
    vi.mocked(apiFetch).mockImplementation(async (ruta: string, opciones = {}) => {
      if (opciones.method === 'DELETE') {
        throw new ApiError(403, 'Prohibido', 'Tu cuenta no tiene permisos de administrador.');
      }
      return INMUEBLE as never;
    });
    render(<GaleriaAdmin inmueble={INMUEBLE} />);

    await usuario.click(screen.getAllByRole('button', { name: 'Borrar' })[0]);
    await usuario.click(screen.getByRole('button', { name: 'Sí, borrar' }));

    expect(await screen.findByRole('alert')).toBeInTheDocument();
    expect(screen.queryByText('Elemento eliminado de la galería.')).not.toBeInTheDocument();
  });
});
