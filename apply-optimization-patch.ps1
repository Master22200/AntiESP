param(
    [Parameter(Mandatory = $true)]
    [string]$ProjectRoot
)

$ErrorActionPreference = 'Stop'

$project = (Resolve-Path -LiteralPath $ProjectRoot).Path
$patch = $PSScriptRoot

$gradleProperties = Join-Path $project 'gradle.properties'
$buildGradle = Join-Path $project 'build.gradle'
if (-not (Test-Path -LiteralPath $gradleProperties) -or -not (Test-Path -LiteralPath $buildGradle)) {
    throw "Не похоже на корень Gradle-проекта: $project"
}

$propertiesText = Get-Content -LiteralPath $gradleProperties -Raw
if ($propertiesText -notmatch '(?m)^minecraft_version\s*=\s*1\.20\.1\s*$') {
    throw 'Целевая папка не настроена на Minecraft 1.20.1. Ничего не изменено.'
}

$targetOre = Join-Path $project 'src\main\java\com\example\examplemod\OreVisibilityManager.java'
$targetSerializer = Join-Path $project 'src\main\java\com\example\examplemod\PersonalizedChunkSerializer.java'
if (-not (Test-Path -LiteralPath $targetOre) -or -not (Test-Path -LiteralPath $targetSerializer)) {
    throw 'Не найдены ожидаемые исходники AntiESP. Ничего не изменено.'
}

$currentOre = Get-Content -LiteralPath $targetOre -Raw
if ($currentOre.Contains('Map<Long, Map<Integer, Set<BlockPos>>> oresByChunk')) {
    throw 'Похоже, оптимизации уже применены. Скрипт остановлен, чтобы не перезаписывать файлы.'
}
if (-not $currentOre.Contains('Map<Long, Set<BlockPos>> oresByChunk')) {
    throw 'Структура OreVisibilityManager не совпадает с ожидаемой исходной 1.20.1. Ничего не изменено.'
}

$relativeFiles = @(
    'src\main\java\com\example\examplemod\OreVisibilityManager.java',
    'src\main\java\com\example\examplemod\PersonalizedChunkSerializer.java',
    'OPTIMIZATION-TRANSFER-1.0.1-RU.md',
    'scripts\verify-optimization-transfer.py'
)
foreach ($relative in $relativeFiles) {
    if (-not (Test-Path -LiteralPath (Join-Path $patch $relative))) {
        throw "В архиве патча отсутствует файл: $relative"
    }
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backupRoot = Join-Path $project "backup-before-optimization-transfer-$stamp"
New-Item -ItemType Directory -Path $backupRoot -Force | Out-Null

$toBackup = @(
    'src\main\java\com\example\examplemod\OreVisibilityManager.java',
    'src\main\java\com\example\examplemod\PersonalizedChunkSerializer.java'
)
foreach ($relative in $toBackup) {
    $destination = Join-Path $backupRoot $relative
    $destinationDirectory = Split-Path -Parent $destination
    New-Item -ItemType Directory -Path $destinationDirectory -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $project $relative) -Destination $destination -Force
}

foreach ($relative in $relativeFiles) {
    $destination = Join-Path $project $relative
    $destinationDirectory = Split-Path -Parent $destination
    New-Item -ItemType Directory -Path $destinationDirectory -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $patch $relative) -Destination $destination -Force
}

$updatedOre = Get-Content -LiteralPath $targetOre -Raw
$updatedSerializer = Get-Content -LiteralPath $targetSerializer -Raw
if (-not $updatedOre.Contains('Map<Long, Map<Integer, Set<BlockPos>>> oresByChunk') -or
    -not $updatedOre.Contains('minimumCellGap') -or
    -not $updatedSerializer.Contains('copyPalettedContainerForMutation(originalStates)') -or
    -not $updatedSerializer.Contains('originalSection.maybeHas(ORE_BLOCK_PREDICATE)')) {
    throw 'Проверка применённых маркеров не пройдена. Исходники сохранены в резервной копии: ' + $backupRoot
}

Write-Host 'Optimization patch applied.' -ForegroundColor Green
Write-Host "Project: $project"
Write-Host "Backup:  $backupRoot"
Write-Host 'Changed Java files: OreVisibilityManager.java, PersonalizedChunkSerializer.java'
Write-Host 'mod_version was not changed; keep 1.0.0 until runtime tests pass.' -ForegroundColor Yellow
