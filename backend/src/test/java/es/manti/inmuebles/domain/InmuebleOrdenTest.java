package es.manti.inmuebles.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Interpretación del query param {@code sort} del listado público (issue #19). */
class InmuebleOrdenTest {

    @Test
    void desdeParametro_ausente_devuelveOrdenPorDefecto() {
        assertThat(InmuebleOrden.desdeParametro(null)).isEqualTo(InmuebleOrden.CREADO_DESC);
        assertThat(InmuebleOrden.desdeParametro("  ")).isEqualTo(InmuebleOrden.CREADO_DESC);
    }

    @Test
    void desdeParametro_formatoCampoComaDireccion_devuelveSuOrden() {
        assertThat(InmuebleOrden.desdeParametro("precio,asc")).isEqualTo(InmuebleOrden.PRECIO_ASC);
        assertThat(InmuebleOrden.desdeParametro("precio,desc")).isEqualTo(InmuebleOrden.PRECIO_DESC);
        assertThat(InmuebleOrden.desdeParametro("createdAt,asc")).isEqualTo(InmuebleOrden.CREADO_ASC);
        assertThat(InmuebleOrden.desdeParametro("createdAt,desc")).isEqualTo(InmuebleOrden.CREADO_DESC);
    }

    @Test
    void desdeParametro_conEspaciosAlrededor_delimitaLosValores() {
        assertThat(InmuebleOrden.desdeParametro(" precio , desc ")).isEqualTo(InmuebleOrden.PRECIO_DESC);
    }

    @Test
    void desdeParametro_valorDesconocido_lanzaParametroInvalido() {
        assertThatThrownBy(() -> InmuebleOrden.desdeParametro("fecha"))
                .isInstanceOf(ParametroInvalidoException.class)
                .hasMessageContaining("precio,asc");
    }

    @Test
    void desdeParametro_valoresLegadosDeV130_seSiguenAdmitiendo() {
        // v1.3.0 ya está cortado en master: los valores antiguos siguen
        // respondiendo como alias deprecados (retirada en v1.4.0, issue #19).
        assertThat(InmuebleOrden.desdeParametro("precio_asc")).isEqualTo(InmuebleOrden.PRECIO_ASC);
        assertThat(InmuebleOrden.desdeParametro("precio_desc")).isEqualTo(InmuebleOrden.PRECIO_DESC);
    }

    @Test
    void desdeParametro_formatoLegadoConDireccionDesconocida_lanzaParametroInvalido() {
        // El alias deprecado sólo cubre precio_asc/precio_desc: el resto del
        // formato viejo (campo_direccion) sigue siendo 400.
        assertThatThrownBy(() -> InmuebleOrden.desdeParametro("fecha_asc"))
                .isInstanceOf(ParametroInvalidoException.class)
                .hasMessageContaining("campo,direccion");
    }

    @Test
    void desdeParametro_direccionNoAdmitida_lanzaParametroInvalido() {
        assertThatThrownBy(() -> InmuebleOrden.desdeParametro("precio,up"))
                .isInstanceOf(ParametroInvalidoException.class);
        assertThatThrownBy(() -> InmuebleOrden.desdeParametro("precio"))
                .isInstanceOf(ParametroInvalidoException.class);
    }

    @Test
    void porPrecio_soloLosOrdenesDePrecio() {
        assertThat(InmuebleOrden.PRECIO_ASC.porPrecio()).isTrue();
        assertThat(InmuebleOrden.PRECIO_DESC.porPrecio()).isTrue();
        assertThat(InmuebleOrden.CREADO_DESC.porPrecio()).isFalse();
        assertThat(InmuebleOrden.CREADO_ASC.porPrecio()).isFalse();
    }
}
