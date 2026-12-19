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

function Get-ModrinthFile([string]$Project, [string]$GameVersion, [string]$Loader, [string]$Destination, [bool]$AllowVersionFamily = $false) {
    $url = "https://api.modrinth.com/v2/project/$Project/version"
    $versions = @(Invoke-RestMethod -Uri $url)

    # Filter the actual downloadable filenames before selecting a version.
    # Modrinth metadata can list broad game compatibility while its newest file
    # is built for a different Minecraft generation (for example 26.2).
    $candidates = @($versions | Where-Object {
        $gameMatch = $_.game_versions -contains $GameVersion
        if ($AllowVersionFamily) {
            $gameMatch = $gameMatch -or ($_.game_versions -contains "1.21.x")
        }

        $compatibleFiles = @($_.files | Where-Object {
            $_.url -and $_.filename -and
            $_.filename -notmatch '(^|[^0-9])26\.' -and
            $_.filename -notmatch 'mc\.26\.'
        })

        $gameMatch -and
        ($Loader -eq "" -or $_.loaders -contains $Loader) -and
        $compatibleFiles.Count -gt 0 -and
        $_.version_number -notmatch '(^|[.+-])26\.'
    })

    $version = $candidates | Select-Object -First 1
    if (-not $version) {
        throw "No compatible Minecraft $GameVersion release found for Modrinth project '$Project' (loader '$Loader')."
    }

    $file = $version.files | Where-Object {
        $_.primary -and
        $_.url -and $_.filename -and
        $_.filename -notmatch '(^|[^0-9])26\.' -and
        $_.filename -notmatch 'mc\.26\.'
    } | Select-Object -First 1
    if (-not $file) {
        $file = $version.files | Where-Object {
            $_.url -and $_.filename -and
            $_.filename -notmatch '(^|[^0-9])26\.' -and
            $_.filename -notmatch 'mc\.26\.'
        } | Select-Object -First 1
    }
    if (-not $file) {
        throw "Modrinth returned no compatible downloadable file for '$Project'."
    }

    $output = Join-Path $Destination $file.filename
    Invoke-WebRequest -Uri $file.url -OutFile $output
    Write-Host "Downloaded $($file.filename)"
}
# Mods must explicitly declare Minecraft 1.21.1 and NeoForge.
foreach ($slug in "forgified-fabric-api", "cloth-config", "player-animation-library", "entity-model-features", "entitytexturefeatures") {
    Get-ModrinthFile -Project $slug -GameVersion "1.21.1" -Loader "neoforge" -Destination $mods
}

# Resource packs have no mod-loader field and commonly publish against the 1.21.x family.
Get-ModrinthFile -Project "fresh-animations" -GameVersion "1.21.1" -Loader "" -Destination $packs -AllowVersionFamily $true
Get-ModrinthFile -Project "fa-player-extension" -GameVersion "1.21.1" -Loader "" -Destination $packs -AllowVersionFamily $true

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."
