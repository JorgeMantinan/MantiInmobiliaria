import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { esRutaFotoSegura, FotoInmueble } from '@/features/inmuebles/components/foto-inmueble';

describe('esRutaFotoSegura', () => {
  it.each([
    '/media/a.jpg',
    '/media//evil.com/a.jpg', // misma origen: sólo cambia la ruta interna
    'https://x/a.jpg',
    'HTTPS://x/a.jpg',
    'https://picsum.photos/seed/inm7/800/600',
  ])('acepta_la_ruta_segura_%s', (ruta) => {
    expect(esRutaFotoSegura(ruta)).toBe(true);
  });

  it.each([
    '\\\\evil.com\\f.jpg',
    ' javascript:alert(1)',
    '\tjavascript:alert(1)',
    'JAVASCRIPT:alert(1)',
    'https:/\\evil.com',
    '\uFEFF//evil.com',
    '/MEDIA/x.jpg',
    '/media',
    'ftp://x',
    'vbscript:alert(1)',
    'javascript:alert(1)',
    '//evil.com/foto.jpg',
    'http://evil.com/foto.jpg',
    'data:image/png;base64,AAAA',
    '/otra-ruta/foto.jpg',
    'media/inmuebles/7/01.webp',
    '',
  ])('rechaza_la_ruta_insegura_%s', (ruta) => {
    expect(esRutaFotoSegura(ruta)).toBe(false);
  });

  it('ante_un_src_no_cadena_devuelve_false_sin_lanzar', () => {
    expect(esRutaFotoSegura(undefined as unknown as string)).toBe(false);
    expect(esRutaFotoSegura(42 as unknown as string)).toBe(false);
    expect(esRutaFotoSegura({} as unknown as string)).toBe(false);
    expect(esRutaFotoSegura(null)).toBe(false);
  });
});

describe('FotoInmueble', () => {
  it('pinta_la_imagen_de_media_con_carga_perezosa_por_defecto', () => {
    render(<FotoInmueble src="/media/inmuebles/7/01.webp" alt="Salón con balcón" />);

    const foto = screen.getByAltText('Salón con balcón');
    expect(foto).toHaveAttribute('src', '/media/inmuebles/7/01.webp');
    expect(foto).toHaveAttribute('loading', 'lazy');
    expect(foto).toHaveAttribute('decoding', 'async');
  });

  it('con_carga_eager_no_marca_lazy', () => {
    render(<FotoInmueble src="/media/inmuebles/7/01.webp" alt="Salón" carga="eager" />);

    expect(screen.getByAltText('Salón')).toHaveAttribute('loading', 'eager');
  });

  it.each([
    'javascript:alert(1)',
    '//evil.com/foto.jpg',
    'http://evil.com/foto.jpg',
    null,
  ])('ante_%s_muestra_el_fallback_sin_imagen', (src) => {
    render(<FotoInmueble src={src} alt="Salón" />);

    expect(screen.getByRole('img', { name: 'Salón' })).toHaveTextContent(
      'Sin imagen disponible',
    );
  });

  it('ante_un_src_no_cadena_no_lanza_y_muestra_el_fallback', () => {
    render(<FotoInmueble src={undefined as unknown as string} alt="Salón" />);

    expect(screen.getByRole('img', { name: 'Salón' })).toHaveTextContent(
      'Sin imagen disponible',
    );
  });
});
