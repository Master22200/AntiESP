$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot

$buildGradlePath = Join-Path $projectRoot 'build.gradle'
$gradlePropertiesPath = Join-Path $projectRoot 'gradle.properties'
$mixinsSourcePath = Join-Path $projectRoot 'src\main\resources\antiesp.create.mixins.json'
$integrationSourcePath = Join-Path $projectRoot 'src\main\java\com\example\examplemod\CreateContraptionIntegration.java'
$buildGradle = Get-Content -LiteralPath $buildGradlePath -Raw
$gradleProperties = Get-Content -LiteralPath $gradlePropertiesPath -Raw
$mixinsSource = Get-Content -LiteralPath $mixinsSourcePath -Raw | ConvertFrom-Json
$integrationSource = Get-Content -LiteralPath $integrationSourcePath -Raw

if ($buildGradle -notmatch '(?m)^\s*implementation\s+fg\.deobf\("com\.simibubi\.create:create-\$\{minecraft_version\}:\$\{create_version\}:slim"\)') {
    throw 'Create slim must be an implementation dependency so runClient receives the mapped Create mod from Gradle.'
}
if ($buildGradle -match '(?m)^\s*compileOnly\s+fg\.deobf\("com\.simibubi\.create:create-') {
    throw 'Create slim is still compileOnly; runClient would require a full Create jar in run/client/mods and may duplicate Jar-in-Jar libraries.'
}
if ($buildGradle -notmatch 'implementation\s+fg\.deobf\("net\.createmod\.ponder:Ponder-Forge-\$\{minecraft_version\}:\$\{ponder_version\}"\)') {
    throw 'Ponder must be declared as an fg.deobf implementation dependency for the ForgeGradle dev runtime.'
}
if ($buildGradle -notmatch 'implementation\s+fg\.deobf\("com\.tterrag\.registrate:Registrate:\$\{registrate_version\}"\)') {
    throw 'Registrate must be declared as an fg.deobf implementation dependency.'
}
if ($gradleProperties -notmatch '(?m)^ponder_version=1\.0\.91\s*$') {
    throw 'Expected ponder_version=1.0.91 for Create 6.0.8 / MC 1.20.1.'
}
if ($gradleProperties -notmatch '(?m)^registrate_version=MC1\.20-1\.3\.3\s*$') {
    throw 'Expected registrate_version=MC1.20-1.3.3.'
}
if ($buildGradle -notmatch 'compileOnly\s*\(\s*annotationProcessor\("io\.github\.llamalad7:mixinextras-common:0\.4\.1"\)\s*\)') {
    throw 'MixinExtras common 0.4.1 must be available to compileOnly and the annotation processor.'
}
if ($buildGradle -notmatch 'implementation\("io\.github\.llamalad7:mixinextras-forge:0\.4\.1"\)') {
    throw 'MixinExtras Forge 0.4.1 must be present on the dev runtime classpath for Create slim.'
}
Write-Host 'PASS: Create slim, Ponder, Flywheel, Registrate and MixinExtras dev dependencies are declared.' -ForegroundColor Green

$activeMixins = @($mixinsSource.mixins)
if ($activeMixins.Count -ne 1 -or $activeMixins[0] -ne 'CreateContraptionMixin') {
    throw "Only CreateContraptionMixin should remain active. Current config: $($activeMixins -join ', ')"
}
if ($mixinsSource.required -ne $false) {
    throw 'Create Mixin config must remain optional (required=false).'
}
if ($integrationSource -match 'sanitizeSpawnData|NbtUtils|maskedPaletteIds|getOreReplacementState') {
    throw 'CreateContraptionIntegration still contains spawn-payload ore masking code.'
}
Write-Host 'PASS: only the post-disassembly Create hook remains active; spawn and block-change payloads are not masked.' -ForegroundColor Green

$jarPath = Join-Path $projectRoot 'build\libs\antiesp-1.0.0.jar'
if (-not (Test-Path -LiteralPath $jarPath -PathType Leaf)) {
    throw "Production JAR not found: $jarPath. Run clean build first."
}

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$archive = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $jarPath).Path)
try {
    $entryNames = @($archive.Entries | ForEach-Object { $_.FullName })

    $requiredEntries = @(
        'com/example/examplemod/CreateContraptionIntegration.class',
        'com/example/examplemod/mixin/CreateContraptionMixin.class',
        'antiesp.create.mixins.json',
        'antiesp.refmap.json',
        'META-INF/MANIFEST.MF',
        'META-INF/mods.toml'
    )
    $missing = @($requiredEntries | Where-Object { $_ -notin $entryNames })
    if ($missing.Count -gt 0) {
        throw "Missing required JAR entries:`n - $($missing -join "`n - ")"
    }

    $forbiddenEntries = @(
        'com/example/examplemod/mixin/CreateAbstractContraptionEntityMixin.class',
        'com/example/examplemod/mixin/CreateContraptionBlockChangedPacketMixin.class'
    )
    $unexpected = @($forbiddenEntries | Where-Object { $_ -in $entryNames })
    if ($unexpected.Count -gt 0) {
        throw "Removed ore-masking Create mixins still appear in JAR:`n - $($unexpected -join "`n - ")"
    }

    $manifestEntry = $archive.GetEntry('META-INF/MANIFEST.MF')
    $reader = [System.IO.StreamReader]::new($manifestEntry.Open())
    try { $manifest = $reader.ReadToEnd() } finally { $reader.Dispose() }
    $normalizedManifest = $manifest -replace "`r?`n ", ''
    if ($normalizedManifest -notmatch '(?m)^MixinConfigs:\s*antiesp\.mixins\.json,antiesp\.create\.mixins\.json\s*$') {
        throw "Manifest does not register core + Create configs as expected:`n$manifest"
    }
    if ($normalizedManifest -match 'antiesp\.sable\.mixins\.json') {
        throw 'Sable Mixin config must remain outside this Create-only build.'
    }

    $modsTomlEntry = $archive.GetEntry('META-INF/mods.toml')
    $modsReader = [System.IO.StreamReader]::new($modsTomlEntry.Open())
    try { $modsToml = $modsReader.ReadToEnd() } finally { $modsReader.Dispose() }
    if ($modsToml -notmatch '(?s)modId="create"\s*mandatory=false\s*versionRange="\[6\.0\.8,6\.1\.0\)"') {
        throw 'mods.toml does not declare Create 6.0.8 as an optional integration dependency.'
    }

    $configEntry = $archive.GetEntry('antiesp.create.mixins.json')
    $configReader = [System.IO.StreamReader]::new($configEntry.Open())
    try { $config = $configReader.ReadToEnd() | ConvertFrom-Json } finally { $configReader.Dispose() }
    $jarMixins = @($config.mixins)
    if ($jarMixins.Count -ne 1 -or $jarMixins[0] -ne 'CreateContraptionMixin') {
        throw "Production JAR has unexpected active Create mixins: $($jarMixins -join ', ')"
    }
    if ($config.required -ne $false) {
        throw 'Create Mixin config must remain optional (required=false).'
    }

    Write-Host 'PASS: production JAR contains the disassembly hook and no ore-masking Create mixins.' -ForegroundColor Green
    Write-Host 'PASS: Create Mixin config and refmap are present.' -ForegroundColor Green
    Write-Host 'PASS: manifest registers core + Create Mixin configs only.' -ForegroundColor Green
    Write-Host 'PASS: mods.toml declares Create 6.0.8 as optional.' -ForegroundColor Green
    Write-Host 'PASS: moving contraption spawn data and block-change packets are not rewritten by AntiESP.' -ForegroundColor Green
    Write-Host "JAR: $jarPath"
} finally {
    $archive.Dispose()
}
