# Nexus 手机版 APK 构建脚本（aapt2 + javac + d8 + zipalign + apksigner，无需 Gradle）
# 用法: powershell -NoProfile -ExecutionPolicy Bypass -File build-apk.ps1
#
# 版本策略：dist\version.json 记录下一次要用的 versionCode / versionName。
#   - 构建时读取该文件；不存在则回落到 AndroidManifest.xml 里的值。
#   - 构建成功后自动 +1 写回，所以「再跑一次」永远是可覆盖安装的新版本。
# 签名策略：dist\nexus.keystore 只生成一次，之后一直复用，保证覆盖安装不会因签名不同失败。

param([string]$SdkRoot, [string]$SigningKeyStore)
$ErrorActionPreference = 'Stop'
$root     = Split-Path -Parent $MyInvocation.MyCommand.Path
$sdk      = if ($SdkRoot) { (Resolve-Path -LiteralPath $SdkRoot).Path } else { Join-Path $root '_sdk' }
$bt       = Join-Path $sdk 'buildtools\android-14'
$aapt2    = Join-Path $bt 'aapt2.exe'
$zipalign = Join-Path $bt 'zipalign.exe'
$apksigner= Join-Path $bt 'apksigner.bat'
$d8       = Join-Path $bt 'd8.bat'
$androidJar = Join-Path $sdk 'platform\android-34\android.jar'

$androidSrc = Join-Path $root 'android'
$appDir     = Join-Path $root 'app'
$libsDir    = Join-Path $root 'libs'
$zxingJar   = Join-Path $libsDir 'zxing-core-3.4.1.jar'
$dist       = Join-Path $root 'dist'
$work       = Join-Path $dist 'apk-work'
$assetsDir  = Join-Path $work 'assets'
$outApk     = Join-Path $dist 'Nexus.apk'
$manifest   = Join-Path $androidSrc 'AndroidManifest.xml'

$javaHome = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'E:\JDK' }
$javac    = Join-Path $javaHome 'bin\javac.exe'
$keytool  = Join-Path $javaHome 'bin\keytool.exe'
$jarTool  = Join-Path $javaHome 'bin\jar.exe'
$java     = Join-Path $javaHome 'bin\java.exe'
# build-tools 34 自带 d8(R8 8.2.2-dev) 处理含匿名内部类的 class 会内部崩溃，
# 这里固定用 build-tools 35 的 lib/d8.jar 直接调用。
$d8jar    = Join-Path $sdk 'bt35\lib\d8.jar'

foreach ($f in @($aapt2, $zipalign, $apksigner, $androidJar, $javac, $keytool, $jarTool, $java, $d8jar, $zxingJar, $manifest)) {
    if (-not (Test-Path $f)) { throw "missing prerequisite: $f" }
}

# ---------- 版本号 ----------
$mx = Get-Content $manifest -Raw
$versionCode = [int]([regex]::Match($mx, 'android:versionCode="(\d+)"').Groups[1].Value)
$versionName = [regex]::Match($mx, 'android:versionName="([^"]+)"').Groups[1].Value
$versionFile = Join-Path $dist 'version.json'
if (Test-Path $versionFile) {
    $v = Get-Content $versionFile -Raw | ConvertFrom-Json
    $versionCode = [int]$v.versionCode
    $versionName = [string]$v.versionName
}
# 把版本号写回 manifest：aapt2 link 的 --version-code 不会覆盖 manifest 里已有的值
$mfText = [System.IO.File]::ReadAllText($manifest)
$mfText = [regex]::Replace($mfText, 'android:versionCode="\d+"', ('android:versionCode="{0}"' -f $versionCode))
$mfText = [regex]::Replace($mfText, 'android:versionName="[^"]+"', ('android:versionName="{0}"' -f $versionName))
[System.IO.File]::WriteAllText($manifest, $mfText, (New-Object System.Text.UTF8Encoding($false)))
if ($false) {
}
Write-Host ("==> version {0} (code {1})" -f $versionName, $versionCode) -ForegroundColor Cyan

Write-Host "==> clean" -ForegroundColor Cyan
if (Test-Path -LiteralPath $work) {
    $target = Get-Item -LiteralPath $work -Force
    if ($target.FullName -ne [IO.Path]::GetFullPath((Join-Path $root 'dist\apk-work')) -or
        ($target.Attributes -band [IO.FileAttributes]::ReparsePoint) -or
        ($target.Parent.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Unsafe build path' }
    Remove-Item -LiteralPath $target.FullName -Recurse -Force
}
foreach ($d in @('classes', 'dex', 'gen')) { New-Item -ItemType Directory -Force -Path (Join-Path $work $d) | Out-Null }
New-Item -ItemType Directory -Force -Path $dist | Out-Null

Write-Host "==> sync web assets" -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path $assetsDir | Out-Null
Get-ChildItem -File -Path $appDir | Where-Object { $_.Name -notlike 'icon-adaptive-*' } | Copy-Item -Destination $assetsDir -Force
$assetIndex = Join-Path $assetsDir 'index.html'
if (Test-Path $assetIndex) {
    $html = [System.IO.File]::ReadAllText($assetIndex)
    $html = [regex]::Replace($html, '版本 [0-9]+(\.[0-9]+)+', ('版本 ' + $versionName))
    [System.IO.File]::WriteAllText($assetIndex, $html, (New-Object System.Text.UTF8Encoding($false)))
}

Write-Host "==> mipmap icons" -ForegroundColor Cyan
$icoSrc = $appDir
$legacyMap   = @{ 'mdpi' = 48;  'hdpi' = 72;  'xhdpi' = 96;  'xxhdpi' = 144; 'xxxhdpi' = 192 }
$adaptiveMap = @{ 'mdpi' = 108; 'hdpi' = 162; 'xhdpi' = 216; 'xxhdpi' = 324; 'xxxhdpi' = 432 }
foreach ($k in $legacyMap.Keys) {
    $dir = Join-Path $androidSrc ("res\mipmap-$k")
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    Copy-Item (Join-Path $icoSrc ("icon-{0}.png" -f $legacyMap[$k]))  (Join-Path $dir 'ic_launcher.png') -Force
    Copy-Item (Join-Path $icoSrc ("icon-adaptive-{0}.png" -f $adaptiveMap[$k])) (Join-Path $dir 'ic_launcher_foreground.png') -Force
}

Write-Host "==> aapt2 compile" -ForegroundColor Cyan
& $aapt2 compile --dir (Join-Path $androidSrc 'res') -o (Join-Path $work 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host "==> aapt2 link" -ForegroundColor Cyan
$baseApk = Join-Path $work 'base.apk'
& $aapt2 link `
    -o $baseApk `
    -I $androidJar `
    --manifest $manifest `
    -R (Join-Path $work 'res.zip') `
    --auto-add-overlay `
    --java (Join-Path $work 'gen') `
    -A $assetsDir `
    --min-sdk-version 21 `
    --target-sdk-version 34 `
    --version-code $versionCode `
    --version-name $versionName `
    --no-version-vectors
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host "==> javac" -ForegroundColor Cyan
$sources = @(Get-ChildItem -Recurse -Filter *.java -Path (Join-Path $androidSrc 'src') | ForEach-Object { $_.FullName })
$sources += @(Get-ChildItem -Recurse -Filter R.java -Path (Join-Path $work 'gen') | ForEach-Object { $_.FullName })
& $javac -source 8 -target 8 -nowarn -encoding UTF-8 -classpath "$androidJar;$zxingJar" -d (Join-Path $work 'classes') @sources
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host "==> package classes" -ForegroundColor Cyan
$appJar = Join-Path $work 'app.jar'
& $jarTool cMf $appJar -C (Join-Path $work 'classes') .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }

Write-Host "==> d8 (dex + zxing)" -ForegroundColor Cyan
& $java -cp $d8jar com.android.tools.r8.D8 --lib $androidJar --min-api 21 --output (Join-Path $work 'dex') $appJar $zxingJar
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Host "==> pack classes.dex" -ForegroundColor Cyan
Add-Type -AssemblyName System.IO.Compression.FileSystem
$dexPath = Join-Path $work 'dex\classes.dex'
$zip = [System.IO.Compression.ZipFile]::Open($baseApk, 'Update')
try {
    $existing = $zip.GetEntry('classes.dex')
    if ($existing) { $existing.Delete() }
    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
        $zip, $dexPath, 'classes.dex', [System.IO.Compression.CompressionLevel]::Optimal)
} finally { $zip.Dispose() }

Write-Host "==> zipalign" -ForegroundColor Cyan
$alignedApk = Join-Path $work 'aligned.apk'
& $zipalign -f -p 4 $baseApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Host "==> sign (reuse keystore)" -ForegroundColor Cyan
$ks = if ($SigningKeyStore) { (Resolve-Path -LiteralPath $SigningKeyStore).Path } else { Join-Path $dist 'nexus.keystore' }
if (-not (Test-Path $ks)) {
    & $keytool -genkeypair -keystore $ks -storepass android -keypass android `
        -alias nexus -keyalg RSA -keysize 2048 -validity 10000 `
        -dname 'CN=Nexus, OU=Mobile, O=Nexus, L=Beijing, S=Beijing, C=CN'
    if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }
} else {
    Write-Host "    existing keystore kept: $ks" -ForegroundColor DarkGray
}
& $apksigner sign --ks $ks --ks-pass pass:android --key-pass pass:android --ks-key-alias nexus `
    --v1-signing-enabled true --v2-signing-enabled true `
    --out $outApk $alignedApk
if ($LASTEXITCODE -ne 0) { throw 'apksigner sign failed' }

Write-Host "==> verify" -ForegroundColor Cyan
& $apksigner verify --print-certs $outApk
if ($LASTEXITCODE -ne 0) { throw 'apksigner verify failed' }
& $aapt2 dump badging $outApk | Select-String -Pattern 'package:|application-label|sdkVersion|launchable-activity'

# ---------- 写回下一个版本号 ----------
$parts = $versionName.Split('.')
if ($parts.Length -ge 2) {
    $nextName = ($parts[0..($parts.Length - 2)] -join '.') + '.' + ([int]$parts[-1] + 1)
} else {
    $nextName = $versionName + '.1'
}
$nextCode = $versionCode + 1
$json = "{`n  `"versionCode`": $nextCode,`n  `"versionName`": `"$nextName`"`n}`n"
[System.IO.File]::WriteAllText($versionFile, $json, (New-Object System.Text.UTF8Encoding($false)))

$size = [math]::Round((Get-Item $outApk).Length / 1KB, 1)
Write-Host ""
Write-Host "OK -> $outApk ($size KB)  [$versionName / code $versionCode]" -ForegroundColor Green
Write-Host "next build will be $nextName / code $nextCode (dist\version.json)" -ForegroundColor DarkGray
Write-Host "覆盖安装：同一个 dist\nexus.keystore 签名 + 更大的 versionCode，手机直接点新 APK 即可升级，无需卸载。" -ForegroundColor DarkGray
