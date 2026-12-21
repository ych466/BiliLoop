param()
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$localDotnet = Join-Path $root '.dotnet\dotnet.exe'
if (Test-Path -LiteralPath $localDotnet) {
    $dotnetDir = Join-Path $root '.dotnet'
    $env:DOTNET_ROOT = $dotnetDir
    $env:DOTNET_ROOT_X64 = $dotnetDir
    $env:DOTNET_CLI_HOME = Join-Path $root '.dotnet-home'
    $env:NUGET_PACKAGES = Join-Path $root '.nuget\packages'
    $env:APPDATA = Join-Path $root '.appdata\Roaming'
    $env:LOCALAPPDATA = Join-Path $root '.appdata\Local'
    $env:TEMP = Join-Path $root '.tmp'
    $env:TMP = $env:TEMP
    $dotnet = $localDotnet
} else {
    $dotnet = (Get-Command dotnet -ErrorAction Stop).Source
}
& $dotnet run --project (Join-Path $root 'BiliDesk\BiliLoop.Tests\BiliLoop.Tests.csproj') -c Release --nologo
exit $LASTEXITCODE
