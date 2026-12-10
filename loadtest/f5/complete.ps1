$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$root="$repo/target/a4-f5"
$python='C:/Users/ADMIN/AppData/Local/Programs/pgAdmin 4/python/python.exe'
$focus='focus-f4-book-03'
$meta=Get-Content "$repo/loadtest/results/f5/$focus/environment.json" -Raw|ConvertFrom-Json
if(-not $meta.finished){throw 'Focus phase has not finished'}
if(-not (Test-Path -LiteralPath "$root/export-$focus")){& "$PSScriptRoot/export.ps1" -Name $focus *> "$root/$focus-export.log"}
& $python "$PSScriptRoot/audit.py" --phase $focus *> "$root/$focus-audit.log"
if($LASTEXITCODE -ne 0){Get-Content "$root/$focus-audit.log" -Tail 20;throw 'Focus evidence audit failed'}
$diagnostic=Get-Content "$root/$focus-diagnostic.json" -Raw|ConvertFrom-Json -AsHashtable
if(-not $diagnostic.clientCorrelationComplete){throw 'Client/server correlation incomplete; inspect before full load'}
'FOCUS_CORRELATION_PASS'
& "$PSScriptRoot/run.ps1" -Mode full -Role a1
& $python "$PSScriptRoot/audit.py" --phase full-a1 *> "$root/full-a1-audit.log"
if($LASTEXITCODE -ne 0){Get-Content "$root/full-a1-audit.log" -Tail 20;throw 'A1 evidence audit failed'}
$baseline=Get-Content "$root/full-a1-analysis.json" -Raw|ConvertFrom-Json -AsHashtable
$common=@($baseline.candidate.steps|Where-Object target -eq 100)
if($common.Count -ne 8 -or @($common|Where-Object { $_.status -ne 'held' -or $_.checks -ne 1 -or $_.errors -ne 0 -or $_.dropped -ne 0 }).Count){throw 'Baseline common100 FAIL; diagnose environment before candidate'}
'BASELINE_COMMON100_PASS'
& "$PSScriptRoot/run.ps1" -Mode full -Role f4
& $python "$PSScriptRoot/audit.py" --phase full-f4 --baseline full-a1 *> "$root/full-f4-audit.log"
if($LASTEXITCODE -ne 0){Get-Content "$root/full-f4-audit.log" -Tail 20;throw 'A-only evidence audit failed'}
$pure=Get-Content "$root/full-f4-analysis.json" -Raw|ConvertFrom-Json -AsHashtable
if(-not $pure.allPerformanceCriteriaPassed){$pure.acceptance|ConvertTo-Json;throw 'A-only performance still FAIL; diagnose before integrated load'}
'A_ONLY_PERFORMANCE_PASS'
& "$PSScriptRoot/run.ps1" -Mode full -Role before
& $python "$PSScriptRoot/audit.py" --phase full-before --baseline full-a1 *> "$root/full-before-audit.log"
if($LASTEXITCODE -ne 0){Get-Content "$root/full-before-audit.log" -Tail 20;throw 'Integrated evidence audit failed'}
$current=Get-Content "$root/full-before-analysis.json" -Raw|ConvertFrom-Json -AsHashtable
$current.acceptance|ConvertTo-Json
if(-not $current.allPerformanceCriteriaPassed){throw 'Current source performance still FAIL; inspect integrated overhead'}
'CURRENT_PERFORMANCE_PASS'
