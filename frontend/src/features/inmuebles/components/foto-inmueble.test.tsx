import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { esRutaFotoSegura, FotoInmueble } from '@/features/inmuebles/components/foto-inmueble';

describe('esRutaFotoSegura', () => {
  it('acepta_rutas_raiz_media_del_mismo_origen_y_https', () => {
    expect(esRutaFotoSegura('/media/inmuebles/7/01.webp')).toBe(true);
    expect(esRutaFotoSegura('https://picsum.photos/seed/inm7/800/600')).toBe(true);
    expect(esRutaFotoSegura('HTTPS://EJEMPLO.COM/A.JPG')).toBe(true);
  });

  it.each([
    'javascript:alert(1)',
    '//evil.com/foto.jpg',
    'http://evil.com/foto.jpg',
    'data:image/png;base64,AAAA',
    '/otra-ruta/foto.jpg',
    'media/inmuebles/7/01.webp',
    null,
  ])('rechaza_la_ruta_insegura_%s', (ruta) => {
    expect(esRutaFotoSegura(ruta)).toBe(false);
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
    expect(screen.queryByRole('img', { name: 'Salón' }).querySelector('img')).toBeNull();
  });
});
