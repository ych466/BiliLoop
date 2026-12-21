param(
    [switch]$Loop,
    [switch]$WebOnly,
    [string]$DataDir = ''
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$localDotnet = Join-Path $root '.dotnet'
if (Test-Path -LiteralPath (Join-Path $localDotnet 'dotnet.exe')) {
    $env:DOTNET_ROOT = $localDotnet
    $env:DOTNET_ROOT_X64 = $localDotnet
}
if ($DataDir -ne '') {
    $full = [System.IO.Path]::GetFullPath($DataDir)
    $env:BILILOOP_DATA_DIR = $full
    New-Item -ItemType Directory -Force -Path $full | Out-Null
}
$exe = Join-Path $root 'BiliDesk\BiliDesk\bin\Release\net10.0-windows\BiliDesk.exe'
if (-not (Test-Path -LiteralPath $exe)) {
    throw "Release build not found. Run scripts/build.ps1 first."
}
$argList = @()
if ($Loop) { $argList += '--loop' }
if ($WebOnly) { $argList += '--web-only' }
if ($argList.Count -gt 0) {
    Start-Process -FilePath $exe -ArgumentList $argList
} else {
    Start-Process -FilePath $exe
}
