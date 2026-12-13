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

import java.sql.SQLException;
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
 * y responder exactamente lo mismo que un duplicado visto. Sólo se tolera el
 * choque de la UNIQUE del email (por nombre de constraint o por SQLSTATE
 * 23505); cualquier otra violación se propaga.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RegistroProfesionalService {

    /**
     * Constraint UNIQUE del email (migración V4) y SQLSTATE de
     * {@code unique_violation} (clase 23 de PostgreSQL).
     *
     * <p>El alta se ejecuta con {@code GenerationType.IDENTITY} + el
     * {@code saveAndFlush} del adaptador, o sea DENTRO del callback de
     * {@link TransactionTemplate}, así que el choque de la carrera llega al
     * {@code catch} de {@link #registrar}. Si el identificador pasara a
     * SEQUENCE y el INSERT se difiriera al commit de una transacción EXTERNA
     * al caso de uso, el choque saltaría fuera de ese catch y volvería a
     * mapearse como 409 genérico de integridad en el advice global.</p>
     */
    static final String CONSTRAINT_EMAIL = "uq_profesionales_email";

    /** SQLSTATE {@code unique_violation}: idéntico venga de donde venga. */
    static final String SQLSTATE_DUPLICADO = "23505";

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
                // Otra constraint (CHECK, FK...): NO es un duplicado, se
                // propaga y el advice global responde 409 genérico de
                // integridad — nunca el 409 de "email ya registrado".
                throw carrera;
            }
            // Otra petición ganó la ventana existsEmail/INSERT: mismo
            // resultado que el duplicado normal, sin 409 distinguible.
            log.debug("Registro de profesional en carrera con alta existente ({})",
                    Emails.mascarar(comando.email()));
        }
    }

    /**
     * ¿El choque fue la UNIQUE del email (y no otra constraint)? Por el
     * nombre de la constraint O por el SQLSTATE 23505 recorriendo la cadena
     * de causas: el código de clase es estable aunque cambie el nombre.
     */
    private static boolean esEmailDuplicado(DataIntegrityViolationException carrera) {
        for (Throwable causa = carrera; causa != null; causa = causa.getCause()) {
            String mensaje = causa.getMessage();
            if (mensaje != null && mensaje.contains(CONSTRAINT_EMAIL)) {
                return true;
            }
            if (causa instanceof SQLException sql && SQLSTATE_DUPLICADO.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
