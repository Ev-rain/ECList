$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
function Invoke-Checked($exe, [string[]]$arguments) {
  & $exe @arguments
  if ($LASTEXITCODE -ne 0) { throw "$exe failed ($LASTEXITCODE)" }
}
New-Item -Force -ItemType Directory .tools,build,dist | Out-Null
function Get-AndroidTool($name,$sha1,$target) {
  if (!(Test-Path $target)) {
    $file = ".tools/$name"
    Invoke-Checked curl.exe @('-fsSL','--retry','3','-o',$file,"https://dl.google.com/android/repository/$name")
    if ((Get-FileHash $file -Algorithm SHA1).Hash -ne $sha1) { throw 'Invalid Android tools archive' }
    Invoke-Checked tar.exe @('-xf',$file,'-C','.tools')
  }
}
Get-AndroidTool build-tools_r35_windows.zip af059bb67cf7786f45ee0db85e2d24985df1b4b6 .tools/android-15/aapt2.exe
Get-AndroidTool platform-35_r02.zip 0bb560a90a7a2cbd0dd8348224d518b638fe7949 .tools/android-35/android.jar
$bt = '.tools/android-15'
$sdk = '.tools/android-35/android.jar'
$out = 'build/' + [Guid]::NewGuid().ToString('N')
New-Item -ItemType Directory "$out/classes" -Force | Out-Null
Invoke-Checked "$bt/aapt2.exe" @('compile','--dir','res','-o',"$out/res.zip")
Invoke-Checked "$bt/aapt2.exe" @('link','-o',"$out/app.apk",'-I',$sdk,'--manifest','AndroidManifest.xml','-A','app',"$out/res.zip")
$javaFiles = Get-ChildItem java/*.java | ForEach-Object { $_.FullName }
Invoke-Checked javac (@('-encoding','UTF-8','--release','17','-cp',"$sdk;$bt/core-lambda-stubs.jar",'-d',"$out/classes") + $javaFiles)
Invoke-Checked jar @('cf',"$out/classes.jar",'-C',"$out/classes",'.')
Invoke-Checked java @('-cp',"$bt/lib/d8.jar",'com.android.tools.r8.D8','--release','--min-api','28','--lib',$sdk,'--output',$out,"$out/classes.jar")
Invoke-Checked jar @('u0f',"$out/app.apk",'-C',$out,'classes.dex')
Invoke-Checked "$bt/zipalign.exe" @('-f','4',"$out/app.apk","$out/aligned.apk")
$folder = Join-Path $HOME '.android/eclist'
New-Item -ItemType Directory $folder -Force | Out-Null
$key = "$folder/release.p12"
$pass = "$folder/release.pass"
if (!(Test-Path $key)) {
  [IO.File]::WriteAllText($pass,[Guid]::NewGuid().ToString('N'))
  Invoke-Checked keytool @('-genkeypair','-alias','yuzu','-keystore',$key,'-storetype','PKCS12','-storepass:file',$pass,'-keyalg','RSA','-keysize','3072','-validity','12000','-dname','CN=Evrain, OU=ECList')
}
Invoke-Checked java @('-jar',"$bt/lib/apksigner.jar",'sign','--ks',$key,'--ks-pass',"file:$pass",'--v4-signing-enabled','false','--out','dist/ECList.apk',"$out/aligned.apk")
Invoke-Checked java @('-jar',"$bt/lib/apksigner.jar",'verify','--verbose','dist/ECList.apk')
Get-FileHash dist/ECList.apk
