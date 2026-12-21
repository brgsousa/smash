# S.M.A.S.H. - build manual no Windows, sem Gradle.
# Requer: JDK 17+ e Android SDK (build-tools 34.0.0 + platform android-34).
# Uso no PowerShell: .\build.ps1   (ou Ctrl+Shift+B no VS Code)
# Saida: smash.apk e smash-v1.6.apk na raiz do projeto.
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$Sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$BT = "$Sdk\build-tools\34.0.0"
$Plat = "$Sdk\platforms\android-34\android.jar"
if (!(Test-Path "$BT\aapt2.exe") -or !(Test-Path $Plat)) {
    Write-Host "Android SDK nao encontrado em $Sdk"
    Write-Host "Instale pelo Android Studio (SDK Manager: build-tools 34.0.0 e Android 14/API 34)"
    Write-Host "ou defina a variavel ANDROID_HOME apontando para o SDK."
    exit 1
}
$JavaBin = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\" } else { '' }

foreach ($tool in @("${JavaBin}java", "${JavaBin}javac", "${JavaBin}jar", "${JavaBin}keytool",
                    "$BT\d8.bat", "$BT\zipalign.exe", "$BT\apksigner.bat")) {
    Get-Command $tool -ErrorAction Stop | Out-Null
}
if (Test-Path build\manual) { Remove-Item -Recurse -Force -LiteralPath build\manual }
New-Item -ItemType Directory -Force build\manual\gen, build\manual\classes, build\manual\dex | Out-Null

& "$BT\aapt2.exe" compile --dir app\src\main\res -o build\manual\compiled.zip
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$BT\aapt2.exe" link -o build\manual\app-unsigned.apk -I $Plat `
    --manifest app\src\main\AndroidManifest.xml build\manual\compiled.zip `
    --auto-add-overlay --java build\manual\gen `
    --version-code 7 --version-name 1.6 --min-sdk-version 24 --target-sdk-version 34
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& "${JavaBin}javac" -encoding UTF-8 --release 11 -cp $Plat -d build\manual\classes `
    build\manual\gen\com\bruno\smash\R.java `
    (Get-ChildItem app\src\main\java\com\bruno\smash\*.java).FullName
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$Classes = (Get-ChildItem -Recurse build\manual\classes -Filter *.class).FullName
& "$BT\d8.bat" --lib $Plat --output build\manual\dex $Classes
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Copy-Item build\manual\app-unsigned.apk build\manual\app.apk
& "${JavaBin}jar" uf build\manual\app.apk -C build\manual\dex classes.dex
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$BT\zipalign.exe" -f 4 build\manual\app.apk build\manual\app-aligned.apk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$Keystore = "$env:USERPROFILE\.android\debug.keystore"
if (-not (Test-Path $Keystore)) {
    New-Item -ItemType Directory -Force "$env:USERPROFILE\.android" | Out-Null
    & "${JavaBin}keytool" -genkeypair -keystore $Keystore -alias androiddebugkey `
        -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android `
        -dname "CN=Android Debug,O=Android,C=US"
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
& "$BT\apksigner.bat" sign --ks $Keystore --ks-pass pass:android `
    --key-pass pass:android --out build\manual\app-signed.apk build\manual\app-aligned.apk
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& "$BT\apksigner.bat" verify build\manual\app-signed.apk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Copy-Item build\manual\app-signed.apk smash.apk
Copy-Item build\manual\app-signed.apk smash-v1.6.apk
Write-Host "OK: smash.apk gerado e assinatura verificada."
