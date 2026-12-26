package es.manti.support;

import java.util.List;
import java.util.Map;

import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.MergedContextConfiguration;

/**
 * Registra (via META-INF/spring.factories, issue #28) un ContextCustomizer
 * para TODOS los contextos @SpringBootTest, sin tocar las ~30 clases de test
 * existentes. Boot adapta cada customizer a un ApplicationContextInitializer:
 * se ejecuta despues de cargar application-test.yml y ANTES de crear el
 * DataSource, que es el momento en que {@link TestDatabaseBootstrap} puede
 * asegurar la BD de tests.
 *
 * <p>Aislamiento por worktree: si la entorno declara
 * {@code MANTI_TEST_DB_SUFFIX} (propiedad {@code manti.test.db.suffix}), se
 * reescribe {@code spring.datasource.url} con la base {@code manti_test} +
 * sufijo antes de crear el DataSource, para que la suite
 * de ESTE worktree no comparta datos (ni DROP/CREATE) con la de otro. Sin la
 * variable el comportamiento es identico al de siempre: base {@code manti_test}
 * clasica y CI intacto. Ver {@link TestDatabaseNombres}.
 */
public class TestDatabaseContextCustomizerFactory implements ContextCustomizerFactory {

    /** Nombre de la fuente propia: la mas precedente para la URL reescrita. */
    static final String FUENTE_URL_SUFIJADA = "manti.test.db.suffix.url";

    @Override
    public ContextCustomizer createContextCustomizer(Class<?> testClass,
                                                     List<ContextConfigurationAttributes> configs) {
        return new TestDatabaseContextCustomizer();
    }

    /**
     * Stateless: equals/hashCode por tipo para no invalidar la cache de
     * contextos de Spring Test entre clases de test equivalentes.
     */
    static final class TestDatabaseContextCustomizer implements ContextCustomizer {

        @Override
        public void customizeContext(ConfigurableApplicationContext context,
                                     MergedContextConfiguration mergedConfig) {
            ConfigurableEnvironment entorno = context.getEnvironment();
            if (!perfilTestActivo(entorno)) {
                return; // fuera del perfil test: esta suite jamas prepara BDs
            }
            String url = entorno.getProperty("spring.datasource.url");
            if (url == null || !url.startsWith("jdbc:postgresql:")) {
                return; // datasource no soportado por el bootstrap: no tocar nada
            }
            String urlEfectiva = aplicarSufijo(entorno, url);
            TestDatabaseBootstrap.asegurar(
                    entorno.getProperty("TEST_ADMIN_URL", "jdbc:postgresql://localhost:5433/postgres"),
                    entorno.getProperty("TEST_ADMIN_USER", "manti"),
                    entorno.getProperty("TEST_ADMIN_PASSWORD", "manti_dev"),
                    nombreDeBase(urlEfectiva),
                    entorno.getProperty("spring.datasource.username", ""),
                    entorno.getProperty("spring.datasource.password", ""));
        }

        /**
         * Con sufijo activo, publica {@code spring.datasource.url} con la base
         * ya sufijada en una fuente de ALTA precedencia (addFirst): la URL es
         * lo que usaran Hikari, Flyway y el propio bootstrap. Sin sufijo la
         * URL queda exactamente como la resolvio application-test.yml/env.
         */
        private static String aplicarSufijo(ConfigurableEnvironment entorno, String url) {
            String sufijo = TestDatabaseNombres.sufijoDe(entorno);
            String urlSufijada = TestDatabaseNombres.aplicarSufijoEnUrl(url, sufijo);
            if (urlSufijada.equals(url)) {
                return url;
            }
            MutablePropertySources fuentes = entorno.getPropertySources();
            fuentes.remove(FUENTE_URL_SUFIJADA); // idempotente si el contexto se re-customiza
            fuentes.addFirst(new MapPropertySource(FUENTE_URL_SUFIJADA,
                    Map.<String, Object>of("spring.datasource.url", urlSufijada)));
            return urlSufijada;
        }

        private static boolean perfilTestActivo(Environment entorno) {
            for (String perfil : entorno.getActiveProfiles()) {
                if ("test".equals(perfil)) {
                    return true;
                }
            }
            return false;
        }

        /** jdbc:postgresql://host:puerto/nombre?opts -&gt; nombre. */
        static String nombreDeBase(String url) {
            String sinOpciones = url.substring(url.lastIndexOf('/') + 1);
            int interrogacion = sinOpciones.indexOf('?');
            return (interrogacion >= 0 ? sinOpciones.substring(0, interrogacion) : sinOpciones).trim();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof TestDatabaseContextCustomizer;
        }

        @Override
        public int hashCode() {
            return TestDatabaseContextCustomizer.class.hashCode();
        }
    }
}
