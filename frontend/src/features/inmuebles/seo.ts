/**
 * SEO del portal: textos de metadata y datos JSON-LD (schema.org) del
 * listado y de la ficha. Sólo funciones puras, sin fetch: las usan los
 * server components (`generateMetadata` y el `<JsonLd>` de la página).
 */
import { urlAbsoluta } from "@/lib/seo";
import { ETIQUETAS_TIPO, formatoPrecio } from "./formato";
import type { FiltrosInmuebles, InmuebleDetalle, InmuebleResumen, TipoInmueble } from "./types";

/** Nodo JSON-LD: mapa libre de claves schema.org. */
export type NodoLd = Readonly<Record<string, unknown>>;

/** Nombre de marca usado en `<title>` y Open Graph. */
export const MARCA = "MantiInmobiliaria";

const PLURALES_TIPO: Readonly<Record<TipoInmueble, string>> = {
  PISO: "Pisos",
  CASA: "Casas",
  ATICO: "Áticos",
  DUPLEX: "Dúplex",
  ESTUDIO: "Estudios",
  LOCAL: "Locales",
  TERRENO: "Terrenos",
};

/**
 * Los mismos plurales con "destacado" ya concordado en género y número, para
 * `?destacado=true` ("Viviendas destacadas", "Casas destacadas", …).
 */
const PLURALES_DESTACADOS: Readonly<Record<TipoInmueble, string>> = {
  PISO: "Pisos destacados",
  CASA: "Casas destacadas",
  ATICO: "Áticos destacados",
  DUPLEX: "Dúplex destacados",
  ESTUDIO: "Estudios destacados",
  LOCAL: "Locales destacados",
  TERRENO: "Terrenos destacados",
};

/** Sujeto del título/descripción: el tipo y, si procede, el filtro `destacado`. */
function sujetoListado(filtros: FiltrosInmuebles): string {
  if (filtros.tipo !== undefined) {
    return filtros.destacado === true
      ? PLURALES_DESTACADOS[filtros.tipo]
      : PLURALES_TIPO[filtros.tipo];
  }
  return filtros.destacado === true ? "Viviendas destacadas" : "Viviendas";
}

/** Título/descripción por defecto del listado (sin filtros). */
export const TITULO_LISTADO_BASE = "Inmuebles en venta y alquiler";
export const DESCRIPCION_LISTADO_BASE =
  "Busca pisos, casas, áticos y locales en venta y alquiler con filtros por estado, tipo, municipio, precio y habitaciones; cada anuncio incluye fotos, dirección y mapa.";

/** Descripción genérica cuando la API no está disponible (fallback de la ficha). */
export const DESCRIPCION_GENERICA =
  "Detalles, características, fotos y ubicación en el mapa de este inmueble.";

/**
 * `tipo` del backend → `@type` schema.org de la vivienda. No hay equivalente
 * exacto para local/terreno (no son viviendas): se usa `Place`, correcto pero
 * genérico, en vez de forzar `Residence`.
 */
function tipoResidencia(tipo: TipoInmueble): "Apartment" | "House" | "Place" {
  switch (tipo) {
    case "PISO":
    case "ATICO":
    case "DUPLEX":
    case "ESTUDIO":
      return "Apartment";
    case "CASA":
      return "House";
    default:
      return "Place";
  }
}

/** Galería en URLs absolutas; si no hay fotos, la portada `imagenUrl`. */
export function imagenesInmueble(inmueble: InmuebleDetalle): readonly string[] {
  const galeria = (inmueble.media ?? [])
    .filter((media) => media.tipo === "FOTO")
    .map((media) => urlAbsoluta(media.ruta));
  if (galeria.length > 0) {
    return galeria;
  }
  return inmueble.imagenUrl !== null ? [urlAbsoluta(inmueble.imagenUrl)] : [];
}

/**
 * `RealEstateListing` de la ficha: oferta con precio en EUR y `about` con la
 * vivienda (dirección, geo y características), el grafo que entienden los
 * buscadores de inmuebles.
 */
export function construirListingFicha(inmueble: InmuebleDetalle, url: string): NodoLd {
  const imagenes = imagenesInmueble(inmueble);
  const direccion: NodoLd = {
    "@type": "PostalAddress",
    streetAddress: inmueble.direccion,
    addressLocality: inmueble.municipio,
    addressRegion: inmueble.provincia,
    ...(inmueble.codigoPostal !== null ? { postalCode: inmueble.codigoPostal } : {}),
  };
  const vivienda: NodoLd = {
    "@type": tipoResidencia(inmueble.tipo),
    name: inmueble.titulo,
    ...(inmueble.superficieM2 !== null
      ? { floorSize: { "@type": "QuantitativeValue", value: inmueble.superficieM2, unitCode: "MTK" } }
      : {}),
    ...(inmueble.habitaciones !== null ? { numberOfRooms: inmueble.habitaciones } : {}),
    ...(inmueble.banios !== null ? { numberOfBathroomsTotal: inmueble.banios } : {}),
    address: direccion,
    geo: { "@type": "GeoCoordinates", latitude: inmueble.lat, longitude: inmueble.lng },
  };

  return {
    "@context": "https://schema.org",
    "@type": "RealEstateListing",
    "@id": url,
    url,
    name: inmueble.titulo,
    ...(inmueble.descripcion !== null && inmueble.descripcion !== ""
      ? { description: inmueble.descripcion }
      : {}),
    datePosted: inmueble.createdAt,
    ...(imagenes.length > 0 ? { image: imagenes } : {}),
    about: vivienda,
    offers: {
      "@type": "Offer",
      price: inmueble.precio,
      priceCurrency: "EUR",
      url,
      availability: "https://schema.org/InStock",
    },
  };
}

/**
 * `ItemList` del listado: posiciones y enlaces canónicos de la primera
 * página de resultados (lo que el servidor acaba de renderizar).
 */
export function construirItemList(
  resumenes: readonly InmuebleResumen[],
  urlListado: string,
): NodoLd {
  return {
    "@context": "https://schema.org",
    "@type": "ItemList",
    url: urlListado,
    numberOfItems: resumenes.length,
    itemListElement: resumenes.map((resumen, indice) => ({
      "@type": "ListItem",
      position: indice + 1,
      url: urlAbsoluta(`/inmuebles/${resumen.id}`),
      name: resumen.titulo,
    })),
  };
}

/** `true` si la búsqueda traerá algún filtro con significado para el SEO. */
function hayFiltros(filtros: FiltrosInmuebles): boolean {
  return (
    filtros.estado !== undefined ||
    filtros.tipo !== undefined ||
    filtros.municipio !== undefined ||
    filtros.precioMin !== undefined ||
    filtros.precioMax !== undefined ||
    filtros.habitacionesMin !== undefined ||
    filtros.destacado !== undefined
  );
}

/** `hasta 200.000 €`, `desde 800 €` o `entre 800 € e 1.500 €`. */
function rangoPrecioTexto(filtros: FiltrosInmuebles): string | undefined {
  const minimo = filtros.precioMin !== undefined ? Number(filtros.precioMin) : undefined;
  const maximo = filtros.precioMax !== undefined ? Number(filtros.precioMax) : undefined;
  const valido = (valor: number | undefined): valor is number =>
    valor !== undefined && !Number.isNaN(valor);
  if (valido(minimo) && valido(maximo)) {
    return `entre ${formatoPrecio(minimo)} e ${formatoPrecio(maximo)}`;
  }
  if (valido(maximo)) {
    return `hasta ${formatoPrecio(maximo)}`;
  }
  if (valido(minimo)) {
    return `desde ${formatoPrecio(minimo)}`;
  }
  return undefined;
}

/** Título del listado según los filtros de la URL (sin la marca). */
export function tituloListado(filtros: FiltrosInmuebles): string {
  if (!hayFiltros(filtros)) {
    return TITULO_LISTADO_BASE;
  }
  const partes: string[] = [sujetoListado(filtros)];
  if (filtros.estado !== undefined) {
    partes.push(filtros.estado === "VENTA" ? "en venta" : "en alquiler");
  }
  if (filtros.municipio !== undefined) {
    partes.push(`en ${filtros.municipio}`);
  }
  const precio = rangoPrecioTexto(filtros);
  if (precio !== undefined) {
    partes.push(precio);
  }
  if (filtros.habitacionesMin !== undefined) {
    partes.push(`desde ${filtros.habitacionesMin} habitaciones`);
  }
  return partes.join(" ");
}

/** Meta descripción del listado según los filtros de la URL. */
export function descripcionListado(filtros: FiltrosInmuebles): string {
  if (!hayFiltros(filtros)) {
    return DESCRIPCION_LISTADO_BASE;
  }
  return `${tituloListado(filtros)}: compara fotos, precio, superficie y ubicación en el mapa de cada anuncio.`;
}

/** Título del `<title>` de la ficha. */
export function tituloFicha(inmueble: InmuebleDetalle): string {
  return `${inmueble.titulo} | ${MARCA}`;
}

/**
 * Meta descripción de la ficha: primera frase de la descripción real
 * (recortada en frontera de palabra) o, si no la hay, un resumen con los
 * datos duros del anuncio.
 */
export function descripcionFicha(inmueble: InmuebleDetalle): string {
  const base = inmueble.descripcion?.replace(/\s+/g, " ").trim();
  if (base !== undefined && base.length > 0) {
    return recortarEnPalabra(base, 160);
  }
  const partes: string[] = [
    `${ETIQUETAS_TIPO[inmueble.tipo]} de ${inmueble.estado === "VENTA" ? "venta" : "alquiler"} en ${inmueble.municipio}`,
  ];
  if (inmueble.superficieM2 !== null) {
    partes.push(`${inmueble.superficieM2} m²`);
  }
  if (inmueble.habitaciones !== null) {
    partes.push(`${inmueble.habitaciones} habitaciones`);
  }
  return `${partes.join(", ")}. Fotos, dirección y mapa en la ficha.`;
}

/** Recorta a `max` caracteres sin cortar palabras, con puntos suspensivos. */
function recortarEnPalabra(texto: string, max: number): string {
  if (texto.length <= max) {
    return texto;
  }
  const corte = texto.lastIndexOf(" ", max - 1);
  return `${texto.slice(0, corte > 0 ? corte : max - 1).trimEnd()}…`;
}
