param([ValidateSet('diagnostic','full')][string]$Mode,[ValidateSet('before','after','a1')][string]$Role,[ValidateSet(0,2)][int]$RunOnly=0)
$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$root="$repo/target/a4-f4"
$env:JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot'
$env:Path="$env:JAVA_HOME/bin;$env:Path"
foreach($key in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','SPRING_APPLICATION_JSON')){
 if([Environment]::GetEnvironmentVariable($key)){throw "Unexpected injection variable $key"}
}
$env:F4_MODE=$Mode;$env:F4_ROLE=$Role
if($RunOnly){$env:F4_RUN_ONLY=[string]$RunOnly}else{Remove-Item Env:F4_RUN_ONLY -ErrorAction SilentlyContinue}
$suffix=if($RunOnly){'-r2'}else{''}
$log="$root/$Mode-$Role$suffix.log"
if(Test-Path -LiteralPath $log){throw 'Phase log exists; preserve prior evidence'}
node "$PSScriptRoot/runner.mjs" *> $log
if($LASTEXITCODE -ne 0){Get-Content $log -Tail 25;throw 'F4 phase failed'}
Get-Content $log -Tail 8
