package es.manti.shared.log;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #45 — máscara de textos identificativos en logs: el valor completo
 * nunca llega al aviso, pero queda un prefijo para diagnosticar.
 */
class PiiTest {

    @Test
    void mascararTexto_conTextoLargo_dejaDosCaracteresYOcultaElResto() {
        assertThat(Pii.mascararTexto("Alcalá de Henares")).isEqualTo("Al***");
        assertThat(Pii.mascararTexto("Talavera")).isEqualTo("Ta***");
    }

    @Test
    void mascararTexto_conEspaciosAlRededor_recortaAntesDeEnmascarar() {
        assertThat(Pii.mascararTexto("  Getafe  ")).isEqualTo("Ge***");
    }

    @Test
    void mascararTexto_conElMinimoExacto_todaviaDejaPrefijo() {
        // 6 caracteres: pasa el mínimo y quedan 4 ocultos
        assertThat(Pii.mascararTexto("Getafe")).isEqualTo("Ge***");
    }

    @Test
    void mascararTexto_entradasSinSuficienteTexto_quedanAsteriscos() {
        // Por debajo de MINIMO_LARGO (6) el prefijo dejaría el texto adivinable
        assertThat(Pii.mascararTexto(null)).isEqualTo("***");
        assertThat(Pii.mascararTexto("   ")).isEqualTo("***");
        assertThat(Pii.mascararTexto("It")).isEqualTo("***");
        assertThat(Pii.mascararTexto("Abc")).isEqualTo("***");
        assertThat(Pii.mascararTexto("Abcd")).isEqualTo("***");
        assertThat(Pii.mascararTexto("Abcde")).isEqualTo("***");
    }

    @Test
    void mascararTexto_conEmojiAlInicio_conservaElParDeSurrogate() {
        String emoji = "🏠";
        assertThat(Pii.mascararTexto(emoji + "Vigo y alrededores con texto"))
                .isEqualTo(emoji + "***");
    }

    @Test
    void mascararTexto_conEmojiDentroDelPrefijo_descartaLaMidadSuelta() {
        // El segundo char es la mitad ALTA del emoji: si se incluyera, el log
        // llevaría un surrogate roto (mitad de emoji) en lugar del prefijo.
        assertThat(Pii.mascararTexto("a🏠resto del texto largo")).isEqualTo("a***");
    }
}
