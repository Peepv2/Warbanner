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

function Get-CurseForgePack([string]$FileId, [string]$FileName, [string]$Destination, [string]$Prefix) {
    # CurseForge file IDs are pinned so the installer cannot drift to a release
    # for a different Minecraft generation.
    Get-ChildItem $Destination -Filter "$Prefix*.zip" -File -ErrorAction SilentlyContinue | Remove-Item -Force
    $url = "https://www.curseforge.com/minecraft/texture-packs/$(
        if ($Prefix -eq "FreshAnimations_") { "fresh-animations" } else { "fa-player-extension" }
    )/download/$FileId/file"
    $output = Join-Path $Destination $FileName
    Invoke-WebRequest -Uri $url -OutFile $output
    if (-not (Test-Path $output) -or (Get-Item $output).Length -lt 10000) {
        throw "CurseForge download for '$FileName' did not produce a valid pack file."
    }
    Write-Host "Downloaded $FileName"
}

Get-CurseForgePack -FileId "9394023" -FileName "FreshAnimations_v1.11.2_1.20.zip" -Destination $packs -Prefix "FreshAnimations_"
Get-CurseForgePack -FileId "8245230" -FileName "FA+Player-v1.1.zip" -Destination $packs -Prefix "FA+Player-"

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."
