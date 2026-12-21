package es.manti.inmuebles.application;

import es.manti.inmuebles.domain.AlmacenamientoMediaException;
import es.manti.inmuebles.domain.AlmacenamientoMediaPort;
import es.manti.inmuebles.domain.EstadoInmueble;
import es.manti.inmuebles.domain.Inmueble;
import es.manti.inmuebles.domain.InmuebleDatos;
import es.manti.inmuebles.domain.InmuebleMedia;
import es.manti.inmuebles.domain.InmuebleMediaNoEncontradaException;
import es.manti.inmuebles.domain.InmuebleMediaRepository;
import es.manti.inmuebles.domain.InmuebleNoEncontradoException;
import es.manti.inmuebles.domain.InmuebleRepository;
import es.manti.inmuebles.domain.MediaDemasiadoGrandeException;
import es.manti.inmuebles.domain.ParametroInvalidoException;
import es.manti.inmuebles.domain.TipoInmueble;
import es.manti.inmuebles.domain.TipoMedia;
import es.manti.inmuebles.domain.TopeMediaAlcanzadoException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unitario del servicio de la galería (issue #18): prefijo {@code /media/},
 * orden por defecto {@code max + 1}, tope de tamaño, extensiones admitidas y
 * nombre generado que NUNCA usa el del cliente.
 */
@ExtendWith(MockitoExtension.class)
class GestionMediaServiceTest {

    private static final long INMUEBLE_ID = 1L;
    private static final long MEDIA_ID = 9L;
    private static final long MAXIMO_BYTES = 512L * 1024 * 1024;

    @Mock
    private InmuebleRepository inmuebles;

    @Mock
    private InmuebleMediaRepository media;

    @Mock
    private AlmacenamientoMediaPort almacenamiento;

    private GestionMediaService service;

    @BeforeEach
    void setUp() {
        service = new GestionMediaService(inmuebles, media, almacenamiento,
                new MediaProperties("target/media-test", MAXIMO_BYTES));
    }

    // ------------------------------------------------------------------
    // Alta por ruta
    // ------------------------------------------------------------------

    @Test
    void crear_conRutaQueNoEmpiezaPorMedia_lanzaParametroInvalido() {
        inmuebleVigente();

        assertThatThrownBy(() -> service.crear(INMUEBLE_ID, TipoMedia.FOTO,
                "https://ejemplo.com/foto.jpg", null, null))
                .isInstanceOfSatisfying(ParametroInvalidoException.class,
                        e -> assertThat(e.parametro()).isEqualTo("ruta"));
        verify(media, never()).guardar(any());
    }

    @Test
    void crear_enInmuebleInexistente_lanzaNoEncontradoSinTocarLaGaleria() {
        when(inmuebles.porIdIncluyendoEliminados(INMUEBLE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.crear(INMUEBLE_ID, TipoMedia.FOTO,
                "/media/inmuebles/1/01.webp", null, null))
                .isInstanceOf(InmuebleNoEncontradoException.class);
        verify(media, never()).guardar(any());
    }

    @Test
    void crear_sinOrden_usaElSiguienteDeLaMaxima() {
        inmuebleVigente();
        archivoEnDisco();
        when(media.maximoOrden(INMUEBLE_ID)).thenReturn((short) 5);
        when(media.guardar(any(InmuebleMedia.class))).thenAnswer(inv -> inv.getArgument(0));

        InmuebleMedia creada = service.crear(INMUEBLE_ID, TipoMedia.FOTO,
                "/media/inmuebles/1/06.webp", null, "Salón");

        assertThat(creada.getOrden()).isEqualTo((short) 6);
        assertThat(creada.getTitulo()).isEqualTo("Salón");
        assertThat(creada.getRuta()).isEqualTo("/media/inmuebles/1/06.webp");
    }

    @Test
    void crear_galeriaVacia_elPrimerOrdenEsUno() {
        inmuebleVigente();
        archivoEnDisco();
        when(media.maximoOrden(INMUEBLE_ID)).thenReturn((short) 0);
        when(media.guardar(any(InmuebleMedia.class))).thenAnswer(inv -> inv.getArgument(0));

        InmuebleMedia creada = service.crear(INMUEBLE_ID, TipoMedia.FOTO,
                "/media/inmuebles/1/01.webp", null, null);

        assertThat(creada.getOrden()).isEqualTo((short) 1);
    }

    /** El alta por ruta exige que el fichero YA esté en el directorio de medios. */
    @Test
    void crear_conRutaSinArchivoEnDisco_lanzaParametroInvalidoSinGuardar() {
        inmuebleVigente();
        when(almacenamiento.existe("/media/inmuebles/1/01.webp")).thenReturn(false);

        assertThatThrownBy(() -> service.crear(INMUEBLE_ID, TipoMedia.FOTO,
                "/media/inmuebles/1/01.webp", null, null))
                .isInstanceOfSatisfying(ParametroInvalidoException.class,
                        e -> assertThat(e.parametro()).isEqualTo("ruta"));
        verify(media, never()).guardar(any());
    }

    // ------------------------------------------------------------------
    // Techo de filas por galería (review PR #125)
    // ------------------------------------------------------------------

    @Test
    void crear_conLaGaleriaEnElTope_lanzaTopeAlcanzadoSinGuardar() {
        inmuebleVigente();
        archivoEnDisco();
        when(media.contarPorInmueble(List.of(INMUEBLE_ID)))
                .thenReturn(Map.of(INMUEBLE_ID, GestionMediaService.MAX_POR_INMUEBLE));

        assertThatThrownBy(() -> service.crear(INMUEBLE_ID, TipoMedia.FOTO,
                "/media/inmuebles/1/101.webp", null, null))
                .isInstanceOfSatisfying(TopeMediaAlcanzadoException.class,
                        e -> assertThat(e.getMessage())
                                .contains(String.valueOf(GestionMediaService.MAX_POR_INMUEBLE)));
        verify(media, never()).guardar(any());
    }

    @Test
    void crear_unPorDebajoDelTope_sePermite() {
        inmuebleVigente();
        archivoEnDisco();
        when(media.contarPorInmueble(List.of(INMUEBLE_ID)))
                .thenReturn(Map.of(INMUEBLE_ID, GestionMediaService.MAX_POR_INMUEBLE - 1));
        when(media.maximoOrden(INMUEBLE_ID)).thenReturn((short) 99);
        when(media.guardar(any(InmuebleMedia.class))).thenAnswer(inv -> inv.getArgument(0));

        InmuebleMedia creada = service.crear(INMUEBLE_ID, TipoMedia.FOTO,
                "/media/inmuebles/1/100.webp", null, null);

        assertThat(creada.getOrden()).isEqualTo((short) 100);
    }

    @Test
    void subir_conLaGaleriaEnElTope_noEscribeElArchivo() {
        inmuebleVigente();
        when(media.contarPorInmueble(List.of(INMUEBLE_ID)))
                .thenReturn(Map.of(INMUEBLE_ID, GestionMediaService.MAX_POR_INMUEBLE));
        MultipartFile archivo = mock(MultipartFile.class);
        when(archivo.isEmpty()).thenReturn(false);
        when(archivo.getSize()).thenReturn(100L);
        when(archivo.getOriginalFilename()).thenReturn("foto.png");

        assertThatThrownBy(() -> service.subir(INMUEBLE_ID, archivo, null, null))
                .isInstanceOf(TopeMediaAlcanzadoException.class);
        verify(almacenamiento, never()).guardar(anyLong(), anyString(), any());
    }

    /**
     * Si el INSERT posterior a escribir el archivo choca con la UNIQUE
     * {@code (inmueble_id, orden)}, el fichero recién creado se retira del
     * directorio y la excepción se re-lanza (409 del advice): no queda ningún
     * huérfano en disco (review PR #125).
     */
    @Test
    void subir_conOrdenDuplicado_borraElArchivoYRelanzaElConflicto() throws IOException {
        inmuebleVigente();
        MultipartFile archivo = mock(MultipartFile.class);
        when(archivo.isEmpty()).thenReturn(false);
        when(archivo.getSize()).thenReturn(100L);
        when(archivo.getOriginalFilename()).thenReturn("foto.png");
        when(archivo.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));
        when(almacenamiento.guardar(eq(INMUEBLE_ID), anyString(), any()))
                .thenReturn("/media/inmuebles/1/carga.png");
        when(media.guardar(any(InmuebleMedia.class)))
                .thenThrow(new DataIntegrityViolationException("uq_inmueble_media_orden"));

        assertThatThrownBy(() -> service.subir(INMUEBLE_ID, archivo, null, (short) 1))
                .isInstanceOf(DataIntegrityViolationException.class);

        verify(almacenamiento).eliminar("/media/inmuebles/1/carga.png");
    }

    /** El título lo aporta el cliente: para el LOG se neutralizan CR/LF/tab. */
    @Test
    void tituloSeguro_quitaLosSaltosDeLinea() {
        assertThat(GestionMediaService.tituloSeguro("Fachada\r\nX-Log: inyectado\tfin"))
                .doesNotContain("\r", "\n", "\t");
        assertThat(GestionMediaService.tituloSeguro(null)).isNull();
    }

    // ------------------------------------------------------------------
    // PATCH parcial y borrado
    // ------------------------------------------------------------------

    @Test
    void actualizar_mediaDeOtroInmueble_lanzaNoEncontrada() {
        inmuebleVigente();
        when(media.porInmuebleYId(INMUEBLE_ID, MEDIA_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.actualizar(INMUEBLE_ID, MEDIA_ID, (short) 2, "Nuevo"))
                .isInstanceOf(InmuebleMediaNoEncontradaException.class);
        verify(media, never()).guardar(any());
    }

    @Test
    void actualizar_soloTocaLosCamposEnviados() {
        inmuebleVigente();
        InmuebleMedia existente = InmuebleMedia.nuevo(INMUEBLE_ID, TipoMedia.FOTO,
                "/media/inmuebles/1/01.webp", (short) 2, "Viejo");
        when(media.porInmuebleYId(INMUEBLE_ID, MEDIA_ID)).thenReturn(Optional.of(existente));
        when(media.guardar(existente)).thenReturn(existente);

        InmuebleMedia guardada = service.actualizar(INMUEBLE_ID, MEDIA_ID, (short) 5, null);

        assertThat(guardada.getOrden()).isEqualTo((short) 5);
        assertThat(guardada.getTitulo()).isEqualTo("Viejo");
    }

    @Test
    void eliminar_borraLaFilaDeLaGaleria() {
        inmuebleVigente();
        InmuebleMedia existente = InmuebleMedia.nuevo(INMUEBLE_ID, TipoMedia.FOTO,
                "/media/inmuebles/1/01.webp", (short) 1, null);
        when(media.porInmuebleYId(INMUEBLE_ID, MEDIA_ID)).thenReturn(Optional.of(existente));

        service.eliminar(INMUEBLE_ID, MEDIA_ID);

        verify(media).eliminar(existente);
    }

    // ------------------------------------------------------------------
    // Upload
    // ------------------------------------------------------------------

    @Test
    void subir_archivoVacio_lanzaParametroInvalido() {
        inmuebleVigente();
        MultipartFile vacio = mock(MultipartFile.class);
        when(vacio.isEmpty()).thenReturn(true);

        assertThatThrownBy(() -> service.subir(INMUEBLE_ID, vacio, null, null))
                .isInstanceOfSatisfying(ParametroInvalidoException.class,
                        e -> assertThat(e.parametro()).isEqualTo("file"));
        verify(almacenamiento, never()).guardar(anyLong(), anyString(), any());
    }

    @Test
    void subir_archivoSobreElLimite_lanza413SinEscribirNada() {
        inmuebleVigente();
        MultipartFile gigante = mock(MultipartFile.class);
        when(gigante.isEmpty()).thenReturn(false);
        when(gigante.getSize()).thenReturn(MAXIMO_BYTES + 1);

        assertThatThrownBy(() -> service.subir(INMUEBLE_ID, gigante, null, null))
                .isInstanceOf(MediaDemasiadoGrandeException.class)
                .hasMessageContaining("512 MB");
        verify(almacenamiento, never()).guardar(anyLong(), anyString(), any());
    }

    @Test
    void subir_extensionNoAdmitida_lanzaParametroInvalidoSinEscribirNada() {
        inmuebleVigente();
        MultipartFile ejecutable = mock(MultipartFile.class);
        when(ejecutable.isEmpty()).thenReturn(false);
        when(ejecutable.getSize()).thenReturn(100L);
        when(ejecutable.getOriginalFilename()).thenReturn("instalador.exe");

        assertThatThrownBy(() -> service.subir(INMUEBLE_ID, ejecutable, null, null))
                .isInstanceOfSatisfying(ParametroInvalidoException.class,
                        e -> assertThat(e.parametro()).isEqualTo("file"));
        verify(almacenamiento, never()).guardar(anyLong(), anyString(), any());
    }

    @Test
    void subir_nombreGeneradoNoUsaElDelCliente() throws IOException {
        inmuebleVigente();
        MultipartFile archivo = mock(MultipartFile.class);
        when(archivo.isEmpty()).thenReturn(false);
        when(archivo.getSize()).thenReturn(100L);
        when(archivo.getOriginalFilename()).thenReturn("../../etc/passwd.png");
        when(archivo.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));
        when(almacenamiento.guardar(eq(INMUEBLE_ID), anyString(), any()))
                .thenReturn("/media/inmuebles/1/carga.png");
        when(media.guardar(any(InmuebleMedia.class))).thenAnswer(inv -> inv.getArgument(0));

        InmuebleMedia creada = service.subir(INMUEBLE_ID, archivo, null, null);

        ArgumentCaptor<String> nombre = ArgumentCaptor.forClass(String.class);
        verify(almacenamiento).guardar(eq(INMUEBLE_ID), nombre.capture(), any());
        assertThat(nombre.getValue())
                .matches("carga-[0-9]+-[0-9]+\\.png")
                .doesNotContain("passwd", "..", "/");
        assertThat(creada.getRuta()).isEqualTo("/media/inmuebles/1/carga.png");
        assertThat(creada.getTipo()).isEqualTo(TipoMedia.FOTO);
    }

    @Test
    void subir_video_mp4_seClasificaComoVideo() throws IOException {
        inmuebleVigente();
        MultipartFile video = mock(MultipartFile.class);
        when(video.isEmpty()).thenReturn(false);
        when(video.getSize()).thenReturn(100L);
        when(video.getOriginalFilename()).thenReturn("TOUR.WEBM");
        when(video.getInputStream()).thenReturn(new ByteArrayInputStream(new byte[]{1}));
        when(almacenamiento.guardar(eq(INMUEBLE_ID), anyString(), any()))
                .thenReturn("/media/inmuebles/1/carga.webm");
        when(media.guardar(any(InmuebleMedia.class))).thenAnswer(inv -> inv.getArgument(0));

        InmuebleMedia creada = service.subir(INMUEBLE_ID, video, "Tour", (short) 4);

        assertThat(creada.getTipo()).isEqualTo(TipoMedia.VIDEO);
        assertThat(creada.getOrden()).isEqualTo((short) 4);
        assertThat(creada.getTitulo()).isEqualTo("Tour");
    }

    @Test
    void subir_siElStreamFalla_lanzaAlmacenamientoNoDisponible() throws IOException {
        inmuebleVigente();
        MultipartFile roto = mock(MultipartFile.class);
        when(roto.isEmpty()).thenReturn(false);
        when(roto.getSize()).thenReturn(100L);
        when(roto.getOriginalFilename()).thenReturn("foto.png");
        when(roto.getInputStream()).thenThrow(new IOException("closed"));

        assertThatThrownBy(() -> service.subir(INMUEBLE_ID, roto, null, null))
                .isInstanceOf(AlmacenamientoMediaException.class);
        verify(media, never()).guardar(any());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void inmuebleVigente() {
        Inmueble inmueble = Inmueble.nuevo(new InmuebleDatos(
                "Piso", "Descripcion", new BigDecimal("200000"), 90,
                (short) 3, (short) 1, TipoInmueble.PISO, EstadoInmueble.VENTA,
                "Calle 1", "28001", "Madrid", "Madrid", 40.4, -3.7,
                "https://picsum.photos/seed/it/800/600", false));
        when(inmuebles.porIdIncluyendoEliminados(INMUEBLE_ID)).thenReturn(Optional.of(inmueble));
    }

    /** El alta por ruta sólo acepta ficheros que YA están en el directorio. */
    private void archivoEnDisco() {
        when(almacenamiento.existe(anyString())).thenReturn(true);
    }
}
