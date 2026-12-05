# Builds AdRaid.apk without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Needs: JDK 17, Node.js, Android SDK (build-tools 35.0.0 + platform android-35).
$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { 'C:\Android\sdk' }
$bt = Join-Path $sdk 'build-tools\35.0.0'
$androidJar = Join-Path $sdk 'platforms\android-35\android.jar'
$app = Join-Path $here 'app'
$build = Join-Path $here 'build'
$out = Join-Path $here 'AdRaid.apk'
$ks = Join-Path $here 'adraid.keystore'

function Run($exe, [string[]]$argv) {
  & $exe @argv
  if ($LASTEXITCODE -ne 0) { throw "$exe failed ($LASTEXITCODE)" }
}

Write-Host '1/7 shared lists + icons'
Run node @((Join-Path $here '..\tools\build.js'))

if (Test-Path $build) { Remove-Item -Recurse -Force $build }
New-Item -ItemType Directory -Force "$build\gen", "$build\classes", "$build\dex" | Out-Null

Write-Host '2/7 compile resources'
Run "$bt\aapt2.exe" @('compile', '--dir', "$app\res", '-o', "$build\res.zip")

Write-Host '3/7 link resources'
Run "$bt\aapt2.exe" @('link', '-o', "$build\base.apk", '-I', $androidJar,
  '--manifest', "$app\AndroidManifest.xml", '-A', "$app\assets", '--java', "$build\gen",
  '--min-sdk-version', '24', '--target-sdk-version', '35',
  '--version-code', '4', '--version-name', '1.3', "$build\res.zip")

Write-Host '4/7 javac'
$sources = @(Get-ChildItem -Recurse "$app\src", "$build\gen" -Filter *.java | ForEach-Object FullName)
Run javac (@('-nowarn', '-Xlint:-options', '-source', '8', '-target', '8', '-encoding', 'UTF-8',
  '-bootclasspath', "$androidJar;$bt\core-lambda-stubs.jar", '-d', "$build\classes") + $sources)

Write-Host '5/7 d8'
$classes = @(Get-ChildItem -Recurse "$build\classes" -Filter *.class | ForEach-Object FullName)
Run "$bt\d8.bat" (@('--release', '--lib', $androidJar, '--min-api', '24', '--output', "$build\dex") + $classes)

Write-Host '6/7 package + align'
Copy-Item "$build\base.apk" "$build\unsigned.apk"
Push-Location "$build\dex"
try { Run "$bt\aapt.exe" @('add', "$build\unsigned.apk", 'classes.dex') | Out-Null } finally { Pop-Location }
Run "$bt\zipalign.exe" @('-p', '-f', '4', "$build\unsigned.apk", "$build\aligned.apk")

Write-Host '7/7 sign'
if (-not (Test-Path $ks)) {
  Run keytool @('-genkeypair', '-keystore', $ks, '-storepass', 'adraid', '-keypass', 'adraid', '-alias', 'adraid',
    '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=AdRaid')
}
Run "$bt\apksigner.bat" @('sign', '--ks', $ks, '--ks-pass', 'pass:adraid', '--ks-key-alias', 'adraid', '--out', $out, "$build\aligned.apk")
Run "$bt\apksigner.bat" @('verify', $out)
Write-Host "Done: $out ($([math]::Round((Get-Item $out).Length / 1KB)) KB)"
