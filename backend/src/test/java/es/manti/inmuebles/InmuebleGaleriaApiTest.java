package es.manti.inmuebles;

import com.jayway.jsonpath.JsonPath;
import es.manti.inmuebles.application.ConteoInmueblesCache;
import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleDatos;
import es.manti.inmuebles.domain.InmuebleRepository;
import es.manti.inmuebles.domain.TipoInmueble;
import es.manti.inmuebles.domain.TipoMedia;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Galería multimedia en la API PÚBLICA (issue #18): el detalle devuelve
 * {@code media} ordenado por {@code orden} y el listado pinta
 * {@code totalFotos} con la query agrupada (0 cuando no hay galería).
 * Sin autenticación: el portal es anónimo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InmuebleGaleriaApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InmuebleRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ConteoInmueblesCache conteoCache;

    @AfterEach
    void limpiarFixtures() {
        // El FK es ON DELETE CASCADE: borrar los inmuebles de prueba se lleva
        // por delante sus filas de inmueble_media.
        jdbc.update("DELETE FROM inmuebles WHERE municipio LIKE 'It-%'");
        conteoCache.invalidarTrasCommit();
    }

    // ------------------------------------------------------------------
    // Detalle: media ordenado por `orden`
    // ------------------------------------------------------------------

    @Test
    void detalle_devuelveLaGaleriaOrdenadaPorOrden() throws Exception {
        Inmueble inmueble = crear("It-" + UUID.randomUUID().toString().substring(0, 8));
        // Se insertan DESORDENADAS a propósito: la API debe reordenarlas.
        insertarMedia(inmueble.getId(), TipoMedia.VIDEO, (short) 3, "Tour virtual");
        insertarMedia(inmueble.getId(), TipoMedia.FOTO, (short) 1, "Fachada");
        insertarMedia(inmueble.getId(), TipoMedia.FOTO, (short) 2, "Salón");

        mockMvc.perform(get("/api/v1/inmuebles/" + inmueble.getId()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.media", hasSize(3)))
                .andExpect(jsonPath("$.media[0].id").isNumber())
                .andExpect(jsonPath("$.media[0].orden").value(1))
                .andExpect(jsonPath("$.media[0].tipo").value("FOTO"))
                .andExpect(jsonPath("$.media[0].titulo").value("Fachada"))
                .andExpect(jsonPath("$.media[0].ruta")
                        .value("/media/inmuebles/" + inmueble.getId() + "/1.webp"))
                .andExpect(jsonPath("$.media[1].orden").value(2))
                .andExpect(jsonPath("$.media[1].titulo").value("Salón"))
                .andExpect(jsonPath("$.media[2].orden").value(3))
                .andExpect(jsonPath("$.media[2].tipo").value("VIDEO"));
    }

    @Test
    void detalle_sinGaleria_devuelveListaVacia() throws Exception {
        Inmueble inmueble = crear("It-" + UUID.randomUUID().toString().substring(0, 8));

        mockMvc.perform(get("/api/v1/inmuebles/" + inmueble.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.media").isArray())
                .andExpect(jsonPath("$.media", hasSize(0)));
    }

    // ------------------------------------------------------------------
    // Listado: totalFotos por inmueble (UNA query agrupada, sin N+1)
    // ------------------------------------------------------------------

    @Test
    void listado_incluyeTotalFotosDeCadaInmuebleDeLaPagina() throws Exception {
        String municipio = "It-" + UUID.randomUUID().toString().substring(0, 8);
        Inmueble conGaleria = crear(municipio);
        Inmueble sinGaleria = crear(municipio);
        insertarMedia(conGaleria.getId(), TipoMedia.FOTO, (short) 1, "Fachada");
        insertarMedia(conGaleria.getId(), TipoMedia.FOTO, (short) 2, "Cocina");
        insertarMedia(conGaleria.getId(), TipoMedia.VIDEO, (short) 3, "Tour");

        String cuerpo = mockMvc.perform(get("/api/v1/inmuebles").param("municipio", municipio))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                // El listado NO lleva el array: sólo el detalle (issue #18).
                .andExpect(jsonPath("$.content[0].media").doesNotExist())
                .andExpect(jsonPath("$.content[0].totalFotos").isNumber())
                .andReturn().getResponse().getContentAsString();

        List<Number> ids = JsonPath.read(cuerpo, "$.content[*].id");
        List<Number> totales = JsonPath.read(cuerpo, "$.content[*].totalFotos");
        int posicionConGaleria = indiceDe(ids, conGaleria.getId());
        int posicionSinGaleria = indiceDe(ids, sinGaleria.getId());

        assertThat(posicionConGaleria).isNotNegative();
        assertThat(totales.get(posicionConGaleria).intValue()).isEqualTo(3);
        // Suma bien con 0: sin filas en inmueble_media el campo existe y vale 0.
        assertThat(totales.get(posicionSinGaleria).intValue()).isEqualTo(0);
    }

    private static int indiceDe(List<Number> ids, Long buscado) {
        for (int i = 0; i < ids.size(); i++) {
            if (ids.get(i).longValue() == buscado) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void insertarMedia(Long inmuebleId, TipoMedia tipo, Short orden, String titulo) {
        jdbc.update("""
                INSERT INTO inmueble_media (inmueble_id, tipo, ruta, orden, titulo)
                VALUES (?, ?, ?, ?, ?)
                """, inmuebleId, tipo.name(),
                "/media/inmuebles/" + inmuebleId + "/" + orden + ".webp", orden, titulo);
    }

    private Inmueble crear(String municipio) {
        InmuebleDatos datos = new InmuebleDatos(
                "it-piso galeria", "Descripcion de prueba de la galeria", new BigDecimal("245000"),
                90, (short) 2, (short) 1, TipoInmueble.PISO, EstadoInmueble.VENTA,
                "Calle de prueba 1", "28001", municipio, "Madrid", 40.4, -3.7,
                "https://picsum.photos/seed/it/800/600", false);
        return repository.guardar(Inmueble.nuevo(datos));
    }
}
