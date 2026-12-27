param([switch]$TestPanelQr)
$ErrorActionPreference = 'Stop'
function Run($Exe, [string[]]$Arguments) {
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$(Split-Path $Exe -Leaf) failed ($LASTEXITCODE)" }
}

function Get-VerifiedDependency($File, $Url, $Sha256) {
    if ((Test-Path -LiteralPath $File) -and (Get-FileHash -LiteralPath $File -Algorithm SHA256).Hash -eq $Sha256) { return }
    $download = "$File.$([guid]::NewGuid().ToString('N')).download"
    try {
        Run 'curl.exe' @('-fLsS','--max-time','45',$Url,'-o',$download)
        if ((Get-FileHash -LiteralPath $download -Algorithm SHA256).Hash -ne $Sha256) { throw 'ZXing dependency hash mismatch' }
        Move-Item -LiteralPath $download -Destination $File -Force
    } finally {
        if (Test-Path -LiteralPath $download) { Remove-Item -LiteralPath $download }
    }
}

$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$tools = Join-Path $sdk 'build-tools\35.0.0'
$platform = Join-Path $sdk 'platforms\android-34\android.jar'
if (-not (Test-Path $platform) -or -not (Test-Path (Join-Path $tools 'aapt2.exe'))) {
    throw 'Install Android SDK Platform 34 and Build-Tools 35.0.0 first.'
}

$work = Join-Path $PSScriptRoot ('build\' + [guid]::NewGuid().ToString('N'))
$classes = Join-Path $work 'classes'
$tests = Join-Path $work 'tests'
$dex = Join-Path $work 'dex'
$assets = Join-Path $work 'assets'
$dist = Join-Path $PSScriptRoot 'dist'
$originalJavaHome = $env:JAVA_HOME
try {
    foreach ($path in @($classes, $tests, $dex, $assets, $dist)) { New-Item -ItemType Directory -Path $path -Force | Out-Null }
    $cache = Join-Path $env:LOCALAPPDATA 'Temp\opencode'
    New-Item -ItemType Directory -Path $cache -Force | Out-Null
    $zxing = Join-Path $cache 'zxing-core-3.5.3.jar'
    $license = Join-Path $cache 'zxing-license.txt'
    Get-VerifiedDependency $zxing 'https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar' '8D8064C1636FDAEF7189DD9055C7D59950A8940A12F2293956446EC3C109FD82'
    Get-VerifiedDependency $license 'https://raw.githubusercontent.com/zxing/zxing/zxing-3.5.3/LICENSE' '3F62881F0566227A24B12E5A754CC79F39AAA94883038E95C94812E1F50AF42F'
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'assets\workspace.html') -Destination $assets
    Copy-Item -LiteralPath $license -Destination (Join-Path $assets 'ZXing-LICENSE.txt')
    if (-not $env:JAVA_HOME) {
        $homeOutput = (& cmd.exe /d /c 'java -XshowSettings:properties -version 2>&1') -join "`n"
        if ($homeOutput -notmatch '(?m)^\s*java\.home\s*=\s*([^\r\n]+)') { throw 'Install a JDK and set JAVA_HOME.' }
        $env:JAVA_HOME = $Matches[1].Trim()
    }
    $javac = Join-Path $env:JAVA_HOME 'bin\javac.exe'
    $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
    $keystore = Join-Path $env:USERPROFILE '.android\debug.keystore'
    if (-not (Test-Path $keystore)) {
        New-Item -ItemType Directory -Path (Split-Path $keystore -Parent) -Force | Out-Null
        Run (Join-Path $env:JAVA_HOME 'bin\keytool.exe') @('-genkeypair','-keystore',$keystore,'-storepass','android','-alias','androiddebugkey','-keypass','android','-dname','CN=Android Debug,O=Android,C=US','-keyalg','RSA','-keysize','2048','-validity','10000')
    }

    $compiledRes = Join-Path $work 'compiled-res.zip'
    $unaligned = Join-Path $work 'unaligned.apk'
    $aligned = Join-Path $work 'aligned.apk'
    $signed = Join-Path $work 'signed.apk'
    $apk = Join-Path $dist 'OpenCode-Mobile-Lite.apk'
    $sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Filter '*.java' -Recurse | ForEach-Object FullName)

    Run $javac @('--release','8','-d',$tests,(Join-Path $PSScriptRoot 'src\local\opencode\mobilelite\Links.java'),(Join-Path $PSScriptRoot 'tests\LinksTest.java'))
    Run $java @('-cp',$tests,'local.opencode.mobilelite.LinksTest')
    Run $javac @('--release','8','-classpath',$zxing,'-d',$tests,(Join-Path $PSScriptRoot 'src\local\opencode\mobilelite\PairQr.java'),(Join-Path $PSScriptRoot 'tests\PairQrTest.java'))
    Run $java @('-cp',"$tests;$zxing",'local.opencode.mobilelite.PairQrTest')
    if ($TestPanelQr) {
        $encoder = Join-Path (Split-Path $PSScriptRoot -Parent) 'OpenCode Phone Panel\stream-meter\pair-qr.mjs'
        'https://0123456789abcdef.identity.opentunnel.xyz/auth/connect/test-code_123' |
            & node.exe $encoder | & $java -cp "$tests;$zxing" local.opencode.mobilelite.PairQrTest panel
        if ($LASTEXITCODE -ne 0) { throw 'Windows-to-Android QR interoperability test failed' }
    }
    Run (Join-Path $tools 'aapt2.exe') @('compile','--dir',(Join-Path $PSScriptRoot 'res'),'-o',$compiledRes)
    Run (Join-Path $tools 'aapt2.exe') @('link','-I',$platform,'--manifest',(Join-Path $PSScriptRoot 'AndroidManifest.xml'),'-A',$assets,'-o',$unaligned,$compiledRes)
    Run $javac (@('--release','8','-encoding','UTF-8','-classpath',"$platform;$zxing",'-d',$classes) + $sources)
    $classJar = Join-Path $work 'classes.jar'
    Run (Join-Path $env:JAVA_HOME 'bin\jar.exe') @('cf',$classJar,'-C',$classes,'.')
    Run (Join-Path $tools 'd8.bat') @('--min-api','23','--lib',$platform,'--output',$dex,$classJar,$zxing)
    # jar's update mode inserts classes.dex at the APK archive root.
    Run (Join-Path $env:JAVA_HOME 'bin\jar.exe') @('uf',$unaligned,'-C',$dex,'classes.dex')
    Run (Join-Path $tools 'zipalign.exe') @('-f','4',$unaligned,$aligned)
    Run (Join-Path $tools 'apksigner.bat') @('sign','--ks',$keystore,'--ks-key-alias','androiddebugkey','--ks-pass','pass:android','--key-pass','pass:android','--out',$signed,$aligned)
    Run (Join-Path $tools 'apksigner.bat') @('verify','--verbose',$signed)
    Copy-Item -LiteralPath $signed -Destination $apk -Force
    Get-FileHash -LiteralPath $apk -Algorithm SHA256
} finally {
    $env:JAVA_HOME = $originalJavaHome
    # Only remove this invocation's private temporary build directory.
    if (Test-Path -LiteralPath $work) { Remove-Item -LiteralPath $work -Recurse -Force }
}
