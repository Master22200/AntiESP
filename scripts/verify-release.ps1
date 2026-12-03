$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$sourceRoot = Join-Path $projectRoot 'src\main'
$jarPath = Join-Path $projectRoot 'build\libs\antiesp-1.0.0.jar'

# -----------------------------------------------------------------------------
# Source-level release gates. These checks must run before opening the JAR so
# stale files left by extracting over an older working directory are detected.
# -----------------------------------------------------------------------------
$deferredService = Join-Path $sourceRoot 'resources\META-INF\services\dev.ryanhcode.sable.companion.SableCompanion'
if (Test-Path -LiteralPath $deferredService) {
    throw 'Sable ServiceLoader provider must not be present in the 1.20.1 release.'
}

$sableMixinConfig = Join-Path $sourceRoot 'resources\antiesp.sable.mixins.json'
if (Test-Path -LiteralPath $sableMixinConfig) {
    throw 'Sable Mixin config must not be present in the 1.20.1 release.'
}

$obsoleteCreateMixins = @(
    (Join-Path $sourceRoot 'java\com\example\examplemod\mixin\CreateAbstractContraptionEntityMixin.java'),
    (Join-Path $sourceRoot 'java\com\example\examplemod\mixin\CreateContraptionBlockChangedPacketMixin.java')
)
foreach ($obsoletePath in $obsoleteCreateMixins) {
    if (Test-Path -LiteralPath $obsoletePath) {
        throw "Obsolete Create ore-masking Mixin source remains: $obsoletePath"
    }
}

$buildGradlePath = Join-Path $projectRoot 'build.gradle'
$buildGradleSource = Get-Content -LiteralPath $buildGradlePath -Raw
if ($buildGradleSource.Contains('src/sable_companion')) {
    throw 'Sable companion source must not be included in the 1.20.1 release.'
}

$oreGuardPath = Join-Path $sourceRoot 'java\com\example\examplemod\mixin\ServerGamePacketListenerImplMixin.java'
$oreGuardSource = Get-Content -LiteralPath $oreGuardPath -Raw
if ($oreGuardSource -notmatch 'HiddenOreMiningGuard\.isHiddenOre') {
    throw 'Direct hidden-ore mining guard is not wired into ServerGamePacketListenerImplMixin.'
}

$oreManagerPath = Join-Path $sourceRoot 'java\com\example\examplemod\OreVisibilityManager.java'
$oreManagerSource = Get-Content -LiteralPath $oreManagerPath -Raw
if ($oreManagerSource -match 'SealedOreCache\.removeChunk') {
    throw 'Unbounded whole-cache chunk scan remains in OreVisibilityManager.'
}

# -----------------------------------------------------------------------------
# Production JAR validation.
# -----------------------------------------------------------------------------
if (-not (Test-Path -LiteralPath $jarPath -PathType Leaf)) {
    throw "Production JAR not found: $jarPath. Run clean build first."
}

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$archive = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $jarPath).Path)
try {
    $entryNames = @($archive.Entries | ForEach-Object { $_.FullName })

    $requiredEntries = @(
        'META-INF/MANIFEST.MF',
        'META-INF/mods.toml',
        'antiesp.mixins.json',
        'antiesp.create.mixins.json',
        'antiesp.refmap.json',
        'pack.mcmeta',
        'com/example/examplemod/HiddenOreMiningGuard.class',
        'com/example/examplemod/CreateContraptionIntegration.class',
        'com/example/examplemod/mixin/CreateContraptionMixin.class'
    )
    $missingEntries = @($requiredEntries | Where-Object { $_ -notin $entryNames })
    if ($missingEntries.Count -gt 0) {
        throw "Missing required production JAR entries:`n - $($missingEntries -join "`n - ")"
    }

    $forbiddenEntries = @(
        'antiesp.sable.mixins.json',
        'com/example/examplemod/mixin/SableSubLevelAssemblyHelperMixin.class',
        'com/example/examplemod/mixin/CreateAbstractContraptionEntityMixin.class',
        'com/example/examplemod/mixin/CreateContraptionBlockChangedPacketMixin.class'
    )
    $foundForbidden = @($forbiddenEntries | Where-Object { $_ -in $entryNames })
    if ($foundForbidden.Count -gt 0) {
        throw "Deferred or obsolete integration entries remain in the JAR:`n - $($foundForbidden -join "`n - ")"
    }

    $sableClasses = @($entryNames | Where-Object { $_ -like 'dev/ryanhcode/sable/*' })
    if ($sableClasses.Count -gt 0) {
        throw 'Sable companion classes are still packaged in the production JAR.'
    }
    $sableServices = @($entryNames | Where-Object { $_ -like 'META-INF/services/dev.ryanhcode.sable.*' })
    if ($sableServices.Count -gt 0) {
        throw 'Sable ServiceLoader provider is still packaged in the production JAR.'
    }

    $manifestEntry = $archive.GetEntry('META-INF/MANIFEST.MF')
    $manifestReader = [System.IO.StreamReader]::new($manifestEntry.Open())
    try {
        $manifest = $manifestReader.ReadToEnd()
    }
    finally {
        $manifestReader.Dispose()
    }
    # Java manifest continuation lines begin with one space.
    $normalizedManifest = $manifest.Replace("`r`n ", '').Replace("`n ", '')
    $expectedMixinConfigs = '(?m)^MixinConfigs:\s*antiesp\.mixins\.json,antiesp\.create\.mixins\.json\s*$'
    if ($normalizedManifest -notmatch $expectedMixinConfigs) {
        throw "Unexpected MixinConfigs manifest entry:`n$manifest"
    }
    if ($normalizedManifest -match 'antiesp\.sable\.mixins\.json') {
        throw 'Sable Mixin config must remain outside the 1.20.1 release.'
    }

    $modsEntry = $archive.GetEntry('META-INF/mods.toml')
    $modsReader = [System.IO.StreamReader]::new($modsEntry.Open())
    try {
        $modsToml = $modsReader.ReadToEnd()
    }
    finally {
        $modsReader.Dispose()
    }
    $createDependencyPattern = '(?s)modId="create"\s*mandatory=false\s*versionRange="\[6\.0\.8,6\.1\.0\)"'
    if ($modsToml -notmatch $createDependencyPattern) {
        throw 'Create must remain an optional dependency with tested version range [6.0.8,6.1.0).'
    }
    if ($modsToml -match '(?i)modId="sable"|aeronautics') {
        throw 'Sable/Aeronautics must not be declared as release dependencies.'
    }

    $createConfigEntry = $archive.GetEntry('antiesp.create.mixins.json')
    $createConfigReader = [System.IO.StreamReader]::new($createConfigEntry.Open())
    try {
        $createConfig = $createConfigReader.ReadToEnd() | ConvertFrom-Json
    }
    finally {
        $createConfigReader.Dispose()
    }
    $createMixins = @($createConfig.mixins)
    if ($createConfig.required -ne $false -or $createMixins.Count -ne 1 -or $createMixins[0] -ne 'CreateContraptionMixin') {
        throw 'Create config must be optional and contain only CreateContraptionMixin.'
    }

    $packEntry = $archive.GetEntry('pack.mcmeta')
    $packReader = [System.IO.StreamReader]::new($packEntry.Open())
    try {
        $packMetadata = $packReader.ReadToEnd() | ConvertFrom-Json
    }
    finally {
        $packReader.Dispose()
    }
    if ($packMetadata.pack.pack_format -ne 15) {
        throw "Wrong pack_format: $($packMetadata.pack.pack_format); expected 15 for Minecraft 1.20.1."
    }

    Write-Host 'PASS: required production JAR entries, classes and refmap are present.' -ForegroundColor Green
    Write-Host 'PASS: manifest registers core + Create Mixin configs only.' -ForegroundColor Green
    Write-Host 'PASS: Create is optional; Sable/Aeronautics are excluded.' -ForegroundColor Green
    Write-Host 'PASS: obsolete Create ore-masking mixins are absent.' -ForegroundColor Green
    Write-Host 'PASS: hidden ore mining guard is included and wired.' -ForegroundColor Green
    Write-Host 'PASS: pack.mcmeta format 15 is packaged.' -ForegroundColor Green
    Write-Warning 'This script validates source gates and JAR structure; it does not certify packet side-channel security or multiplayer performance.'
    Write-Host "JAR: $jarPath"
    Get-FileHash -LiteralPath $jarPath -Algorithm SHA256 | Format-List
}
finally {
    $archive.Dispose()
}
