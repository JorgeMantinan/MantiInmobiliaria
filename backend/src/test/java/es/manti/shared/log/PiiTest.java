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
    void mascararTexto_entradasSinSuficienteTexto_quedanAsteriscos() {
        // Con menos de 4 caracteres el prefijo dejaría todo (o casi todo) a la vista
        assertThat(Pii.mascararTexto(null)).isEqualTo("***");
        assertThat(Pii.mascararTexto("   ")).isEqualTo("***");
        assertThat(Pii.mascararTexto("It")).isEqualTo("***");
        assertThat(Pii.mascararTexto("Abc")).isEqualTo("***");
    }
}
