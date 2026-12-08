[CmdletBinding()]
param([switch]$Offline)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Set-SigningPassword([string]$VariableName, [Security.SecureString]$Secret) {
    $buffer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secret)
    try {
        [Environment]::SetEnvironmentVariable($VariableName,
            [Runtime.InteropServices.Marshal]::PtrToStringBSTR($buffer), 'Process')
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($buffer)
    }
}

function Initialize-SigningIdentity([string]$Directory, [string]$KeyTool, [string]$VariableName) {
    # Une seule opération publie ensemble la clé et son mot de passe chiffré.
    # Un dossier déjà présent, même incomplet, reste intact.
    if ([IO.Directory]::Exists($Directory)) { return }
    $parent = [IO.Path]::GetDirectoryName($Directory)
    [void][IO.Directory]::CreateDirectory($parent)
    $staging = Join-Path $parent ('.NoteIT-' + [guid]::NewGuid().ToString('N'))
    [void][IO.Directory]::CreateDirectory($staging)
    $newKey = Join-Path $staging 'release.p12'
    $newPassword = Join-Path $staging 'password.dpapi'
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    $secret = $null
    try {
        $rng.GetBytes($bytes)
        $secret = ConvertTo-SecureString ([Convert]::ToBase64String($bytes)) -AsPlainText -Force
        [IO.File]::WriteAllText($newPassword, (ConvertFrom-SecureString $secret))
        Set-SigningPassword $VariableName $secret
        & $KeyTool -genkeypair -noprompt -keystore $newKey -storetype PKCS12 -alias noteit `
            -storepass:env $VariableName -keypass:env $VariableName -keyalg RSA -keysize 3072 `
            -validity 10000 -dname 'CN=NoteIT'
        if ($LASTEXITCODE -ne 0) { throw 'La création de la clé de signature a échoué.' }
        [IO.Directory]::Move($staging, $Directory)
    } finally {
        [Environment]::SetEnvironmentVariable($VariableName, $null, 'Process')
        if ($null -ne $secret) { $secret.Dispose() }
        $rng.Dispose()
        [Array]::Clear($bytes, 0, $bytes.Length)
        if ([IO.Directory]::Exists($staging)) {
            [IO.File]::Delete($newKey)
            [IO.File]::Delete($newPassword)
            [IO.Directory]::Delete($staging)
        }
    }
}

if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
    throw 'La protection locale de la clé utilise DPAPI sous Windows.'
}

$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA 'Android\Sdk')) |
    Where-Object { $_ -and [IO.Directory]::Exists((Join-Path $_ 'build-tools')) } |
    Select-Object -First 1
if (-not $sdk) { throw 'SDK Android introuvable. Définissez ANDROID_HOME.' }
$buildTools = Get-ChildItem -LiteralPath (Join-Path $sdk 'build-tools') -Directory |
    Where-Object { $_.Name -match '^\d+(\.\d+){1,3}$' -and [IO.File]::Exists((Join-Path $_.FullName 'apksigner.bat')) } |
    Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
if (-not $buildTools) { throw 'apksigner est introuvable dans les Build Tools Android.' }
$apkSigner = Join-Path $buildTools.FullName 'apksigner.bat'
$jdk = $env:JAVA_HOME
if (-not $jdk -or -not [IO.File]::Exists((Join-Path $jdk 'bin\keytool.exe'))) {
    $keyCommand = Get-Command keytool.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $keyCommand) { throw 'JDK introuvable. Définissez JAVA_HOME.' }
    $jdk = [IO.Path]::GetDirectoryName([IO.Path]::GetDirectoryName($keyCommand.Source))
}
$keyTool = Join-Path $jdk 'bin\keytool.exe'

$oldSdk = $env:ANDROID_HOME
$oldSdkRoot = $env:ANDROID_SDK_ROOT
$oldJdk = $env:JAVA_HOME
$variableName = 'NOTEIT_SIGN_' + [guid]::NewGuid().ToString('N')
$temporaryApk = Join-Path $PSScriptRoot ('.NoteIT-' + [guid]::NewGuid().ToString('N') + '.apk')
$outputApk = Join-Path $PSScriptRoot 'NoteIT.apk'
try {
    $env:ANDROID_HOME = $sdk
    $env:ANDROID_SDK_ROOT = $sdk
    $env:JAVA_HOME = $jdk
    Push-Location -LiteralPath $PSScriptRoot
    try {
        $gradleArgs = @(':app:assembleRelease')
        if ($Offline) { $gradleArgs = @('--offline') + $gradleArgs }
        & '.\gradlew.bat' @gradleArgs
        if ($LASTEXITCODE -ne 0) { throw 'La compilation de la version release a échoué.' }
    } finally {
        Pop-Location
    }
    $unsignedApk = Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release-unsigned.apk'
    if (-not [IO.File]::Exists($unsignedApk)) { throw "APK de compilation introuvable : $unsignedApk" }

    $identity = Join-Path ([Environment]::GetFolderPath('UserProfile')) '.android\NoteIT'
    Initialize-SigningIdentity $identity $keyTool $variableName
    $keyFile = Join-Path $identity 'release.p12'
    $secretFile = Join-Path $identity 'password.dpapi'
    if (-not ([IO.File]::Exists($keyFile) -and [IO.File]::Exists($secretFile))) {
        throw "Identité de signature incomplète. Restaurez ses fichiers dans $identity."
    }
    $password = ConvertTo-SecureString ([IO.File]::ReadAllText($secretFile))
    try {
        Set-SigningPassword $variableName $password
        & $apkSigner sign --ks $keyFile --ks-key-alias noteit --ks-pass "env:$variableName" `
            --key-pass "env:$variableName" --v4-signing-enabled false --out $temporaryApk $unsignedApk
        if ($LASTEXITCODE -ne 0) { throw "La signature de l'APK a échoué." }
    } finally {
        [Environment]::SetEnvironmentVariable($variableName, $null, 'Process')
        $password.Dispose()
    }
    & $apkSigner verify --print-certs $temporaryApk
    if ($LASTEXITCODE -ne 0) { throw "La vérification de l'APK signé a échoué." }
    if ([IO.File]::Exists($outputApk)) {
        [IO.File]::Replace($temporaryApk, $outputApk, [System.Management.Automation.Language.NullString]::Value)
    } else {
        [IO.File]::Move($temporaryApk, $outputApk)
    }
    Write-Output "APK signé et vérifié : $outputApk"
} finally {
    $env:ANDROID_HOME = $oldSdk
    $env:ANDROID_SDK_ROOT = $oldSdkRoot
    $env:JAVA_HOME = $oldJdk
    [Environment]::SetEnvironmentVariable($variableName, $null, 'Process')
    [IO.File]::Delete($temporaryApk)
}
