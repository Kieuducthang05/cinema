$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$tools="$repo/target/a4-f3"
$env:JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot'
$env:Path="$env:JAVA_HOME/bin;$env:Path"
foreach($name in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','SPRING_APPLICATION_JSON')){
 if([Environment]::GetEnvironmentVariable($name)){throw "Unexpected injection variable $name"}
}
$plan=Get-Content "$tools/plan.json" -Raw|ConvertFrom-Json
$env:A1_SEED_SNAPSHOT="$tools/input-snapshot.sql"
$env:A1_DURATION='60'
$env:F2_REPO=$repo
$env:F3_REPO=$repo
Remove-Item Env:A1_RESUME_OUTPUT,Env:F2_GENERATE_ONLY,Env:F3_GENERATE_ONLY -ErrorAction SilentlyContinue
$index=@();if(Test-Path -LiteralPath "$tools/run-index.json"){$index=@(Get-Content "$tools/run-index.json" -Raw|ConvertFrom-Json)}
$phases=@(
 @{Name='focus-before';Role='before';Jar="$tools/before.jar";Commit=$plan.beforeCommit;Focus=$true},
 @{Name='focus-after';Role='after';Jar="$tools/after.jar";Commit=$plan.afterCommit;Focus=$true},
 @{Name='full-a1';Role='a1';Jar="$tools/a1.jar";Commit='17e6b66ad0bda127113173d917faa91c47b98abc';Focus=$false},
 @{Name='full-after';Role='after';Jar="$tools/after.jar";Commit=$plan.afterCommit;Focus=$false}
)
if($env:F3_PHASE_SET -eq 'focus'){$phases=@($phases|Where-Object Focus)}
if($env:F3_PHASE_SET -eq 'full'){$phases=@($phases|Where-Object{-not $_.Focus})}
foreach($phase in $phases){
 $name=$phase.Name
 $log="$tools/$name.log"
 if(Test-Path -LiteralPath $log){throw 'Phase log exists; do not overwrite or resume implicitly'}
 $env:A1_CONTAINER="cinema-a4-f3-$name"
 $env:A1_MEASUREMENT="A4-F3-$name"
 $env:A1_APPLICATION_COMMIT=$phase.Commit
 $env:A1_JAR=$phase.Jar
 $env:F3_ROLE=$phase.Role
 if($phase.Focus){
  $env:F2_MODE=$phase.Role
  $env:A1_SCENARIOS='contention,book'
  $env:A1_MIN_RATE='100';$env:A1_MAX_RATE='100'
  $env:F2_AGENT="$repo/target/a4-f2-tools/f2-agent.jar"
  $env:A1_JFR_DIR="$tools/jfr-$($phase.Role)"
  $env:A1_JFR_SETTINGS="$repo/target/a4-f2-tools/f2-profile.jfc"
  $runner="$repo/loadtest/f2/runner.mjs"
 }else{
  Remove-Item Env:F2_AGENT,Env:A1_JFR_DIR,Env:A1_JFR_SETTINGS -ErrorAction SilentlyContinue
  $env:A1_SCENARIOS='browse,contention,race,book'
  $env:A1_MIN_RATE='50';$env:A1_MAX_RATE='800'
  $runner="$repo/loadtest/f3/full.mjs"
 }
 Write-Output "F3 START $name"
 node $runner *> $log
 if($LASTEXITCODE -ne 0){Get-Content $log -Tail 18;throw "F3 phase failed $name"}
 $line=Select-String -LiteralPath $log -Pattern '^OUTPUT (.+)$'|Select-Object -First 1
 $index+=@{phase=$name;role=$phase.Role;output=$line.Matches[0].Groups[1].Value.Trim();jarSha256=(Get-FileHash $phase.Jar -Algorithm SHA256).Hash.ToLowerInvariant();commit=$phase.Commit;completed=[DateTimeOffset]::UtcNow.ToString('o')}
 $index|ConvertTo-Json -Depth 5|Set-Content -Encoding utf8 "$tools/run-index.json"
 Write-Output "F3 COMPLETE $name"
}
