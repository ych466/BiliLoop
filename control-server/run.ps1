param(
    [int]$Port = 8787,
    [string]$ListenHost = "127.0.0.1",
    [string]$DataDir = "",
    [string]$AdminToken = ""
)

$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$server = Join-Path $here "server.py"
$python = (Get-Command python -ErrorAction Stop).Source
if (-not $DataDir) { $DataDir = Join-Path $here "data" }
$argsList = @("-X", "utf8", $server, "--host", $ListenHost, "--port", "$Port", "--data-dir", $DataDir)
if ($AdminToken) { $argsList += @("--admin-token", $AdminToken) }
& $python @argsList
