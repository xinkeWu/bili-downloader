param(
  [ValidateSet("app-image","msi","exe")]
  [string]$Type = "msi",
  [string]$Name = "BiliDownloader",
  [string]$Version = "1.0.0",
  [string]$JdkHome = "",
  [string]$WinCodepage = "936"
)

$ErrorActionPreference = "Stop"

function Fail($msg) {
  Write-Host $msg -ForegroundColor Red
  exit 1
}

function Copy-FileWithRetry([string]$Source, [string]$DestinationDir, [int]$MaxRetries = 5) {
  for ($i = 1; $i -le $MaxRetries; $i++) {
    try {
      Copy-Item -Force $Source $DestinationDir
      return
    } catch {
      if ($i -ge $MaxRetries) {
        throw
      }
      Start-Sleep -Milliseconds (300 * $i)
    }
  }
}

if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) {
  Fail "Maven (mvn) not found in PATH."
}

function Resolve-Jpackage {
  $cmd = Get-Command jpackage -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }

  $candidates = @()
  if ($JdkHome -and (Test-Path $JdkHome)) { $candidates += $JdkHome }
  if ($env:JAVA_HOME -and (Test-Path $env:JAVA_HOME)) { $candidates += $env:JAVA_HOME }
  $candidates += "C:\Program Files\Java\jdk-26"

  foreach ($jdkRoot in $candidates | Select-Object -Unique) {
    $jp = Join-Path $jdkRoot "bin\jpackage.exe"
    if (Test-Path $jp) { return $jp }
  }
  return $null
}

$jpackageExe = Resolve-Jpackage
if (-not $jpackageExe) {
  Fail "jpackage not found. Install JDK 17+ or pass -JdkHome 'C:\\Program Files\\Java\\jdk-26'."
}

function Supports-WinCodepage([string]$jp) {
  try {
    $help = & $jp "--help" 2>$null | Out-String
    return $help -match "--win-codepage"
  } catch {
    return $false
  }
}

function Ensure-WixIfNeeded([string]$type) {
  if ($type -ne "msi" -and $type -ne "exe") { return }
  $candle = Get-Command candle.exe -ErrorAction SilentlyContinue
  $light  = Get-Command light.exe  -ErrorAction SilentlyContinue
  if (-not $candle -or -not $light) {
    Fail "WiX Toolset not found (candle.exe/light.exe). Install WiX Toolset 3.11+ and add it to PATH, or use -Type app-image."
  }
}

$null = Ensure-WixIfNeeded $Type

$ffmpeg = Join-Path $PSScriptRoot "packaging\windows\resources\ffmpeg.exe"
if (-not (Test-Path $ffmpeg)) {
  $ffmpegFromResources = Join-Path $PSScriptRoot "src\main\resources\ffmpeg.exe"
  if (Test-Path $ffmpegFromResources) {
    New-Item -ItemType Directory -Force -Path (Split-Path $ffmpeg -Parent) | Out-Null
    Copy-Item -Force $ffmpegFromResources $ffmpeg
    Write-Host "Copied ffmpeg.exe from src/main/resources to packaging resources." -ForegroundColor Yellow
  } else {
    Fail "ffmpeg.exe not found. Put it at $ffmpeg (recommended) or at $ffmpegFromResources."
  }
}

$icon = Join-Path $PSScriptRoot "src\main\resources\static\app.ico"
if (-not (Test-Path $icon)) {
  Write-Host "app.ico not found; installer will use default icon." -ForegroundColor Yellow
}

Write-Host "Building jar..." -ForegroundColor Cyan
mvn -q -DskipTests -Pdesktop package

$jar = Join-Path $PSScriptRoot "target\bili-downloader-1.0-SNAPSHOT-desktop.jar"
if (-not (Test-Path $jar)) {
  Fail "Jar not found at $jar"
}
$mainClass = "com.bilibili.desktop.DesktopLauncher"

New-Item -ItemType Directory -Force -Path (Join-Path $PSScriptRoot "dist") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $PSScriptRoot "dist-input") | Out-Null
$distInput = Join-Path $PSScriptRoot "dist-input"

Write-Host "Preparing input folder..." -ForegroundColor Cyan
Remove-Item -Force (Join-Path $distInput "*.jar") -ErrorAction SilentlyContinue
Copy-FileWithRetry $jar $distInput
$depsDir = Join-Path $PSScriptRoot "target\desktop-deps"
$depJars = Get-ChildItem -Path $depsDir -Filter "*.jar" -File -ErrorAction Stop
if (-not $depJars -or $depJars.Count -eq 0) {
  Fail "No dependency jars found in $depsDir"
}
foreach ($dep in $depJars) {
  try {
    Copy-FileWithRetry $dep.FullName $distInput
  } catch {
    Fail "Failed to copy dependency jar '$($dep.Name)'. The file may be locked by another process. Close running app/java processes and retry."
  }
}

function Prepare-JpackageNoLock([string]$AppName) {
  # jpackage 在 %TEMP%\jdk.jpackage*\image\ 下生成 exe 时，若被 Defender/杀毒扫描或旧进程占用会报「无法解锁」
  try {
    Get-Process -Name $AppName -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
  } catch { }
  $tempRoot = [System.IO.Path]::GetTempPath()
  Get-ChildItem -LiteralPath $tempRoot -Directory -Filter "jdk.jpackage*" -ErrorAction SilentlyContinue |
    ForEach-Object {
      try { Remove-Item -LiteralPath $_.FullName -Recurse -Force -ErrorAction Stop } catch { }
    }
  Start-Sleep -Seconds 2
}

Prepare-JpackageNoLock $Name

Write-Host "Packaging $Type..." -ForegroundColor Cyan
$supportsWinCodepage = Supports-WinCodepage $jpackageExe
$winCodepageArgs = @()
if ($supportsWinCodepage -and $WinCodepage) {
  $winCodepageArgs = @("--win-codepage", $WinCodepage)
} elseif (($Type -eq "msi" -or $Type -eq "exe") -and ($Name -match "[^\x00-\x7F]")) {
  Write-Host "Warning: Current jpackage does not support --win-codepage. Non-ASCII -Name can produce a launcher that fails to start (Failed to launch JVM). Use ASCII -Name, e.g. BiliDownloader." -ForegroundColor Yellow
}
$windowsInstallerArgs = @()
if ($Type -eq "msi" -or $Type -eq "exe") {
  $windowsInstallerArgs = @("--win-menu", "--win-shortcut", "--win-dir-chooser")
}

$out = & $jpackageExe `
  --type $Type `
  --name $Name `
  --app-version $Version `
  --input (Join-Path $PSScriptRoot "dist-input") `
  --main-jar (Split-Path $jar -Leaf) `
  --main-class $mainClass `
  --add-modules "java.se,jdk.unsupported,jdk.charsets" `
  --jlink-options "--strip-debug --no-header-files --no-man-pages" `
  --dest (Join-Path $PSScriptRoot "dist") `
  --resource-dir (Join-Path $PSScriptRoot "packaging\windows\resources") `
  $winCodepageArgs `
  $(if (Test-Path $icon) { @("--icon", $icon) } else { @() }) `
  --java-options "-Dfile.encoding=UTF-8" `
  --java-options "-Dbili.ffmpeg=ffmpeg.exe" `
  $windowsInstallerArgs

if ($LASTEXITCODE -ne 0) {
  Fail "jpackage failed (exit code: $LASTEXITCODE)."
}

Write-Host "Done. Check dist/." -ForegroundColor Green

