import { describe, expect, it } from 'vitest';
import { serializarJsonLd, urlAbsoluta } from '@/lib/seo';
import {
  construirItemList,
  construirListingFicha,
  descripcionFicha,
  descripcionListado,
  imagenesInmueble,
  MARCA,
  tituloFicha,
  tituloListado,
} from '@/features/inmuebles/seo';
import type { InmuebleDetalle, InmuebleResumen } from '@/features/inmuebles/types';

const URL_FICHA = 'http://localhost:3000/inmuebles/7';

const DETALLE: InmuebleDetalle = {
  id: 7,
  titulo: 'Piso céntrico con ascensor',
  descripcion: 'Luminoso piso reformado.\nSegunda planta con ascensor.',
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
  imagenUrl: '/media/inmuebles/7/portada.jpg',
  destacado: true,
  createdAt: '2026-01-01T10:00:00Z',
  updatedAt: '2026-01-02T10:00:00Z',
  media: [
    { id: 1, tipo: 'FOTO', ruta: '/media/inmuebles/7/salon.jpg', orden: 1, titulo: 'Salón' },
    { id: 2, tipo: 'VIDEO', ruta: '/media/inmuebles/7/tour.mp4', orden: 2, titulo: null },
  ],
};

function resumen(id: number, titulo: string): InmuebleResumen {
  return {
    id,
    titulo,
    precio: 200000,
    tipo: 'PISO',
    estado: 'VENTA',
    superficieM2: 96,
    habitaciones: 3,
    banios: 1,
    municipio: 'Madrid',
    provincia: 'Madrid',
    imagenUrl: null,
    destacado: false,
    totalFotos: 3,
    lat: 40.4168,
    lng: -3.7038,
    createdAt: '2026-01-01T10:00:00Z',
  };
}

/** El grafo tiene que ser JSON serializable y parseable tal cual se embebe. */
function grafoParseado(datos: object): Record<string, unknown> {
  return JSON.parse(serializarJsonLd(datos)) as Record<string, unknown>;
}

describe('construirListingFicha', () => {
  it('montaElGrafoRealEstateListingConOfertaViviendaYUbicacion', () => {
    const grafo = grafoParseado(construirListingFicha(DETALLE, URL_FICHA));

    expect(grafo['@context']).toBe('https://schema.org');
    expect(grafo['@type']).toBe('RealEstateListing');
    expect(grafo.url).toBe(URL_FICHA);
    expect(grafo.name).toBe(DETALLE.titulo);
    expect(grafo.description).toBe(DETALLE.descripcion);
    expect(grafo.datePosted).toBe(DETALLE.createdAt);

    const oferta = grafo.offers as Record<string, unknown>;
    expect(oferta['@type']).toBe('Offer');
    expect(oferta.price).toBe(245000);
    expect(oferta.priceCurrency).toBe('EUR');

    const vivienda = grafo.about as Record<string, unknown>;
    expect(vivienda['@type']).toBe('Apartment');
    expect((vivienda.floorSize as Record<string, unknown>).value).toBe(96);
    expect(vivienda.numberOfRooms).toBe(3);
    expect(vivienda.numberOfBathroomsTotal).toBe(1);

    const direccion = vivienda.address as Record<string, unknown>;
    expect(direccion['@type']).toBe('PostalAddress');
    expect(direccion.streetAddress).toBe('Calle Mayor 1, 3º B');
    expect(direccion.postalCode).toBe('28013');

    const geo = vivienda.geo as Record<string, unknown>;
    expect(geo['@type']).toBe('GeoCoordinates');
    expect(geo.latitude).toBe(40.4168);
  });

  it('usaSoloLaGaleriaDeFotosEnUrlAbsoluta', () => {
    const grafo = grafoParseado(construirListingFicha(DETALLE, URL_FICHA));

    expect(grafo.image).toEqual([urlAbsoluta('/media/inmuebles/7/salon.jpg')]);
  });

  it('sinDatosOpcionales_noInventaCamposNulos', () => {
    const minimo: InmuebleDetalle = {
      ...DETALLE,
      descripcion: null,
      superficieM2: null,
      habitaciones: null,
      banios: null,
      codigoPostal: null,
      imagenUrl: null,
      media: [],
    };
    const grafo = grafoParseado(construirListingFicha(minimo, URL_FICHA));

    expect(grafo).not.toHaveProperty('description');
    expect(grafo).not.toHaveProperty('image');
    const vivienda = grafo.about as Record<string, unknown>;
    expect(vivienda).not.toHaveProperty('floorSize');
    expect(vivienda).not.toHaveProperty('numberOfRooms');
    expect(vivienda).not.toHaveProperty('numberOfBathroomsTotal');
    expect((vivienda.address as Record<string, unknown>)).not.toHaveProperty('postalCode');
  });

  it('mapeaElTipoDelBackendAlTipoSchemaOrg', () => {
    const casa = grafoParseado(construirListingFicha({ ...DETALLE, tipo: 'CASA' }, URL_FICHA));
    const local = grafoParseado(construirListingFicha({ ...DETALLE, tipo: 'LOCAL' }, URL_FICHA));

    expect((casa.about as Record<string, unknown>)['@type']).toBe('House');
    // Local/terreno no son viviendas: `Place` en vez de forzar `Residence`.
    expect((local.about as Record<string, unknown>)['@type']).toBe('Place');
  });
});

describe('imagenesInmueble', () => {
  it('caeaALaPortadaCuandoLaGaleriaEstaVacia', () => {
    const sinGaleria = imagenesInmueble({ ...DETALLE, media: [] });

    expect(sinGaleria).toEqual([urlAbsoluta('/media/inmuebles/7/portada.jpg')]);
  });

  it('devuelveVacioCuandoNoHayNingunaFoto', () => {
    expect(imagenesInmueble({ ...DETALLE, media: [], imagenUrl: null })).toEqual([]);
  });
});

describe('construirItemList', () => {
  it('posicionaYEnlazaCadaInmuebleDeLaPrimeraPagina', () => {
    const resumenes = [resumen(1, 'Piso en Chamberí'), resumen(2, 'Casa en Colmenar')];
    const grafo = grafoParseado(construirItemList(resumenes, 'http://localhost:3000/inmuebles'));

    expect(grafo['@type']).toBe('ItemList');
    expect(grafo.numberOfItems).toBe(2);
    const elementos = grafo.itemListElement as Record<string, unknown>[];
    expect(elementos).toHaveLength(2);
    expect(elementos[0]).toEqual({
      '@type': 'ListItem',
      position: 1,
      url: urlAbsoluta('/inmuebles/1'),
      name: 'Piso en Chamberí',
    });
    expect(elementos[1].position).toBe(2);
    expect(elementos[1].url).toBe(urlAbsoluta('/inmuebles/2'));
  });
});

describe('tituloListado', () => {
  it('sinFiltros_usaElTituloBase', () => {
    expect(tituloListado({})).toBe('Inmuebles en venta y alquiler');
  });

  it('describeTipoEstadoMunicipioYPrecio', () => {
    const titulo = tituloListado({
      tipo: 'PISO',
      estado: 'VENTA',
      municipio: 'Madrid',
      precioMax: '200000',
      habitacionesMin: '3',
    });

    expect(titulo).toBe('Pisos en venta en Madrid hasta 200.000\u00a0€ desde 3 habitaciones');
  });

  it('describeUnRangoDePrecios', () => {
    // `formatoPrecio` (Intl es-ES) usa espacio inseparable antes del € y no
    // agrupa los millares de cuatro cifras: 1500 sale "1500".
    expect(tituloListado({ precioMin: '800', precioMax: '1500' })).toBe(
      'Viviendas entre 800\u00a0€ e 1500\u00a0€',
    );
    expect(tituloListado({ precioMin: '800' })).toBe('Viviendas desde 800\u00a0€');
  });

  it('losParametrosQueNoSonFiltros_noCambianElTitulo', () => {
    expect(tituloListado({ sort: 'precio_asc' })).toBe('Inmuebles en venta y alquiler');
  });

  it('incluyeElFiltroDestacadoConElAdjetivoConcordado', () => {
    expect(tituloListado({ destacado: true })).toBe('Viviendas destacadas');
    expect(tituloListado({ destacado: false })).toBe('Viviendas');
    expect(tituloListado({ tipo: 'PISO', destacado: true })).toBe('Pisos destacados');
    expect(tituloListado({ tipo: 'CASA', destacado: true })).toBe('Casas destacadas');
    expect(descripcionListado({ destacado: true })).toContain('Viviendas destacadas');
  });
});

describe('descripcionListado', () => {
  it('sinFiltros_usaLaDescripcionBase', () => {
    expect(descripcionListado({})).toContain('Busca pisos, casas, áticos y locales');
  });

  it('conFiltrosResumeLaBusqueda', () => {
    const descripcion = descripcionListado({ estado: 'ALQUILER', municipio: 'Getafe' });

    expect(descripcion).toContain('Viviendas en alquiler en Getafe');
    expect(descripcion).toContain('compara fotos, precio, superficie');
  });
});

describe('tituloFicha y descripcionFicha', () => {
  it('elTituloLlevaLaMarca', () => {
    expect(tituloFicha(DETALLE)).toBe(`Piso céntrico con ascensor | ${MARCA}`);
  });

  it('usaLaDescripcionRealComprimiendoLosSaltosDeLinea', () => {
    expect(descripcionFicha(DETALLE)).toBe(
      'Luminoso piso reformado. Segunda planta con ascensor.',
    );
  });

  it('recortaEnFronteraDePalabraSinPasarseDe160', () => {
    const larga = `${'palabra '.repeat(40)}final`;
    const descripcion = descripcionFicha({ ...DETALLE, descripcion: larga });

    expect(descripcion.length).toBeLessThanOrEqual(160);
    expect(descripcion.endsWith('…')).toBe(true);
    expect(descripcion.startsWith('palabra')).toBe(true);
  });

  it('sinDescripcionResumenConLosDatosDelAnuncio', () => {
    const descripcion = descripcionFicha({
      ...DETALLE,
      descripcion: null,
      tipo: 'CASA',
      estado: 'ALQUILER',
      municipio: 'Getafe',
      superficieM2: 120,
      habitaciones: 4,
    });

    expect(descripcion).toBe(
      'Casa de alquiler en Getafe, 120 m², 4 habitaciones. Fotos, dirección y mapa en la ficha.',
    );
  });
});
