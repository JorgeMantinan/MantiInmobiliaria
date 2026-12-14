package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleCursor;
import es.manti.inmuebles.domain.InmuebleDatos;
import es.manti.inmuebles.domain.InmuebleMedia;
import es.manti.inmuebles.domain.InmuebleMediaRepository;
import es.manti.inmuebles.domain.InmuebleNoEncontradoException;
import es.manti.inmuebles.domain.InmuebleOrden;
import es.manti.inmuebles.domain.InmuebleRepository;
import es.manti.inmuebles.domain.InmuebleResumen;
import es.manti.inmuebles.domain.ParametroInvalidoException;
import es.manti.inmuebles.domain.TipoInmueble;
import es.manti.inmuebles.domain.TipoMedia;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unitario del servicio de búsqueda: validación de rangos, paginación por
 *  cursor y delegación del total a la caché de conteos (issue #27). El patrón
 *  LIKE de municipio se prueba en {@code PatronMunicipioTest} (infra, issue #20). */
@ExtendWith(MockitoExtension.class)
class BusquedaInmuebleServiceTest {

    @Mock
    private InmuebleRepository repository;

    @Mock
    private InmuebleMediaRepository media;

    @Mock
    private ConteoInmueblesCache conteoCache;

    private BusquedaInmuebleService service;

    @BeforeEach
    void setUp() {
        service = new BusquedaInmuebleService(repository, media, conteoCache);
    }

    // ------------------------------------------------------------------
    // Validación de rangos (H3): 400 con errors:[{field, message}]
    // ------------------------------------------------------------------

    @Test
    void validarRangos_precioMinMayorQuePrecioMax_lanzaParametroInvalido() {
        assertThatThrownBy(() -> BusquedaInmuebleService.validarRangos(
                comando(new BigDecimal("500000"), new BigDecimal("100000"), null)))
                .isInstanceOf(ParametroInvalidoException.class)
                .hasMessageContaining("precioMin");

        assertThat(buscarCampo(new BigDecimal("500000"), new BigDecimal("100000"), null))
                .isEqualTo("precioMin");
    }

    @Test
    void validarRangos_precioNegativo_lanzaParametroInvalido() {
        assertThat(buscarCampo(new BigDecimal("-1"), null, null)).isEqualTo("precioMin");
        assertThat(buscarCampo(null, new BigDecimal("-0.01"), null)).isEqualTo("precioMax");
    }

    @Test
    void validarRangos_habitacionesNegativas_lanzaParametroInvalido() {
        assertThat(buscarCampo(null, null, (short) -1)).isEqualTo("habitacionesMin");
    }

    @Test
    void validarRangos_rangoValido_noLanza() {
        assertThatCode(() -> BusquedaInmuebleService.validarRangos(
                comando(new BigDecimal("100000"), new BigDecimal("500000"), (short) 0)))
                .doesNotThrowAnyException();
        assertThatCode(() -> BusquedaInmuebleService.validarRangos(
                comando(null, null, null))).doesNotThrowAnyException();
    }

    private static String buscarCampo(BigDecimal min, BigDecimal max, Short habitaciones) {
        try {
            BusquedaInmuebleService.validarRangos(comando(min, max, habitaciones));
            return null;
        } catch (ParametroInvalidoException e) {
            return e.parametro();
        }
    }

    // ------------------------------------------------------------------
    // totalElements vía caché de conteos (issue #27)
    // ------------------------------------------------------------------

    @Test
    void listar_primeraPagina_elTotalLoAportaLaCache() {
        InmuebleResumen fila = resumen(1L);
        when(repository.listar(any(), any(), isNull(), anyInt())).thenReturn(List.of(fila));
        when(conteoCache.contar(any())).thenReturn(42L);

        ListadoInmuebles resultado = service.listar(comando(null, null, null, null));

        assertThat(resultado.totalElements()).isEqualTo(42L);
        // Issue #19: la primera página es la 0 y totalPages = ceil(42 / 20).
        assertThat(resultado.pagina()).isZero();
        assertThat(resultado.totalPaginas()).isEqualTo(3L);
        assertThat(resultado.contenido()).containsExactly(fila);
        verify(conteoCache).contar(any());
        // El puerto ya no cuenta: sólo la caché (que internamente sí lo haría
        // en un miss) decide cuándo tocar la base de datos.
        verify(repository, never()).contar(any());
    }

    @Test
    void listar_conCursor_noPagaNiCacheaElConteo() {
        InmuebleResumen fila = resumen(1L);
        when(repository.listar(any(), any(), any(InmuebleCursor.class), anyInt()))
                .thenReturn(List.of(fila));
        String cursor = new InmuebleCursor(InmuebleOrden.CREADO_DESC,
                Instant.parse("2026-01-01T00:00:00Z"), null, 1L, 2).codificar();

        ListadoInmuebles resultado = service.listar(comando(null, null, null, cursor));

        assertThat(resultado.totalElements()).isNull();
        // La página la aporta el cursor y los totales sólo viajan en la primera.
        assertThat(resultado.pagina()).isEqualTo(2);
        assertThat(resultado.totalPaginas()).isNull();
        verify(conteoCache, never()).contar(any());
    }

    @Test
    void listar_conCursorSiguiente_codificaLaPaginaSiguiente() {
        List<InmuebleResumen> filas = new java.util.ArrayList<>();
        for (long id = 1; id <= 21; id++) {
            filas.add(resumen(id));
        }
        when(repository.listar(any(), any(), isNull(), anyInt())).thenReturn(filas);

        ListadoInmuebles resultado = service.listar(comando(null, null, null, null));

        assertThat(resultado.cursorSiguiente()).isNotBlank();
        InmuebleCursor siguiente = InmuebleCursor.decodificar(
                resultado.cursorSiguiente(), InmuebleOrden.CREADO_DESC);
        assertThat(siguiente.pagina()).isEqualTo(1);
    }

    // ------------------------------------------------------------------
    // Galería (issue #18): recuento agrupado por página y detalle con media
    // ------------------------------------------------------------------

    @Test
    void listar_pintaTotalFotosDesdeElRecuentoAgrupado() {
        InmuebleResumen fila = resumen(1L);
        when(repository.listar(any(), any(), isNull(), anyInt())).thenReturn(List.of(fila));
        // UNA query agrupada por página: el mapa sólo trae los ids con galería.
        when(media.contarPorInmueble(List.of(1L))).thenReturn(Map.of(1L, 7));

        ListadoInmuebles resultado = service.listar(comando(null, null, null, null));

        assertThat(resultado.fotos()).containsEntry(1L, 7).doesNotContainKey(2L);
        verify(media).contarPorInmueble(List.of(1L));
    }

    @Test
    void listar_paginaVacia_noPideRecuentoDeGaleria() {
        when(repository.listar(any(), any(), isNull(), anyInt())).thenReturn(List.of());

        ListadoInmuebles resultado = service.listar(comando(null, null, null, null));

        assertThat(resultado.fotos()).isEmpty();
        verify(media, never()).contarPorInmueble(any());
    }

    @Test
    void detalle_devuelveElAnuncioYSuGaleria() {
        Inmueble inmueble = Inmueble.nuevo(datos());
        InmuebleMedia foto = InmuebleMedia.nuevo(inmueble.getId(), TipoMedia.FOTO,
                "/media/inmuebles/1/01.webp", (short) 1, "Fachada");
        when(repository.porId(1L)).thenReturn(Optional.of(inmueble));
        when(media.listarPorInmueble(1L)).thenReturn(List.of(foto));

        DetalleInmueble detalle = service.detalle(1L);

        assertThat(detalle.inmueble()).isSameAs(inmueble);
        assertThat(detalle.media()).containsExactly(foto);
    }

    @Test
    void detalle_inexistente_lanzaNoEncontrado() {
        when(repository.porId(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.detalle(99L))
                .isInstanceOf(InmuebleNoEncontradoException.class);
        verify(media, never()).listarPorInmueble(any());
    }

    private static InmuebleDatos datos() {
        return new InmuebleDatos("Piso", "Descripcion", new BigDecimal("200000"), 90,
                (short) 3, (short) 1, TipoInmueble.PISO, EstadoInmueble.VENTA,
                "Calle 1", "28001", "Madrid", "Madrid", 40.4, -3.7,
                "https://picsum.photos/seed/it/800/600", false);
    }

    private static InmuebleResumen resumen(long id) {
        return new InmuebleResumen(id, "Piso " + id, new BigDecimal("200000"),
                TipoInmueble.PISO, EstadoInmueble.VENTA, 90, (short) 3, (short) 1,
                "Madrid", "Madrid", null, false, 40.4, -3.7,
                Instant.parse("2026-01-01T00:00:00Z"));
    }

    private static BusquedaInmueblesCommand comando(BigDecimal min, BigDecimal max,
                                                    Short habitaciones, String cursor) {
        return new BusquedaInmueblesCommand(null, null, null, min, max, habitaciones,
                null, null, cursor, 20);
    }

    private static BusquedaInmueblesCommand comando(BigDecimal min, BigDecimal max, Short habitaciones) {
        return new BusquedaInmueblesCommand(null, null, null, min, max, habitaciones,
                null, null, null, 20);
    }
}
