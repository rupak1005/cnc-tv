param(
    [switch]$Release
)

$ErrorActionPreference = "Stop"
$projectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $projectDir

# Auto-detect JDK 17 or 21 (required by Gradle 8.11.1 + AGP 8.7.3 + Kotlin 2.0.21)
function Find-SupportedJdk {
    $roots = @(
        "C:\Program Files\Microsoft",
        "C:\Program Files\Eclipse Adoptium",
        "C:\Program Files\Java",
        "C:\Program Files\Amazon Corretto",
        "C:\Program Files\Zulu",
        "$env:USERPROFILE\.jdks",
        "$env:USERPROFILE\.gradle\jdks"
    )
    $candidates = @()
    if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
        $candidates += $env:JAVA_HOME
    }
    foreach ($r in $roots) {
        if (Test-Path $r) {
            Get-ChildItem $r -Directory -ErrorAction SilentlyContinue | ForEach-Object {
                if (Test-Path "$($_.FullName)\bin\java.exe") {
                    $candidates += $_.FullName
                }
            }
        }
    }
    foreach ($dir in ($candidates | Select-Object -Unique)) {
        $releaseFile = Join-Path $dir "release"
        if (Test-Path $releaseFile) {
            $verLine = Get-Content $releaseFile | Where-Object { $_ -like "JAVA_VERSION=*" } | Select-Object -First 1
            if ($verLine -match '"(17|21)\.') {
                return $dir
            }
        }
    }
    return $null
}

$jdk = Find-SupportedJdk
if (-not $jdk) {
    Write-Host ""
    Write-Host "ERROR: No JDK 17 or JDK 21 found on this PC." -ForegroundColor Red
    Write-Host "Gradle 8.11.1 + AGP 8.7.3 + Kotlin 2.0.21 cannot build with Java 25/27." -ForegroundColor Yellow
    Write-Host ""
    Write-Host "Install JDK 17 first by running this in PowerShell:" -ForegroundColor Cyan
    Write-Host "  winget install --id Microsoft.OpenJDK.17 -e --source winget" -ForegroundColor White
    Write-Host ""
    Write-Host "After installing, close and reopen PowerShell, then re-run:" -ForegroundColor Cyan
    Write-Host "  .\build.ps1" -ForegroundColor White
    exit 1
}

$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"

if (-not $env:ANDROID_HOME -or -not (Test-Path $env:ANDROID_HOME)) {
    $defaultSdk = "$env:LOCALAPPDATA\Android\Sdk"
    if (Test-Path $defaultSdk) {
        $env:ANDROID_HOME = $defaultSdk
    }
}

Write-Host "Using JAVA_HOME: $env:JAVA_HOME" -ForegroundColor Green
Write-Host "Using ANDROID_HOME: $env:ANDROID_HOME" -ForegroundColor Green

$javaHomeProp = "-Dorg.gradle.java.home=$($jdk -replace '\\', '/')"
$tasks = if ($Release) { @("testDebugUnitTest", "assembleRelease") } else { @("testDebugUnitTest", "assembleDebug") }

& ".\gradlew.bat" $javaHomeProp @tasks
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$apk = if ($Release) {
    "app\build\outputs\apk\release\app-release.apk"
} else {
    "app\build\outputs\apk\debug\app-debug.apk"
}
if (Test-Path $apk) {
    Write-Host ""
    Write-Host "BUILD SUCCEEDED: $((Resolve-Path $apk).Path)" -ForegroundColor Green
}
