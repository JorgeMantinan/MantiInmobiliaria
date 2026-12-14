package es.manti.inmuebles.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Normalización del record en su constructor compacto: es la CLAVE de
 * {@code ConteoInmueblesCache}, así que variantes equivalentes del mismo
 * filtro deben producir el MISMO objeto (revisión PR132, issue #27).
 */
class InmuebleFiltrosTest {

    @Test
    void municipio_seRecortaYSePliegaAMinusculas() {
        assertThat(municipio("Gijón")).isEqualTo("gijón");
        assertThat(municipio("  GIJÓN  ")).isEqualTo("gijón");
        assertThat(municipio("\t gijón \n")).isEqualTo("gijón");
        // Locale.ROOT: nada de reglas turcas (I mayúscula → punto)
        assertThat(municipio("ISTANBUL")).isEqualTo("istanbul");
    }

    @Test
    void municipio_enBlancoONulo_seVuelveSinFiltrar() {
        assertThat(municipio(null)).isNull();
        assertThat(municipio("")).isNull();
        assertThat(municipio("   ")).isNull();
    }

    @Test
    void municipio_lasVariantesDelMismoFiltro_compartenClaveDeCache() {
        assertThat(filtros("Gijón")).isEqualTo(filtros("  gijón "));
        assertThat(filtros("Gijón").hashCode()).isEqualTo(filtros("GIJÓN").hashCode());
        // Filtros distintos siguen siendo claves distintas
        assertThat(filtros("Gijón")).isNotEqualTo(filtros("Oviedo"));
    }

    @Test
    void precios_distintaEscala_compartenClaveDeCache() {
        InmuebleFiltros entero = new InmuebleFiltros(null, null, null,
                new BigDecimal("100000"), null, null, null);
        InmuebleFiltros conDecimales = new InmuebleFiltros(null, null, null,
                new BigDecimal("100000.00"), null, null, null);

        assertThat(entero).isEqualTo(conDecimales);
        assertThat(entero.municipio()).isNull();
    }

    private static String municipio(String valor) {
        return new InmuebleFiltros(null, null, valor, null, null, null, null).municipio();
    }

    private static InmuebleFiltros filtros(String valor) {
        return new InmuebleFiltros(null, null, valor, null, null, null, null);
    }
}
