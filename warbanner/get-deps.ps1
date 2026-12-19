$ErrorActionPreference = "Stop"

# Downloads the exact Minecraft 1.21.1 / NeoForge dependencies, EMF/ETF,
# and the two Fresh Animations resource packs.
$mods = Join-Path $PSScriptRoot "run\mods"
$packs = Join-Path $PSScriptRoot "run\resourcepacks"
New-Item -ItemType Directory -Force $mods, $packs | Out-Null

# Fresh Action is separate from Fresh Animations and must not be installed.
Get-ChildItem $mods -Filter "*freshaction*.jar" -File -ErrorAction SilentlyContinue | Remove-Item -Force

# Remove prior copies first so a wrong-version JAR cannot remain beside the correct one.
$modPatterns = @(
    "forgified-fabric-api-*.jar",
    "cloth-config-*.jar",
    "PlayerAnimationLib*.jar",
    "player-animation-library*.jar",
    "entity_model_features-*.jar",
    "entity_texture_features-*.jar"
)
foreach ($pattern in $modPatterns) {
    Get-ChildItem $mods -Filter $pattern -File -ErrorAction SilentlyContinue | Remove-Item -Force
}

function Get-ModrinthFile([string]$Project, [string]$VersionNumber, [string]$Loader, [string]$Destination) {
    $url = "https://api.modrinth.com/v2/project/$Project/version"
    $versions = @(Invoke-RestMethod -Uri $url)

    # Pin the release identity, not just a broad game-version tag. Some projects
    # list several 1.21.x releases and Modrinth's newest compatible-looking entry
    # may actually target 1.21.9 or 1.21.11.
    $version = $versions | Where-Object {
        $_.version_number -eq $VersionNumber -and
        ($Loader -eq "" -or $_.loaders -contains $Loader) -and
        $_.files -and $_.files.Count -gt 0
    } | Select-Object -First 1

    if (-not $version) {
        throw "Pinned release '$VersionNumber' was not found for Modrinth project '$Project' (loader '$Loader')."
    }

    $file = $version.files | Where-Object {
        $_.primary -and $_.url -and $_.filename
    } | Select-Object -First 1
    if (-not $file) {
        $file = $version.files | Where-Object { $_.url -and $_.filename } | Select-Object -First 1
    }
    if (-not $file) {
        throw "Modrinth returned no downloadable file for '$Project' version '$VersionNumber'."
    }

    # Hard stop if the returned artifact doesn't match the pinned Minecraft target.
    $allowed = switch ($Project) {
        "forgified-fabric-api" { $file.filename -match '0\.116\.15.*1\.21\.1' }
        "cloth-config" { $file.filename -match '^cloth-config-15\.0\.166-neoforge\.jar$' }
        "player-animation-library" { $file.filename -match 'PlayerAnimationLibNeoforge-1\.1\.6\+mc\.1\.21\.1\.jar$' }
        "entity-model-features" { $file.filename -match 'entity_model_features-3\.3\.16-neoforge-1\.21\.jar$' }
        "entitytexturefeatures" { $file.filename -match 'entity_texture_features-7\.2\.10-1\.21-neoforge\.jar$' }
        default { $true }
    }
    if (-not $allowed) {
        throw "Pinned release '$VersionNumber' returned unexpected file '$($file.filename)'; refusing to install it."
    }

    $output = Join-Path $Destination $file.filename
    Invoke-WebRequest -Uri $file.url -OutFile $output
    Write-Host "Downloaded $($file.filename)"
}

# Explicit Minecraft 1.21.1 / NeoForge releases. Do not auto-select newest versions.
Get-ModrinthFile -Project "forgified-fabric-api" -VersionNumber "0.116.15+2.3.6+1.21.1" -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "cloth-config" -VersionNumber "15.0.166+neoforge" -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "player-animation-library" -VersionNumber "1.1.6" -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "entity-model-features" -VersionNumber "3.3.16-neoforge-1.21" -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "entitytexturefeatures" -VersionNumber "7.2.10-neoforge-1.21" -Loader "neoforge" -Destination $mods
# Resource packs have no mod-loader field and commonly publish against the 1.21.x family.
Get-ModrinthFile -Project "fresh-animations" -GameVersion "1.21.1" -Loader "" -Destination $packs -AllowVersionFamily $true
Get-ModrinthFile -Project "fa-player-extension" -GameVersion "1.21.1" -Loader "" -Destination $packs -AllowVersionFamily $true

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."
