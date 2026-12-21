# Para los procesos locales levantados por arrancar-local.ps1
# (backend java en 8080 y frontend npm start en 3000). Docker NO se toca.
$ErrorActionPreference = 'SilentlyContinue'

foreach ($puerto in @(8080, 3000)) {
    $conexiones = Get-NetTCPConnection -LocalPort $puerto -State Listen -ErrorAction SilentlyContinue
    foreach ($c in $conexiones) {
        $proc = Get-Process -Id $c.OwningProcess -ErrorAction SilentlyContinue
        if ($proc -and $proc.ProcessName -match 'java|node') {
            Write-Host ("Parando " + $proc.ProcessName + " (pid " + $proc.Id + ", puerto " + $puerto + ")")
            Stop-Process -Id $proc.Id -Force
        }
    }
}

Write-Host "Listo. La base de datos (Docker) queda corriendo; reiníciala con 'docker compose down' si lo necesitas."
