import { describe, expect, it } from 'vitest';
import { serializarJsonLd, SITE_URL, urlAbsoluta } from '@/lib/seo';

describe('urlAbsoluta', () => {
  it('prefijaElOrigenDelSitioEnLasRutasRelativas', () => {
    expect(urlAbsoluta('/inmuebles/7')).toBe(`${SITE_URL}/inmuebles/7`);
    expect(urlAbsoluta('media/foto.jpg')).toBe(`${SITE_URL}/media/foto.jpg`);
  });

  it('dejaLasUrlsAbsolutasTalCual', () => {
    expect(urlAbsoluta('https://cdn.example/foto.jpg')).toBe('https://cdn.example/foto.jpg');
    expect(urlAbsoluta('//cdn.example/foto.jpg')).toBe('//cdn.example/foto.jpg');
  });
});

describe('serializarJsonLd', () => {
  it('devuelveJsonParseable', () => {
    const datos = { '@type': 'RealEstateListing', name: 'Piso en Madrid', price: 245000 };
    expect(JSON.parse(serializarJsonLd(datos))).toEqual(datos);
  });

  it('escapaElCierreDeScriptParaQueNadiePuedaRomperLaPagina', () => {
    // Título malicioso (o cualquier texto de la base) con `</script>`:
    // sin escapar, cerraría el bloque JSON-LD y dejaría script suelto en la página.
    const datos = { name: 'Piso </script><script>alert(1)</script>' };
    const serializado = serializarJsonLd(datos);

    expect(serializado).not.toContain('</script>');
    expect(serializado).toContain('\\u003c');
    // El JSON sigue siendo válido: `\\u003c` es una escape legal de Unicode.
    expect(JSON.parse(serializado)).toEqual(datos);
  });

  it('escapaTambienElComentarioHtml', () => {
    const datos = { name: '<!-- roto -->' };
    const serializado = serializarJsonLd(datos);

    expect(serializado).not.toContain('<!--');
    expect(JSON.parse(serializado)).toEqual(datos);
  });
});
