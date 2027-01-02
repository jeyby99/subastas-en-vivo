# Installs the Windows app silently, checks its shortcuts, starts it and uninstalls it (GPW-221).
# CI runs it on every build. On your own computer it installs and removes the real app.
#   powershell -File scripts/check-windows-installer.ps1 <path of the -setup.exe>
param([Parameter(Mandatory)][string]$Setup)
$ErrorActionPreference = 'Stop'

function Wait-Until([scriptblock]$Condition, [int]$Seconds, [string]$Message) {
  for ($i = 0; $i -lt $Seconds; $i++) { if (& $Condition) { return }; Start-Sleep 1 }
  throw $Message
}
function Get-Shortcut {
  $folders = "$env:APPDATA\Microsoft\Windows\Start Menu\Programs", [Environment]::GetFolderPath('Desktop')
  Get-ChildItem $folders -Recurse -Filter 'Subastas en vivo*.lnk' -ErrorAction SilentlyContinue
}

$install = Start-Process (Resolve-Path $Setup) -ArgumentList '/S', '/currentuser' -Wait -PassThru
if ($install.ExitCode -ne 0) { throw "The setup ended with code $($install.ExitCode)" }
$exe = Get-ChildItem "$env:LOCALAPPDATA\Programs" -Recurse -Filter 'Subastas en vivo*.exe' | Select-Object -First 1
if (-not $exe) { throw 'The app is not in the Programs folder of the user' }
if (@(Get-Shortcut).Count -lt 2) { throw 'The Start menu or the desktop shortcut is missing' }
Write-Output "Installed: $($exe.FullName), version $($exe.VersionInfo.ProductVersion)"

$app = Start-Process $exe.FullName -PassThru
Wait-Until { $app.Refresh(); $app.HasExited -or $app.MainWindowHandle -ne 0 } 30 'The app did not open a window'
Start-Sleep 5
if ($app.HasExited) { throw "The app closed by itself with code $($app.ExitCode)" }
Write-Output "Running with the window '$($app.MainWindowTitle)'"
Get-Process | Where-Object Path -eq $exe.FullName | Stop-Process -Force
Start-Sleep 2

$uninstaller = Get-ChildItem $exe.DirectoryName -Filter 'Uninstall*.exe' | Select-Object -First 1
Start-Process $uninstaller.FullName -ArgumentList '/S', '/currentuser' -Wait
Wait-Until { -not (Test-Path $exe.FullName) -and -not (Get-Shortcut) } 60 'The uninstaller left the app or its shortcuts'
$copy = Get-ChildItem "$env:LOCALAPPDATA\live-auctions-desktop*-updater\*" -File -ErrorAction SilentlyContinue
if ($copy) { throw "A copy of the setup stays on the computer: $($copy.FullName)" }
Write-Output 'Uninstalled'
