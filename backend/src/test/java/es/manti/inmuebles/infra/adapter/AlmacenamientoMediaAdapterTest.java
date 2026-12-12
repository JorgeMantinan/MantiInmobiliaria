package es.manti.inmuebles.infra.adapter;

import es.manti.inmuebles.application.MediaProperties;
import es.manti.inmuebles.domain.AlmacenamientoMediaException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Escritura real de los archivos de la galería (issue #18): crea la subcarpeta
 * {@code inmuebles/<id>} on demand, devuelve SIEMPRE la ruta pública
 * {@code /media/...} (que no deriva del directorio configurado) y convierte
 * cualquier fallo de E/S en {@link AlmacenamientoMediaException} (500 claro).
 */
class AlmacenamientoMediaAdapterTest {

    @TempDir
    Path directorio;

    @Test
    void guardar_creaLaCarpetaDelInmuebleYDevuelveLaRutaPublica() throws IOException {
        AlmacenamientoMediaAdapter adapter =
                new AlmacenamientoMediaAdapter(new MediaProperties(directorio.toString(), 512));
        byte[] contenido = "png-falso".getBytes(StandardCharsets.UTF_8);

        String ruta = adapter.guardar(7L, "carga-1-2.png", new ByteArrayInputStream(contenido));

        assertThat(ruta).isEqualTo("/media/inmuebles/7/carga-1-2.png");
        Path destino = directorio.resolve("inmuebles").resolve("7").resolve("carga-1-2.png");
        assertThat(destino).exists();
        assertThat(Files.readAllBytes(destino)).isEqualTo(contenido);
    }

    @Test
    void guardar_sobrescribeElArchivoSiYaExiste() throws IOException {
        AlmacenamientoMediaAdapter adapter =
                new AlmacenamientoMediaAdapter(new MediaProperties(directorio.toString(), 512));
        Files.createDirectories(directorio.resolve("inmuebles").resolve("7"));
        Files.writeString(directorio.resolve("inmuebles").resolve("7").resolve("carga-1-2.png"),
                "contenido-viejo");

        adapter.guardar(7L, "carga-1-2.png", new ByteArrayInputStream("nuevo".getBytes()));

        assertThat(directorio.resolve("inmuebles").resolve("7").resolve("carga-1-2.png"))
                .hasContent("nuevo");
    }

    @Test
    void guardar_siElDirectorioNoSePuedeCrear_lanzaAlmacenamientoNoDisponible() throws IOException {
        // Un ARCHIVO llamado "inmuebles" bloquea createDirectories → E/S → 500.
        Files.writeString(directorio.resolve("inmuebles"), "bloqueado");
        AlmacenamientoMediaAdapter adapter =
                new AlmacenamientoMediaAdapter(new MediaProperties(directorio.toString(), 512));

        assertThatThrownBy(() -> adapter.guardar(7L, "carga-1-2.png",
                new ByteArrayInputStream(new byte[]{1})))
                .isInstanceOf(AlmacenamientoMediaException.class)
                .hasMessageContaining("manti.media.directorio");
    }

    @Test
    void existe_soloDentroDelDirectorioYConElFicheroReal() throws IOException {
        AlmacenamientoMediaAdapter adapter =
                new AlmacenamientoMediaAdapter(new MediaProperties(directorio.toString(), 512));
        adapter.guardar(7L, "carga-1.png", new ByteArrayInputStream(new byte[]{1}));

        assertThat(adapter.existe("/media/inmuebles/7/carga-1.png")).isTrue();
        assertThat(adapter.existe("/media/inmuebles/7/no-existe.png")).isFalse();
        assertThat(adapter.existe("/media/inmuebles/8/carga-1.png")).isFalse();
        // Rutas ajenas al directorio de medios nunca cuentan como existentes.
        assertThat(adapter.existe("https://ejemplo.com/foto.png")).isFalse();
        assertThat(adapter.existe("/otra/cosa.png")).isFalse();
        // Traversal: normalizada se sale del directorio → null → false.
        assertThat(adapter.existe("/media/../secreto.txt")).isFalse();
    }

    @Test
    void eliminar_borraSoloElFicheroIndicado() throws IOException {
        AlmacenamientoMediaAdapter adapter =
                new AlmacenamientoMediaAdapter(new MediaProperties(directorio.toString(), 512));
        adapter.guardar(7L, "carga-1.png", new ByteArrayInputStream(new byte[]{1}));
        adapter.guardar(7L, "carga-2.png", new ByteArrayInputStream(new byte[]{2}));

        adapter.eliminar("/media/inmuebles/7/carga-1.png");

        assertThat(adapter.existe("/media/inmuebles/7/carga-1.png")).isFalse();
        assertThat(adapter.existe("/media/inmuebles/7/carga-2.png")).isTrue();
        // Rutas fuera del directorio: no hace nada (best-effort, sin error).
        adapter.eliminar("https://ejemplo.com/foto.png");
        adapter.eliminar(null);
    }
}
