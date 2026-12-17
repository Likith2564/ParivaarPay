#requires -Version 5.1
# ParivaarPay local dev helper (Windows). Usage:
#   .\scripts\dev.ps1 up | down | migrate | run | test | env
param([Parameter(Position=0)][ValidateSet('up','down','logs','migrate','migrate-down','run','build','test','env')][string]$Command = 'env')

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$backend = Join-Path $root 'backend'
$dockerDir = Join-Path $env:LOCALAPPDATA 'Programs\DockerDesktop\resources\bin'
$goDir = 'D:\devtools\go\bin'

# Toolchain paths (nothing installed into the repo or C: caches).
$env:Path = "$goDir;$dockerDir;$env:Path"
if (Test-Path 'D:\devcaches') {
  $env:GOPATH = 'D:\devcaches\gopath'
  $env:GOMODCACHE = 'D:\devcaches\gomodcache'
  $env:GOCACHE = 'D:\devcaches\gocache'
  $env:GOTMPDIR = 'D:\devcaches\tmp'
}

# Load .env (simple KEY=VALUE) into the process.
$envFile = Join-Path $root '.env'
if (Test-Path $envFile) {
  Get-Content $envFile | Where-Object { $_ -match '^\s*[^#].*=' } | ForEach-Object {
    $k, $v = $_ -split '=', 2
    [Environment]::SetEnvironmentVariable($k.Trim(), $v.Trim(), 'Process')
  }
}
if (-not $env:DATABASE_URL) {
  $env:DATABASE_URL = 'postgres://parivaarpay:parivaarpay_dev@localhost:5432/parivaarpay?sslmode=disable'
}

$compose = Join-Path $root 'infra\docker-compose.yml'
switch ($Command) {
  'up'           { docker compose -f $compose up -d }
  'down'         { docker compose -f $compose down }
  'logs'         { docker compose -f $compose logs -f postgres }
  'migrate'      { Push-Location $backend; try { go run ./cmd/migrate up } finally { Pop-Location } }
  'migrate-down' { Push-Location $backend; try { go run ./cmd/migrate down 1 } finally { Pop-Location } }
  'run'          { Push-Location $backend; try { go run ./cmd/api } finally { Pop-Location } }
  'build'        { Push-Location $backend; try { go build ./... } finally { Pop-Location } }
  # -race needs cgo (gcc); run it in CI on Linux. On Windows run plain go test.
  'test'         { Push-Location $backend; try { go test ./... } finally { Pop-Location } }
  'env'          { "GOPATH=$env:GOPATH`nGOMODCACHE=$env:GOMODCACHE`nGOCACHE=$env:GOCACHE`nDATABASE_URL=$env:DATABASE_URL" }
}
if ($LASTEXITCODE) { exit $LASTEXITCODE }
