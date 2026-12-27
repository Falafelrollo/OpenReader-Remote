# Run only on a fresh disposable GitHub-hosted Windows runner.
# This integration test starts and stops its own two installed bridges.
param([Parameter(Mandatory=$true)][string]$NewExe)
$ErrorActionPreference='Stop'
if($env:GITHUB_ACTIONS -ne 'true' -or $env:CI -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted'){
    throw 'Migration integration test requires a fresh GitHub-hosted Windows runner.'
}
$state=Join-Path $env:LOCALAPPDATA 'OpenReaderRemote'
if(Test-Path $state){throw 'Existing OpenReaderRemote state found; do not test migration on a real installation.'}
if(Get-NetTCPConnection -LocalPort 8770 -State Listen -ErrorAction SilentlyContinue){throw 'Port 8770 already in use.'}
$env:OR_CURRENT_TEST_EXE=(Resolve-Path $NewExe).Path
$folder=Join-Path $env:RUNNER_TEMP 'openreader-legacy-migration'
New-Item -ItemType Directory -Force $folder | Out-Null
$env:OR_LEGACY_TEST_EXE=Join-Path $folder 'OpenReader-Remote-Setup.exe'
Invoke-WebRequest -UseBasicParsing -Uri 'https://github.com/Falafelrollo/OpenReader-Remote/releases/download/v2.18/OpenReader-Remote-Setup.exe' -OutFile $env:OR_LEGACY_TEST_EXE
if((Get-FileHash $env:OR_LEGACY_TEST_EXE -Algorithm SHA256).Hash.ToLowerInvariant() -ne 'e380d417088a3da05145a5d66e111e81e3b183177386f3fad7117cae675aafe9'){throw 'Legacy setup hash mismatch.'}
$winPs=Join-Path $env:WINDIR 'System32\WindowsPowerShell\v1.0\powershell.exe'
try {
    & $winPs -NoProfile -NonInteractive -Command {
        $ErrorActionPreference='Stop'
        $a=[Reflection.Assembly]::LoadFrom($env:OR_LEGACY_TEST_EXE);$t=$a.GetType('OpenReaderRemote.Setup');$f=[Reflection.BindingFlags]'Static,NonPublic'
        $t.GetMethod('Install',$f).Invoke($null,@())
        $result=$t.GetMethod('StartBridge',$f).Invoke($null,@())
        Write-Output $result
    }
    if($LASTEXITCODE -ne 0){throw 'Legacy fixture did not start.'}
    & $winPs -NoProfile -NonInteractive -Command {
        $ErrorActionPreference='Stop'
        $a=[Reflection.Assembly]::LoadFrom($env:OR_CURRENT_TEST_EXE);$t=$a.GetType('OpenReaderRemote.Setup');$f=[Reflection.BindingFlags]'Static,NonPublic'
        $t.GetMethod('Install',$f).Invoke($null,@())
        $args2=New-Object object[] 2; $args2[0]=[int]0;$args2[1]=[long]0
        if(-not $t.GetMethod('TryLegacyIdentity',$f).Invoke($null,$args2)){throw 'Old wizard listener not recognized.'}
        $oldPid=$args2[0]
        if($oldPid -le 0){throw 'Invalid old PID.'}
        # Test fixture has no phone. This invokes the same post-confirmation method
        # as the UI, including its idle wait and listener identity checks.
        $result=$t.GetMethod('MigrateLegacyBridge',$f).Invoke($null,$args2)
        if(-not $result.StartsWith('Migration complete.')){throw 'Migration did not complete.'}
        $dir=$t.GetProperty('ProgramDir',$f).GetValue($null,$null)
        if(-not $t.GetMethod('Managed',$f).Invoke($null,@($dir)) -or -not $t.GetMethod('Health',$f).Invoke($null,@($dir))){throw 'New bridge failed health check.'}
        if(Get-Process -Id $oldPid -ErrorAction SilentlyContinue){throw 'Old fixture still running.'}
        $result=$t.GetMethod('StopBridge',$f).Invoke($null,@())
        Write-Output "Legacy-to-manager migration verified; $result"
    }
    if($LASTEXITCODE -ne 0){throw 'Migration fixture failed.'}
} finally {
    # Never blind-kill a listener. The original wizard/manager only stop their own processes.
    & $winPs -NoProfile -NonInteractive -Command {
        $ErrorActionPreference='Continue'
        $a=[Reflection.Assembly]::LoadFrom($env:OR_CURRENT_TEST_EXE);$t=$a.GetType('OpenReaderRemote.Setup');$f=[Reflection.BindingFlags]'Static,NonPublic'
        try{$t.GetMethod('StopBridge',$f).Invoke($null,@())|Out-Null}catch{}
    }
    & $winPs -NoProfile -NonInteractive -Command {
        $ErrorActionPreference='Continue'
        $a=[Reflection.Assembly]::LoadFrom($env:OR_LEGACY_TEST_EXE);$t=$a.GetType('OpenReaderRemote.Setup');$f=[Reflection.BindingFlags]'Static,NonPublic'
        try{$t.GetMethod('StopBridge',$f).Invoke($null,@())|Out-Null}catch{}
    }
}
if(Get-NetTCPConnection -LocalPort 8770 -State Listen -ErrorAction SilentlyContinue){throw 'Unexpected listener remains after the disposable test.'}
