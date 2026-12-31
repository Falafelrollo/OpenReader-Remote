# Run only on fresh disposable GitHub-hosted Windows runners.
param([Parameter(Mandatory=$true)][string]$NewExe,
      [Parameter(Mandatory=$true)][ValidateSet('fresh','repair')][string]$Mode)
$ErrorActionPreference='Stop'
if($env:GITHUB_ACTIONS -ne 'true' -or $env:CI -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted'){
    throw 'Setup integration test requires a fresh GitHub-hosted Windows runner.'
}
$state=Join-Path $env:LOCALAPPDATA 'OpenReaderRemote'
if(Test-Path $state){throw 'Existing OpenReaderRemote state found.'}
if(Get-NetTCPConnection -LocalPort 8770 -State Listen -ErrorAction SilentlyContinue){throw 'Port 8770 already in use.'}
$env:OR_TEST_SETUP_EXE=(Resolve-Path $NewExe).Path
$env:OR_TEST_SETUP_MODE=$Mode
$winPs=Join-Path $env:WINDIR 'System32\WindowsPowerShell\v1.0\powershell.exe'
if($Mode -eq 'repair'){
    $folder=Join-Path $env:RUNNER_TEMP 'openreader-mispackaged-fixture'
    New-Item -ItemType Directory -Force $folder | Out-Null
    $env:OR_BAD_SETUP_EXE=Join-Path $folder 'OpenReader-Remote-Setup.exe'
    Invoke-WebRequest -UseBasicParsing -Uri 'https://github.com/Falafelrollo/OpenReader-Remote/releases/download/v2.72/OpenReader-Remote-Setup.exe' -OutFile $env:OR_BAD_SETUP_EXE
    if((Get-FileHash $env:OR_BAD_SETUP_EXE -Algorithm SHA256).Hash.ToLowerInvariant() -ne 'f05cfda21b90b48dfe913ccd7acd2c2806af4cbd11ebb363cac786eac6f419eb'){throw 'Published mismatched installer checksum mismatch.'}
    & $winPs -NoProfile -NonInteractive -Command {
        $ErrorActionPreference='Stop'
        $a=[Reflection.Assembly]::LoadFrom($env:OR_BAD_SETUP_EXE);$t=$a.GetType('OpenReaderRemote.Setup');$f=[Reflection.BindingFlags]'Static,NonPublic'
        $t.GetMethod('Install',$f).Invoke($null,@())
        $dir=$t.GetProperty('ProgramDir',$f).GetValue($null,$null)
        if((Get-Content (Join-Path $dir 'installed.txt') -Raw).Trim() -ne '2.55' -or (Get-Content (Join-Path $dir 'version-code.txt') -Raw).Trim() -ne '59'){throw 'Published fixture does not contain expected mismatched marker.'}
        $source=Get-Content (Join-Path $dir 'bridge.py') -Raw
        if($source -notmatch '(?m)^BRIDGE_VERSION = "2\.72"\r?$' -or $source -notmatch '(?m)^BRIDGE_VERSION_CODE = 76\r?$'){throw 'Published fixture payload does not contain expected version.'}
        Write-Output 'Exact published v2.72 installer mismatch reproduced.'
    }
    if($LASTEXITCODE -ne 0){throw 'Mismatched fixture installation failed.'}
    # Synthetic state only: verify repair preserves the old manager key, pairing and positions.
    Set-Content -LiteralPath (Join-Path $state 'pairing.json') -Value '{"key":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}' -Encoding ascii
    Set-Content -LiteralPath (Join-Path $state 'phone_positions.json') -Value '{}' -Encoding ascii
}
try {
    & $winPs -NoProfile -NonInteractive -Command {
        $ErrorActionPreference='Stop'
        $a=[Reflection.Assembly]::LoadFrom($env:OR_TEST_SETUP_EXE);$t=$a.GetType('OpenReaderRemote.Setup');$f=[Reflection.BindingFlags]'Static,NonPublic'
        $state=Join-Path $env:LOCALAPPDATA 'OpenReaderRemote'
        $oldDir=$null
        if($env:OR_TEST_SETUP_MODE -eq 'repair'){
            $oldDir=$t.GetProperty('ProgramDir',$f).GetValue($null,$null)
            $oldHash=(Get-FileHash (Join-Path $oldDir 'bridge.py')).Hash
            $pairHash=(Get-FileHash (Join-Path $state 'pairing.json')).Hash
            $positionHash=(Get-FileHash (Join-Path $state 'phone_positions.json')).Hash
            $managerHash=(Get-FileHash (Join-Path $state 'bridge-manager\manager.json')).Hash
            if(-not $t.GetMethod('MispackagedBridge',$f).Invoke($null,@($oldDir))){throw 'Corrected manager did not recognize the exact bad installation.'}
        }
        $t.GetMethod('Install',$f).Invoke($null,@())
        $dir=$t.GetProperty('ProgramDir',$f).GetValue($null,$null)
        $expectedVersion=$t.GetField('BridgeVersion',$f).GetRawConstantValue()
        $expectedCode=$t.GetField('BridgeCode',$f).GetRawConstantValue()
        if((Get-Content (Join-Path $dir 'installed.txt') -Raw).Trim() -ne $expectedVersion -or [int](Get-Content (Join-Path $dir 'version-code.txt') -Raw) -ne $expectedCode){throw 'Installed marker mismatch.'}
        if($oldDir){
            if($dir -eq $oldDir -or (Get-FileHash (Join-Path $oldDir 'bridge.py')).Hash -ne $oldHash){throw 'Repair did not retain the old installation unchanged.'}
            if((Get-FileHash (Join-Path $state 'pairing.json')).Hash -ne $pairHash -or (Get-FileHash (Join-Path $state 'phone_positions.json')).Hash -ne $positionHash -or (Get-FileHash (Join-Path $state 'bridge-manager\manager.json')).Hash -ne $managerHash){throw 'Repair changed pairing, positions or manager identity.'}
        }
        $result=$t.GetMethod('StartBridge',$f).Invoke($null,@())
        Write-Output $result
        if(-not $t.GetMethod('Managed',$f).Invoke($null,@($dir)) -or -not $t.GetMethod('Health',$f).Invoke($null,@($dir))){throw 'Bridge failed authenticated health and ownership check.'}
        $health=$t.GetMethod('BridgeRequest',$f).Invoke($null,@('/v1/bridge/health',$null))
        if($health['version'] -ne $expectedVersion){throw 'Authenticated health version differs from installed marker.'}
        # Clicking Install/check twice must not replace or restart a healthy bridge.
        $owned=$t.GetMethod('ListenerPid',$f).Invoke($null,@())
        $t.GetMethod('Install',$f).Invoke($null,@())
        if($dir -ne $t.GetProperty('ProgramDir',$f).GetValue($null,$null) -or $owned -ne $t.GetMethod('ListenerPid',$f).Invoke($null,@()) -or -not $t.GetMethod('Health',$f).Invoke($null,@($dir))){throw 'Repeated install changed the working bridge.'}
        $result=$t.GetMethod('StopBridge',$f).Invoke($null,@())
        Write-Output "$env:OR_TEST_SETUP_MODE verified; $result"
    }
    if($LASTEXITCODE -ne 0){throw 'Setup installation fixture failed.'}
} finally {
    & $winPs -NoProfile -NonInteractive -Command {
        $ErrorActionPreference='Continue'
        $a=[Reflection.Assembly]::LoadFrom($env:OR_TEST_SETUP_EXE);$t=$a.GetType('OpenReaderRemote.Setup');$f=[Reflection.BindingFlags]'Static,NonPublic'
        try{$t.GetMethod('StopBridge',$f).Invoke($null,@())|Out-Null}catch{}
    }
}
if(Get-NetTCPConnection -LocalPort 8770 -State Listen -ErrorAction SilentlyContinue){throw 'Unexpected listener remains after disposable test.'}
