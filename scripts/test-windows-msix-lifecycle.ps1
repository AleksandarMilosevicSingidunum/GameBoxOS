[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)] [string] $PreviousPackagePath,
    [Parameter(Mandatory = $true)] [string] $CandidatePackagePath,
    [Parameter(Mandatory = $true)] [string] $SigningCertificatePath,
    [Parameter(Mandatory = $true)] [string] $SigningCertificatePassword,
    [Parameter(Mandatory = $true)] [string] $PreviousVersion,
    [Parameter(Mandatory = $true)] [string] $CandidateVersion
)

$ErrorActionPreference = 'Stop'

function To-PackageVersion([string] $tag) {
    if ($tag -notmatch '^v(\d+)\.(\d+)\.(\d+)$') {
        throw "Expected a stable vMAJOR.MINOR.PATCH tag, got '$tag'."
    }
    return [version]("$($Matches[1]).$($Matches[2]).$($Matches[3]).0")
}

function Start-And-StopGameBox($package) {
    $appIdentity = "$($package.PackageFamilyName)!GameBoxWindows"
    Start-Process -FilePath (Join-Path $env:WINDIR 'explorer.exe') -ArgumentList "shell:AppsFolder\$appIdentity"
    $deadline = [DateTime]::UtcNow.AddSeconds(15)
    $process = $null
    while ([DateTime]::UtcNow -lt $deadline) {
        $process = Get-Process -Name 'GameBox.Windows' -ErrorAction SilentlyContinue |
            Where-Object { $_.Path -eq (Join-Path $package.InstallLocation 'GameBox.Windows.exe') } |
            Select-Object -First 1
        if ($process) { break }
        Start-Sleep -Milliseconds 250
    }
    if (-not $process) { throw 'GameBox did not start through its registered Windows package identity.' }
    try {
        Start-Sleep -Seconds 4
        $process.Refresh()
        if ($process.HasExited) { throw "GameBox exited during launch (code $($process.ExitCode))." }
    } finally {
        if (-not $process.HasExited) { Stop-Process -Id $process.Id -Force }
    }
}

function Invoke-LifecycleFixture([string] $mode, [string] $stateRoot) {
    $project = Join-Path $PSScriptRoot '..\windows\GameBox.Windows.Core.Tests\GameBox.Windows.Core.Tests.csproj'
    & dotnet run --project $project --configuration Release -- $mode $stateRoot
    if ($LASTEXITCODE -ne 0) { throw "Windows package lifecycle data check failed ($mode)." }
}

$previous = To-PackageVersion $PreviousVersion
$candidate = To-PackageVersion $CandidateVersion
if ($candidate -le $previous) { throw 'Candidate package must be newer than the rollback package.' }

$previousPath = (Resolve-Path -LiteralPath $PreviousPackagePath).Path
$candidatePath = (Resolve-Path -LiteralPath $CandidatePackagePath).Path
$certificatePath = (Resolve-Path -LiteralPath $SigningCertificatePath).Path
$existing = Get-AppxPackage -Name 'GameBoxOS.Companion'
if ($existing) { throw 'Lifecycle verification requires a clean Windows runner with no GameBox package installed.' }

$certificatePassword = ConvertTo-SecureString $SigningCertificatePassword -AsPlainText -Force
$certificate = Get-PfxCertificate -LiteralPath $certificatePath -Password $certificatePassword -NoPromptForPassword
if ($null -eq $certificate) { throw 'The package signing certificate could not be loaded.' }
$publisher = $certificate.Subject
$thumbprint = $certificate.Thumbprint
$publicCertificatePath = Join-Path ([IO.Path]::GetTempPath()) ("gamebox-uat-{0}.cer" -f [Guid]::NewGuid().ToString('N'))

try {
    Export-Certificate -Cert $certificate -FilePath $publicCertificatePath | Out-Null
    Import-Certificate -FilePath $publicCertificatePath -CertStoreLocation Cert:\CurrentUser\TrustedPeople | Out-Null
    Import-Certificate -FilePath $publicCertificatePath -CertStoreLocation Cert:\CurrentUser\Root | Out-Null

    $previousPackage = Add-AppxPackage -Path $previousPath -PassThru
    $installed = Get-AppxPackage -Name 'GameBoxOS.Companion'
    if ($null -eq $installed -or $installed.Version -ne $previous) { throw 'Previous signed MSIX did not install at its expected version.' }
    if ($installed.Publisher -ne $publisher) { throw 'Previous MSIX publisher does not match the release signing certificate.' }

    $stateRoot = Join-Path $env:LOCALAPPDATA ("Packages\{0}\LocalCache\Local\GameBoxOS" -f $installed.PackageFamilyName)
    Invoke-LifecycleFixture '--msix-lifecycle-seed' $stateRoot
    Start-And-StopGameBox $installed

    Add-AppxPackage -Path $candidatePath
    $installed = Get-AppxPackage -Name 'GameBoxOS.Companion'
    if ($null -eq $installed -or $installed.Version -ne $candidate) { throw 'Candidate MSIX did not upgrade the installed package.' }
    Invoke-LifecycleFixture '--msix-lifecycle-verify' $stateRoot
    Start-And-StopGameBox $installed
    Write-Output "Clean install and in-place upgrade passed: $previous -> $candidate; populated library retained."

    Add-AppxPackage -Path $previousPath -ForceUpdateFromAnyVersion
    $installed = Get-AppxPackage -Name 'GameBoxOS.Companion'
    if ($null -eq $installed -or $installed.Version -ne $previous) { throw 'Rollback MSIX did not restore the previous package version.' }
    Invoke-LifecycleFixture '--msix-lifecycle-verify' $stateRoot
    Start-And-StopGameBox $installed
    Write-Output "In-place rollback passed: $candidate -> $previous; populated library retained."
} finally {
    Get-AppxPackage -Name 'GameBoxOS.Companion' | Remove-AppxPackage -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $publicCertificatePath -Force -ErrorAction SilentlyContinue
    foreach ($store in @('Cert:\CurrentUser\TrustedPeople', 'Cert:\CurrentUser\Root')) {
        Get-ChildItem -Path $store | Where-Object Thumbprint -eq $thumbprint |
            Remove-Item -Force -ErrorAction SilentlyContinue
    }
}
