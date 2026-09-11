<#
.SYNOPSIS
    Photographs every screen of the app in every theme mode and pulls the pictures into a folder.

.DESCRIPTION
    Runs the on-device ThemeTourTest against the emulator, then copies what it produced into
    <OutDir>\<seed>\<mode>\<nn>-<screen>.png, and lays each seed's pictures out on one
    <OutDir>\<seed>\contact-sheet.png, a row per mode. Seven seeds in light, dark and pure black by
    default, about twenty minutes; -Seeds narrows a run to the colour in question.

    The pictures are drawn inside the app rather than taken by the system, so they are not blanked by the
    app's secure windows and the "Allow screenshots" setting does not matter. Because they are drawn, not
    captured, they show the app's own window only: no status bar clock, no gesture pill.

    Needs an account signed in on the emulator. Without one the tour photographs the sign-in screen in
    each mode and reports that, which is still a useful smoke test of the theme itself.

.PARAMETER OutDir
    Where the pictures go. Cleared first. Defaults to build\theme-tour under the repository.

.PARAMETER Seeds
    Comma-separated hex colours, e.g. "#0082C9,#232629". Omit for the built-in seven: Nextcloud blue,
    pure red, green and blue, orange, purple, and Nextcloud's default server grey.

.PARAMETER Modes
    Comma-separated theme modes out of LIGHT, DARK, AMOLED, SYSTEM. Omit for the first three.

.EXAMPLE
    .\tools\Capture-ThemeTour.ps1
    .\tools\Capture-ThemeTour.ps1 -Seeds "#232629" -Modes "LIGHT"
#>
[CmdletBinding()]
param(
    [string]$OutDir = "",
    [string]$Seeds = "",
    [string]$Modes = ""
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) { $OutDir = Join-Path $repo "build\theme-tour" }
$OutDir = [System.IO.Path]::GetFullPath($OutDir)
$package = "com.dominikdomotor.nextcloudpasswords"

# Emulator only. A physical phone is somebody's daily device, and the tour rewrites its appearance
# settings while it runs.
$devices = (& adb devices) -split "`n" | Where-Object { $_ -match "^\S+\s+device$" } | ForEach-Object { ($_ -split "\s+")[0] }
if (-not $devices) { throw "No device is connected." }
$serial = $devices | Where-Object { $_ -like "emulator-*" } | Select-Object -First 1
if (-not $serial) { throw "Only an emulator may be toured, and none is running. Connected: $($devices -join ', ')" }
$env:ANDROID_SERIAL = $serial

$arguments = @("-Pandroid.testInstrumentationRunnerArguments.class=$package.ui.theme.ThemeTourTest")
# Without the hashes: the arguments reach the device on a shell command line, where a # starts a
# comment and silently drops everything after it, the test class filter included - zero tests run.
if ($Seeds) { $arguments += "-Pandroid.testInstrumentationRunnerArguments.seeds=$($Seeds -replace '#', '')" }
if ($Modes) { $arguments += "-Pandroid.testInstrumentationRunnerArguments.modes=$Modes" }

# Animations off for the run, the way the developer options would do it, so no picture catches a tab
# half slid in or a ripple half faded. Put back to what they were afterwards.
$animationScales = @("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
$savedScales = @{}
foreach ($scale in $animationScales) {
    $savedScales[$scale] = (& adb shell settings get global $scale).Trim()
    & adb shell settings put global $scale 0 | Out-Null
}

Write-Host "Touring the app on $serial ..."
Push-Location $repo
try {
    # A failed tour still leaves whatever it photographed, so the pull below runs either way.
    & .\gradlew.bat ":app:connectedDebugAndroidTest" @arguments --console=plain -q 2>&1 |
        Where-Object { $_ -notmatch "^warning: in the working copy" } | ForEach-Object { Write-Host $_ }
    $toured = ($LASTEXITCODE -eq 0)
} finally {
    Pop-Location
    foreach ($scale in $animationScales) {
        $value = $savedScales[$scale]
        if ($value -eq "null" -or -not $value) { & adb shell settings delete global $scale | Out-Null }
        else { & adb shell settings put global $scale $value | Out-Null }
    }
}

if (Test-Path $OutDir) { Remove-Item -Recurse -Force $OutDir }
New-Item -ItemType Directory -Force $OutDir | Out-Null

# The pictures sit in the app's private files, which only the app may read - so the app itself packs
# them, through run-as, and the archive streams out over adb.
# No quoting tricks: PowerShell strips double quotes on the way to a native command, which turned an
# earlier `sh -c "find ..."` into a bare `find` of the whole directory and a count that was never zero.
$taken = @(& adb shell run-as $package find files/theme-tour -name '*.png' 2>$null).Count
if ($taken -eq 0) { throw "The tour took no pictures. See app\build\reports\androidTests\connected\debug\index.html" }
$archive = Join-Path $OutDir "theme-tour.tar"
# Redirected by cmd rather than PowerShell, whose pipeline would decode the archive as text.
& cmd /c "adb exec-out run-as $package tar -cf - -C files theme-tour > `"$archive`""
& tar -xf $archive -C $OutDir --strip-components=1
Remove-Item $archive
& adb shell run-as $package rm -rf files/theme-tour | Out-Null

$pictures = Get-ChildItem -Recurse -Filter *.png $OutDir
Write-Host "$($pictures.Count) pictures in $OutDir"

# One sheet per seed: a row per mode, the frames in tour order, scaled so thirty fit on a screen. It is
# the comparison the pictures exist for, and thirty tabs in an image viewer are not that.
Add-Type -AssemblyName System.Drawing
$scale = 0.16
$gap = 8
foreach ($seedDir in Get-ChildItem -Directory $OutDir) {
    $rows = Get-ChildItem -Directory $seedDir.FullName | Sort-Object { @("light", "dark", "amoled", "system").IndexOf($_.Name) }
    $frames = @(Get-ChildItem -Filter *.png $rows[0].FullName | Sort-Object Name)
    if (-not $frames) { continue }
    $probe = [System.Drawing.Image]::FromFile($frames[0].FullName)
    $cell = [System.Drawing.Size]::new([int]($probe.Width * $scale), [int]($probe.Height * $scale))
    $probe.Dispose()
    $sheet = [System.Drawing.Bitmap]::new(
        $frames.Count * ($cell.Width + $gap) + $gap,
        $rows.Count * ($cell.Height + $gap) + $gap)
    $canvas = [System.Drawing.Graphics]::FromImage($sheet)
    $canvas.Clear([System.Drawing.Color]::FromArgb(120, 120, 120))
    $canvas.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    for ($r = 0; $r -lt $rows.Count; $r++) {
        $modeFrames = @(Get-ChildItem -Filter *.png $rows[$r].FullName | Sort-Object Name)
        for ($c = 0; $c -lt $modeFrames.Count; $c++) {
            $image = [System.Drawing.Image]::FromFile($modeFrames[$c].FullName)
            $canvas.DrawImage($image, $gap + $c * ($cell.Width + $gap), $gap + $r * ($cell.Height + $gap), $cell.Width, $cell.Height)
            $image.Dispose()
        }
    }
    $canvas.Dispose()
    $sheet.Save((Join-Path $seedDir.FullName "contact-sheet.png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $sheet.Dispose()
}
Write-Host "Contact sheets: $((Get-ChildItem -Recurse -Filter contact-sheet.png $OutDir | ForEach-Object { $_.Directory.Name }) -join ', ')"
if (-not $toured) { Write-Warning "The tour did not finish. See app\build\reports\androidTests\connected\debug\index.html" }
