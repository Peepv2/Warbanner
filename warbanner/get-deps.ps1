# Downloads KCC's required libraries and the two Fresh Animations resource packs.
$mods = Join-Path $PSScriptRoot "run\mods"
$packs = Join-Path $PSScriptRoot "run\resourcepacks"
New-Item -ItemType Directory -Force $mods, $packs | Out-Null

# Fresh Action is a separate mod, not the Fresh Animations resource pack; remove any old local copy.
Get-ChildItem $mods -Filter "*freshaction*.jar" -File -ErrorAction SilentlyContinue | Remove-Item -Force

foreach ($slug in "forgified-fabric-api", "cloth-config", "player-animation-library", "entity-model-features", "entitytexturefeatures") {
    $url = "https://api.modrinth.com/v2/project/$slug/version?loaders=%5B%22neoforge%22%5D&game_versions=%5B%221.21.1%22%5D"
    $version = @(Invoke-RestMethod $url)[0]
    $file = $version.files | Where-Object primary | Select-Object -First 1
    if (-not $file) { $file = $version.files[0] }
    Invoke-WebRequest $file.url -OutFile (Join-Path $mods $file.filename)
    Write-Host "Got mod $($file.filename)"
}

foreach ($slug in "fresh-animations", "fa-player-extension") {
    $url = "https://api.modrinth.com/v2/project/$slug/version?loaders=%5B%22minecraft%22%5D&game_versions=%5B%221.21.x%22%5D"
    $versions = @(Invoke-RestMethod $url)
    if ($versions.Count -eq 0) { throw "No Minecraft 1.21.1 resource-pack release found for $slug." }
    $version = $versions[0]
    $file = $version.files | Where-Object primary | Select-Object -First 1
    if (-not $file) { $file = $version.files[0] }
    Invoke-WebRequest $file.url -OutFile (Join-Path $packs $file.filename)
    Write-Host "Got resource pack $($file.filename)"
}

Write-Host "Enable both packs in Options > Resource Packs. Put Player Extension above Fresh Animations."
