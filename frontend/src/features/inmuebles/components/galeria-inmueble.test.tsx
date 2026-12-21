import { fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { GaleriaInmueble } from '@/features/inmuebles/components/galeria-inmueble';
import type { MediaInmueble } from '@/features/inmuebles/types';

const ALT = 'Piso céntrico con ascensor en Madrid';

const MEDIA: readonly MediaInmueble[] = [
  { id: 1, tipo: 'FOTO', ruta: '/media/inmuebles/7/01.webp', orden: 1, titulo: 'Salón' },
  { id: 2, tipo: 'FOTO', ruta: '/media/inmuebles/7/02.webp', orden: 2, titulo: null },
  { id: 3, tipo: 'FOTO', ruta: '/media/inmuebles/7/03.webp', orden: 3, titulo: null },
  { id: 4, tipo: 'VIDEO', ruta: '/media/inmuebles/7/tour.mp4', orden: 4, titulo: 'Tour 360' },
];

function pintar(media: readonly MediaInmueble[] = MEDIA, imagenUrl: string | null = null) {
  return render(<GaleriaInmueble media={media} imagenUrl={imagenUrl} alt={ALT} />);
}

describe('GaleriaInmueble', () => {
  it('muestra_la_primera_foto_con_el_titulo_de_la_media_como_alt_y_el_contador', () => {
    pintar();

    const principal = screen.getByAltText('Salón');
    expect(principal).toBeInTheDocument();
    expect(screen.getByRole('status')).toHaveTextContent('Foto 1 de 3');
    // La principal es eager; las miniaturas, perezosas.
    expect(principal).toHaveAttribute('loading', 'eager');
    const miniaturas = document.querySelectorAll('ul img');
    expect(miniaturas).toHaveLength(3);
    for (const miniatura of miniaturas) {
      expect(miniatura).toHaveAttribute('loading', 'lazy');
      expect(miniatura).toHaveAttribute('decoding', 'async');
    }
  });

  it('usa_el_alt_base_cuando_la_foto_no_tiene_titulo', async () => {
    const usuario = userEvent.setup();
    pintar();

    await usuario.click(screen.getByRole('button', { name: 'Foto siguiente' }));

    const grupo = screen.getByRole('group', { name: 'Galería de fotos del inmueble' });
    expect(grupo.querySelector('img')).toHaveAttribute('alt', ALT);
  });

  it('navega_con_los_botones_siguiente_y_anterior', async () => {
    const usuario = userEvent.setup();
    pintar();

    await usuario.click(screen.getByRole('button', { name: 'Foto siguiente' }));
    expect(screen.getByRole('status')).toHaveTextContent('Foto 2 de 3');
    expect(screen.getByRole('group', { name: 'Galería de fotos del inmueble' }).querySelector('img'))
      .toHaveAttribute('src', '/media/inmuebles/7/02.webp');

    await usuario.click(screen.getByRole('button', { name: 'Foto anterior' }));
    expect(screen.getByRole('status')).toHaveTextContent('Foto 1 de 3');
  });

  it('las_flechas_del_teclado_cambian_de_foto_cuando_el_galeria_tiene_el_foco', () => {
    pintar();

    const grupo = screen.getByRole('group', { name: 'Galería de fotos del inmueble' });
    fireEvent.keyDown(grupo, { key: 'ArrowRight' });
    expect(screen.getByRole('status')).toHaveTextContent('Foto 2 de 3');

    fireEvent.keyDown(grupo, { key: 'ArrowLeft' });
    expect(screen.getByRole('status')).toHaveTextContent('Foto 1 de 3');
  });

  it('las_miniaturas_seleccionan_su_foto_y_marcan_aria_current', async () => {
    const usuario = userEvent.setup();
    pintar();

    const primera = screen.getByRole('button', { name: 'Ver foto 1: Salón' });
    expect(primera).toHaveAttribute('aria-current', 'true');

    await usuario.click(screen.getByRole('button', { name: `Ver foto 3: ${ALT}` }));

    expect(screen.getByRole('status')).toHaveTextContent('Foto 3 de 3');
    expect(screen.getByRole('button', { name: `Ver foto 3: ${ALT}` })).toHaveAttribute(
      'aria-current',
      'true',
    );
    expect(primera).toHaveAttribute('aria-current', 'false');
  });

  it('tras_clicar_una_miniatura_las_flechas_del_teclado_siguen_funcionando', async () => {
    const usuario = userEvent.setup();
    pintar();

    // El foco queda en la miniatura (dentro del group): ←/→ deben seguir vivas.
    await usuario.click(screen.getByRole('button', { name: `Ver foto 2: ${ALT}` }));
    expect(screen.getByRole('button', { name: `Ver foto 2: ${ALT}` })).toHaveFocus();

    await usuario.keyboard('{ArrowRight}');
    expect(screen.getByRole('status')).toHaveTextContent('Foto 3 de 3');

    await usuario.keyboard('{ArrowLeft}');
    expect(screen.getByRole('status')).toHaveTextContent('Foto 2 de 3');
  });

  it('si_la_imagen_de_una_miniatura_falla_se_sustituye_por_una_superficie_neutra', () => {
    pintar();

    const segundaMiniatura = screen.getByRole('button', { name: `Ver foto 2: ${ALT}` });
    const imagen = segundaMiniatura.querySelector('img');
    expect(imagen).not.toBeNull();

    fireEvent.error(imagen as Element);

    // Sin icono roto: la miniatura conserva el botón y pinta el fondo neutro.
    expect(segundaMiniatura.querySelector('img')).toBeNull();
    expect(segundaMiniatura.querySelector('span.bg-superficie-alta')).not.toBeNull();
    expect(segundaMiniatura).toHaveAttribute('aria-label', `Ver foto 2: ${ALT}`);
    // El resto de la tira no se ve afectada.
    expect(document.querySelectorAll('ul img')).toHaveLength(2);
  });

  it('renderiza_el_video_del_tour_despues_de_las_fotos_con_su_titulo', () => {
    pintar();

    expect(screen.getByRole('heading', { name: 'Tour en vídeo' })).toBeInTheDocument();
    const video = document.querySelector('video');
    expect(video).not.toBeNull();
    expect(video).toHaveAttribute('src', '/media/inmuebles/7/tour.mp4');
    expect(video).toHaveAttribute('controls');
    expect(video).toHaveAttribute('preload', 'metadata');
    expect(screen.getByText('Tour 360')).toBeInTheDocument();
  });

  it('con_media_vacio_degrada_a_la_portada_del_listado', () => {
    pintar([], 'https://picsum.photos/seed/inm7/800/600');

    expect(
      screen.getByAltText('Piso céntrico con ascensor en Madrid'),
    ).toHaveAttribute('src', 'https://picsum.photos/seed/inm7/800/600');
    expect(screen.queryByRole('group')).not.toBeInTheDocument();
    expect(screen.queryByText(/Foto \d+ de/)).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Tour en vídeo' })).not.toBeInTheDocument();
  });

  it('sin_media_ni_portada_muestra_el_fallback_sin_imagen', () => {
    pintar([], null);

    expect(screen.getByRole('img', { name: ALT })).toHaveTextContent('Sin imagen disponible');
  });

  it('con_solo_un_video_muestra_la_portada_si_existe_y_la_seccion_de_video', () => {
    const soloVideo: readonly MediaInmueble[] = [
      { id: 9, tipo: 'VIDEO', ruta: '/media/inmuebles/7/tour.mp4', orden: 1, titulo: null },
    ];

    pintar(soloVideo, 'https://picsum.photos/seed/inm7/800/600');

    expect(
      screen.getByAltText('Piso céntrico con ascensor en Madrid'),
    ).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Tour en vídeo' })).toBeInTheDocument();
    expect(document.querySelector('video')).toHaveAttribute(
      'src',
      '/media/inmuebles/7/tour.mp4',
    );
    // Sin título no hay figcaption.
    expect(document.querySelector('figcaption')).toBeNull();
  });
});
