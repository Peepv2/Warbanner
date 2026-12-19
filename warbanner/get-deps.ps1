$ErrorActionPreference = "Stop"

# Downloads the exact Minecraft 1.21.1 / NeoForge dependencies, EMF/ETF,
# and the two Fresh Animations resource packs.
$mods = Join-Path $PSScriptRoot "run\mods"
$packs = Join-Path $PSScriptRoot "run\resourcepacks"
New-Item -ItemType Directory -Force $mods, $packs | Out-Null

# Fresh Action is separate from Fresh Animations and must not be installed.
Get-ChildItem $mods -Filter "*freshaction*.jar" -File -ErrorAction SilentlyContinue | Remove-Item -Force

# Remove prior copies so incompatible versions cannot remain beside the correct ones.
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

function Get-ModrinthFile([string]$Project, [string]$ExpectedFilePattern, [string]$Loader, [string]$Destination) {
    $url = "https://api.modrinth.com/v2/project/$Project/version"
    $versions = @(Invoke-RestMethod -Uri $url)

    $matches = @(
        foreach ($version in $versions) {
            if ($Loader -ne "" -and $version.loaders -notcontains $Loader) { continue }
            foreach ($candidate in $version.files) {
                if ($candidate.url -and $candidate.filename -match $ExpectedFilePattern) {
                    [pscustomobject]@{ File = $candidate }
                }
            }
        }
    )

    if ($matches.Count -eq 0) {
        throw "No exact compatible artifact matching '$ExpectedFilePattern' found for Modrinth project '$Project'."
    }

    $file = ($matches | Select-Object -First 1).File
    if ($file.filename -match '(^|[^0-9])26\.|mc\.26\.|1\.21\.(?:[2-9]|1[0-9])') {
        throw "Refusing non-1.21.1 artifact '$($file.filename)' for '$Project'."
    }

    $output = Join-Path $Destination $file.filename
    Invoke-WebRequest -Uri $file.url -OutFile $output
    Write-Host "Downloaded $($file.filename)"
}

Get-ModrinthFile -Project "forgified-fabric-api" -ExpectedFilePattern '^forgified-fabric-api-0\.116\.15\+2\.3\.6\+1\.21\.1\.jar$' -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "cloth-config" -ExpectedFilePattern '^cloth-config-15\.0\.166-neoforge\.jar$' -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "player-animation-library" -ExpectedFilePattern '^PlayerAnimationLibNeoforge-1\.1\.6\+mc\.1\.21\.1\.jar$' -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "entity-model-features" -ExpectedFilePattern '^entity_model_features-3\.3\.16-1\.21-neoforge\.jar$' -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "entitytexturefeatures" -ExpectedFilePattern '^entity_texture_features-7\.2\.10-1\.21-neoforge\.jar$' -Loader "neoforge" -Destination $mods

function Get-ModrinthPack([string]$Project, [string]$Destination, [string]$ExpectedFilePattern) {
    $versions = @(Invoke-RestMethod -Uri "https://api.modrinth.com/v2/project/$Project/version")
    $files = @(
        foreach ($version in $versions) {
            foreach ($candidate in $version.files) {
                if ($candidate.url -and $candidate.filename -match $ExpectedFilePattern) {
                    [pscustomobject]@{ File = $candidate }
                }
            }
        }
    )

    if ($files.Count -eq 0) {
        throw "No resource-pack file matching '$ExpectedFilePattern' found for '$Project'."
    }

    $file = ($files | Select-Object -First 1).File
    # Remove previous versions of this pack so an incompatible zip cannot remain enabled.
    $baseName = [System.IO.Path]::GetFileNameWithoutExtension($file.filename)
    $prefix = if ($Project -eq "fresh-animations") { "FreshAnimations_" } else { "FA+Player-" }
    Get-ChildItem $Destination -Filter "$prefix*.zip" -File -ErrorAction SilentlyContinue | Remove-Item -Force

    $output = Join-Path $Destination $file.filename
    Invoke-WebRequest -Uri $file.url -OutFile $output
    Write-Host "Downloaded $($file.filename)"
}

Get-ModrinthPack -Project "fresh-animations" -Destination $packs -ExpectedFilePattern '^FreshAnimations_.*_1\.20\+\.zip
Get-ModrinthPack -Project "fa-player-extension" -Destination $packs -ExpectedFilePattern '^FA\+Player-v1\.1\.zip

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."

Get-ModrinthPack -Project "fa-player-extension" -Destination $packs

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."


Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."

Get-ModrinthPack -Project "fa-player-extension" -Destination $packs

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."
