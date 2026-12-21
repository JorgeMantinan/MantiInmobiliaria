package es.manti.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/**
 * Unitarios del sufijo por worktree (MANTI_TEST_DB_SUFFIX). Sin red ni BD:
 * sólo normalizacion de nombres y reescritura de la URL JDBC.
 */
class TestDatabaseNombresTest {

    @Test
    void sufijoDe_sinPropiedad_devuelveVacio() {
        assertThat(TestDatabaseNombres.sufijoDe(new MockEnvironment())).isEmpty();
        assertThat(TestDatabaseNombres.sufijoDe(null)).isEmpty();
    }

    @Test
    void sufijoDe_leeLaPropiedadDelRelaxedBinding() {
        MockEnvironment env = new MockEnvironment()
                .withProperty(TestDatabaseNombres.SUFIJO_PROPIEDAD, "-wt1");
        assertThat(TestDatabaseNombres.sufijoDe(env)).isEqualTo("_wt1");
    }

    @Test
    void normalizar_convierteGuionesYMayusculasASnakeCase() {
        assertThat(TestDatabaseNombres.normalizar("-wt1")).isEqualTo("_wt1");
        assertThat(TestDatabaseNombres.normalizar("-wt-x")).isEqualTo("_wt_x");
        assertThat(TestDatabaseNombres.normalizar("WT1")).isEqualTo("_wt1");
        assertThat(TestDatabaseNombres.normalizar("wt1")).isEqualTo("_wt1");
    }

    @Test
    void normalizar_valoresVaciosONulos_dejanLaBaseClasica() {
        assertThat(TestDatabaseNombres.normalizar(null)).isEmpty();
        assertThat(TestDatabaseNombres.normalizar("")).isEmpty();
        assertThat(TestDatabaseNombres.normalizar("   ")).isEmpty();
        assertThat(TestDatabaseNombres.baseEsperada("")).isEqualTo("manti_test");
    }

    @Test
    void normalizar_basuraSQL_resultaEnIdentificadorInocuo() {
        String normalizado = TestDatabaseNombres.normalizar("'; DROP DATABASE manti; --");
        assertThat(normalizado).matches("[a-z_][a-z0-9_]*");
        assertThat(TestDatabaseNombres.baseEsperada(normalizado)).matches("[a-z_][a-z0-9_]*");
    }

    @Test
    void aplicarSufijo_respetaElLimiteDe63BytesDePostgres() {
        String sufijoLargo = "_" + "a".repeat(100);
        String base = TestDatabaseNombres.aplicarSufijo("manti_test", sufijoLargo);
        assertThat(base).hasSize(63).startsWith("manti_test");
    }

    @Test
    void aplicarSufijoEnUrl_preservaHostPuertoYOpciones() {
        assertThat(TestDatabaseNombres.aplicarSufijoEnUrl(
                        "jdbc:postgresql://localhost:5433/manti_test", "_wt1"))
                .isEqualTo("jdbc:postgresql://localhost:5433/manti_test_wt1");
        assertThat(TestDatabaseNombres.aplicarSufijoEnUrl(
                        "jdbc:postgresql://localhost:5433/manti_test?ssl=false", "_wt1"))
                .isEqualTo("jdbc:postgresql://localhost:5433/manti_test_wt1?ssl=false");
    }

    @Test
    void aplicarSufijoEnUrl_sufijoVacio_dejaLaUrlIgual() {
        String url = "jdbc:postgresql://localhost:5433/manti_test";
        assertThat(TestDatabaseNombres.aplicarSufijoEnUrl(url, "")).isEqualTo(url);
        assertThat(TestDatabaseNombres.aplicarSufijoEnUrl(url, null)).isEqualTo(url);
    }

    @Test
    void baseEsperada_conSufijo_esMantiTestMasElSufijo() {
        assertThat(TestDatabaseNombres.baseEsperada("_wt_x")).isEqualTo("manti_test_wt_x");
    }
}
