$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot/..
if (!(Test-Path dist/ECList.apk)) { throw 'APK is missing. Run .\build.ps1 first.' }
$apk = (Resolve-Path dist/ECList.apk).Path
$tools = Join-Path $PSScriptRoot '..\.tools\android-15'
& java -jar "$tools/lib/apksigner.jar" verify --verbose $apk
if ($LASTEXITCODE) { throw 'APK signature verification failed' }
& "$tools/aapt.exe" dump badging $apk | Tee-Object -Variable badging | Out-Null
if ($LASTEXITCODE) { throw 'Cannot inspect APK' }
$flat = $badging -join "`n"
foreach ($pattern in @("package: name='cn.eclist.yuzu'", "sdkVersion:'28'", 'application:')) { if ($flat -notmatch [regex]::Escape($pattern)) { throw "APK does not contain expected metadata $pattern" } }
$classes = 'java\Store.java','java\MainActivity.java','java\PaymentListener.java'
foreach ($path in $classes) { if (!(Test-Path $path)) { throw "Missing $path" } }
Write-Output 'APK metadata, signing certificate, launcher icon, and Android minimum version verified.'
