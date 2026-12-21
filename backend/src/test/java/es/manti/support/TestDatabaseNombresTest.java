package es.manti.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    void normalizar_sufijoMasLargoDe52Chars_seRechazaEnLugarDeTruncar() {
        String largo = "a".repeat(53); // normalizado: "_a..." = 54 > 52
        assertThatThrownBy(() -> TestDatabaseNombres.normalizar(largo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max 52");
        assertThatThrownBy(() -> TestDatabaseNombres.aplicarSufijo("manti_test", "_" + "b".repeat(52)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max 52");
    }

    @Test
    void aplicarSufijo_baseMasSufijoQueSupera63Bytes_seRechaza() {
        // Sufijo valido (<=52) pero base larga: el resultado pasa de 63 bytes.
        assertThatThrownBy(() -> TestDatabaseNombres.aplicarSufijo("b".repeat(60), "_wt1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("63");
        // 52 es el maximo admitido con la base clasica y entra (10 + 52 = 62 <= 63).
        assertThat(TestDatabaseNombres.aplicarSufijo("manti_test", "_" + "a".repeat(51)))
                .hasSize(62);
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
    void aplicarSufijoEnUrl_queryConBarras_noSeCorrompe() {
        // La query lleva su propio '/': hay que partir por '?' ANTES de buscar
        // la ultima '/', o se reescribiria la ruta del certificado.
        assertThat(TestDatabaseNombres.aplicarSufijoEnUrl(
                        "jdbc:postgresql://localhost:5433/manti_test?sslrootcert=/ruta/ca.pem", "_wt1"))
                .isEqualTo("jdbc:postgresql://localhost:5433/manti_test_wt1?sslrootcert=/ruta/ca.pem");
        assertThat(TestDatabaseNombres.aplicarSufijoEnUrl(
                        "jdbc:postgresql://localhost:5433/manti_test?options=-c%20search_path%3D/public", "_wt1"))
                .isEqualTo("jdbc:postgresql://localhost:5433/manti_test_wt1?options=-c%20search_path%3D/public");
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
