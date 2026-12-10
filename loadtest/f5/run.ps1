param([ValidateSet('focus','full')][string]$Mode,[ValidateSet('a1','f4','before','after')][string]$Role,[string]$Name,[string]$Scenarios)
$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$env:JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot'
$env:Path="$env:JAVA_HOME/bin;$env:Path"
foreach($key in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','SPRING_APPLICATION_JSON','SPRING_PROFILES_ACTIVE')){
 if([Environment]::GetEnvironmentVariable($key)){throw "Unexpected injection variable $key"}
}
if(-not $Name){$Name="$Mode-$Role"}
if($Name -notmatch '^[a-z0-9-]+$'){throw 'Invalid phase name'}
$env:F5_NAME=$Name;$env:F5_ROLE=$Role;$env:F5_MODE=$Mode
if($Scenarios){$env:F5_SCENARIOS=$Scenarios}else{Remove-Item Env:F5_SCENARIOS -ErrorAction SilentlyContinue}
$log="$repo/target/a4-f5/$Name.log"
if(Test-Path -LiteralPath $log){throw 'Preserve previous phase log'}
node "$PSScriptRoot/runner.mjs" *> $log
if($LASTEXITCODE -ne 0){Get-Content $log -Tail 25;throw 'F5 phase failed'}
Get-Content $log -Tail 8
