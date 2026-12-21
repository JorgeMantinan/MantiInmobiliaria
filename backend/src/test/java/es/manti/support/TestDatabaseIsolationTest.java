package es.manti.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Verificacion de control del issue #28: la suite debe correr SIEMPRE contra
 * la BD dedicada de tests (rol propio incluido) y jamas contra la BD dev
 * manti (manti_dev). Si alguien rompe el datasource del perfil test,
 * este test falla en el primer assert.
 *
 * <p>Con MANTI_TEST_DB_SUFFIX activo la base esperada es
 * {@code manti_test} + sufijo (p. ej. manti_test_wt1); sin la variable, la
 * clasica {@code manti_test} exacta, igual que siempre y que en CI.
 */
@SpringBootTest
@ActiveProfiles("test")
class TestDatabaseIsolationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Environment entorno;

    @Test
    void datasource_conectaALaBaseDedicadaDeTests_yNuncaALaBdDev() throws SQLException {
        String sufijo = TestDatabaseNombres.sufijoDe(entorno);
        String esperada = TestDatabaseNombres.baseEsperada(sufijo);

        try (Connection conn = dataSource.getConnection()) {
            assertThat(conn.getCatalog()).isEqualTo(esperada);
        }

        String baseActual = jdbc.queryForObject("SELECT current_database()", String.class);
        String usuarioActual = jdbc.queryForObject("SELECT current_user", String.class);

        assertThat(baseActual).isEqualTo(esperada);
        assertThat(baseActual).isNotEqualTo("manti");
        assertThat(baseActual).isNotEqualTo("manti_dev");
        assertThat(usuarioActual).isEqualTo(TestDatabaseNombres.ROL_DEFECTO);

        if (dataSource instanceof HikariDataSource hikari) {
            assertThat(hikari.getJdbcUrl())
                    .contains("/" + esperada)
                    .doesNotContain("/manti_dev");
        }
    }

    @Test
    void flyway_migroElEsquemaDeTestDesdeCero() {
        // V1..V11 en el momento de escribir este test; el limite inferior evita
        // falsos positivos si en el futuro se borra una migracion.
        Integer migraciones = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true", Integer.class);
        assertThat(migraciones).isGreaterThanOrEqualTo(11);
    }
}
