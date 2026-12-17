<#
.SYNOPSIS
    Photographs every dialog on a range of screens, fonts and languages, and reports the ones that do not fit.

.DESCRIPTION
    Runs DialogTourTest once per profile on the running emulator. A profile is a screen size and density, a font
    scale and a language, set with `wm` and friends for the length of the run and put back afterwards, so one
    emulator stands in for a small phone, a common one, a large one and a tablet.

    Each profile gets a folder of pictures, a contact sheet and a problems.txt under build\dialog-tour. The test
    measures each dialog for buttons whose label wraps or is cut and for content that cannot be scrolled to, so the
    script fails on a real fault and the pictures are for everything a measurement does not see.

    Needs a signed-in account on the emulator, like the theme tour.

.EXAMPLE
    .\tools\Capture-DialogTour.ps1
    .\tools\Capture-DialogTour.ps1 -Profiles "small-de-large-font"
#>
[CmdletBinding()]
param(
    [string]$OutDir = "",
    [string]$Profiles = ""
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) { $OutDir = Join-Path $repo "build\dialog-tour" }
$OutDir = [System.IO.Path]::GetFullPath($OutDir)
$package = "com.dominikdomotor.nextcloudpasswords"

# Width classes rather than models: what decides whether a dialog fits is its width in dp, the font scale and how
# long the words are. 320dp is a small phone or a common one with the display zoomed; 360dp is the most common
# width there is; 448dp is the large phone the emulator is natively; the tablet is a 12.4 inch one, both ways up.
$all = @(
    @{ Name = "small-en";            Size = "720x1440";  Density = 360; Font = 1.0; Locale = "en"; Like = "small phone, or a common one with the display zoomed" },
    @{ Name = "small-de";            Size = "720x1440";  Density = 360; Font = 1.0; Locale = "de"; Like = "small phone, or a common one with the display zoomed" },
    @{ Name = "small-de-large-font"; Size = "720x1440";  Density = 360; Font = 1.3; Locale = "de"; Like = "small phone with a large font: the worst case" },
    @{ Name = "common-en";           Size = "1080x2340"; Density = 480; Font = 1.0; Locale = "en"; Like = "the most common phone width (Galaxy A class)" },
    @{ Name = "common-de";           Size = "1080x2340"; Density = 480; Font = 1.0; Locale = "de"; Like = "the most common phone width (Galaxy A class)" },
    @{ Name = "common-de-large-font"; Size = "1080x2340"; Density = 480; Font = 1.3; Locale = "de"; Like = "the most common phone width with a large font" },
    @{ Name = "large-de";            Size = "1344x2992"; Density = 480; Font = 1.0; Locale = "de"; Like = "large phone (Pixel Pro XL class)" },
    @{ Name = "tablet-de";           Size = "1752x2800"; Density = 320; Font = 1.0; Locale = "de"; Like = "12.4 inch tablet (Galaxy Tab S9+), upright" },
    @{ Name = "tablet-landscape-de"; Size = "2800x1752"; Density = 320; Font = 1.0; Locale = "de"; Like = "12.4 inch tablet (Galaxy Tab S9+), on its side" }
)
$chosen = if ($Profiles) { $all | Where-Object { ($Profiles -split ",") -contains $_.Name } } else { $all }
if (-not $chosen) { throw "No such profile. Known: $(($all | ForEach-Object { $_.Name }) -join ', ')" }

$devices = (& adb devices) -split "`n" | Where-Object { $_ -match "^\S+\s+device$" } | ForEach-Object { ($_ -split "\s+")[0] }
$serial = $devices | Where-Object { $_ -like "emulator-*" } | Select-Object -First 1
if (-not $serial) { throw "Only an emulator may be toured, and none is running." }
$env:ANDROID_SERIAL = $serial

Push-Location $repo
try {
    & .\gradlew.bat ":app:installDebug" ":app:installDebugAndroidTest" --console=plain -q 2>&1 |
        Where-Object { $_ -notmatch "^warning: in the working copy" } | ForEach-Object { Write-Host $_ }
    if ($LASTEXITCODE -ne 0) { throw "The build did not install." }
} finally { Pop-Location }

$animationScales = @("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
$savedScales = @{}
foreach ($scale in $animationScales) {
    $savedScales[$scale] = (& adb shell settings get global $scale).Trim()
    & adb shell settings put global $scale 0 | Out-Null
}
$savedFont = (& adb shell settings get system font_scale).Trim()

if (Test-Path $OutDir) { Remove-Item -Recurse -Force $OutDir }
New-Item -ItemType Directory -Force $OutDir | Out-Null
& adb shell run-as $package rm -rf files/dialog-tour | Out-Null

$failed = @()
try {
    foreach ($p in $chosen) {
        Write-Host "Touring $($p.Name) ($($p.Size) at $($p.Density) dpi, font $($p.Font), $($p.Locale)) ..."
        & adb shell wm size $p.Size | Out-Null
        & adb shell wm density $p.Density | Out-Null
        & adb shell settings put system font_scale $p.Font | Out-Null
        & adb shell cmd locale set-app-locales $package --locales $p.Locale | Out-Null
        & adb shell am force-stop $package | Out-Null
        Start-Sleep -Seconds 3
        $result = & adb shell am instrument -w -e class "$package.capture.DialogTourTest" -e profile $p.Name "$package.test/androidx.test.runner.AndroidJUnitRunner" 2>&1
        if (-not ($result -match "^OK \(")) { $failed += $p.Name }
    }
} finally {
    & adb shell wm size reset | Out-Null
    & adb shell wm density reset | Out-Null
    if ($savedFont -eq "null" -or -not $savedFont) { & adb shell settings delete system font_scale | Out-Null }
    else { & adb shell settings put system font_scale $savedFont | Out-Null }
    & adb shell cmd locale set-app-locales $package --locales '""' | Out-Null
    foreach ($scale in $animationScales) {
        $value = $savedScales[$scale]
        if ($value -eq "null" -or -not $value) { & adb shell settings delete global $scale | Out-Null }
        else { & adb shell settings put global $scale $value | Out-Null }
    }
}

$archive = Join-Path $OutDir "dialog-tour.tar"
& cmd /c "adb exec-out run-as $package tar -cf - -C files dialog-tour > `"$archive`""
& tar -xf $archive -C $OutDir --strip-components=1
Remove-Item $archive
& adb shell run-as $package rm -rf files/dialog-tour | Out-Null

# What each profile was, next to its pictures, for whoever looks through them.
foreach ($p in $chosen) {
    $dir = Join-Path $OutDir $p.Name
    if (-not (Test-Path $dir)) { continue }
    $w, $h = $p.Size -split "x" | ForEach-Object { [int]$_ }
    @{
        name = $p.Name; like = $p.Like; widthPx = $w; heightPx = $h; densityDpi = $p.Density
        widthDp = [int]($w * 160 / $p.Density); heightDp = [int]($h * 160 / $p.Density)
        fontScale = $p.Font; locale = $p.Locale
    } | ConvertTo-Json | Set-Content -Encoding utf8 (Join-Path $dir "profile.json")
}

Add-Type -AssemblyName System.Drawing
$gap = 8
$columns = 7
$cellHeight = 520
foreach ($dir in Get-ChildItem -Directory $OutDir) {
    $frames = @(Get-ChildItem -Filter *.png $dir.FullName | Where-Object { $_.Name -ne "contact-sheet.png" } | Sort-Object Name)
    if (-not $frames) { continue }
    $probe = [System.Drawing.Image]::FromFile($frames[0].FullName)
    $cell = [System.Drawing.Size]::new([int]($probe.Width * $cellHeight / $probe.Height), $cellHeight)
    $probe.Dispose()
    $rows = [int][Math]::Ceiling($frames.Count / $columns)
    $sheet = [System.Drawing.Bitmap]::new($columns * ($cell.Width + $gap) + $gap, $rows * ($cell.Height + $gap) + $gap)
    $canvas = [System.Drawing.Graphics]::FromImage($sheet)
    $canvas.Clear([System.Drawing.Color]::FromArgb(120, 120, 120))
    $canvas.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    for ($i = 0; $i -lt $frames.Count; $i++) {
        $image = [System.Drawing.Image]::FromFile($frames[$i].FullName)
        $x = $gap + ($i % $columns) * ($cell.Width + $gap)
        $y = $gap + [int][Math]::Floor($i / $columns) * ($cell.Height + $gap)
        $canvas.DrawImage($image, $x, $y, $cell.Width, $cell.Height)
        $image.Dispose()
    }
    $canvas.Dispose()
    $sheet.Save((Join-Path $dir.FullName "contact-sheet.png"), [System.Drawing.Imaging.ImageFormat]::Png)
    $sheet.Dispose()
}

$found = 0
foreach ($dir in Get-ChildItem -Directory $OutDir) {
    $report = Join-Path $dir.FullName "problems.txt"
    $lines = @(if (Test-Path $report) { Get-Content $report | Where-Object { $_ } })
    $found += $lines.Count
    Write-Host ("{0,-24} {1}" -f $dir.Name, $(if ($lines) { "$($lines.Count) problems" } else { "fits" }))
    $lines | ForEach-Object { Write-Host "    $_" }
}
Write-Host "Pictures and contact sheets in $OutDir"
if ($failed) { Write-Warning "Did not pass: $($failed -join ', ')" }
if ($found -or $failed) { exit 1 }
