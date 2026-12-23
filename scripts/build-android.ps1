param(
    [switch]$Clean
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$toolchain = Join-Path $root '.android'
$project = Join-Path $root 'android\BiliLoopAndroid'

$env:JAVA_HOME = Join-Path $toolchain 'jdk17'
$env:ANDROID_HOME = Join-Path $toolchain 'sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = Join-Path $toolchain 'gradle-user'
$env:ANDROID_USER_HOME = Join-Path $toolchain 'user-home'
$env:TEMP = Join-Path $toolchain 'tmp'
$env:TMP = $env:TEMP
$env:LOCALAPPDATA = Join-Path $toolchain 'localappdata'
$env:APPDATA = Join-Path $toolchain 'appdata'
$env:JAVA_TOOL_OPTIONS = '-Duser.language=en -Duser.country=US -Dfile.encoding=UTF-8'
New-Item -ItemType Directory -Force -Path $env:TEMP, $env:LOCALAPPDATA, $env:APPDATA | Out-Null

$gradle = Join-Path $toolchain 'gradle-8.7\bin\gradle.bat'
if (-not (Test-Path -LiteralPath $gradle)) {
    throw "Android toolchain not found at $toolchain. See docs/ANDROID-APK.md."
}

$tasks = @('-p', $project, 'assembleRelease', '--no-daemon')
if ($Clean) { $tasks = @('-p', $project, 'clean') + $tasks[2..($tasks.Count - 1)] }
& $gradle @tasks
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE" }

$apk = Join-Path $project 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path -LiteralPath $apk)) { throw "APK not found: $apk" }
$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force -Path $dist | Out-Null
$versionName = (Select-String -Path (Join-Path $project 'app\build.gradle') -Pattern "versionName\s+'([^']+)'").Matches[0].Groups[1].Value
$target = Join-Path $dist ("BiliLoop-$versionName.apk")
Copy-Item -LiteralPath $apk -Destination $target -Force
$hash = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Host "APK: $target"
Write-Host "SHA256: $hash"
