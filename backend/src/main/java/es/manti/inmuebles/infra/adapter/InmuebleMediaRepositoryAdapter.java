package es.manti.inmuebles.infra.adapter;

import es.manti.inmuebles.domain.ConteoMedia;
import es.manti.inmuebles.domain.InmuebleMedia;
import es.manti.inmuebles.domain.InmuebleMediaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Adaptador JPA del puerto {@link InmuebleMediaRepository}: traduce el mapa de
 * recuentos ({@code GROUP BY}) a {@code id → total} y delega el resto en
 * {@link InmuebleMediaJpaRepository}.
 */
@Repository
@RequiredArgsConstructor
public class InmuebleMediaRepositoryAdapter implements InmuebleMediaRepository {

    private final InmuebleMediaJpaRepository jpaRepository;

    @Override
    public List<InmuebleMedia> listarPorInmueble(Long inmuebleId) {
        return jpaRepository.findByInmuebleIdOrderByOrdenAsc(inmuebleId);
    }

    @Override
    public Optional<InmuebleMedia> porInmuebleYId(Long inmuebleId, Long mediaId) {
        return jpaRepository.findByInmuebleIdAndId(inmuebleId, mediaId);
    }

    @Override
    public InmuebleMedia guardar(InmuebleMedia media) {
        return jpaRepository.save(media);
    }

    @Override
    public void eliminar(InmuebleMedia media) {
        jpaRepository.delete(media);
    }

    @Override
    public Short maximoOrden(Long inmuebleId) {
        Short maximo = jpaRepository.maximoOrden(inmuebleId);
        // Galería vacía: el servicio calcula max + 1 = 1.
        return maximo == null ? 0 : maximo;
    }

    @Override
    public Map<Long, Integer> contarPorInmueble(List<Long> inmuebleIds) {
        Map<Long, Integer> recuentos = new HashMap<>();
        for (ConteoMedia fila : jpaRepository.contarPorInmueble(inmuebleIds)) {
            recuentos.put(fila.inmuebleId(), Math.toIntExact(fila.total()));
        }
        return recuentos;
    }
}
