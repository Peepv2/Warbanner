$ErrorActionPreference = "Stop"

# Downloads KCC libraries, EMF/ETF, and the two Fresh Animations resource packs.
$mods = Join-Path $PSScriptRoot "run\mods"
$packs = Join-Path $PSScriptRoot "run\resourcepacks"
New-Item -ItemType Directory -Force $mods, $packs | Out-Null

# Fresh Action is a separate mod, not the Fresh Animations resource pack.
Get-ChildItem $mods -Filter "*freshaction*.jar" -File -ErrorAction SilentlyContinue | Remove-Item -Force

function Get-ModrinthFile([string]$Project, [string]$GameVersion, [string]$Loader, [string]$Destination) {
    $url = "https://api.modrinth.com/v2/project/$Project/version"
    $versions = @(Invoke-RestMethod -Uri $url)
    $version = $versions | Where-Object {
        ($_.game_versions -contains $GameVersion -or ($GameVersion -eq "1.21.1" -and $_.game_versions -contains "1.21.x")) -and
        ($Loader -eq "" -or $_.loaders -contains $Loader) -and
        $_.files -and $_.files.Count -gt 0
    } | Select-Object -First 1

    if (-not $version) {
        throw "No downloadable $GameVersion release found for Modrinth project '$Project' (loader '$Loader')."
    }

    $file = $version.files | Where-Object primary | Select-Object -First 1
    if (-not $file) { $file = $version.files | Select-Object -First 1 }
    if (-not $file.url -or -not $file.filename) {
        throw "Modrinth returned no usable file for '$Project'."
    }

    $output = Join-Path $Destination $file.filename
    Invoke-WebRequest -Uri $file.url -OutFile $output
    Write-Host "Downloaded $($file.filename)"
}

foreach ($slug in "forgified-fabric-api", "cloth-config", "player-animation-library", "entity-model-features", "entitytexturefeatures") {
    Get-ModrinthFile -Project $slug -GameVersion "1.21.1" -Loader "neoforge" -Destination $mods
}

# Resource-pack projects do not use the Minecraft mod loader filter.
Get-ModrinthFile -Project "fresh-animations" -GameVersion "1.21.1" -Loader "" -Destination $packs
Get-ModrinthFile -Project "fa-player-extension" -GameVersion "1.21.1" -Loader "" -Destination $packs

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."
