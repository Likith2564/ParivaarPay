#requires -Version 5.1
# ParivaarPay local dev helper (Windows). Usage:
#   .\scripts\dev.ps1 up | down | migrate | run | test | env
#   .\scripts\dev.ps1 mobile-env | mobile-test | mobile-apk | mobile-install
param([Parameter(Position=0)][ValidateSet('up','down','logs','migrate','migrate-down','run','build','test','env','mobile-env','mobile-test','mobile-apk','mobile-install')][string]$Command = 'env')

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
  { $_ -like 'mobile-*' } {
    # Mobile toolchain stays under D:\devtools; caches under D:\devcaches (ADR-010).
    $jdk = 'D:\devtools\jdk-21.0.13.1+2'
    $sdk = 'D:\devtools\android-sdk'
    $env:JAVA_HOME = $jdk
    $env:ANDROID_HOME = $sdk
    $env:ANDROID_SDK_ROOT = $sdk
    $env:ANDROID_USER_HOME = 'D:\devcaches\android'
    $env:GRADLE_USER_HOME = 'D:\devcaches\gradle'
    $env:Path = "$jdk\bin;$sdk\platform-tools;$env:Path"
    $python = if (Test-Path 'C:\Python313\python.exe') { 'C:\Python313\python.exe' } else { 'python' }
    $mobile = Join-Path $root 'mobile'
    switch ($Command) {
      'mobile-env' { "JAVA_HOME=$env:JAVA_HOME`nANDROID_HOME=$env:ANDROID_HOME`nGRADLE_USER_HOME=$env:GRADLE_USER_HOME`nANDROID_USER_HOME=$env:ANDROID_USER_HOME" }
      'mobile-test' {
        & $python (Join-Path $root 'scripts\check_mobile_i18n.py'); if ($LASTEXITCODE) { break }
        Push-Location $mobile; try { .\gradlew.bat :shared:allTests :composeApp:testDebugUnitTest --console=plain } finally { Pop-Location }
      }
      'mobile-apk' { Push-Location $mobile; try { .\gradlew.bat :androidApp:assembleDebug --console=plain } finally { Pop-Location } }
      'mobile-install' { Push-Location $mobile; try { .\gradlew.bat :androidApp:installDebug --console=plain } finally { Pop-Location } }
    }
  }
}
if ($LASTEXITCODE) { exit $LASTEXITCODE }
