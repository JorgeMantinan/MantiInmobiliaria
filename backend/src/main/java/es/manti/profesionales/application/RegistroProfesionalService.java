package es.manti.profesionales.application;

import es.manti.profesionales.domain.Gremio;
import es.manti.profesionales.domain.Profesional;
import es.manti.profesionales.domain.ProfesionalRepository;
import es.manti.shared.notificaciones.Emails;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Registro PÚBLICO de profesionales: crea la fila en estado
 * {@code PENDIENTE} y la notificación llega cuando un ADMIN la active.
 *
 * <p><b>Anti-enumeración (issue #46).</b> Un email ya dado de alta NO es un
 * error: el alta se omite y el caso de uso termina normal, de modo que el
 * controller responde el MISMO 202 exista o no la cuenta y el endpoint deja
 * de ser un oráculo de emails de profesionales (antes devolvía 409). La
 * validación de gremios ocurre ANTES de mirar el email para que un 400
 * tampoco dependa de si el email ya estaba registrado.</p>
 *
 * <p>SIN {@code @Transactional} en el método: la comprobación de duplicado y
 * el INSERT van en transacciones separadas (patrón de {@code AuthService})
 * para que una carrera entre ambas pueda capturarse FUERA de la transacción
 * y responder exactamente lo mismo que un duplicado visto — la constraint
 * {@code uq_profesionales_email} sólo se tolera si es ÉSA la que choca.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RegistroProfesionalService {

    /** Constraint UNIQUE del email (migración V4). */
    static final String CONSTRAINT_EMAIL = "uq_profesionales_email";

    private final ProfesionalRepository profesionales;
    private final GremioService gremios;
    private final TransactionTemplate transaccion;

    /**
     * Alta de un profesional (anónimo, con rate limit por IP). Responde de la
     * MISMA forma si el email ya estaba registrado o si gana la carrera otra
     * petición: nunca distingue "existe" de "no existe".
     */
    public void registrar(RegistroProfesionalCommand comando) {
        List<Gremio> pedidos = gremios.resolver(comando.gremios());
        if (profesionales.existeEmail(comando.email())) {
            log.debug("Registro de profesional repetido: alta omitida ({})",
                    Emails.mascarar(comando.email()));
            return;
        }
        try {
            transaccion.executeWithoutResult(estado -> {
                Profesional creado = profesionales.guardar(Profesional.nuevo(
                        comando.nombre(), comando.email(), comando.telefono(),
                        comando.municipio(), pedidos));
                log.info("Profesional {} registrado como PENDIENTE", creado.getId());
            });
        } catch (DataIntegrityViolationException carrera) {
            if (!esEmailDuplicado(carrera)) {
                throw carrera;
            }
            // Otra petición ganó la ventana existsEmail/INSERT: mismo
            // resultado que el duplicado normal, sin 409 distinguible.
            log.debug("Registro de profesional en carrera con alta existente ({})",
                    Emails.mascarar(comando.email()));
        }
    }

    /** ¿El choque fue la UNIQUE del email (y no otra constraint)? */
    private static boolean esEmailDuplicado(DataIntegrityViolationException carrera) {
        for (Throwable causa = carrera; causa != null; causa = causa.getCause()) {
            String mensaje = causa.getMessage();
            if (mensaje != null && mensaje.contains(CONSTRAINT_EMAIL)) {
                return true;
            }
        }
        return false;
    }
}
