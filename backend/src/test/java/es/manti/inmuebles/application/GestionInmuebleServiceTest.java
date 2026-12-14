package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleDatos;
import es.manti.inmuebles.domain.InmuebleMediaRepository;
import es.manti.inmuebles.domain.InmuebleRepository;
import es.manti.inmuebles.domain.TipoInmueble;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unitario del servicio de backoffice (issue #27): toda escritura de inmuebles
 * invalida la caché de conteos del listado público tras el commit. El listado
 * admin (issues #21 y #79) acota página/tamaño y delega en el puerto.
 */
@ExtendWith(MockitoExtension.class)
class GestionInmuebleServiceTest {

    @Mock
    private InmuebleRepository repository;

    @Mock
    private InmuebleMediaRepository media;

    @Mock
    private ConteoInmueblesCache conteoCache;

    private GestionInmuebleService service;

    @BeforeEach
    void setUp() {
        service = new GestionInmuebleService(repository, media, conteoCache);
    }

    @Test
    void crear_invalidaElCacheDeConteos() {
        when(repository.guardar(any(Inmueble.class))).thenAnswer(inv -> inv.getArgument(0));

        service.crear(datos());

        verify(conteoCache).invalidarTrasCommit();
    }

    @Test
    void actualizar_invalidaElCacheDeConteos() {
        Inmueble existente = Inmueble.nuevo(datos());
        when(repository.porIdIncluyendoEliminados(1L)).thenReturn(Optional.of(existente));
        when(repository.guardar(existente)).thenReturn(existente);

        service.actualizar(1L, datos());

        verify(conteoCache).invalidarTrasCommit();
    }

    @Test
    void eliminar_invalidaElCacheDeConteos() {
        Inmueble existente = Inmueble.nuevo(datos());
        when(repository.porIdIncluyendoEliminados(1L)).thenReturn(Optional.of(existente));
        when(repository.guardar(existente)).thenReturn(existente);

        service.eliminar(1L);

        verify(conteoCache).invalidarTrasCommit();
    }

    /** Issues #21/#79: el listado admin acota página >= 0 y tamaño a 1..100. */
    @Test
    void listar_acotaPaginaYTamanoAntesDeDelegar() {
        when(repository.listarAdmin(any(), anyBoolean(), anyInt(), anyInt())).thenReturn(List.of());
        when(repository.contarAdmin(any(), anyBoolean())).thenReturn(0L);

        ListadoAdminInmuebles listado = service.listar(
                new ListadoAdminCommand(null, "Madrid", null, true, -3, 9999));

        assertThat(listado.pagina()).isZero();
        assertThat(listado.totalElements()).isZero();
        assertThat(listado.totalPaginas()).isZero();
        verify(repository).listarAdmin(any(), eq(true), eq(0), eq(100));
        verify(repository).contarAdmin(any(), eq(true));
        // Página vacía: ni una query de galería de más.
        verify(media, never()).contarPorInmueble(any());
    }

    private static InmuebleDatos datos() {
        return new InmuebleDatos("Piso de prueba", "Descripción", new BigDecimal("200000"),
                90, (short) 3, (short) 1, TipoInmueble.PISO, EstadoInmueble.VENTA,
                "Calle Mayor 1", "28013", "Madrid", "Madrid", 40.4, -3.7,
                "https://picsum.photos/seed/it/800/600", false);
    }
}
