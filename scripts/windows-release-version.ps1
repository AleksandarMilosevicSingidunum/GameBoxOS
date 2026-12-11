function ConvertTo-GameBoxPackageVersion([string] $tag) {
    if ($tag -notmatch '^v(?<major>\d+)\.(?<minor>\d+)\.(?<patch>\d+)(?:-(?<channel>alpha|beta)(?:\.(?<ordinal>\d+))?)?$') {
        throw "Unsupported GameBox release tag: '$tag'."
    }

    $major = [int]$Matches.major
    $minor = [int]$Matches.minor
    $patch = [int]$Matches.patch
    if ($major -gt 20 -or $minor -gt 99 -or $patch -gt 999) {
        throw "Release version '$tag' exceeds GameBox's supported version ranges."
    }

    $channel = $Matches.channel
    if ([string]::IsNullOrEmpty($channel)) {
        $revision = 999
    } else {
        $ordinal = if ([string]::IsNullOrEmpty($Matches.ordinal)) { 1 } else { [int]$Matches.ordinal }
        if ($ordinal -lt 1 -or $ordinal -gt 499) {
            throw "Prerelease ordinal in '$tag' must be between 1 and 499."
        }
        $revision = if ($channel -eq 'alpha') { $ordinal } else { 499 + $ordinal }
    }

    return [version]("$major.$minor.$patch.$revision")
}
