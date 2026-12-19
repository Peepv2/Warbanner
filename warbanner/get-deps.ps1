# Downloads the libraries Kingdom Come Combat needs into run\mods,
# plus the client-side first-person model compatibility fix used for testing.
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

# First Person: Player Extension Compat 1.3.2 for Minecraft 1.21.1 / NeoForge.
# Client-side helper for First-person Model + EMF player models (e.g. Fresh Animations: Player Extension).
$fpCompatName = "fpm-emf-head-fix-neoforge-1.21.1-1.3.2.jar"
$fpCompatPath = Join-Path $dest $fpCompatName
$fpCompatUrl = "https://edge.forgecdn.net/files/10128/960/$fpCompatName"

Invoke-WebRequest $fpCompatUrl -OutFile $fpCompatPath
if (-not (Test-Path $fpCompatPath) -or (Get-Item $fpCompatPath).Length -lt 10000) {
    Remove-Item $fpCompatPath -Force -ErrorAction SilentlyContinue
    throw "First Person: Player Extension Compat download is missing or unexpectedly small."
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::OpenRead($fpCompatPath)
try {
    if ($archive.Entries.Count -eq 0) { throw "The downloaded compatibility mod JAR is empty." }
}
finally {
    $archive.Dispose()
}
Write-Host "Got $fpCompatName (JAR archive verified)"
