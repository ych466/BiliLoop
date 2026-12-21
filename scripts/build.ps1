param()
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$sln = Join-Path $root 'BiliDesk\BiliDesk.sln'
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
    New-Item -ItemType Directory -Force -Path $env:TEMP, $env:DOTNET_CLI_HOME, $env:NUGET_PACKAGES, $env:APPDATA, $env:LOCALAPPDATA | Out-Null
    $dotnet = $localDotnet
    $localFeed = Join-Path $root '.nuget-local'
    if (Test-Path -LiteralPath $localFeed) {
        & $dotnet restore $sln --source $localFeed --nologo
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        & $dotnet build $sln -c Release --no-restore --nologo
        exit $LASTEXITCODE
    }
} else {
    $dotnet = (Get-Command dotnet -ErrorAction Stop).Source
}
& $dotnet build $sln -c Release --nologo
exit $LASTEXITCODE
