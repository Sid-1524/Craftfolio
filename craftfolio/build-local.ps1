$ErrorActionPreference = 'Stop'
$workspace = Split-Path -Parent $PSScriptRoot
$tools = Join-Path $workspace '.tools'
$jdk = Get-ChildItem -LiteralPath $tools -Directory -Filter 'jdk-17*' | Select-Object -First 1
if (-not $jdk) { throw 'Install JDK 17 or adjust this script.' }
$env:JAVA_HOME = $jdk.FullName
$env:ANDROID_HOME = Join-Path $tools 'android-sdk'
$env:ANDROID_NDK_HOME = Join-Path $env:ANDROID_HOME 'ndk\29.0.14206865'
$env:RUSTUP_TOOLCHAIN = '1.99.0-x86_64-pc-windows-gnu'
$env:CARGO_NET_GIT_FETCH_WITH_CLI = 'true'
$env:Path = "$($jdk.FullName)\bin;$(Join-Path $env:ANDROID_HOME 'cmake\3.22.1\bin');$(Join-Path $tools 'mingw64\bin');$env:USERPROFILE\.cargo\bin;$env:Path"
$gradle = Join-Path $tools 'gradle-9.5.1\bin\gradle.bat'
Push-Location (Join-Path $PSScriptRoot 'android')
try {
    & $gradle assembleDebug @args
    if ($LASTEXITCODE -ne 0) { throw "Gradle exited with code $LASTEXITCODE" }
} finally { Pop-Location }
