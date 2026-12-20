param(
    [switch]$Clean,
    [ValidateSet('debug', 'release')]
    [string]$Variant = 'release',
    [string]$AndroidSdk = $env:ANDROID_HOME,
    [string]$GradlePath = ''
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$project = Join-Path $root 'android\BiliLoopAndroid'

if (-not $env:JAVA_HOME) { throw '请先设置 JAVA_HOME（需要 JDK 17）。' }
if (-not $AndroidSdk) { throw '请先设置 ANDROID_HOME，或通过 -AndroidSdk 传入 Android SDK 路径（需要 Platform 34）。' }
$env:ANDROID_HOME = $AndroidSdk
$env:ANDROID_SDK_ROOT = $AndroidSdk

if (-not $GradlePath) { $GradlePath = Join-Path $project 'gradlew.bat' }
if (-not (Test-Path -LiteralPath $GradlePath)) { throw "找不到 Gradle：$GradlePath" }

if ($Variant -eq 'release' -and -not (Test-Path -LiteralPath (Join-Path $project 'keystore.properties'))) {
    Write-Warning '没有 keystore.properties：release 将构建为未签名 APK。请用 Android Studio 或 Gradle 进一步签名，或配置自己的 keystore。'
}

$task = if ($Variant -eq 'release') { 'assembleRelease' } else { 'assembleDebug' }
$tasks = @($task, '--no-daemon')
if ($Clean) { $tasks = @('clean') + $tasks }

Push-Location $project
try {
    & $GradlePath @tasks
    if ($LASTEXITCODE -ne 0) { throw "Gradle 构建失败（exit $LASTEXITCODE）" }
} finally {
    Pop-Location
}

$outDir = Join-Path $project "app\build\outputs\apk\$Variant"
$apk = Get-ChildItem -LiteralPath $outDir -Filter '*.apk' -File -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $apk) { throw "未找到 APK（$outDir）" }

$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force -Path $dist | Out-Null
$target = Join-Path $dist 'BiliLoop.apk'
Copy-Item -LiteralPath $apk.FullName -Destination $target -Force
$hash = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Host "APK: $target"
Write-Host "SHA256: $hash"
