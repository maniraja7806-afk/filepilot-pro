$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Set-Location $ProjectRoot

if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
}
$jpackage = Join-Path $env:JAVA_HOME "bin\jpackage.exe"

$mvn = if (Get-Command mvn -ErrorAction SilentlyContinue) {
    "mvn"
} else {
    "C:\Users\ELCOT\.gemini\antigravity\scratch\.tools\apache-maven-3.9.9\bin\mvn.cmd"
}

$mvnArgs = @("clean", "test", "package")
if (Test-Path "C:\Users\ELCOT\.gemini\antigravity\scratch\.m2") {
    $mvnArgs = @("-Dmaven.repo.local=C:\Users\ELCOT\.gemini\antigravity\scratch\.m2", "-o") + $mvnArgs
}

Write-Host "[1/4] Building Maven package and copying runtime dependencies..."
& $mvn @mvnArgs
if ($LASTEXITCODE -ne 0) { throw "Maven build failed." }

$inputDir = Join-Path $ProjectRoot "target\jpackage-input"
$distDir = Join-Path $ProjectRoot "target\dist"
if (Test-Path $inputDir) { Remove-Item -Recurse -Force $inputDir }
if (Test-Path $distDir) { Remove-Item -Recurse -Force $distDir }
New-Item -ItemType Directory -Force -Path $inputDir | Out-Null
New-Item -ItemType Directory -Force -Path $distDir | Out-Null

Copy-Item (Join-Path $ProjectRoot "target\filepilot-pro-1.0.0.jar") $inputDir
Copy-Item (Join-Path $ProjectRoot "target\libs\*") $inputDir

# Ensure portable WiX 3.14 is on PATH if present in scratch tools
$portableWix = "C:\Users\ELCOT\.gemini\antigravity\scratch\.tools\wix314"
if (Test-Path $portableWix) {
    $env:PATH = "$portableWix;$env:PATH"
}

$iconPath = Join-Path $ProjectRoot "src\main\resources\icons\filepilot.ico"

Write-Host "[2/4] Building portable Windows app-image with jpackage..."
& $jpackage `
    --type app-image `
    --name "FilePilotPro" `
    --app-version "1.0.0" `
    --vendor "FilePilot Pro" `
    --description "Advanced Dual-Pane Windows File Manager" `
    --input $inputDir `
    --main-jar "filepilot-pro-1.0.0.jar" `
    --main-class "com.filepilot.AppLauncher" `
    --icon $iconPath `
    --dest $distDir `
    --java-options "-Xmx1024m" `
    --java-options "-Dfile.encoding=UTF-8"
if ($LASTEXITCODE -ne 0) { throw "jpackage app-image creation failed." }

Write-Host "[3/4] Building Windows EXE installer with jpackage..."
& $jpackage `
    --type exe `
    --name "FilePilotPro" `
    --app-version "1.0.0" `
    --vendor "FilePilot Pro" `
    --description "Advanced Dual-Pane Windows File Manager" `
    --input $inputDir `
    --main-jar "filepilot-pro-1.0.0.jar" `
    --main-class "com.filepilot.AppLauncher" `
    --icon $iconPath `
    --dest $distDir `
    --win-dir-chooser `
    --win-menu `
    --win-shortcut `
    --win-per-user-install `
    --java-options "-Xmx1024m" `
    --java-options "-Dfile.encoding=UTF-8"
if ($LASTEXITCODE -ne 0) {
    Write-Warning "jpackage --type exe exited with code $LASTEXITCODE (WiX Toolset 3.x required for .exe/.msi). Portable app-image is available at $distDir\FilePilotPro."
    exit $LASTEXITCODE
}

Write-Host "[4/4] Packaging complete! Output artifacts in $distDir"
Get-ChildItem $distDir
