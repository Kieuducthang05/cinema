param([string]$Name='full-after')
$ErrorActionPreference='Stop'
if($Name -notmatch '^[a-z0-9-]+$'){throw 'Invalid phase name'}
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$root="$repo/target/a4-f5"
$python='C:/Users/ADMIN/AppData/Local/Programs/pgAdmin 4/python/python.exe'
$pure=Get-Content "$root/full-f4-analysis.json" -Raw|ConvertFrom-Json -AsHashtable
if(-not $pure.allPerformanceCriteriaPassed){throw 'Pure A must pass before current-source handoff'}
$build=Get-Content "$root/after-build.json" -Raw|ConvertFrom-Json
if(-not $build.verifyFresh){throw 'Fresh verify required after the benchmark readiness change'}
foreach($file in $build.sources.PSObject.Properties){
 if((Get-FileHash -LiteralPath "$repo/$($file.Name)").Hash.ToLowerInvariant() -ne $file.Value){throw "Source changed after verified build: $($file.Name)"}
}
& "$PSScriptRoot/run.ps1" -Mode full -Role after -Name $Name
& $python "$PSScriptRoot/audit.py" --phase $Name --baseline full-a1 *> "$root/$Name-audit.log"
if($LASTEXITCODE -ne 0){Get-Content "$root/$Name-audit.log" -Tail 20;throw 'Current-source evidence audit failed'}
$current=Get-Content "$root/$Name-analysis.json" -Raw|ConvertFrom-Json -AsHashtable
$current.acceptance|ConvertTo-Json
if(-not $current.allPerformanceCriteriaPassed){throw 'Current-source performance still FAIL'}
'CURRENT_PERFORMANCE_PASS'
