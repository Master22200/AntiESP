param(
    [string]$ProjectRoot = (Get-Location).Path
)

$ErrorActionPreference = 'Stop'
$ProjectRoot = (Resolve-Path -LiteralPath $ProjectRoot).Path

$required = @(
    'build.gradle',
    'gradle.properties',
    'src\main\java\com\example\examplemod\OreVisibilityManager.java',
    'src\main\java\com\example\examplemod\PersonalizedChunkSerializer.java',
    'src\main\java\com\example\examplemod\SableOreIntegration.java',
    'scripts\verify_release_artifact.py'
)
foreach ($relative in $required) {
    if (-not (Test-Path -LiteralPath (Join-Path $ProjectRoot $relative))) {
        throw "Project file not found: $relative (ProjectRoot=$ProjectRoot)"
    }
}

$files = @(
    'src\main\java\com\example\examplemod\OreVisibilityManager.java',
    'src\main\java\com\example\examplemod\PersonalizedChunkSerializer.java',
    'src\main\java\com\example\examplemod\SableOreIntegration.java',
    'scripts\verify_release_artifact.py'
)

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backupRoot = Join-Path $ProjectRoot "backup-before-1.0.1-optimizations-$stamp"
New-Item -ItemType Directory -Force -Path $backupRoot | Out-Null

foreach ($relative in $files) {
    $source = Join-Path $PSScriptRoot $relative
    $destination = Join-Path $ProjectRoot $relative
    $backup = Join-Path $backupRoot $relative

    if (-not (Test-Path -LiteralPath $source)) {
        throw "Patch file not found: $source"
    }

    $backupParent = Split-Path -Parent $backup
    New-Item -ItemType Directory -Force -Path $backupParent | Out-Null
    Copy-Item -LiteralPath $destination -Destination $backup -Force
    Copy-Item -LiteralPath $source -Destination $destination -Force
    Write-Host "Updated: $relative" -ForegroundColor Green
}

Write-Host "`nPatch applied. Backup: $backupRoot" -ForegroundColor Green
Write-Host 'Next: python scripts\verify_release_artifact.py'
