$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Set-Location $ProjectRoot

if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
}

$mvn = if (Get-Command mvn -ErrorAction SilentlyContinue) {
    "mvn"
} else {
    "C:\Users\ELCOT\.gemini\antigravity\scratch\.tools\apache-maven-3.9.9\bin\mvn.cmd"
}

& $mvn javafx:run
