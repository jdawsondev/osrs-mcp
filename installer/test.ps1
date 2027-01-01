# Installs, runs and removes OSRS MCP for real. Meant for a throwaway machine, such as a GitHub Actions runner:
# it installs RuneLite and changes this account's Claude and Codex settings.
param([Parameter(Mandatory)][string]$Setup)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
if (-not $env:CI) { throw 'Only run this on a throwaway machine.' }

function Assert($condition, $message) {
    if (-not $condition) { throw "FAILED: $message" }
    Write-Host "ok: $message"
}
function Install($file, $log) {
    (Start-Process $file "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /LOG=$log" -Wait -PassThru).ExitCode
}

$app = "$env:LOCALAPPDATA\Programs\OSRS MCP"
$java = "$app\runtime\bin\java.exe"
$url = 'http://127.0.0.1:8787/mcp'
New-Item -ItemType Directory -Force logs | Out-Null

Assert ((Install $Setup 'logs\without-runelite.log') -ne 0) 'setup fails without RuneLite'
Assert (-not (Test-Path $app)) 'and leaves nothing behind'

Invoke-WebRequest https://github.com/runelite/launcher/releases/latest/download/RuneLiteSetup.exe -OutFile RuneLiteSetup.exe
Assert ((Install .\RuneLiteSetup.exe 'logs\runelite.log') -eq 0) 'RuneLite installs'

# Stand-ins for the settings of someone who already uses these apps
$claude = "$env:APPDATA\Claude\claude_desktop_config.json"
$codex = "$HOME\.codex\config.toml"
New-Item -ItemType Directory -Force (Split-Path $claude), (Split-Path $codex) | Out-Null
Set-Content $claude '{"theme":"dark","mcpServers":{"other":{"command":"x"}}}'
Set-Content $codex "model = `"x`"`n" -NoNewline
npm install --global --silent '@anthropic-ai/claude-code'

Assert ((Install $Setup 'logs\install.log') -eq 0) 'setup succeeds with RuneLite'
$config = Get-Content $claude -Raw | ConvertFrom-Json
Assert ($config.mcpServers.osrs.command -eq $java) 'Claude Desktop is connected'
Assert ($config.theme -eq 'dark' -and $config.mcpServers.other.command -eq 'x') 'its other settings are kept'
Assert ((Get-Content $codex -Raw).Contains($url)) 'Codex is connected'
Assert ("$(claude mcp get osrs)".Contains($url)) 'Claude Code is connected'

# Update it while Claude is still open, which keeps the bridge running
$start = [Diagnostics.ProcessStartInfo]::new($java, "-cp `"$app\lib\osrs-mcp.jar`" ClaudeDesktopBridge")
$start.RedirectStandardInput = $true
# As Claude Desktop does. In a shared console, closing the bridge would close this script too.
$start.CreateNoWindow = $true
$bridge = [Diagnostics.Process]::Start($start)
Set-Content "$app\lib\old-version.jar" 'x'
Assert ((Install $Setup 'logs\update.log') -eq 0) 'setup installs over an existing version'
Assert (-not (Test-Path "$app\lib\old-version.jar")) 'and removes the old files'
Assert ($bridge.HasExited) 'after closing the old bridge'
Assert (([regex]::Matches((Get-Content $codex -Raw), 'mcp_servers.osrs')).Count -eq 1) 'without connecting twice'

function Test-RuneLiteReady {
    & $java -cp "$app\lib\*" com.osrsmcp.installer.Launcher --check 2>&1 | Out-Null
    $LASTEXITCODE -eq 0
}
Assert (-not (Test-Path "$app\libraries")) 'setup downloads nothing'
Remove-Item "$HOME\.runelite\repository2" -Recurse -Force -ErrorAction SilentlyContinue
Assert (-not (Test-RuneLiteReady)) 'an out-of-date RuneLite is noticed'
Start-Process "$env:LOCALAPPDATA\RuneLite\RuneLite.exe"
foreach ($i in 1..30) { if (Test-RuneLiteReady) { break }; Start-Sleep 2 }
Assert (Test-RuneLiteReady) 'opening the normal RuneLite once updates it'
Get-Process RuneLite, java, javaw -ErrorAction SilentlyContinue | Where-Object Path -like "$env:LOCALAPPDATA\RuneLite\*" | Stop-Process -Force
Assert ((Get-ChildItem "$app\libraries").Name -like 'jagexauth-*.jar') 'only the sign-in helper was downloaded'

# Start it the way a player does, from the shortcut
$shortcut = "$([Environment]::GetFolderPath('Desktop'))\RuneLite with OSRS MCP.lnk"
Assert (Test-Path $shortcut) 'the desktop shortcut exists'
Start-Process $shortcut
$ready = $false
foreach ($i in 1..60) {
    try {
        $body = '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"get_player","arguments":{}}}'
        $reply = Invoke-RestMethod $url -Method Post -ContentType 'application/json' -Body $body -TimeoutSec 5
        $ready = $true
        break
    } catch { Start-Sleep 2 }
}
Copy-Item "$HOME\.runelite\logs\client.log" logs -ErrorAction SilentlyContinue
Assert $ready "RuneLite starts and the plugin answers: $($reply | ConvertTo-Json -Depth 5 -Compress)"
Assert (Select-String 'logs\client.log' -Pattern 'args: --developer-mode' -Quiet) 'RuneLite is in the mode that offers Jagex account sign-in'

# Talk to it exactly as Claude Desktop would
$start = '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"test","version":"1"}}}'
$tools = $start | & $config.mcpServers.osrs.command $config.mcpServers.osrs.args
Assert ("$tools".Contains('Old School RuneScape')) 'Claude Desktop''s bridge reaches the plugin'

Get-Process javaw | Where-Object Path -like "$app\*" | Stop-Process -Force
Start-Sleep 2

# Install the way "Update now" in the launcher does
$update = Start-Process $Setup '/SILENT /NORESTART /startrunelite=1 /LOG=logs\one-click.log' -PassThru
Assert ($update.WaitForExit(120000) -and $update.ExitCode -eq 0) 'a one-click update installs without questions'
foreach ($i in 1..15) { if (Get-Process javaw -ErrorAction SilentlyContinue | Where-Object Path -like "$app\*") { break }; Start-Sleep 1 }
Assert (Get-Process javaw -ErrorAction SilentlyContinue | Where-Object Path -like "$app\*") 'and starts RuneLite again'
Assert ((Get-Content $claude -Raw | ConvertFrom-Json).mcpServers.osrs.command -eq $java) 'and stays connected'
Get-Process javaw -ErrorAction SilentlyContinue | Where-Object Path -like "$app\*" | Stop-Process -Force
Start-Sleep 2
Start-Process "$app\unins000.exe" '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART' -Wait
foreach ($i in 1..15) { if (Test-Path $app) { Start-Sleep 1 } }
Assert (-not (Test-Path $app)) 'uninstalling removes every file'
$config = Get-Content $claude -Raw | ConvertFrom-Json
Assert (-not $config.mcpServers.osrs -and $config.mcpServers.other -and $config.theme -eq 'dark') 'Claude Desktop is back as it was'
Assert ((Get-Content $codex -Raw) -eq "model = `"x`"`n") 'Codex is back as it was'
Assert (-not "$(claude mcp get osrs 2>&1)".Contains($url)) 'Claude Code is disconnected'
Assert (Test-Path "$env:LOCALAPPDATA\RuneLite\RuneLite.exe") 'the normal RuneLite is untouched'

# Otherwise the result would be that of the last command, which fails because the connection is gone
exit 0
