param([string]$OutputPath)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
if (!$OutputPath) {
    $OutputPath = Join-Path $projectRoot 'artifacts/quiet-reader-source.zip'
}
$OutputPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputPath)
if ([IO.Path]::GetExtension($OutputPath) -ne '.zip') { throw 'The output must be a ZIP file.' }

$paths = @(
    '.gitignore', 'README.md', 'DEVELOPMENT.md',
    'build.gradle', 'settings.gradle', 'gradle.properties',
    'app/build.gradle', 'app/proguard-rules.pro', 'app/src', 'scripts'
)
$relativePaths = & git -C $projectRoot -c core.quotepath=false ls-files --cached --others --exclude-standard -- @paths
if ($LASTEXITCODE -ne 0 -or !$relativePaths) { throw 'Could not identify source files in the working tree.' }

# Include current edits, but exclude local data and generated files. The only
# bundled PKCS#12 is the public, test-only loopback certificate.
$testCertificate = 'app/src/androidTest/assets/loopback-cancellation-test.p12'
$files = @(foreach ($relative in ($relativePaths | Sort-Object -Unique)) {
    if ($relative -match '(^|/)([.]env(?:[.]|$)|local[.]properties|password[.]xml|build|artifacts|[.]tools|[.]gradle|[.]cxx|__pycache__)(/|$)' -or
        ($relative -ne $testCertificate -and $relative -match '[.](jks|keystore|p12|pfx|pem|key|apk|aab|zip|pyc)$')) { continue }
    $path = Join-Path $projectRoot $relative
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { continue }
    $file = Get-Item -LiteralPath $path -Force
    if ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Unexpected source link: $relative" }
    [pscustomobject]@{ Relative = $relative; Path = $file.FullName }
})

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$destination = Split-Path -Parent $OutputPath
[IO.Directory]::CreateDirectory($destination) | Out-Null
$temporary = Join-Path $destination ('.source-package-' + [Guid]::NewGuid().ToString('N') + '.zip')
try {
    $archive = [IO.Compression.ZipFile]::Open($temporary, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($file in $files) {
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
                $archive, $file.Path, ('quiet-reader/' + $file.Relative), [IO.Compression.CompressionLevel]::Optimal
            ) | Out-Null
        }
    } finally {
        $archive.Dispose()
    }
    Move-Item -LiteralPath $temporary -Destination $OutputPath -Force
} finally {
    if (Test-Path -LiteralPath $temporary -PathType Leaf) { Remove-Item -LiteralPath $temporary }
}
Get-Item -LiteralPath $OutputPath | Select-Object FullName, Length
