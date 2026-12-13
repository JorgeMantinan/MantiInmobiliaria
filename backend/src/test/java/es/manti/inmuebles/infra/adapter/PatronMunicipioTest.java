package es.manti.inmuebles.infra.adapter;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unitario del patrón LIKE de municipio (issue #20): la sintaxis SQL vive en
 * infra, así que aquí están las pruebas que antes estaban en
 * {@code BusquedaInmuebleServiceTest}.
 */
class PatronMunicipioTest {

    @Test
    void de_ausenteOVacio_devuelveNull() {
        assertThat(PatronMunicipio.de(null)).isNull();
        assertThat(PatronMunicipio.de("   ")).isNull();
    }

    @Test
    void de_conValor_loEnvuelveEnComodinesYRecortaEnMinusculas() {
        // El plegado de mayúsculas se hace en Java: la query usa
        // LOWER(columna) LIKE ? sin LOWER(:p) (bind JAVA_OBJECT→bytea en null).
        assertThat(PatronMunicipio.de("  Madrid "))
                .isEqualTo("%madrid%");
    }

    @Test
    void de_escapaLosComodinesDelLike() {
        // El escape va ANTES del toLowerCase: '!' no se altera al bajar el patrón.
        assertThat(PatronMunicipio.de("100%_A!"))
                .isEqualTo("%100!%!_a!!%");
    }
}
