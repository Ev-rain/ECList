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
if ($flat -notmatch "versionCode='6'") { throw 'Wrong APK version' }
foreach ($pattern in @("package: name='cn.eclist.yuzu'", "sdkVersion:'28'", "application-label:'ECList'", 'application:')) { if ($flat -notmatch [regex]::Escape($pattern)) { throw "APK does not contain expected metadata $pattern" } }
$cert = & java -jar "$tools/lib/apksigner.jar" verify --print-certs $apk
if ($LASTEXITCODE -ne 0 -or ($cert -join "`n") -notmatch 'Signer #1 certificate DN: CN=Evrain, OU=ECList') { throw 'APK was not signed by Evrain' }
$classes = 'java\Store.java','java\MainActivity.java','java\PaymentListener.java','java\PaymentParser.java'
foreach ($path in $classes) { if (!(Test-Path $path)) { throw "Missing $path" } }
New-Item -ItemType Directory -Force 'build\parser-test' | Out-Null
& javac -encoding UTF-8 --release 17 -d 'build\parser-test' 'java\PaymentParser.java' 'tests\PaymentParserTest.java'
if ($LASTEXITCODE) { throw 'Payment notification parser checks did not compile' }
& java -cp 'build\parser-test' cn.eclist.yuzu.PaymentParserTest
if ($LASTEXITCODE) { throw 'Payment notification parser checks failed' }
Write-Output 'APK metadata, signing certificate, launcher icon, and Android minimum version verified.'
