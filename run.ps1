param(
    [switch]$DebugBuild,
    [string]$Device
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$proj = Join-Path $root "NotificationFix"
$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { $adb = "adb" }

if (-not $Device) {
    $lines = & $adb devices | Select-String -Pattern "\tdevice$"
    if ($lines.Count -eq 0) {
        Write-Host "Khong thay thiet bi ADB nao dang ket noi!" -ForegroundColor Red
        Write-Host "Hay ket noi Wireless Debugging truoc: adb connect <IP>:<PORT>" -ForegroundColor Yellow
        exit 1
    }
    $Device = ($lines[0].Line -split "\s+")[0]
}

Write-Host "Target device: $Device" -ForegroundColor Cyan

Push-Location $proj
try {
    if ($DebugBuild) {
        Write-Host "[1/3] Building Debug APK..." -ForegroundColor Yellow
        & .\gradlew.bat assembleDebug
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        $apk = Join-Path $proj "app\build\outputs\apk\debug\app-debug.apk"
    } else {
        Write-Host "[1/3] Building optimized Release APK (~2 MB)..." -ForegroundColor Yellow
        & .\gradlew.bat assembleRelease
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        $apk = Join-Path $proj "app\build\outputs\apk\release\app-release.apk"
        Copy-Item $apk (Join-Path $root "NotificationFix.apk") -Force
    }

    $sizeMb = [math]::Round((Get-Item $apk).Length / 1MB, 2)
    Write-Host "[2/3] Installing APK ($sizeMb MB) to $Device..." -ForegroundColor Yellow
    & $adb -s $Device install -r $apk
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    Write-Host "[3/3] Launching NotificationFix..." -ForegroundColor Green
    & $adb -s $Device shell am start -n com.nhandev.notificationfix/.MainActivity
    Write-Host "Done!" -ForegroundColor Green
} finally {
    Pop-Location
}
