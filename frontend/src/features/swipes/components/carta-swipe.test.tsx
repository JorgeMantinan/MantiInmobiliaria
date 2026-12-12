import type { ReactNode } from 'react';
import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { CartaSwipe } from '@/features/swipes/components/carta-swipe';
import type { InmuebleResumen } from '@/features/inmuebles/types';

vi.mock('next/link', () => ({
  default: ({ href, children }: { href: string; children: ReactNode }) => (
    <a href={href}>{children}</a>
  ),
}));

const INMUEBLE: InmuebleResumen = {
  id: 7,
  titulo: 'Piso céntrico con ascensor',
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
  destacado: false,
  lat: 40.4168,
  lng: -3.7038,
  createdAt: '2026-01-01T10:00:00Z',
};

function pintar(totalFotos: number) {
  return render(
    <CartaSwipe inmueble={{ ...INMUEBLE, totalFotos }} esSuperior onDecidir={vi.fn()} />,
  );
}

describe('CartaSwipe — badge de fotos', () => {
  it('muestra_el_badge_en_plural', () => {
    pintar(12);

    expect(screen.getByText('12 fotos')).toBeInTheDocument();
  });

  it('con_una_sola_foto_usa_el_singular_y_nunca_1_fotos', () => {
    pintar(1);

    expect(screen.getByText('1 foto')).toBeInTheDocument();
    expect(screen.queryByText('1 fotos')).not.toBeInTheDocument();
  });

  it('con_totalFotos_cero_no_muestra_el_badge', () => {
    pintar(0);

    expect(screen.queryByText('0 fotos')).not.toBeInTheDocument();
    expect(screen.queryByText('0 foto')).not.toBeInTheDocument();
  });
});
