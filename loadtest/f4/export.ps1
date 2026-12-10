param([ValidateSet('before','after')][string]$Role)
$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$root="$repo/target/a4-f4"
$line=Select-String -LiteralPath "$root/diagnostic-$Role.log" -Pattern '^OUTPUT (.+)$'|Select-Object -First 1
$output=$line.Matches[0].Groups[1].Value.Trim()
$meta=Get-Content "$output/environment.json" -Raw|ConvertFrom-Json
if(-not $meta.finished){throw 'Wait for both diagnostic runs to finish'}
foreach($run in @('run-1','run-2')){
 $appLog=Get-Content "$output/$run/app.log" -Raw
 $appPid=[regex]::Match($appLog,'with PID (\d+)').Groups[1].Value
 if(-not $appPid){throw 'Missing diagnostic application PID'}
 $dest="$root/export-$Role/$run"
 if(Test-Path -LiteralPath $dest){throw 'Preserve existing export'}
 & 'C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin/java.exe' -cp "$repo/target/a4-f2-tools/classes" cinema.f2.F2Export "$root/jfr-$Role/app-$appPid.jfr" $dest
 if($LASTEXITCODE -ne 0){throw 'JFR export failed'}
}
& 'C:/Users/ADMIN/AppData/Local/Programs/pgAdmin 4/python/python.exe' "$PSScriptRoot/diagnose.py" $Role
if($LASTEXITCODE -ne 0){throw 'Diagnostic audit failed'}
