$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    java -version
    & .\gradlew.bat --no-daemon --no-configuration-cache clean build
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE" }
    & .\scripts\verify-release.ps1
    if ($LASTEXITCODE -ne 0) { throw "Release verification failed with exit code $LASTEXITCODE" }

    $blockers = Join-Path $projectRoot 'RELEASE-BLOCKERS-RU.md'
    if (Test-Path -LiteralPath $blockers) {
        throw "Public release staging is blocked. Resolve every item in RELEASE-BLOCKERS-RU.md before creating release/1.0.0. No release JAR was copied."
    }

    $jar = Join-Path $projectRoot 'build\libs\antiesp-1.0.0.jar'
    $release = Join-Path $projectRoot 'release\1.0.0'
    New-Item -ItemType Directory -Force -Path $release | Out-Null
    $releaseJar = Join-Path $release 'AntiESP-1.0.0-forge-1.20.1.jar'
    Copy-Item $jar $releaseJar -Force
    $hash = (Get-FileHash $releaseJar -Algorithm SHA256).Hash
    Set-Content -Path (Join-Path $release 'SHA256.txt') -Value "$hash  AntiESP-1.0.0-forge-1.20.1.jar" -Encoding ASCII
    @"
AntiESP 1.0.0 — Forge 1.20.1
Display name: AntiESP (Anti-Xray Protection)
Mod ID: antiesp
Minecraft: 1.20.1
Forge tested target: 47.1.106 (declared range [47.1.5,47.2))
Java: 17
Optional integration: Create 6.0.8
Sable/Aeronautics: not included
Create moving contraption policy: real ore states are visible to every observing client while moving; this is an explicit security exception. On disassembly, AntiESP resumes ordinary per-player ore visibility.
SHA-256: $hash
"@ | Set-Content -Path (Join-Path $release 'RELEASE-MANIFEST.txt') -Encoding UTF8
    Write-Host "Release candidate staged: $releaseJar" -ForegroundColor Green
} finally { Pop-Location }
