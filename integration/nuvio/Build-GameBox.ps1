[CmdletBinding()]
param(
    [string]$Checkout = (Join-Path $PSScriptRoot '../../tmp/nuvio-upstream'),
    [switch]$PrepareOnly,
    [switch]$Install,
    [string]$DeviceSerial,
    [ValidateSet('Debug', 'Release')]
    [string]$BuildType = 'Debug',
    [switch]$RunGameBoxTests,
    [string]$VersionCode,
    [string]$VersionName
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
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
    (Join-Path $PSScriptRoot 'gamebox-companion-manifest.patch'),
    (Join-Path $PSScriptRoot 'gamebox-external-display.patch'),
    (Join-Path $PSScriptRoot 'gamebox-release-version.patch'),
    (Join-Path $PSScriptRoot 'gamebox-remote-timeout.patch'),
    (Join-Path $PSScriptRoot 'gamebox-companion-status.patch')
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
$buildScriptHash = (Get-FileHash -LiteralPath $PSCommandPath -Algorithm SHA256).Hash.ToLowerInvariant()
$patchHashes = @($patches | ForEach-Object { (Get-FileHash -LiteralPath $_ -Algorithm SHA256).Hash.ToLowerInvariant() })
$patchTargets = @($patches | ForEach-Object {
    Select-String -LiteralPath $_ -Pattern '^\+\+\+ b/(.+)$' | ForEach-Object { $_.Matches[0].Groups[1].Value }
} | Sort-Object -Unique)
$managedTargets = $patchTargets + @(
    'app/src/main/AndroidManifest.xml',
    'app/src/main/res/xml/backup_rules.xml',
    'app/src/main/res/xml/data_extraction_rules.xml',
    'app/src/gamebox/java/com/gamebox/os/storage/ExternalLibraryContentStore.kt',
    'app/src/gamebox/java/com/gamebox/os/companion/CompanionEndpointService.kt',
    'app/src/gamebox/java/com/gamebox/os/TrackedSourceBrowserActivity.kt',
    'app/src/gamebox/java/com/gamebox/os/ui/GameStatusIndicators.kt',
    'app/src/gamebox/java/com/gamebox/os/ui/DiscoveryDetailsScreen.kt',
    'app/src/gamebox/java/com/gamebox/os/storage/InstalledLibraryReconciler.kt'
)
$prepared = $false
if (Test-Path -LiteralPath $statePath -PathType Leaf) {
    $state = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
    $validState = $state.Revision -ceq $revision -and
        $state.BuildScriptHash -ceq $buildScriptHash -and
        (Compare-Object -ReferenceObject $patchHashes -DifferenceObject @($state.PatchHashes) -SyncWindow 0).Count -eq 0 -and
        $state.HomebrewHash -ceq '97c1757ffd6a5bc1a591809b2b0f8988741f61f6abd82889c148ecae8a2f471f'
    foreach ($relativePath in $managedTargets) {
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
$mergedManifest = Join-Path $Checkout 'app/src/main/AndroidManifest.xml'
$manifestText = [System.IO.File]::ReadAllText($mergedManifest)
$remoteServicePattern = '<service\b(?=[^>]*android:name="com\.gamebox\.os\.companion\.CompanionEndpointService")(?=[^>]*android:foregroundServiceType="connectedDevice")[^>]*/>'
if (-not [regex]::IsMatch($manifestText, $remoteServicePattern) -or
    -not $manifestText.Contains('android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE') -or
    -not $manifestText.Contains('android.permission.CHANGE_NETWORK_STATE')) {
    throw 'The merged manifest is missing GameBox Remote service registration or its connected-device foreground type.'
}
$gameBoxProviderAuthority = 'android:authorities="${applicationId}.files;${applicationId}.fileprovider"'
$nuvioProviderAuthority = 'android:authorities="${applicationId}.fileprovider"'
if ($manifestText.Contains($nuvioProviderAuthority)) {
    $manifestText = $manifestText.Replace($nuvioProviderAuthority, $gameBoxProviderAuthority)
} elseif (-not $manifestText.Contains($gameBoxProviderAuthority)) {
    throw 'The merged app FileProvider declaration changed; cannot register both Nuvio and GameBox URI authorities.'
}

# Disable Android cloud and device-to-device backup for GameBox's private state.
$backupReferences = @(
    'android:fullBackupContent="@xml/backup_rules"',
    'android:dataExtractionRules="@xml/data_extraction_rules"'
)
$backupAnchor = 'android:allowBackup="false"'
if (-not $manifestText.Contains($backupAnchor)) {
    throw 'The merged app no longer disables Android backup; refusing to build without an explicit data policy.'
}
$backupReferenceCount = @($backupReferences | Where-Object { $manifestText.Contains($_) }).Count
if ($backupReferenceCount -eq 0) {
    $backupDeclarations = @(
        $backupAnchor,
        '        android:fullBackupContent="@xml/backup_rules"',
        '        android:dataExtractionRules="@xml/data_extraction_rules"'
    ) -join [Environment]::NewLine
    $manifestText = $manifestText.Replace($backupAnchor, $backupDeclarations)
} elseif ($backupReferenceCount -ne $backupReferences.Count) {
    throw 'The merged app has a partial Android backup policy; inspect its manifest before building.'
}
[System.IO.File]::WriteAllText($mergedManifest, $manifestText)

foreach ($policyFile in @('backup_rules.xml', 'data_extraction_rules.xml')) {
    $policySource = Join-Path $repoRoot "app/src/main/res/xml/$policyFile"
    $policyTarget = Join-Path $Checkout "app/src/main/res/xml/$policyFile"
    if (-not (Test-Path -LiteralPath $policySource -PathType Leaf)) {
        throw "GameBox backup policy is missing: $policySource"
    }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $policyTarget) | Out-Null
    Copy-Item -LiteralPath $policySource -Destination $policyTarget -Force
}

# Keep installed badges truthful after a process restart. The merged host owns
# a separate GameBox source set, so apply this shared library check explicitly.
$reconcilerSource = Join-Path $repoRoot 'app/src/main/java/com/gamebox/os/storage/InstalledLibraryReconciler.kt'
$reconcilerTarget = Join-Path $Checkout 'app/src/gamebox/java/com/gamebox/os/storage/InstalledLibraryReconciler.kt'
$externalStoreSource = Join-Path $repoRoot 'app/src/main/java/com/gamebox/os/storage/ExternalLibraryContentStore.kt'
$externalStoreTarget = Join-Path $Checkout 'app/src/gamebox/java/com/gamebox/os/storage/ExternalLibraryContentStore.kt'
if (-not (Test-Path -LiteralPath $externalStoreSource -PathType Leaf)) {
    throw "External library content store source is missing: $externalStoreSource"
}
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $externalStoreTarget) | Out-Null
Copy-Item -LiteralPath $externalStoreSource -Destination $externalStoreTarget -Force
$sharedGameBoxSources = @(
    @('app/src/main/java/com/gamebox/os/companion/CompanionEndpointService.kt', 'app/src/gamebox/java/com/gamebox/os/companion/CompanionEndpointService.kt'),
    @('app/src/main/java/com/gamebox/os/TrackedSourceBrowserActivity.kt', 'app/src/gamebox/java/com/gamebox/os/TrackedSourceBrowserActivity.kt'),
    @('app/src/main/java/com/gamebox/os/ui/GameStatusIndicators.kt', 'app/src/gamebox/java/com/gamebox/os/ui/GameStatusIndicators.kt'),
    @('app/src/main/java/com/gamebox/os/ui/DiscoveryDetailsScreen.kt', 'app/src/gamebox/java/com/gamebox/os/ui/DiscoveryDetailsScreen.kt')
)
foreach ($sourceTarget in $sharedGameBoxSources) {
    $source = Join-Path $repoRoot $sourceTarget[0]
    $target = Join-Path $Checkout $sourceTarget[1]
    if (-not (Test-Path -LiteralPath $source -PathType Leaf)) {
        throw "Shared GameBox source is missing: $source"
    }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
    Copy-Item -LiteralPath $source -Destination $target -Force
}
if (-not (Test-Path -LiteralPath $reconcilerSource -PathType Leaf)) {
    throw "Installed library reconciliation source is missing: $reconcilerSource"
}
if (Test-Path -LiteralPath $reconcilerTarget -PathType Leaf) {
    if ((Get-FileHash -LiteralPath $reconcilerSource -Algorithm SHA256).Hash -cne
        (Get-FileHash -LiteralPath $reconcilerTarget -Algorithm SHA256).Hash) {
        throw "Installed library reconciliation source conflicts with the prepared checkout: $reconcilerTarget"
    }
} else {
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $reconcilerTarget) | Out-Null
    Copy-Item -LiteralPath $reconcilerSource -Destination $reconcilerTarget
}

$gameBoxContainer = Join-Path $Checkout 'app/src/gamebox/java/com/gamebox/os/data/AppContainer.kt'
$containerText = [System.IO.File]::ReadAllText($gameBoxContainer)
if (-not $containerText.Contains('import com.gamebox.os.storage.InstalledLibraryReconciler')) {
    $containerText = $containerText.Replace(
        'import com.gamebox.os.storage.ExternalLibraryContentStore',
        "import com.gamebox.os.storage.ExternalLibraryContentStore`nimport com.gamebox.os.storage.InstalledLibraryReconciler"
    )
}
if (-not $containerText.Contains('import kotlinx.coroutines.flow.first')) {
    $containerText = $containerText.Replace(
        'import kotlinx.coroutines.flow.SharingStarted',
        "import kotlinx.coroutines.flow.SharingStarted`nimport kotlinx.coroutines.flow.first"
    )
}
if (-not $containerText.Contains('val persistedSettings = settingsRepository.settings.first()')) {
    $recoveryPattern = '(?s)(        \) \{ gameId -> database\.gameDao\(\)\.getById\(gameId\.value\)\?\.toDomain\(\) \}\r?\n)(    \})'
    $reconciliation = @'
$1

        val persistedSettings = settingsRepository.settings.first()
        settingsState.first { it.externalLibraryUri == persistedSettings.externalLibraryUri }
        val games = gameRepository.observeGames().first { it.isNotEmpty() }
        val reconciler = InstalledLibraryReconciler(applicationContext.filesDir)
        val externalLookup = externalLibraryContent.takeIf { persistedSettings.externalLibraryUri.isNotBlank() }
        games.forEach { game ->
            reconciler.reconciledState(game, externalLookup)?.let { state ->
                gameRepository.setInstallStateAndAwait(
                    game.id,
                    state,
                )
            }
        }
$2
'@
    $updatedContainerText = [regex]::Replace($containerText, $recoveryPattern, $reconciliation, 1)
    if ($updatedContainerText -ceq $containerText) {
        throw 'Could not add installed-content reconciliation to the merged GameBox app container.'
    }
    $containerText = $updatedContainerText
}
[System.IO.File]::WriteAllText($gameBoxContainer, $containerText)

# The metadata fixture includes Galaxy Patrol, and GameBox's authorized-homebrew
# installer reads the matching MIT demo ROM from this asset path.
$homebrewSource = Join-Path $repoRoot 'app/src/main/assets/downloads/galaxy-patrol.nes'
$homebrewTarget = Join-Path $Checkout 'app/src/main/assets/downloads/galaxy-patrol.nes'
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
    foreach ($relativePath in $managedTargets) {
        $targetHashes[$relativePath] = (Get-FileHash -LiteralPath (Join-Path $Checkout $relativePath) -Algorithm SHA256).Hash.ToLowerInvariant()
    }
    [ordered]@{
        Revision = $revision
        BuildScriptHash = $buildScriptHash
        PatchHashes = $patchHashes
        TargetHashes = $targetHashes
        HomebrewHash = $homebrewHash
    } | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $statePath -Encoding UTF8
}

if ($PrepareOnly) {
    Write-Host "Prepared pinned GameBox integration at $revision."
    return
}

$javaBinary = if ($IsWindows) { 'java.exe' } else { 'java' }
$jdk = $env:JAVA_HOME
if ($IsWindows -and (-not $jdk -or -not (Test-Path (Join-Path $jdk "bin/$javaBinary")))) {
    $jdk = 'C:/Program Files/Eclipse Adoptium/jdk-17.0.21.10002-hotspot'
}
if (-not $jdk -or -not (Test-Path (Join-Path $jdk "bin/$javaBinary"))) {
    throw 'Install a Java 17 JDK and set JAVA_HOME before building.'
}
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } elseif ($IsWindows) { Join-Path $env:LOCALAPPDATA 'Android/Sdk' } else { Join-Path $HOME 'Android/Sdk' }
$adbName = if ($IsWindows) { 'adb.exe' } else { 'adb' }
$adb = Join-Path $sdk "platform-tools/$adbName"
if ($Install -and -not (Test-Path $adb)) {
    throw "Android SDK was not found at $sdk. Set ANDROID_HOME."
}

$installDeviceSerial = $null
if ($Install) {
    if ($BuildType -ne 'Debug') { throw 'Device installation is supported only for debug builds.' }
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
$pathSeparator = [System.IO.Path]::PathSeparator
$env:PATH = "$(Join-Path $jdk 'bin')$pathSeparator$env:PATH"
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$goCommand = if ($env:NUVIO_GO) {
    Get-Command $env:NUVIO_GO -ErrorAction SilentlyContinue
} else {
    Get-Command go -ErrorAction SilentlyContinue
}
if (-not $goCommand) {
    $installedGo = if ($IsWindows) { Join-Path $env:ProgramFiles 'Go/bin/go.exe' } else { '/usr/local/go/bin/go' }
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
if (-not (Test-Path (Join-Path $sdk 'ndk/29.0.14206865'))) {
    throw "Android NDK 29.0.14206865 is required. Install it from Android Studio > SDK Manager > SDK Tools."
}
Push-Location $Checkout
try {
    $wrapper = if ($IsWindows) { Join-Path $Checkout 'gradlew.bat' } else { Join-Path $Checkout 'gradlew' }
    $task = ":app:assembleFull$BuildType"
    $gradleArgs = @('--no-daemon', $task)
    if ($BuildType -eq 'Debug') {
        $gradleArgs += @('-PgameBoxDebugAppId=com.gamebox.os.nuviointegration', '-PlivetvTestBuild=true')
    } else {
        if (-not $VersionCode -or $VersionCode -notmatch '^[1-9][0-9]{0,9}$') { throw 'Release builds require a positive -VersionCode.' }
        if ([long]$VersionCode -gt 2100000000) { throw 'Release versionCode exceeds Android supported maximum.' }
        if (-not $VersionName) { throw 'Release builds require -VersionName.' }
        $gradleArgs += @("-PgameBoxVersionCode=$VersionCode", "-PgameBoxVersionName=$VersionName")
        $env:GAMEBOX_RELEASE_STORE_FILE = if ($env:GAMEBOX_RELEASE_STORE_FILE) { $env:GAMEBOX_RELEASE_STORE_FILE } else { $env:GAMEBOX_KEYSTORE_PATH }
        $env:GAMEBOX_RELEASE_STORE_PASSWORD = if ($env:GAMEBOX_RELEASE_STORE_PASSWORD) { $env:GAMEBOX_RELEASE_STORE_PASSWORD } else { $env:GAMEBOX_KEYSTORE_PASSWORD }
        $env:GAMEBOX_RELEASE_KEY_ALIAS = if ($env:GAMEBOX_RELEASE_KEY_ALIAS) { $env:GAMEBOX_RELEASE_KEY_ALIAS } else { $env:GAMEBOX_KEY_ALIAS }
        $env:GAMEBOX_RELEASE_KEY_PASSWORD = if ($env:GAMEBOX_RELEASE_KEY_PASSWORD) { $env:GAMEBOX_RELEASE_KEY_PASSWORD } else { $env:GAMEBOX_KEY_PASSWORD }
        foreach ($name in @('GAMEBOX_RELEASE_STORE_FILE', 'GAMEBOX_RELEASE_STORE_PASSWORD', 'GAMEBOX_RELEASE_KEY_ALIAS', 'GAMEBOX_RELEASE_KEY_PASSWORD')) {
            if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($name))) { throw "Missing release signing setting: $name" }
        }
    }
    if ($RunGameBoxTests) {
        # GameBox has its own source tree and test configuration. Run its full
        # suite from the checked-out project root before running host tests;
        # the upstream checkout does not contain these project-owned sources.
        $gameBoxWrapper = if ($IsWindows) { Join-Path $repoRoot 'gradlew.bat' } else { Join-Path $repoRoot 'gradlew' }
        Push-Location $repoRoot
        try {
            & $gameBoxWrapper --no-daemon testDebugUnitTest
            $gameBoxTestExitCode = $LASTEXITCODE
        } finally {
            Pop-Location
        }
        if ($gameBoxTestExitCode -ne 0) { throw 'GameBox unit tests failed.' }

        $gradleArgs += @(
            ':app:testFullDebugUnitTest',
            '--tests', 'com.nuvio.tv.core.launcher.AccessibilityWatchdogBackoffTest',
            '--tests', 'com.nuvio.tv.core.launcher.AppCustomisationTest',
            '--tests', 'com.nuvio.tv.core.launcher.AppOrderTest',
            '--tests', 'com.nuvio.tv.core.launcher.ButtonActionExecutorTest',
            '--tests', 'com.nuvio.tv.core.launcher.ButtonMappingEngineTest',
            '--tests', 'com.nuvio.tv.core.launcher.HomeButtonRegressionTest',
            '--tests', 'com.nuvio.tv.core.launcher.HomeCapabilityPolicyTest',
            '--tests', 'com.nuvio.tv.core.launcher.HomeFallbackPolicyTest',
            '--tests', 'com.nuvio.tv.core.launcher.HomeForegroundDeliveryTest',
            '--tests', 'com.nuvio.tv.core.launcher.HomeKeyGestureTest',
            '--tests', 'com.nuvio.tv.core.launcher.LauncherCapabilitiesTest',
            '--tests', 'com.nuvio.tv.core.launcher.LauncherHomeRequestTest',
            '--tests', 'com.nuvio.tv.core.launcher.LauncherManifestTest',
            '--tests', 'com.nuvio.tv.core.launcher.LauncherSetupCommandsTest',
            '--tests', 'com.nuvio.tv.core.launcher.LauncherSetupTest',
            '--tests', 'com.nuvio.tv.livetv.data.LegacyGameBoxChannelMatcherTest',
            '--tests', 'com.nuvio.tv.livetv.home.LauncherRowsProfileTest'
        )
    }
    if (-not $IsWindows) { & chmod +x $wrapper }
    $gradleExitCode = 1
    for ($attempt = 1; $attempt -le 3; $attempt++) {
        $gradleLog = Join-Path $Checkout ".gamebox-gradle-attempt-$attempt.log"
        [System.IO.File]::WriteAllText($gradleLog, '')
        & $wrapper @gradleArgs 2>&1 | Tee-Object -FilePath $gradleLog
        $gradleExitCode = $LASTEXITCODE
        if ($gradleExitCode -eq 0) { break }

        $gradleOutput = Get-Content -LiteralPath $gradleLog -Raw
        $rateLimited = $gradleOutput -match '(?i)(HTTP\s*429|status code 429|Too Many Requests)'
        if (-not $rateLimited -or $attempt -eq 3) { throw 'Merged GameBox build failed.' }

        $delaySeconds = 15 * $attempt
        Write-Warning "Maven returned HTTP 429. Retrying merged Gradle build in $delaySeconds seconds (attempt $($attempt + 1) of 3)."
        Start-Sleep -Seconds $delaySeconds
    }
    if ($gradleExitCode -ne 0) { throw 'Merged GameBox build failed.' }
    $buildTypeLower = $BuildType.ToLowerInvariant()
    $apk = Join-Path $Checkout "app/build/outputs/apk/full/$buildTypeLower/app-full-arm64-v8a-$buildTypeLower.apk"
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
