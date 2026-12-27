param([Parameter(ValueFromRemainingArguments = $true)][string[]]$GradleArguments)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$previousHome = $env:GRADLE_USER_HOME
Push-Location $root
try {
    # Keep Gradle worker classpaths outside the Unicode Windows user profile.
    $env:GRADLE_USER_HOME = Join-Path $root '.gradle-build-local'
    $installed = Get-ChildItem (Join-Path ([Environment]::GetFolderPath('UserProfile')) '.gradle/wrapper/dists/gradle-8.14.3-bin') -Recurse -Filter gradle.bat -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($installed) {
        & $installed.FullName @GradleArguments
    } else {
        & (Join-Path $root 'gradlew.bat') @GradleArguments
    }
    $result = $LASTEXITCODE
} finally {
    $env:GRADLE_USER_HOME = $previousHome
    Pop-Location
}
exit $result
