# Checks the Windows installer on a machine that can be thrown away (a GitHub runner or a
# VM): it installs without admin rights, headless mode and the window work, it updates
# itself from both, and uninstalling keeps the settings and the download cache.
#
#   Test-Installer.ps1 -Installer <.msi> -UpdateInstaller <newer .msi> -ScreenshotFile <.png>
#
# Needs python, to pretend to be GitHub with the newer installer.
param(
    [Parameter(Mandatory)] [string] $Installer,
    [Parameter(Mandatory)] [string] $UpdateInstaller,
    [Parameter(Mandatory)] [string] $ScreenshotFile
)
$ErrorActionPreference = 'Stop'

$InstallDirectory = Join-Path $env:LOCALAPPDATA 'ServerCraftApp'
$WindowLauncher = Join-Path $InstallDirectory 'ServerCraft.exe'
$ConsoleLauncher = Join-Path $InstallDirectory 'ServerCraft-headless.exe'
$SettingsDirectory = Join-Path $env:APPDATA 'ServerCraft'
$CacheDirectory = Join-Path $env:LOCALAPPDATA 'ServerCraft\cache'
$WindowSeconds = 20
# The --win-upgrade-uuid in build.gradle.kts.
$UpgradeCode = '{FCFEFB8F-7EC8-4E5A-A893-BD8584CD9AC3}'

function Assert-True([bool] $Condition, [string] $Message) {
    if (-not $Condition) { throw "FAILED: $Message" }
}

function Invoke-Installer([string] $Action, [string] $File) {
    $LogFile = Join-Path $env:TEMP 'servercraft-msi.log'
    $Process = Start-Process msiexec -Wait -PassThru `
        -ArgumentList $Action, "`"$File`"", '/qn', '/norestart', '/l*v', "`"$LogFile`""
    if ($Process.ExitCode -ne 0) {
        Get-Content $LogFile -Tail 60
        throw "FAILED: msiexec $Action $File ended with $($Process.ExitCode)"
    }
}

# Asks Windows Installer for every installed ServerCraft, found by its upgrade code.
function Get-InstalledVersions {
    $WindowsInstaller = New-Object -ComObject WindowsInstaller.Installer
    $GetProperty = [System.Reflection.BindingFlags]::GetProperty
    $ProductCodes = @([System.__ComObject].InvokeMember(
        'RelatedProducts', $GetProperty, $null, $WindowsInstaller, @($UpgradeCode)))
    foreach ($ProductCode in $ProductCodes) {
        [System.__ComObject].InvokeMember(
            'ProductInfo', $GetProperty, $null, $WindowsInstaller, @($ProductCode, 'VersionString'))
    }
}

# The registry keys behind the "Installed apps" page in Windows Settings.
function Get-InstalledAppsEntries {
    @('HKCU:', 'HKLM:') |
        ForEach-Object { "$_\Software\Microsoft\Windows\CurrentVersion\Uninstall" } |
        Where-Object { Test-Path $_ } |
        Get-ChildItem |
        Where-Object { $_.GetValue('DisplayName') -eq 'ServerCraft' -and -not $_.GetValue('SystemComponent') } |
        ForEach-Object { $_.Name }
}

# Runs a check every second until it gives something, and returns that.
function Wait-ForResult([scriptblock] $Check, [int] $Seconds, [string] $Message) {
    $Deadline = (Get-Date).AddSeconds($Seconds)
    while ((Get-Date) -lt $Deadline) {
        $Result = & $Check
        if ($Result) { return $Result }
        Start-Sleep 1
    }
    Save-Screenshot ($ScreenshotFile -replace '\.png$', '-failed.png')
    $InstallLog = Join-Path $CacheDirectory 'updates\install-update.log'
    if (Test-Path $InstallLog) { Get-Content $InstallLog -Tail 60 | Write-Host }
    throw "FAILED: $Message"
}

function Wait-ForUpdate {
    Wait-ForResult { @(Get-InstalledVersions) -join ', ' -eq $UpdateVersion } 180 `
        "still $(Get-InstalledVersions) three minutes after the update" | Out-Null
}

function Find-Button([string] $Name, [string] $WindowTitle = 'ServerCraft') {
    $Condition = New-Object System.Windows.Automation.AndCondition(
        (New-Object System.Windows.Automation.PropertyCondition(
            [System.Windows.Automation.AutomationElement]::NameProperty, $Name)),
        (New-Object System.Windows.Automation.PropertyCondition(
            [System.Windows.Automation.AutomationElement]::ControlTypeProperty,
            [System.Windows.Automation.ControlType]::Button)))
    $Window = [System.Windows.Automation.AutomationElement]::RootElement.FindFirst(
        [System.Windows.Automation.TreeScope]::Children,
        (New-Object System.Windows.Automation.PropertyCondition(
            [System.Windows.Automation.AutomationElement]::NameProperty, $WindowTitle)))
    if ($Window) {
        $Window.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $Condition)
    }
}

function Invoke-Button($Button) {
    $Button.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
}

function Save-Screenshot([string] $File) {
    Add-Type -AssemblyName System.Windows.Forms, System.Drawing
    $Bounds = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
    $Bitmap = New-Object System.Drawing.Bitmap $Bounds.Width, $Bounds.Height
    $Graphics = [System.Drawing.Graphics]::FromImage($Bitmap)
    $Graphics.CopyFromScreen($Bounds.Location, [System.Drawing.Point]::Empty, $Bounds.Size)
    $Bitmap.Save($File)
}

$Installer = (Resolve-Path $Installer).Path
$UpdateInstaller = (Resolve-Path $UpdateInstaller).Path
$UpdateVersion = (Split-Path -Leaf $UpdateInstaller).Split('-')[1]

Invoke-Installer '/i' $Installer
Assert-True (Test-Path $WindowLauncher) "$WindowLauncher is missing"
Assert-True (Test-Path $ConsoleLauncher) "$ConsoleLauncher is missing"
$Shortcuts = @(Get-ChildItem -Recurse -Filter 'ServerCraft*.lnk' `
    ([Environment]::GetFolderPath('Programs')), ([Environment]::GetFolderPath('Desktop')))
Assert-True ($Shortcuts.Count -eq 2) "expected a Start menu and a desktop shortcut, found: $($Shortcuts.FullName)"
$InstalledAppsEntries = @(Get-InstalledAppsEntries)
Assert-True ($InstalledAppsEntries.Count -eq 1) `
    "expected one entry in Installed apps, found: $InstalledAppsEntries"
Write-Host "ok: installed to $InstallDirectory with its two shortcuts"
Write-Host "ok: listed in Installed apps: $InstalledAppsEntries"

# The same way the "Start when I log in" script runs it: from a .cmd, output to a file.
$CommandFile = Join-Path $env:TEMP 'servercraft-status.cmd'
$OutputFile = Join-Path $env:TEMP 'servercraft-status.log'
Set-Content $CommandFile "@echo off`r`ncall `"$ConsoleLauncher`" --headless status >> `"$OutputFile`" 2>&1`r`nexit /b %ERRORLEVEL%"
cmd /c $CommandFile
Assert-True ($LASTEXITCODE -eq 0) "--headless status ended with $LASTEXITCODE"
$StatusLine = Get-Content $OutputFile | Where-Object { $_ -like 'status: *' }
Assert-True ([bool] $StatusLine) "--headless status printed: $(Get-Content $OutputFile -Raw)"
Write-Host "ok: $StatusLine"

$WindowErrors = Join-Path $env:TEMP 'servercraft-window.log'
$Window = Start-Process $WindowLauncher -PassThru -RedirectStandardError $WindowErrors
Start-Sleep $WindowSeconds
Save-Screenshot $ScreenshotFile
Assert-True (-not $Window.HasExited) "the window closed on its own: $(Get-Content $WindowErrors -Raw)"
taskkill /T /F /PID $Window.Id | Out-Null
Assert-True (-not ((Get-Content $WindowErrors -Raw) -match 'Exception|Error')) `
    "the window reported a problem: $(Get-Content $WindowErrors -Raw)"
$ErrorLog = Join-Path $SettingsDirectory 'logs\servercraft.log'
Assert-True (-not (Test-Path $ErrorLog) -or (Get-Item $ErrorLog).Length -eq 0) `
    "servercraft.log has entries: $(if (Test-Path $ErrorLog) { Get-Content $ErrorLog -Raw })"
Write-Host "ok: the window stayed open for $WindowSeconds seconds with no errors"

$SettingsMarker = Join-Path $SettingsDirectory 'kept-by-the-check.txt'
$CacheMarker = Join-Path $CacheDirectory 'kept-by-the-check.txt'
foreach ($Marker in $SettingsMarker, $CacheMarker) {
    New-Item -ItemType Directory -Force (Split-Path $Marker) | Out-Null
    Set-Content $Marker 'keep'
}

# --- Updating itself: first headless, then by pressing Update in the window ---
$UpdateServerPort = 8137
$UpdateServerAddress = "http://127.0.0.1:$UpdateServerPort"
$UpdateServer = Start-Process python -PassThru -WindowStyle Hidden -ArgumentList `
    "`"$PSScriptRoot\serve_pretend_release.py`"", "`"$UpdateInstaller`"", $UpdateServerPort
try {
    Wait-ForResult {
        try { Invoke-RestMethod "$UpdateServerAddress/repos/LRobles917/ServerCraft/releases/latest" } catch { }
    } 30 'the pretend GitHub did not start' | Out-Null
    $env:SERVERCRAFT_UPDATE_TEST_SERVER = $UpdateServerAddress

    $FirstVersion = "$(Get-InstalledVersions)"
    & $ConsoleLauncher --headless update
    Assert-True ($LASTEXITCODE -eq 0) "--headless update ended with $LASTEXITCODE"
    Wait-ForUpdate
    # Written once the installer has ended. Only here: the window reads and deletes it.
    $ResultFile = Join-Path $CacheDirectory 'updates\install-result.txt'
    $InstallResult = Wait-ForResult { Get-Content $ResultFile -ErrorAction SilentlyContinue } 60 `
        'the update left no result'
    Assert-True ($InstallResult.Trim() -eq '0') "the update ended with $InstallResult"
    Assert-True (Test-Path $WindowLauncher) 'the update removed the app'
    Write-Host "ok: --headless update replaced $FirstVersion with $(Get-InstalledVersions)"

    Invoke-Installer '/x' $UpdateInstaller
    Invoke-Installer '/i' $Installer
    Remove-Item -Recurse (Join-Path $CacheDirectory 'updates')

    Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes
    $OldWindow = Start-Process $WindowLauncher -PassThru
    $UpdateButton = Wait-ForResult { Find-Button 'Update' } 60 'the window offered no update'
    Save-Screenshot ($ScreenshotFile -replace '\.png$', '-update.png')
    Invoke-Button $UpdateButton
    # A new installation opens on the setup screen, where typed text would be lost.
    Invoke-Button (Wait-ForResult { Find-Button 'Update now' 'Update ServerCraft' } 60 `
        'the setup screen did not ask before closing')
    Wait-ForUpdate
    Assert-True $OldWindow.HasExited 'the update did not wait for the window to close'
    Wait-ForResult { Find-Button ('Settings' + [char] 0x2026) ; Find-Button 'Save and continue' } 60 `
        'ServerCraft did not open again after the update' | Out-Null
    Start-Sleep 5
    Save-Screenshot ($ScreenshotFile -replace '\.png$', '-updated.png')
    Assert-True (-not (Find-Button 'Update')) 'the new version still offers the update'
    Get-Process ServerCraft | ForEach-Object { taskkill /T /F /PID $_.Id 2>&1 | Out-Null }
    Assert-True (-not (Test-Path $ErrorLog) -or (Get-Item $ErrorLog).Length -eq 0) `
        "servercraft.log has entries: $(if (Test-Path $ErrorLog) { Get-Content $ErrorLog -Raw })"
    Write-Host 'ok: pressing Update closed the window, updated ServerCraft and opened it again'
} finally {
    Stop-Process $UpdateServer -ErrorAction SilentlyContinue
    Remove-Item Env:SERVERCRAFT_UPDATE_TEST_SERVER -ErrorAction SilentlyContinue
}
Start-Sleep 2

Invoke-Installer '/x' $UpdateInstaller
Assert-True (-not (Test-Path $InstallDirectory)) "$InstallDirectory is still there after uninstalling"
Assert-True (Test-Path $SettingsMarker) 'uninstalling deleted the settings'
Assert-True (Test-Path $CacheMarker) 'uninstalling deleted the download cache'
Write-Host 'ok: uninstalled, settings and download cache kept'
