param([Parameter(Mandatory=$true)][string]$Name)
$ErrorActionPreference='Stop'
if($Name -notmatch '^[a-z0-9-]+$'){throw 'Invalid phase'}
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$root="$repo/target/a4-f5"
$output="$repo/loadtest/results/f5/$Name"
$meta=Get-Content "$output/environment.json" -Raw|ConvertFrom-Json
if(-not $meta.finished){throw 'Wait until the phase has completed'}
foreach($run in @('run-1','run-2')){
 $appLog=Get-Content "$output/$run/app.log" -Raw
 $appPid=[regex]::Match($appLog,'with PID (\d+)').Groups[1].Value
 if(-not $appPid){throw 'Missing PID'}
 $dest="$root/export-$Name/$run"
 if(Test-Path -LiteralPath $dest){throw 'Preserve previous export'}
 & 'C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin/java.exe' -cp "$root/tools/classes" cinema.f5.F5Export "$root/jfr-$Name/app-$appPid.jfr" $dest
 if($LASTEXITCODE -ne 0){throw 'Export failed'}
}
& 'C:/Users/ADMIN/AppData/Local/Programs/pgAdmin 4/python/python.exe' "$PSScriptRoot/diagnose.py" $Name
if($LASTEXITCODE -ne 0){throw 'Diagnostic audit failed'}
