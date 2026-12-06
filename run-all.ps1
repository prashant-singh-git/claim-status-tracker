<#
  Starts the whole system on this machine (no Docker):
    vendor stub   http://localhost:9090   (vendor's own UI)
    backend       http://localhost:8080   (API + dispatcher)
    adjuster UI   http://localhost:5173
    tracker UI    http://localhost:5174/<tracking code>

  .\run-all.ps1            build if needed, start everything, wait until it answers
  .\run-all.ps1 -Build     force a rebuild of the jars first
  .\run-all.ps1 -Reset     delete the local database first (re-seeds CLM-1001..1003)
  .\run-all.ps1 -Stop      stop what a previous run started
#>
param([switch]$Build, [switch]$Reset, [switch]$Stop)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Force .tmp, logs | Out-Null
$pidFile = '.tmp/pids.txt'

function Stop-All {
    if (Test-Path $pidFile) {
        foreach ($p in Get-Content $pidFile) {
            if ($p) { & taskkill /PID $p /T /F 2>$null | Out-Null }
        }
        Remove-Item $pidFile -ErrorAction SilentlyContinue
        Write-Host 'Stopped.'
    } else {
        Write-Host 'Nothing to stop.'
    }
}

if ($Stop) { Stop-All; return }
if (Test-Path $pidFile) { Write-Host 'Stopping a previous run first...'; Stop-All }

# Ports must be free, otherwise one of the apps would silently fail to start.
foreach ($port in 9090, 8080, 5173, 5174) {
    if (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) {
        throw "Port $port is already in use. Stop whatever is listening there and run again."
    }
}

if ($Reset -and (Test-Path data)) { Remove-Item data -Recurse -Force; Write-Host 'Local database deleted.' }

if ($Build -or -not (Test-Path backend/target/backend-0.1.0.jar) -or -not (Test-Path vendor-stub/target/vendor-stub-0.1.0.jar)) {
    Write-Host 'Building backend and vendor stub...'
    & mvn -B -q -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw 'Maven build failed.' }
}
foreach ($ui in 'adjuster-ui', 'tracker-ui') {
    if (-not (Test-Path "$ui/node_modules")) {
        Write-Host "Installing $ui dependencies..."
        Push-Location $ui; & npm install --no-audit --no-fund; Pop-Location
        if ($LASTEXITCODE -ne 0) { throw "npm install failed in $ui." }
    }
}

# On some Windows 11 builds the JDK cannot open a Selector (and so cannot serve HTTP) unless this is set.
$unix = '-Djdk.net.unixdomain.tmpdir=./.tmp'

function Start-App($name, $exe, $argList) {
    $p = Start-Process $exe -ArgumentList $argList -PassThru -WindowStyle Hidden `
        -RedirectStandardOutput "logs/$name.log" -RedirectStandardError "logs/$name.err.log"
    Add-Content $pidFile $p.Id
    Write-Host ("started {0,-11} (pid {1}), log: logs/{0}.log" -f $name, $p.Id)
}

function Wait-Ready($name, $url) {
    for ($i = 0; $i -lt 90; $i++) {
        try { Invoke-WebRequest $url -UseBasicParsing -TimeoutSec 2 | Out-Null; Write-Host "$name is up"; return }
        catch { Start-Sleep -Seconds 1 }
    }
    Stop-All
    throw "$name did not answer at $url within 90 s. See logs/."
}

Start-App 'vendor-stub' 'java' @($unix, '-jar', 'vendor-stub/target/vendor-stub-0.1.0.jar')
Start-App 'backend' 'java' @($unix, '-jar', 'backend/target/backend-0.1.0.jar')
Start-App 'adjuster-ui' 'node' @('adjuster-ui/node_modules/vite/bin/vite.js', 'adjuster-ui', '--port', '5173', '--strictPort')
Start-App 'tracker-ui' 'node' @('tracker-ui/node_modules/vite/bin/vite.js', 'tracker-ui', '--port', '5174', '--strictPort')

Wait-Ready 'vendor stub' 'http://localhost:9090/'
Wait-Ready 'backend' 'http://localhost:8080/api/claims'
Wait-Ready 'adjuster UI' 'http://localhost:5173/'
Wait-Ready 'tracker UI' 'http://localhost:5174/'

Write-Host ''
Write-Host 'Everything is running:'
Write-Host '  Adjuster   http://localhost:5173'
Write-Host '  Vendor     http://localhost:9090'
Write-Host '  Tracker    http://localhost:5174/<tracking code>   (the claim page shows the link)'
Write-Host '  API        http://localhost:8080/api/claims'
Write-Host 'Stop with: .\run-all.ps1 -Stop'
