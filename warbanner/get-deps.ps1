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

function Get-ModrinthFile([string]$Project, [string]$ExpectedFilePattern, [string]$Loader, [string]$Destination) {
    $url = "https://api.modrinth.com/v2/project/$Project/version"
    $versions = @(Invoke-RestMethod -Uri $url)

    # Select by the exact artifact filename, not version_number. Modrinth's
    # current version feed has returned mismatched files for some version entries.
    $matches = @(
        foreach ($version in $versions) {
            if ($Loader -ne "" -and $version.loaders -notcontains $Loader) { continue }
            foreach ($candidate in $version.files) {
                if ($candidate.url -and $candidate.filename -match $ExpectedFilePattern) {
                    [pscustomobject]@{
                        Version = $version
                        File = $candidate
                    }
                }
            }
        }
    )

    if ($matches.Count -eq 0) {
        throw "No exact compatible artifact matching '$ExpectedFilePattern' found for Modrinth project '$Project'."
    }

    $match = $matches | Select-Object -First 1
    $file = $match.File
    if ($file.filename -match '(^|[^0-9])26\.|mc\.26\.|1\.21\.(?:[2-9]|1[0-9])') {
        throw "Refusing non-1.21.1 artifact '$($file.filename)' for '$Project'."
    }

    $output = Join-Path $Destination $file.filename
    Invoke-WebRequest -Uri $file.url -OutFile $output
    Write-Host "Downloaded $($file.filename)"
}

# Select the actual Minecraft 1.21.1 / NeoForge JAR by its exact artifact name.
Get-ModrinthFile -Project "forgified-fabric-api" -ExpectedFilePattern '^forgified-fabric-api-0\.116\.15\+2\.3\.6\+1\.21\.1\.jar$' -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "cloth-config" -ExpectedFilePattern '^cloth-config-15\.0\.166-neoforge\.jar$' -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "player-animation-library" -ExpectedFilePattern '^PlayerAnimationLibNeoforge-1\.1\.6\+mc\.1\.21\.1\.jar$' -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "entity-model-features" -ExpectedFilePattern '^entity_model_features-3\.3\.16-1\.21-neoforge\.jar
Get-ModrinthFile -Project "entitytexturefeatures" -ExpectedFilePattern '^entity_texture_features-7\.2\.10-1\.21-neoforge\.jar$' -Loader "neoforge" -Destination $mods
# Resource packs have no mod-loader field. Keep their game-version compatibility
# check separate from the pinned NeoForge mod downloads.
function Get-ModrinthPack([string]$Project, [string]$Destination) {
    $versions = @(Invoke-RestMethod -Uri "https://api.modrinth.com/v2/project/$Project/version")
    $version = $versions | Where-Object {
        ($_.game_versions -contains "1.21.1" -or $_.game_versions -contains "1.21.x") -and
        $_.version_number -notmatch '(^|[.+-])26\.' -and
        $_.files -and $_.files.Count -gt 0
    } | Select-Object -First 1
    if (-not $version) {
        throw "No Minecraft 1.21.x resource-pack release found for '$Project'."
    }
    $file = $version.files | Where-Object { $_.primary -and $_.url -and $_.filename } | Select-Object -First 1
    if (-not $file) { $file = $version.files | Where-Object { $_.url -and $_.filename } | Select-Object -First 1 }
    if (-not $file) { throw "No downloadable resource-pack file found for '$Project'." }

    $output = Join-Path $Destination $file.filename
    Invoke-WebRequest -Uri $file.url -OutFile $output
    Write-Host "Downloaded $($file.filename)"
}
Get-ModrinthPack -Project "fresh-animations" -Destination $packs
Get-ModrinthPack -Project "fa-player-extension" -Destination $packs

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."
 -Loader "neoforge" -Destination $mods
Get-ModrinthFile -Project "entitytexturefeatures" -ExpectedFilePattern '^entity_texture_features-7\.2\.10-1\.21-neoforge\.jar$' -Loader "neoforge" -Destination $mods
# Resource packs have no mod-loader field. Keep their game-version compatibility
# check separate from the pinned NeoForge mod downloads.
function Get-ModrinthPack([string]$Project, [string]$Destination) {
    $versions = @(Invoke-RestMethod -Uri "https://api.modrinth.com/v2/project/$Project/version")
    $version = $versions | Where-Object {
        ($_.game_versions -contains "1.21.1" -or $_.game_versions -contains "1.21.x") -and
        $_.version_number -notmatch '(^|[.+-])26\.' -and
        $_.files -and $_.files.Count -gt 0
    } | Select-Object -First 1
    if (-not $version) {
        throw "No Minecraft 1.21.x resource-pack release found for '$Project'."
    }
    $file = $version.files | Where-Object { $_.primary -and $_.url -and $_.filename } | Select-Object -First 1
    if (-not $file) { $file = $version.files | Where-Object { $_.url -and $_.filename } | Select-Object -First 1 }
    if (-not $file) { throw "No downloadable resource-pack file found for '$Project'." }

    $output = Join-Path $Destination $file.filename
    Invoke-WebRequest -Uri $file.url -OutFile $output
    Write-Host "Downloaded $($file.filename)"
}
Get-ModrinthPack -Project "fresh-animations" -Destination $packs
Get-ModrinthPack -Project "fa-player-extension" -Destination $packs

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."
