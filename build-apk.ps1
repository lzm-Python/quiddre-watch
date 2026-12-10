# Quiddre Watch 编译脚本（不依赖 Gradle）
# 链路：aapt2 编译资源 -> aapt2 链接 -> javac -> d8 -> 塞入 classes.dex -> zipalign -> apksigner

$ErrorActionPreference = 'Stop'

$Root   = $PSScriptRoot
$SDK    = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { 'C:\android-sdk' }
$BT     = Join-Path $SDK 'build-tools\34.0.0'
$JAR    = Join-Path $SDK 'platforms\android-34\android.jar'
$JDK    = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\tools\jdk\jdk-17.0.21.1+2' }
$Build  = Join-Path $Root 'build'
$OutDir = Join-Path $Root 'dist'
$ApkName   = 'QuiddreWatch-1.2.0'

foreach ($p in @($BT, $JAR, (Join-Path $JDK 'bin\javac.exe'))) {
    if (-not (Test-Path $p)) { throw "缺少依赖: $p" }
}

Write-Host '>> 清理'
if (Test-Path $Build)  { Remove-Item $Build -Recurse -Force }
if (-not (Test-Path $OutDir)) { New-Item -ItemType Directory -Path $OutDir | Out-Null }
New-Item -ItemType Directory -Path $Build, "$Build\gen", "$Build\classes", "$Build\dex" -Force | Out-Null

$App = Join-Path $Root 'app\src\main'

Write-Host '>> aapt2 compile 资源'
& "$BT\aapt2.exe" compile --dir "$App\res" -o "$Build\res.zip"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile 失败' }

Write-Host '>> aapt2 link 生成基础 APK'
& "$BT\aapt2.exe" link `
    -o "$Build\base.apk" `
    -I $JAR `
    --manifest "$App\AndroidManifest.xml" `
    -R "$Build\res.zip" `
    --java "$Build\gen" `
    --min-sdk-version 23 `
    --target-sdk-version 34 `
    --version-code 3 `
    --version-name 1.2.0 `
    --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link 失败' }

Write-Host '>> javac 编译 Java'
$srcs = @()
$srcs += (Get-ChildItem "$Build\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$srcs += (Get-ChildItem "$App\java" -Recurse -Filter *.java | ForEach-Object { $_.FullName })

& "$JDK\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 -nowarn `
    -bootclasspath $JAR -d "$Build\classes" $srcs
if ($LASTEXITCODE -ne 0) { throw 'javac 失败' }

Write-Host '>> d8 生成 dex'
$classes = Get-ChildItem "$Build\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName }
& "$BT\d8.bat" --release --min-api 23 --lib $JAR --output "$Build\dex" $classes
if ($LASTEXITCODE -ne 0) { throw 'd8 失败' }

Write-Host '>> 打包 classes.dex 与 assets（统一用 / 分隔，避免 Windows 下反斜杠导致 WebView 找不到文件）'
Copy-Item "$Build\base.apk" "$Build\unsigned.apk" -Force
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$Build\unsigned.apk", 'Update')
try {
    $assetsRoot = (Resolve-Path "$App\assets").Path
    Get-ChildItem $assetsRoot -Recurse -File | ForEach-Object {
        $rel = $_.FullName.Substring($assetsRoot.Length).TrimStart('\', '/').Replace('\', '/')
        $entryName = 'assets/' + $rel
        $old = $zip.GetEntry($entryName)
        if ($old) { $old.Delete() }
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $_.FullName, $entryName) | Out-Null
    }

    $dex = "$Build\dex\classes.dex"
    $entry = $zip.GetEntry('classes.dex')
    if ($entry) { $entry.Delete() }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $dex, 'classes.dex') | Out-Null
} finally { $zip.Dispose() }

Write-Host '>> zipalign'
& "$BT\zipalign.exe" -f -p 4 "$Build\unsigned.apk" "$Build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'zipalign 失败' }

Write-Host '>> 签名'
$ks = Join-Path $Root 'debug.keystore'
if (-not (Test-Path $ks)) {
    & "$JDK\bin\keytool.exe" -genkeypair -v -keystore $ks -storepass android -keypass android `
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=Android Debug,O=Android,C=US" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'keytool 失败' }
}
& "$BT\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android `
    --v1-signing-enabled true --v2-signing-enabled true `
    --out "$OutDir\$ApkName.apk" "$Build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'apksigner 失败' }

Write-Host '>> 完成'
Get-Item "$OutDir\$ApkName.apk" | Select-Object FullName, @{n='MB';e={[math]::Round($_.Length/1MB,2)}}


