# Downloads the libraries Kingdom Come Combat needs into run\mods.
$dest = Join-Path $PSScriptRoot "run\mods"
New-Item -ItemType Directory -Force $dest | Out-Null

foreach ($slug in "forgified-fabric-api", "cloth-config", "player-animation-library") {
    $url = "https://api.modrinth.com/v2/project/$slug/version?loaders=%5B%22neoforge%22%5D&game_versions=%5B%221.21.1%22%5D"
    $version = @(Invoke-RestMethod $url)[0]
    $file = $version.files | Where-Object primary | Select-Object -First 1
    if (-not $file) { $file = $version.files[0] }
    Invoke-WebRequest $file.url -OutFile (Join-Path $dest $file.filename)
    Write-Host "Got $($file.filename)"
}
