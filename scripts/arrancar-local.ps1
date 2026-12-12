# Arranca MantiInmobiliaria TODO en local y rápido (sin Vercel, sin cold starts).
#
#   powershell -ExecutionPolicy Bypass -File scripts\arrancar-local.ps1
#
# Qué levanta (sólo lo que no esté ya escuchando):
#   1. PostgreSQL 18 en Docker (puerto 5433) — si no está, `docker compose up -d`.
#   2. Backend Spring Boot (8080, perfil dev con seed) — jar pre-compilado.
#   3. Frontend Next.js en modo PRODUCCIÓN (3000) — `next start` con .next ya
#      construido (si no existe, lo construye una vez).
#
# Los procesos quedan DESPRENDIDOS de esta ventana (siguen vivos tras cerrarla);
# se ejecuta de nuevo y sólo repara lo que falte. La primera ejecución tarda
# ~1-2 min (compilación); a partir de ahí el arranque es de segundos y la web
# carga ya con las fotos locales de frontend/public/media/.
#
# Logs: logs/backend.log y logs/frontend.log (creados en la raíz del repo).
# Parar todo: powershell -File scripts\parar-local.ps1  (o matar los procesos
# java/node de estos logs).

$ErrorActionPreference = 'Stop'
$raiz = Split-Path -Parent $PSScriptRoot
Set-Location $raiz

function Testa-Puerto([int]$puerto) {
    try {
        $c = New-Object Net.Sockets.TcpClient
        $c.Connect('127.0.0.1', $puerto)
        $c.Close()
        return $true
    } catch { return $false }
}

function Espera-Salud([string]$url, [int]$intentos, [string]$nombre) {
    for ($i = 1; $i -le $intentos; $i++) {
        try {
            $r = Invoke-WebRequest -Uri $url -TimeoutSec 5 -UseBasicParsing
            if ($r.StatusCode -ge 200 -and $r.StatusCode -lt 400) { return $true }
        } catch { }
        Start-Sleep 2
    }
    Write-Host "AVISO: $nombre no responde tras $intentos intentos (mira logs/)."
    return $false
}

# --- 1) Base de datos -------------------------------------------------------
if (Testa-Puerto 5433) {
    Write-Host "[1/3] PostgreSQL ya escucha en 5433."
} else {
    Write-Host "[1/3] Levantando PostgreSQL (docker compose up -d)..."
    docker compose up -d | Out-Null
    Espera-Salud -url 'http://127.0.0.1:5433' -intentos 15 -nombre 'PostgreSQL' | Out-Null
}

# --- 2) Backend -------------------------------------------------------------
if (Testa-Puerto 8080) {
    Write-Host "[2/3] Backend ya escucha en 8080."
} else {
    $jar = Get-ChildItem backend\target\manti-backend-*.jar -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $jar) {
        Write-Host "[2/3] Compilando el jar la primera vez (mvnw -DskipTests package)..."
        Push-Location backend
        .\mvnw.cmd -q -DskipTests package | Out-Null
        Pop-Location
        $jar = Get-ChildItem backend\target\manti-backend-*.jar |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1
    }
    New-Item -ItemType Directory -Force -Path logs | Out-Null
    Write-Host "[2/3] Arrancando backend (dev + seed)..."
    Start-Process -FilePath 'java' `
        -ArgumentList '-jar', $jar.FullName `
        -WorkingDirectory "$raiz\backend" `
        -WindowStyle Hidden `
        -RedirectStandardOutput "$raiz\logs\backend.log" `
        -RedirectStandardError "$raiz\logs\backend-err.log"
    if (-not (Espera-Salud -url 'http://localhost:8080/actuator/health' -intentos 60 -nombre 'backend')) {
        exit 1
    }
    Write-Host "      Backend OK (arranque típico ~10-15 s en local)."
}

# --- 3) Frontend ------------------------------------------------------------
if (Testa-Puerto 3000) {
    Write-Host "[3/3] Frontend ya escucha en 3000."
} else {
    if (-not (Test-Path frontend\.next\BUILD_ID)) {
        Write-Host "[3/3] Construyendo la web (npm run build, una vez)..."
        Push-Location frontend
        npm run build | Out-Null
        Pop-Location
    }
    New-Item -ItemType Directory -Force -Path logs | Out-Null
    Write-Host "[3/3] Arrancando frontend (next start, producción)..."
    # npm es npm.cmd: Start-Process no lo lanza directamente, se pasa por cmd.
    Start-Process -FilePath 'cmd.exe' `
        -ArgumentList '/c', 'npm', 'run', 'start' `
        -WorkingDirectory "$raiz\frontend" `
        -WindowStyle Hidden `
        -RedirectStandardOutput "$raiz\logs\frontend.log" `
        -RedirectStandardError "$raiz\logs\frontend-err.log"
    if (-not (Espera-Salud -url 'http://localhost:3000' -intentos 30 -nombre 'frontend')) {
        exit 1
    }
    Write-Host "      Frontend OK."
}

Write-Host ""
Write-Host "MantiInmobiliaria en LOCAL:"
Write-Host "  Web:   http://localhost:3000        (login demo en AGENTS.md)"
Write-Host "  API:   http://localhost:8080"
Write-Host "  Fotos: frontend/public/media/ (locales, sin internet)"
Write-Host ""
Write-Host "Todo sigue vivo aunque cierres esta ventana. Para pararlo: scripts\parar-local.ps1"
