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
    * SIN la variable nada cambia: la suite usa manti_test clasico. En CI solo
      el job backend la define a proposito (MANTI_TEST_DB_SUFFIX=-wt1) para
      ejercitar este wiring en cada PR.
    * El sufijo es SIEMPRE explicito (nunca se deriva solo del path de forma
      implicita): o lo pasas con -Suffix, o dejas -Auto y se deriva del nombre
      de la carpeta del worktree.
    * En el repositorio PRINCIPAL sin -Suffix no se pone ninguna: se sigue
      usando manti_test clasico.
    * El rol manti_test es compartido (mismo password de test): solo cambia
      la BD, que es donde viven los datos.
    * El sufijo se normaliza como en Java: minusculas y todo lo que no sea
      [a-z0-9_] pasa a '_'; -wt1 -> BD manti_test_wt1. Maximo 52 caracteres
      tras normalizar (si no, error: evita colisiones por truncado a 63).

.USO
  # RECOMENDADO: una sola linea; el entorno vive en el MISMO proceso que el
  # verify, asi que la variable si le llega:
  $env:MANTI_TEST_DB_SUFFIX='-wt1' ; cd backend ; .\mvnw.cmd verify

  # Alternativa con el script: pasa SIEMPRE -Comando, que arranca el verify ya
  # con la variable puesta (hijo que la hereda):
  powershell -NoProfile -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Suffix -wt1 -Comando 'cd backend; .\mvnw.cmd verify'

  # Sufijo derivado del nombre de la carpeta del worktree (tambien con -Comando):
  powershell -NoProfile -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Auto -Comando 'cd backend; .\mvnw.cmd verify'

  # Sin -Comando: OJO, -File lanza un proceso HIJO y la variable NO persiste en
  # tu sesion; solo sirve para imprimir la BD resultante o como prefijo de
  # -Comando. Para fijarla en la sesion abierta, dot-sourcea:
  #   . .\scripts\entorno-test.ps1 -Suffix -wt1

  # Limpiar (volver a la BD clasica manti_test):
  powershell -ExecutionPolicy Bypass -File scripts\entorno-test.ps1 -Clear
#>
param(
    # Sufijo explicito, p. ej. -wt1 o -wt-x (normalizado igual que en Java).
    [string]$Suffix,

    # Deriva el sufijo del nombre de la carpeta del worktree (si no es el repo principal).
    [switch]$Auto,

    # Borra la variable (vuelve a la BD clasica manti_test).
    [switch]$Clear,

    # Comando a ejecutar YA con la variable puesta, p. ej. -Comando 'cd backend; .\mvnw.cmd verify'
    [string]$Comando
)
$ErrorActionPreference = 'Stop'

function Get-SufijoNormalizado([string]$Bruto) {
    if ([string]::IsNullOrWhiteSpace($Bruto)) { return '' }
    # ToLowerInvariant = coherente con toLowerCase(Locale.ROOT) de Java.
    $s = $Bruto.Trim().ToLowerInvariant() -replace '[^a-z0-9_]+', '_'
    if (-not $s.StartsWith('_')) { $s = '_' + $s }
    # Maximo 52 (manti_test=10 + 52 = 62 <= 63): mejor error que truncar en
    # silencio y arriesgar la colision de dos sufijos largos.
    if ($s.Length -gt 52) {
        throw "Sufijo de BD de tests demasiado largo: $($s.Length) caracteres tras normalizar (max 52). Acortalo (p. ej. -wt1)."
    }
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
    if ($Comando) {
        Write-Host "MANTI_TEST_DB_SUFFIX = '$sufijo' -> BD de tests: 'manti_test$sufijo' (creada y migrada por la propia suite)."
    } else {
        # Sin -Comando la variable muere con este proceso hijo: no dejar al
        # ejecutor creyendo que ya esta aislado.
        Write-Warning "La variable NO persiste tras este proceso (-File = hijo). BD calculada: 'manti_test$sufijo'."
        Write-Host "Repetela en tu sesion o usa -Comando 'cd backend; .\mvnw.cmd verify'."
    }
} elseif (-not $Clear) {
    Remove-Item Env:MANTI_TEST_DB_SUFFIX -ErrorAction SilentlyContinue
}

if ($Comando) {
    & powershell -NoProfile -Command $Comando
    exit $LASTEXITCODE
}
