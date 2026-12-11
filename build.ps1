param([switch]$KeepBuild, [string]$BuildDirectory = '', [string]$OutputDirectory = '', [switch]$DevelopmentSigning)
$ErrorActionPreference = 'Stop'
$projectDirectory = $PSScriptRoot
$toolDirectory = Join-Path $projectDirectory '.tools'
if ($BuildDirectory -eq '') {
    $BuildDirectory = Join-Path $projectDirectory 'build'
}
if ($OutputDirectory -eq '') {
    $OutputDirectory = Join-Path $projectDirectory 'release'
}
$signingDirectory = Join-Path $projectDirectory 'signing'
if ($DevelopmentSigning) {
    $signingDirectory = Join-Path $BuildDirectory 'development-signing'
}
$javaDirectory = 'C:\Program Files\Java\jdk-17\bin'
$androidJar = Join-Path $toolDirectory 'platform\android-35\android.jar'
$buildTools = Join-Path $toolDirectory 'build-tools\android-15'
foreach ($directory in @($buildDirectory, $outputDirectory, $signingDirectory)) {
    New-Item -ItemType Directory -Path $directory -Force | Out-Null
}
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
$env:PATH = $javaDirectory + ';' + $env:PATH
$manifest = Join-Path $projectDirectory 'AndroidManifest.xml'
$resourcePackageArguments = @()
$apkName = 'FreeHDDownload-1.3.2-android.apk'
if ($DevelopmentSigning) {
    $resourcePackageArguments = @('--rename-manifest-package', 'cn.dousave.app.preview', '--custom-package', 'cn.dousave.app')
    $apkName = 'FreeHDDownload-1.3.2-android-preview.apk'
    $previewManifest = [xml][IO.File]::ReadAllText($manifest)
    [void]$previewManifest.manifest.application.SetAttribute('label', 'http://schemas.android.com/apk/res/android', 'Free HD Download Preview')
    $manifest = Join-Path $buildDirectory 'AndroidManifest.xml'
    $previewManifest.Save($manifest)
}

function Invoke-Checked {
    param([string]$Executable, [string[]]$Arguments)
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw ('Build command failed: ' + $Executable)
    }
}

$resourceZip = Join-Path $buildDirectory 'resources.zip'
$unsigned = Join-Path $buildDirectory 'unsigned.apk'
$generated = Join-Path $buildDirectory 'generated-aapt2'
New-Item -ItemType Directory -Path $generated -Force | Out-Null
$aapt2 = Join-Path $buildTools 'aapt2.exe'
& $aapt2 compile '--dir' (Join-Path $projectDirectory 'res') '-o' $resourceZip
$resourceCompileExit = $LASTEXITCODE
$resourceLinkExit = 1
if ($resourceCompileExit -eq 0) {
    & $aapt2 link '-o' $unsigned '-I' $androidJar '--manifest' $manifest '--java' $generated '-A' (Join-Path $projectDirectory 'assets') @resourcePackageArguments $resourceZip
    $resourceLinkExit = $LASTEXITCODE
}
if ($resourceCompileExit -ne 0 -or $resourceLinkExit -ne 0) {
    Write-Warning 'aapt2 could not start or link resources; retrying with the installed legacy AAPT resource packager.'
    $aapt = Join-Path $buildTools 'aapt.exe'
    if (!(Test-Path -LiteralPath $aapt)) {
        throw 'Both Android resource packagers are unavailable.'
    }
    $unsigned = Join-Path $buildDirectory 'unsigned-legacy.apk'
    $generated = Join-Path $buildDirectory 'generated-legacy'
    New-Item -ItemType Directory -Path $generated -Force | Out-Null
    Invoke-Checked $aapt (@('package', '-f', '-m', '-M', $manifest,
        '-S', (Join-Path $projectDirectory 'res'), '-I', $androidJar, '-A', (Join-Path $projectDirectory 'assets'),
        '-F', $unsigned, '-J', $generated, '--min-sdk-version', '26', '--target-sdk-version', '35',
        '--version-code', '10', '--version-name', '1.3.2') + $resourcePackageArguments)
}
$classes = Join-Path $buildDirectory 'classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$sources = @(Get-ChildItem -LiteralPath (Join-Path $projectDirectory 'src'), $generated -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
Invoke-Checked (Join-Path $javaDirectory 'javac.exe') (@('-encoding', 'UTF-8', '-source', '8', '-target', '8', '-bootclasspath', $androidJar, '-d', $classes) + $sources)
$classJar = Join-Path $buildDirectory 'classes.jar'
Invoke-Checked (Join-Path $javaDirectory 'jar.exe') @('cf', $classJar, '-C', $classes, '.')
$dex = Join-Path $buildDirectory 'dex'
New-Item -ItemType Directory -Path $dex -Force | Out-Null
Invoke-Checked (Join-Path $buildTools 'd8.bat') @('--lib', $androidJar, '--min-api', '26', '--output', $dex, $classJar)
Invoke-Checked (Join-Path $javaDirectory 'jar.exe') @('uf', $unsigned, '-C', $dex, 'classes.dex')
$aligned = Join-Path $buildDirectory 'aligned.apk'
Invoke-Checked (Join-Path $buildTools 'zipalign.exe') @('-f', '-p', '4', $unsigned, $aligned)
$keystore = Join-Path $signingDirectory 'dousave.keystore'
$previousKeystorePassword = $env:FHD_KEYSTORE_PASSWORD
$keystorePassword = $previousKeystorePassword
if ($DevelopmentSigning) {
    $keystorePassword = 'android-development-only'
}
if ([string]::IsNullOrEmpty($keystorePassword)) {
    if (!(Test-Path -LiteralPath $keystore)) {
        $keystorePassword = 'android-development-only'
    } else {
        throw 'Set FHD_KEYSTORE_PASSWORD to use an existing private signing key.'
    }
}
$apk = Join-Path $outputDirectory $apkName
try {
    $env:FHD_KEYSTORE_PASSWORD = $keystorePassword
    if (!(Test-Path -LiteralPath $keystore)) {
        Invoke-Checked (Join-Path $javaDirectory 'keytool.exe') @('-genkeypair', '-keystore', $keystore,
            '-storepass:env', 'FHD_KEYSTORE_PASSWORD', '-keypass:env', 'FHD_KEYSTORE_PASSWORD',
            '-alias', 'dousave', '-keyalg', 'RSA', '-keysize', '3072', '-validity', '10000',
            '-dname', 'CN=FreeHDDownload Development, O=Local Build, C=CN')
    }
    Invoke-Checked (Join-Path $buildTools 'apksigner.bat') @('sign', '--v4-signing-enabled', 'false',
        '--ks', $keystore, '--ks-key-alias', 'dousave', '--ks-pass', 'env:FHD_KEYSTORE_PASSWORD',
        '--key-pass', 'env:FHD_KEYSTORE_PASSWORD', '--out', $apk, $aligned)
} finally {
    $env:FHD_KEYSTORE_PASSWORD = $previousKeystorePassword
}
Invoke-Checked (Join-Path $buildTools 'apksigner.bat') @('verify', '--verbose', $apk)
Get-FileHash -LiteralPath $apk -Algorithm SHA256
Write-Output ('APK: ' + $apk)
if (!$KeepBuild) {
    $resolvedBuild = [System.IO.Path]::GetFullPath($buildDirectory)
    $resolvedProject = [System.IO.Path]::GetFullPath($projectDirectory) + [System.IO.Path]::DirectorySeparatorChar
    if (!$resolvedBuild.StartsWith($resolvedProject, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw 'Refusing to remove a build directory outside this project.'
    }
    Remove-Item -LiteralPath $resolvedBuild -Recurse -Force
}
