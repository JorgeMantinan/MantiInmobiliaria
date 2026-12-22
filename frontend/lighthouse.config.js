/**
 * Lighthouse CI (gratuito, @lhci/cli) — gate de calidad de páginas públicas.
 *
 * Corre contra el frontend de PRODUCCIÓN (`next start` en :3010) con el
 * backend dev + seed detrás, igual que el job `e2e` de .github/workflows/ci.yml.
 *
 * Asserts: SEO, accesibilidad y best-practices ≥ 90 en home, listado y una
 * ficha real del seed. Performance queda INFORMATIVA (nivel `warn`): los
 * runners de CI son lentos y un assert de performance es flaky — pero `warn`
 * imprime el score observado en el log del job sin que el paso falle (sólo
 * el nivel `error` sale con código != 0, ver @lhci/cli src/assert/assert.js).
 *
 * No hay `ci.upload`: sin esa clave `lhci autorun` no sube nada (no externaliza
 * informes); los HTML viven en `frontend/.lighthouseci/`.
 */
'use strict';

/** Frontend de producción bajo prueba (mismo puerto que el job e2e). */
const BASE_URL = process.env.LHCI_BASE_URL || 'http://localhost:3010';

module.exports = {
  ci: {
    collect: {
      url: [
        `${BASE_URL}/`,
        `${BASE_URL}/inmuebles`,
        // Ficha real del seed: V900 inserta 35 inmuebles sin id explícito
        // (serial 1..35), así que el id 7 existe siempre en una BD dev fresca.
        `${BASE_URL}/inmuebles/7`,
      ],
      // 1 run por URL: los asserts son de categoría (no dependen del ruido de
      // la máquina) y el default (3) triplicaría el tiempo del job.
      numberOfRuns: 1,
    },
    assert: {
      // Imprime también las assertions que PASAN: sin esto el log del job no
      // muestra ningún score cuando todo va bien (LHCI filtra los passed).
      includePassedAssertions: true,
      assertions: {
        'categories:seo': ['error', { minScore: 0.9 }],
        'categories:accessibility': ['error', { minScore: 0.9 }],
        'categories:best-practices': ['error', { minScore: 0.9 }],
        // Informativa: visible en el log, no falla el job.
        'categories:performance': ['warn', { minScore: 0.9 }],
      },
    },
  },
};
