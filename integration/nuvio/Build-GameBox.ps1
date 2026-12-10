[CmdletBinding()]
param(
    [string]$Checkout = (Join-Path $PSScriptRoot '..\..\tmp\nuvio-upstream'),
    [switch]$Install,
    [string]$DeviceSerial
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$Checkout = [System.IO.Path]::GetFullPath($Checkout)
$revision = 'b7028012fbc19379974a005ae3ae79ac6787822d'
$upstream = 'https://github.com/Br0ck25/NuvioTVLauncher.git'
$gitCommand = Get-Command git -ErrorAction SilentlyContinue
if (-not $gitCommand) { throw 'Git is required to prepare the pinned upstream checkout.' }
$patches = @(
    (Join-Path $PSScriptRoot 'gamebox-nuvio.patch'),
    (Join-Path $PSScriptRoot 'gamebox-branding.patch'),
    (Join-Path $PSScriptRoot 'gamebox-remote.patch'),
    (Join-Path $PSScriptRoot 'gamebox-catalog-fixture.patch'),
    (Join-Path $PSScriptRoot 'gamebox-external-display-manifest.patch'),
    (Join-Path $PSScriptRoot 'gamebox-external-display.patch')
)

foreach ($patch in $patches) {
    if (-not (Test-Path -LiteralPath $patch -PathType Leaf)) {
        throw "Required integration patch is missing: $patch"
    }
    if ((Get-Item -LiteralPath $patch).Length -eq 0) {
        throw "Integration patch is empty: $patch"
    }
}

if (-not (Test-Path (Join-Path $Checkout '.git'))) {
    if (Test-Path $Checkout) {
        throw "Checkout path exists but is not a Git repository: $Checkout"
    }
    & $gitCommand.Source clone --filter=blob:none --no-checkout $upstream $Checkout
    if ($LASTEXITCODE -ne 0) { throw 'Could not clone the upstream repository.' }
    & $gitCommand.Source -C $Checkout fetch --depth 1 origin $revision
    if ($LASTEXITCODE -ne 0) { throw "Could not fetch pinned upstream revision $revision." }
    & $gitCommand.Source -C $Checkout checkout --detach $revision
    if ($LASTEXITCODE -ne 0) { throw "Could not check out pinned upstream revision $revision." }
}

$headOutput = & $gitCommand.Source -C $Checkout rev-parse --verify 'HEAD^{commit}' 2>$null
if ($LASTEXITCODE -ne 0) { throw "Checkout is not a valid Git worktree: $Checkout" }
$head = ($headOutput | Out-String).Trim()
if ($head -cne $revision) {
    throw "Expected upstream revision $revision; found $head. Use a fresh checkout or pass -Checkout."
}

$statePath = Join-Path $Checkout '.gamebox-integration-state.json'
$patchHashes = @($patches | ForEach-Object { (Get-FileHash -LiteralPath $_ -Algorithm SHA256).Hash.ToLowerInvariant() })
$patchTargets = @($patches | ForEach-Object {
    Select-String -LiteralPath $_ -Pattern '^\+\+\+ b/(.+)$' | ForEach-Object { $_.Matches[0].Groups[1].Value }
} | Sort-Object -Unique)
$prepared = $false
if (Test-Path -LiteralPath $statePath -PathType Leaf) {
    $state = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
    $validState = $state.Revision -ceq $revision -and
        (Compare-Object -ReferenceObject $patchHashes -DifferenceObject @($state.PatchHashes) -SyncWindow 0).Count -eq 0 -and
        $state.HomebrewHash -ceq '97c1757ffd6a5bc1a591809b2b0f8988741f61f6abd82889c148ecae8a2f471f'
    foreach ($relativePath in $patchTargets + 'app/src/main/AndroidManifest.xml') {
        $target = Join-Path $Checkout $relativePath
        $expectedHash = $state.TargetHashes.PSObject.Properties[$relativePath].Value
        if (-not $expectedHash -or -not (Test-Path -LiteralPath $target -PathType Leaf) -or
            (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant() -cne $expectedHash) {
            $validState = $false
            break
        }
    }
    if (-not $validState) {
        throw "Prepared checkout state no longer matches its patches or files: $Checkout. Use a fresh checkout or remove the state file only after reviewing local edits."
    }
    $prepared = $true
    Write-Host 'Verified previously prepared integration checkout.'
}

if (-not $prepared) {
    foreach ($patch in $patches) {
        & $gitCommand.Source -C $Checkout apply --ignore-space-change --reverse --check $patch 2>$null
        $reverseExit = $LASTEXITCODE
        & $gitCommand.Source -C $Checkout apply --ignore-space-change --check $patch 2>$null
        $forwardExit = $LASTEXITCODE

        if ($reverseExit -eq 0 -and $forwardExit -ne 0) {
            Write-Host "Already applied: $(Split-Path -Leaf $patch)"
            continue
        }
        if ($forwardExit -eq 0 -and $reverseExit -ne 0) {
            & $gitCommand.Source -C $Checkout apply --ignore-space-change $patch
            if ($LASTEXITCODE -ne 0) { throw "Could not apply patch: $patch" }
            Write-Host "Applied: $(Split-Path -Leaf $patch)"
            continue
        }
        if ($forwardExit -eq 0 -and $reverseExit -eq 0) {
            throw "Patch state is ambiguous (both forward and reverse checks pass): $patch"
        }
        throw "Patch neither applies nor appears fully applied at pinned revision ${revision}: ${patch}. Use a fresh checkout; local edits may conflict."
    }
}

# GameBox creates scoped URIs with the `.files` authority; Nuvio also uses
# `.fileprovider` for APK installs and subtitle caches. Android accepts both.
$mergedManifest = Join-Path $Checkout 'app\src\main\AndroidManifest.xml'
$manifestText = [System.IO.File]::ReadAllText($mergedManifest)
$gameBoxProviderAuthority = 'android:authorities="${applicationId}.files;${applicationId}.fileprovider"'
$nuvioProviderAuthority = 'android:authorities="${applicationId}.fileprovider"'
if ($manifestText.Contains($nuvioProviderAuthority)) {
    $manifestText = $manifestText.Replace($nuvioProviderAuthority, $gameBoxProviderAuthority)
    [System.IO.File]::WriteAllText($mergedManifest, $manifestText)
} elseif (-not $manifestText.Contains($gameBoxProviderAuthority)) {
    throw 'The merged app FileProvider declaration changed; cannot register both Nuvio and GameBox URI authorities.'
}

# The metadata fixture includes Galaxy Patrol, and GameBox's authorized-homebrew
# installer reads the matching MIT demo ROM from this asset path.
$homebrewSource = Join-Path $repoRoot 'app\src\main\assets\downloads\galaxy-patrol.nes'
$homebrewTarget = Join-Path $Checkout 'app\src\main\assets\downloads\galaxy-patrol.nes'
if (-not (Test-Path -LiteralPath $homebrewSource -PathType Leaf)) {
    throw "The bundled Galaxy Patrol homebrew fixture is missing: $homebrewSource"
}
$homebrewHash = (Get-FileHash -LiteralPath $homebrewSource -Algorithm SHA256).Hash.ToLowerInvariant()
if ($homebrewHash -cne '97c1757ffd6a5bc1a591809b2b0f8988741f61f6abd82889c148ecae8a2f471f') {
    throw 'The Galaxy Patrol homebrew fixture does not match the pinned MIT asset checksum.'
}
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $homebrewTarget) | Out-Null
Copy-Item -LiteralPath $homebrewSource -Destination $homebrewTarget -Force

if (-not $prepared) {
    $targetHashes = @{}
    foreach ($relativePath in $patchTargets + 'app/src/main/AndroidManifest.xml') {
        $targetHashes[$relativePath] = (Get-FileHash -LiteralPath (Join-Path $Checkout $relativePath) -Algorithm SHA256).Hash.ToLowerInvariant()
    }
    [ordered]@{
        Revision = $revision
        PatchHashes = $patchHashes
        TargetHashes = $targetHashes
        HomebrewHash = $homebrewHash
    } | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $statePath -Encoding UTF8
}

$jdk = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot'
if (-not (Test-Path (Join-Path $jdk 'bin\java.exe'))) {
    $jdk = $env:JAVA_HOME
}
if (-not $jdk -or -not (Test-Path (Join-Path $jdk 'bin\java.exe'))) {
    throw 'Install a Java 17 JDK and set JAVA_HOME before building.'
}
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $sdk 'platform-tools\adb.exe'
if (-not (Test-Path $adb)) {
    throw "Android SDK was not found at $sdk. Set ANDROID_HOME."
}

$installDeviceSerial = $null
if ($Install) {
    $deviceLines = @(& $adb devices -l | Select-Object -Skip 1 | Where-Object { $_ -match '^\S+\s+device(?:\s|$)' })
    if ($LASTEXITCODE -ne 0) { throw 'Could not query ADB devices.' }
    if ($DeviceSerial) {
        $installDeviceSerial = $deviceLines |
            Where-Object { ($_ -split '\s+')[0] -eq $DeviceSerial } |
            ForEach-Object { ($_ -split '\s+')[0] } |
            Select-Object -First 1
        if (-not $installDeviceSerial) {
            throw "ADB device '$DeviceSerial' is not connected and authorized. Run 'adb devices -l' to see available serials."
        }
    } else {
        $honorDevices = @($deviceLines | Where-Object { $_ -match 'model:PGT_N19|product:PGT-N19EEA' })
        $directHonorDevices = @($honorDevices | Where-Object { ($_ -split '\s+')[0] -match '^\d{1,3}(?:\.\d{1,3}){3}:\d+$' })
        if ($directHonorDevices.Count -eq 1) {
            $installDeviceSerial = ($directHonorDevices[0] -split '\s+')[0]
        } elseif ($honorDevices.Count -eq 1) {
            $installDeviceSerial = ($honorDevices[0] -split '\s+')[0]
        } elseif ($deviceLines.Count -eq 1) {
            $installDeviceSerial = ($deviceLines[0] -split '\s+')[0]
        } else {
            $available = if ($deviceLines.Count) { ($deviceLines | ForEach-Object { ($_ -split '\s+')[0] }) -join ', ' } else { 'none' }
            throw "Choose a device with -DeviceSerial. Connected authorized ADB devices: $available"
        }
    }
    Write-Host "Installing to ADB device $installDeviceSerial"
}

$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$goCommand = if ($env:NUVIO_GO) {
    Get-Command $env:NUVIO_GO -ErrorAction SilentlyContinue
} else {
    Get-Command go -ErrorAction SilentlyContinue
}
if (-not $goCommand) {
    $installedGo = Join-Path $env:ProgramFiles 'Go\bin\go.exe'
    if (Test-Path $installedGo) { $goCommand = Get-Item $installedGo }
}
if (-not $goCommand) {
    throw 'Go is required to build the Nuvio native VPN transport. Install Go 1.21 or newer and add go.exe to PATH, or set NUVIO_GO to its full path.'
}
$goPath = if ($goCommand -is [System.IO.FileInfo]) { $goCommand.FullName } else { $goCommand.Source }
$env:NUVIO_GO = $goPath
$goVersion = (& $env:NUVIO_GO version 2>&1 | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or $goVersion -notmatch '^go version go1\.(\d+)') {
    throw "Could not determine the installed Go version: $goVersion"
}
if ([int]$Matches[1] -lt 21) {
    throw "Go 1.21 or newer is required for the pinned native build; found $goVersion"
}
if (-not (Test-Path (Join-Path $sdk 'ndk\29.0.14206865'))) {
    throw "Android NDK 29.0.14206865 is required. Install it from Android Studio > SDK Manager > SDK Tools."
}
Push-Location $Checkout
try {
    & .\gradlew.bat :app:assembleFullDebug '-PgameBoxDebugAppId=com.gamebox.os.nuviointegration' '-PlivetvTestBuild=true'
    if ($LASTEXITCODE -ne 0) { throw 'Merged GameBox build failed.' }
    $apk = Join-Path $Checkout 'app\build\outputs\apk\full\debug\app-full-arm64-v8a-debug.apk'
    if (-not (Test-Path $apk)) { throw "Build completed but APK was not found: $apk" }
    Write-Host "Merged APK: $apk"
    if ($Install) {
        & $adb -s $installDeviceSerial install -r $apk
        if ($LASTEXITCODE -ne 0) { throw 'APK installation failed; check that the HONOR is connected to ADB.' }
        Write-Host "Installed APK on ADB device $installDeviceSerial."
    }
} finally {
    Pop-Location
}
