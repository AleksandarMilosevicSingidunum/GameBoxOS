[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)] [string] $RollbackTag,
    [Parameter(Mandatory = $true)] [string] $OutputDirectory,
    [Parameter(Mandatory = $true)] [string] $SigningCertificatePath,
    [Parameter(Mandatory = $true)] [string] $SigningCertificatePassword
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'windows-release-version.ps1')
$rollbackVersion = ConvertTo-GameBoxPackageVersion $RollbackTag
$output = [IO.Path]::GetFullPath($OutputDirectory)
$download = Join-Path $output 'download'
$publish = Join-Path $output ("publish-{0}" -f [Guid]::NewGuid().ToString('N'))
$packagePath = Join-Path $output 'GameBoxWindows-win-x64.msix'
New-Item -ItemType Directory -Path $download -Force | Out-Null

function Download-ReleaseAssets([string[]] $patterns, [string] $destination) {
    $arguments = @('release', 'download', $RollbackTag, '--repo', $env:GITHUB_REPOSITORY, '--dir', $destination)
    foreach ($pattern in $patterns) { $arguments += @('--pattern', $pattern) }
    try { & gh @arguments; return ($LASTEXITCODE -eq 0) }
    catch { return $false }
}

function Verify-ReleaseChecksum([string] $archive, [string] $checksum) {
    if (-not (Test-Path -LiteralPath $archive -PathType Leaf) -or
        -not (Test-Path -LiteralPath $checksum -PathType Leaf)) {
        return $false
    }
    $expected = (Get-Content -LiteralPath $checksum -Raw).Trim().Split(' ')[0].ToLowerInvariant()
    $actual = (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $expected) { throw "Rollback archive checksum mismatch: $archive" }
    return $true
}

$msixDirectory = Join-Path $download 'published-msix'
New-Item -ItemType Directory -Path $msixDirectory -Force | Out-Null
if (Download-ReleaseAssets @('GameBoxWindows-win-x64.msix', 'GameBoxWindows-win-x64.msix.sha256') $msixDirectory) {
    $publishedPackage = Join-Path $msixDirectory 'GameBoxWindows-win-x64.msix'
    $publishedChecksum = Join-Path $msixDirectory 'GameBoxWindows-win-x64.msix.sha256'
    if ((Verify-ReleaseChecksum $publishedPackage $publishedChecksum)) {
        Copy-Item -LiteralPath $publishedPackage -Destination $packagePath -Force
        Copy-Item -LiteralPath $publishedChecksum -Destination ($packagePath + '.sha256') -Force
        Write-Output "Using the previously published signed MSIX for $RollbackTag."
        return
    }
}

$stableZipName = 'GameBoxWindows-win-x64.zip'
$stableZipChecksumName = "$stableZipName.sha256"
$archiveDirectory = Join-Path $download 'published-zip'
New-Item -ItemType Directory -Path $archiveDirectory -Force | Out-Null
$archiveName = $stableZipName
$archiveChecksumName = $stableZipChecksumName
$hasArchive = Download-ReleaseAssets @($archiveName, $archiveChecksumName) $archiveDirectory

if (-not $hasArchive -or -not (Verify-ReleaseChecksum (Join-Path $archiveDirectory $archiveName) (Join-Path $archiveDirectory $archiveChecksumName))) {
    Get-ChildItem -LiteralPath $archiveDirectory -File | Remove-Item -Force
    $archiveName = "GameBoxWindows-$RollbackTag-win-x64-unsigned.zip"
    $archiveChecksumName = "$archiveName.sha256"
    $hasArchive = Download-ReleaseAssets @($archiveName, $archiveChecksumName) $archiveDirectory
    if (-not $hasArchive -or -not (Verify-ReleaseChecksum (Join-Path $archiveDirectory $archiveName) (Join-Path $archiveDirectory $archiveChecksumName))) {
        throw "Release $RollbackTag has neither a signed rollback MSIX nor a checksummed Windows companion ZIP."
    }
}

Expand-Archive -LiteralPath (Join-Path $archiveDirectory $archiveName) -DestinationPath $publish -Force
if (-not (Test-Path -LiteralPath (Join-Path $publish 'GameBox.Windows.exe') -PathType Leaf)) {
    throw 'The rollback ZIP does not contain the self-contained GameBox Windows executable.'
}

$certificatePath = (Resolve-Path -LiteralPath $SigningCertificatePath).Path
$securePassword = ConvertTo-SecureString $SigningCertificatePassword -AsPlainText -Force
$certificate = Get-PfxCertificate -LiteralPath $certificatePath -Password $securePassword -NoPromptForPassword
if ($null -eq $certificate) { throw 'The production signing certificate could not be loaded for the rollback package.' }

$packageScript = Join-Path $PSScriptRoot 'package-windows-msix.ps1'
& $packageScript -PublishDirectory $publish -OutputPath $packagePath -Publisher $certificate.Subject -Version $rollbackVersion.ToString(4)

$signtool = Get-ChildItem 'C:\Program Files (x86)\Windows Kits\10\bin' -Filter signtool.exe -Recurse |
    Where-Object { $_.FullName -match '\\x64\\signtool\.exe$' } |
    Sort-Object FullName -Descending |
    Select-Object -First 1
if ($null -eq $signtool) { throw 'signtool.exe was not found to sign the rollback MSIX.' }
& $signtool.FullName sign /fd SHA256 /td SHA256 /tr http://timestamp.digicert.com /f $certificatePath /p $SigningCertificatePassword $packagePath
if ($LASTEXITCODE -ne 0) { throw 'Signing the rollback MSIX failed.' }
& $signtool.FullName verify /pa /all /v $packagePath
if ($LASTEXITCODE -ne 0) { throw 'Rollback MSIX signature verification failed.' }
$digest = (Get-FileHash -LiteralPath $packagePath -Algorithm SHA256).Hash.ToLowerInvariant()
$digest | Set-Content -LiteralPath ($packagePath + '.sha256') -NoNewline
Write-Output "Built and signed a rollback MSIX from the checksummed $RollbackTag Windows release ZIP (version $rollbackVersion)."
