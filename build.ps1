# Script de Compilação Rápida do AndServer (Android APK)
$ErrorActionPreference = "Stop"

$javaBin = if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    "$env:JAVA_HOME\bin"
} elseif (Test-Path "C:\Program Files\Android Studio\jbr\bin\java.exe") {
    $env:JAVA_HOME = "C:\Program Files\Android Studio\jbr"
    "C:\Program Files\Android Studio\jbr\bin"
} else {
    throw "Java (JDK) não encontrado. Instale o Android Studio ou defina JAVA_HOME."
}
$env:PATH = "$javaBin;" + $env:PATH

$sdkRoot = if ($env:ANDROID_HOME -and (Test-Path $env:ANDROID_HOME)) {
    $env:ANDROID_HOME
} elseif (Test-Path "$env:LOCALAPPDATA\Android\Sdk") {
    "$env:LOCALAPPDATA\Android\Sdk"
} else {
    throw "Android SDK não encontrado em LOCALAPPDATA\Android\Sdk nem em ANDROID_HOME."
}

$buildToolsDir = Get-ChildItem "$sdkRoot\build-tools" | Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
if (-not $buildToolsDir) { throw "Nenhum build-tools encontrado no Android SDK." }

$androidJar = "$sdkRoot\platforms\android-35\android.jar"
if (-not (Test-Path $androidJar)) {
    $androidJar = Get-ChildItem "$sdkRoot\platforms" -Filter "android.jar" -Recurse | Select-Object -First 1 -ExpandProperty FullName
    if (-not $androidJar) { throw "android.jar não encontrado em $sdkRoot\platforms." }
}

$kotlinc = if (Test-Path "C:\Program Files\Android Studio\plugins\Kotlin\kotlinc\bin\kotlinc.bat") {
    "C:\Program Files\Android Studio\plugins\Kotlin\kotlinc\bin\kotlinc.bat"
} else {
    throw "kotlinc não encontrado no Android Studio."
}

$buildDir = "app\build\outputs\apk\debug"
New-Item -ItemType Directory -Force -Path $buildDir | Out-Null
$workDir = "$env:TEMP\andserver_build"
Remove-Item -Recurse -Force $workDir -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path "$workDir\res_compiled" | Out-Null
New-Item -ItemType Directory -Force -Path "$workDir\gen" | Out-Null
New-Item -ItemType Directory -Force -Path "$workDir\classes" | Out-Null
New-Item -ItemType Directory -Force -Path "$workDir\dex" | Out-Null

Write-Host "🔨 [1/6] Compilando recursos com AAPT2..." -ForegroundColor Cyan
& "$buildToolsDir\aapt2.exe" compile --dir app\src\main\res -o "$workDir\res_compiled\res.zip"

Write-Host "📦 [2/6] Vinculando manifesto e gerando R.java..." -ForegroundColor Cyan
& "$buildToolsDir\aapt2.exe" link -I $androidJar --manifest app\src\main\AndroidManifest.xml --java "$workDir\gen" --min-sdk-version 26 --target-sdk-version 35 --version-code 1 --version-name "1.0" -o "$workDir\unaligned.apk" "$workDir\res_compiled\res.zip"

Write-Host "☕ [3/6] Compilando código Kotlin com kotlinc..." -ForegroundColor Cyan
$rJava = Get-ChildItem -Recurse "$workDir\gen" -Filter "R.java" | Select-Object -ExpandProperty FullName
$ktFiles = Get-ChildItem -Path "app\src\main\java\com\andserver\*.kt" | Select-Object -ExpandProperty FullName
& $kotlinc -cp "$androidJar;$workDir\classes" ($ktFiles + $rJava) -d "$workDir\classes"

Write-Host "⚡ [4/6] Otimizando bytecode em DEX com D8..." -ForegroundColor Cyan
$classFiles = Get-ChildItem -Recurse "$workDir\classes" -Filter "*.class" | Select-Object -ExpandProperty FullName
$kotlinStdlib = "C:\Program Files\Android Studio\plugins\Kotlin\kotlinc\lib\kotlin-stdlib.jar"
& "$buildToolsDir\d8.bat" --lib $androidJar --min-api 26 --output "$workDir\dex" ($classFiles + $kotlinStdlib)

Write-Host "📁 [5/6] Empacotando e alinhando APK..." -ForegroundColor Cyan
& "$javaBin\jar.exe" -uf "$workDir\unaligned.apk" -C "$workDir\dex" classes.dex
$alignedApk = "$buildDir\AndServer-debug-aligned.apk"
Remove-Item -Force $alignedApk -ErrorAction SilentlyContinue
& "$buildToolsDir\zipalign.exe" -f -p 4 "$workDir\unaligned.apk" $alignedApk

Write-Host "🔑 [6/6] Assinando APK..." -ForegroundColor Cyan
$debugKs = "$workDir\debug.keystore"
& "$javaBin\keytool.exe" -genkeypair -alias androiddebugkey -keypass android -keystore $debugKs -storepass android -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 -validity 10000
$finalApk = "$buildDir\AndServer-debug.apk"
Copy-Item -Force $alignedApk $finalApk
& "$buildToolsDir\apksigner.bat" sign --ks $debugKs --ks-pass pass:android --key-pass pass:android $finalApk

Remove-Item -Force $alignedApk -ErrorAction SilentlyContinue
Remove-Item -Recurse -Force $workDir -ErrorAction SilentlyContinue

$apkInfo = Get-Item $finalApk
Write-Host ""
Write-Host "✅ APK compilado e assinado com sucesso!" -ForegroundColor Green
Write-Host "📍 Local: $($apkInfo.FullName)" -ForegroundColor White
Write-Host "📊 Tamanho: $([math]::Round($apkInfo.Length / 1MB, 2)) MB ($($apkInfo.Length) bytes)" -ForegroundColor Gray
