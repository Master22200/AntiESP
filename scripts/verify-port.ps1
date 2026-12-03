$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path

function Require-Text {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$Pattern,
        [Parameter(Mandatory = $true)][string]$Message
    )
    $content = Get-Content -LiteralPath (Join-Path $root $Path) -Raw
    if ($content -notmatch $Pattern) {
        throw $Message
    }
}

function Reject-Text {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$Pattern,
        [Parameter(Mandatory = $true)][string]$Message
    )
    $content = Get-Content -LiteralPath (Join-Path $root $Path) -Raw
    if ($content -match $Pattern) {
        throw $Message
    }
}

$props = Get-Content -LiteralPath (Join-Path $root 'gradle.properties') -Raw
foreach ($required in @(
    'minecraft_version=1\.21\.11',
    'neo_version=21\.11\.48',
    'neo_version_range=\[21\.11\.48,21\.12\)',
    'loader_version_range=\[2,\)',
    'mappingsVersion=2025\.12\.20'
)) {
    if ($props -notmatch $required) {
        throw "gradle.properties is missing expected 1.21.11 setting: $required"
    }
}

Require-Text 'build.gradle' "userdev' version '7\.1\.39'" 'NeoGradle 7.1.39 is not configured.'
Require-Text 'gradle/wrapper/gradle-wrapper.properties' 'gradle-9\.2\.1-bin\.zip' 'Gradle Wrapper must target 9.2.1.'
Require-Text 'build.gradle' 'implementation "net\.neoforged:neoforge:\$\{neo_version\}"' 'NeoForge dependency declaration is missing.'

$javaFiles = Get-ChildItem -LiteralPath (Join-Path $root 'src/main/java') -Recurse -Filter '*.java'
$javaText = ($javaFiles | ForEach-Object { Get-Content -LiteralPath $_.FullName -Raw }) -join "`n"
if ($javaText -match '\bResourceLocation\b|net\.minecraft\.resources\.ResourceLocation') {
    throw 'Legacy ResourceLocation usage remains in Java source.'
}
if ($javaText -match 'dev\.ryanhcode\.sable|com\.simibubi\.create|SableOreIntegration|CreateContraptionMixin') {
    throw 'Optional Create/Sable integration source or API reference remains in the core Java source.'
}
if ($javaText -notmatch 'net\.minecraft\.resources\.Identifier') {
    throw 'Identifier imports were not found in the registry/sound migration.'
}

$modsToml = Get-Content -LiteralPath (Join-Path $root 'src/main/resources/META-INF/neoforge.mods.toml') -Raw
if ($modsToml -notmatch '\[\[mixins\]\][\s\S]*?config="\$\{mod_id\}\.mixins\.json"') {
    throw 'Core Mixin config is not registered in neoforge.mods.toml.'
}
if ($modsToml -match 'config="\$\{mod_id\}\.(create|sable)\.mixins\.json"|modId="(create|sable)"') {
    throw 'Optional Create/Sable config or dependency is still registered.'
}

$mixinPath = Join-Path $root 'src/main/resources/antiesp.mixins.json'
$mixin = Get-Content -LiteralPath $mixinPath -Raw | ConvertFrom-Json
$expectedMixins = @(
    'PlayerChunkSenderMixin',
    'ServerGamePacketListenerImplMixin',
    'ClientboundLevelChunkPacketDataAccessor',
    'ClientboundLevelChunkPacketDataBlockEntityInfoAccessor',
    'ClientboundSectionBlocksUpdatePacketAccessor',
    'ServerCommonPacketListenerImplMixin'
)
foreach ($name in $expectedMixins) {
    if ($mixin.mixins -notcontains $name) {
        throw "Required core Mixin is not listed: $name"
    }
}
if (@($mixin.mixins).Count -ne $expectedMixins.Count) {
    throw 'Unexpected Mixin entry exists in the core config.'
}

Require-Text 'src/main/java/com/example/examplemod/mixin/PlayerChunkSenderMixin.java' 'sendNextChunks\(Lnet/minecraft/server/level/ServerPlayer;\)V' 'Chunk sender redirect target is missing.'
Require-Text 'src/main/java/com/example/examplemod/mixin/ServerCommonPacketListenerImplMixin.java' 'send\(Lnet/minecraft/network/protocol/Packet;\)V' 'Outgoing packet sanitizer hook is missing.'
Require-Text 'src/main/java/com/example/examplemod/mixin/ServerGamePacketListenerImplMixin.java' 'handlePlayerAction\(Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket;\)V' 'Hidden mining packet hook is missing.'
Require-Text 'src/main/java/com/example/examplemod/mixin/ServerCommonPacketListenerImplMixin.java' 'original\.alwaysShow\(\)' 'Particle reconstruction does not preserve alwaysShow.'
Require-Text 'src/main/java/com/example/examplemod/mixin/PlayerChunkSenderMixin.java' 'sendLightDataTo\(' 'NeoForge auxiliary-light send path was removed.'
Require-Text 'src/main/java/com/example/examplemod/mixin/PlayerChunkSenderMixin.java' 'EventHooks\.fireChunkSent\(' 'NeoForge chunk-sent event is not fired.'

$packPath = Join-Path $root 'src/main/resources/pack.mcmeta'
$pack = Get-Content -LiteralPath $packPath -Raw | ConvertFrom-Json
if (($pack.pack.min_format -join ',') -ne '75,0' -or ($pack.pack.max_format -join ',') -ne '75,0') {
    throw 'pack.mcmeta must declare the exact Minecraft 1.21.11 resource format 75.0.'
}
if (($pack.pack.supported_formats -join ',') -ne '75,81') {
    throw 'pack.mcmeta must declare supported_formats [75, 81] for the 1.21.11-compatible pack range.'
}

$requiredFiles = @(
    'gradlew',
    'gradlew.bat',
    'gradle/wrapper/gradle-wrapper.jar',
    'src/main/resources/antiesp.mixins.json',
    'src/main/resources/pack.mcmeta',
    'src/main/java/com/example/examplemod/SubLevelCompatibility.java'
)
foreach ($relative in $requiredFiles) {
    if (-not (Test-Path -LiteralPath (Join-Path $root $relative))) {
        throw "Required port file is missing: $relative"
    }
}

Write-Host 'PASS: Minecraft 1.21.11 / NeoForge 21.11.48 / Java 21 settings.' -ForegroundColor Green
Write-Host 'PASS: NeoGradle, Gradle Wrapper and Parchment versions.' -ForegroundColor Green
Write-Host 'PASS: Identifier migration and core-only dependency isolation.' -ForegroundColor Green
Write-Host 'PASS: Required network Mixin hooks, particle flags and auxiliary-light path.' -ForegroundColor Green
Write-Host 'PASS: Mixin registration and 1.21.11 pack metadata.' -ForegroundColor Green
Write-Warning 'Static source/configuration validation only. This script does not compile, apply Mixins or test gameplay.'
