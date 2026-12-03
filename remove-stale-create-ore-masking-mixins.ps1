$ErrorActionPreference = 'Stop'

$projectRoot = (Get-Location).Path
$buildGradle = Join-Path $projectRoot 'build.gradle'
$mixinsConfigPath = Join-Path $projectRoot 'src\main\resources\antiesp.create.mixins.json'
$integrationPath = Join-Path $projectRoot 'src\main\java\com\example\examplemod\CreateContraptionIntegration.java'

if (-not (Test-Path -LiteralPath $buildGradle -PathType Leaf)) {
    throw "Run this script from the AntiESP project root. build.gradle not found in $projectRoot"
}
if (-not (Test-Path -LiteralPath $mixinsConfigPath -PathType Leaf)) {
    throw "Create Mixin config not found: $mixinsConfigPath"
}
if (-not (Test-Path -LiteralPath $integrationPath -PathType Leaf)) {
    throw "CreateContraptionIntegration.java not found: $integrationPath"
}

$obsoleteRelativePaths = @(
    'src\main\java\com\example\examplemod\mixin\CreateAbstractContraptionEntityMixin.java',
    'src\main\java\com\example\examplemod\mixin\CreateContraptionBlockChangedPacketMixin.java'
)

$backupRoot = Join-Path $projectRoot 'backup-obsolete-create-ore-masking-mixins'
New-Item -ItemType Directory -Force -Path $backupRoot | Out-Null

$removedCount = 0
foreach ($relativePath in $obsoleteRelativePaths) {
    $sourcePath = Join-Path $projectRoot $relativePath
    if (Test-Path -LiteralPath $sourcePath -PathType Leaf) {
        $backupPath = Join-Path $backupRoot ([IO.Path]::GetFileName($sourcePath))
        Copy-Item -LiteralPath $sourcePath -Destination $backupPath -Force
        Remove-Item -LiteralPath $sourcePath -Force
        Write-Host "Removed obsolete source: $relativePath (backup: $backupPath)" -ForegroundColor Yellow
        $removedCount++
    }
}

$config = Get-Content -LiteralPath $mixinsConfigPath -Raw | ConvertFrom-Json
$activeMixins = @($config.mixins)
if ($config.required -ne $false) {
    throw 'antiesp.create.mixins.json must remain optional (required=false).'
}
if ($activeMixins.Count -ne 1 -or $activeMixins[0] -ne 'CreateContraptionMixin') {
    throw "Expected only CreateContraptionMixin in the Create config; found: $($activeMixins -join ', ')"
}

$sourceRoot = Join-Path $projectRoot 'src\main\java'
$staleMatches = Get-ChildItem -LiteralPath $sourceRoot -Recurse -File -Filter '*.java' |
    Select-String -Pattern 'sanitizeSpawnData|CreateAbstractContraptionEntityMixin|CreateContraptionBlockChangedPacketMixin'
if ($staleMatches) {
    $details = ($staleMatches | ForEach-Object { "$($_.Path):$($_.LineNumber): $($_.Line.Trim())" }) -join "`n"
    throw "Stale Create ore-masking references remain in Java sources:`n$details"
}

$integration = Get-Content -LiteralPath $integrationPath -Raw
if ($integration -match 'sanitizeSpawnData|maskedPaletteIds|getOreReplacementState') {
    throw 'CreateContraptionIntegration still contains moving-contraption ore masking.'
}

Write-Host "PASS: Create config activates only CreateContraptionMixin." -ForegroundColor Green
Write-Host 'PASS: no stale spawn-NBT/block-change ore-masking Java sources or calls remain.' -ForegroundColor Green
Write-Host "Removed obsolete files: $removedCount" -ForegroundColor Green
Write-Host 'Next: .\gradlew.bat --no-daemon --no-configuration-cache clean build' -ForegroundColor Cyan
