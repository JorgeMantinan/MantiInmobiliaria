<#
.SYNOPSIS
  Aislamiento de la BD de tests POR WORKTREE: exporta MANTI_TEST_DB_SUFFIX en
  esta sesion de PowerShell para que la suite (./mvnw.cmd verify) use su propia
  BD (p. ej. manti_test_wt1) en lugar de la compartida manti_test.

.DESCRIPTION
  Varios agentes corren `verify` en paralelo sobre worktrees embebidos en
  worktrees/ y, sin aislamiento, se pisan: "too many connection slots" en el
  PostgreSQL del docker-compose y suites que borran los datos de otra
  (DROP/CREATE de backend/scripts/reset-test-db.ps1). Con esta variable cada
  worktree apunta a SU BD: la crea y migra (Flyway) la propia suite.

  REGLAS:
    * SIN la variable nada cambia: la suite usa manti_test clasico y el CI
      (.github/workflows/ci.yml) queda intacto (no la define).
    * El sufijo es SIEMPRE explicito (nunca se deriva solo del path de forma
      implicita): o lo pasas con -Suffix, o dejas -Auto y se deriva del nombre
      de la carpeta del worktree.
    * En el repositorio PRINCIPAL sin -Suffix no se pone ninguna: se sigue
      usando manti_test clasico.
    * El rol manti_test es compartido (mismo password de test): solo cambia
      la BD, que es donde viven los datos.
    * El sufijo se normaliza como en Java: minusculas y todo lo que no sea
      [a-z0-9_] pasa a '_'; -wt1 -> BD manti_test_wt1.

.USO
  # En la raiz del worktree (recomendado: ejecutar el script, luego verify):
  powershell -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Suffix -wt1
  cd backend ; .\mvnw.cmd verify

  # Sufijo derivado del nombre de la carpeta del worktree:
  powershell -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Auto

  # One-liner sin script (para agentes que prefieren una sola linea):
  $env:MANTI_TEST_DB_SUFFIX='-wt1' ; cd backend ; .\mvnw.cmd verify

  # Limpiar (volver a la BD clasica manti_test):
  powershell -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Clear

.NOTES
  Ojo: al ejecutar con -File la variable vive en el proceso hijo. Para que
  persista en tu sesion abierta, dot-sourcea:  . .\scripts\entorno-test.ps1 -Suffix -wt1
  Tambien puedes pasarsela al propio script con -Comando para que ejecute la
  suite ya con el entorno puesto.
#>
param(
    # Sufijo explicito, p. ej. -wt1 o -wt-x (normalizado igual que en Java).
    [string]$Suffix,

    # Deriva el sufijo del nombre de la carpeta del worktree (si no es el repo principal).
    [switch]$Auto,

    # Borra la variable (vuelve a la BD clasica manti_test).
    [switch]$Clear,

    # Comando a ejecutar YA con la variable puesta, p. ej. -Comando '.\mvnw.cmd verify'
    [string]$Comando
)
$ErrorActionPreference = 'Stop'

function Get-SufijoNormalizado([string]$Bruto) {
    if ([string]::IsNullOrWhiteSpace($Bruto)) { return '' }
    $s = $Bruto.Trim().ToLower() -replace '[^a-z0-9_]+', '_'
    if (-not $s.StartsWith('_')) { $s = '_' + $s }
    return $s
}

function Test-EsWorktree {
    try {
        $raiz = (git rev-parse --show-toplevel 2>$null).Trim()
        $comun = (git rev-parse --git-common-dir 2>$null).Trim()
        if (-not $raiz -or -not $comun) { return $false }
        if (-not [System.IO.Path]::IsPathRooted($comun)) { $comun = Join-Path $raiz $comun }
        # En un worktree git-common-dir apunta al .git del repo principal.
        $gitPropio = [System.IO.Path]::GetFullPath((Join-Path $raiz '.git'))
        $gitComun = [System.IO.Path]::GetFullPath($comun)
        return $gitPropio -ne $gitComun   # -ne de PowerShell: case-insensitive
    } catch { return $false }
}

if ($Clear) {
    Remove-Item Env:MANTI_TEST_DB_SUFFIX -ErrorAction SilentlyContinue
    Write-Host "OK: MANTI_TEST_DB_SUFFIX eliminada. La suite usara la BD clasica 'manti_test'."
    if ($Comando) { & powershell -NoProfile -Command $Comando; exit $LASTEXITCODE }
    return
}

$sufijo = ''
if ($Suffix) {
    $sufijo = Get-SufijoNormalizado $Suffix
} elseif ($Auto) {
    if (Test-EsWorktree) {
        $carpeta = Split-Path -Leaf (git rev-parse --show-toplevel)
        $sufijo = Get-SufijoNormalizado $carpeta
    } else {
        Write-Warning "No estas en un worktree: sin -Suffix explicito se usa la BD clasica 'manti_test' (compartida)."
    }
} else {
    Write-Warning "Sin -Suffix ni -Auto: se usara la BD clasica 'manti_test' (compartida con el resto de agentes)."
    Write-Host "Usa -Suffix -wt1 (o -Auto) para tu propia BD."
}

if ($sufijo) {
    $env:MANTI_TEST_DB_SUFFIX = $sufijo
    Write-Host "MANTI_TEST_DB_SUFFIX = '$sufijo' -> BD de tests: 'manti_test$sufijo' (creada y migrada por la propia suite)."
} elseif (-not $Clear) {
    Remove-Item Env:MANTI_TEST_DB_SUFFIX -ErrorAction SilentlyContinue
}

if ($Comando) {
    & powershell -NoProfile -Command $Comando
    exit $LASTEXITCODE
}
