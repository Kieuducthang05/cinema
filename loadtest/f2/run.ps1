$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$tools="$repo/target/a4-f2-tools"
$artifact=$PSScriptRoot
$env:JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot'
$env:Path="$env:JAVA_HOME/bin;$env:Path"
foreach($name in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','SPRING_APPLICATION_JSON')){
 if([Environment]::GetEnvironmentVariable($name)){throw "Unexpected injection variable $name"}
}
if((Get-FileHash "$repo/target/cinema-0.0.1-SNAPSHOT.jar" -Algorithm SHA256).Hash.ToLowerInvariant() -ne '9b62fe076b4c3ade2fb7bdb910fae1bcc36afce3d7cc16cb0567389172ffe3a9'){throw 'Application JAR changed'}
$env:F2_REPO=$repo
$env:A1_JAR="$repo/target/cinema-0.0.1-SNAPSHOT.jar"
$env:A1_APPLICATION_COMMIT='9732c4b33912fd831299433b6f3ca03d8dec18fe'
$env:A1_SEED_SNAPSHOT="$tools/input-f2-snapshot.sql"
$env:A1_SCENARIOS='contention,book'
$env:A1_MIN_RATE='100'
$env:A1_MAX_RATE='100'
$env:A1_DURATION='60'
Remove-Item Env:A1_RESUME_OUTPUT -ErrorAction SilentlyContinue
$index=@()
foreach($mode in @('control','profile')){
 $env:F2_MODE=$mode
 $env:A1_MEASUREMENT="A4-F2-$mode"
 $env:A1_CONTAINER="cinema-a4-f2-$mode"
 if($mode -eq 'profile'){
   $env:F2_AGENT="$tools/f2-agent.jar"
   $env:A1_JFR_DIR="$tools/jfr-profile"
   $env:A1_JFR_SETTINGS="$tools/f2-profile.jfc"
 }else{Remove-Item Env:F2_AGENT,Env:A1_JFR_DIR,Env:A1_JFR_SETTINGS -ErrorAction SilentlyContinue}
 $log="$tools/$mode.log"
 if(Test-Path -LiteralPath $log){throw 'F2 run log already exists'}
 Write-Output "F2 START $mode"
 node "$artifact/runner.mjs" *> $log
 if($LASTEXITCODE -ne 0){Get-Content $log -Tail 15;throw "F2 $mode failed"}
 $line=Select-String -LiteralPath $log -Pattern '^OUTPUT (.+)$'|Select-Object -First 1
 $output=$line.Matches[0].Groups[1].Value.Trim()
 $index+=[ordered]@{mode=$mode;output=$output;log=$log;finished=[DateTimeOffset]::UtcNow.ToString('o')}
 $index|ConvertTo-Json -Depth 5|Set-Content -Encoding utf8 "$tools/run-index.json"
 Write-Output "F2 COMPLETE $mode $output"
}
