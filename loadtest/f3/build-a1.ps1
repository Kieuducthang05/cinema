$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$tools="$repo/target/a4-f3"
$source="$tools/a1-source"
if(Test-Path -LiteralPath $source){throw 'A1 source directory exists; preserve prior build'}
git -C $repo archive --format=zip --output="$tools/a1-source.zip" 17e6b66ad0bda127113173d917faa91c47b98abc
if($LASTEXITCODE -ne 0){throw 'Archive failed'}
Expand-Archive -LiteralPath "$tools/a1-source.zip" -DestinationPath $source
$env:JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot'
$env:Path="$env:JAVA_HOME/bin;$env:Path"
Push-Location $source
try{
 ./mvnw.cmd -o verify *> "$tools/a1-build.log"
 if($LASTEXITCODE -ne 0){Get-Content "$tools/a1-build.log" -Tail 24;throw 'A1 verify failed'}
}finally{Pop-Location}
Copy-Item "$source/target/cinema-0.0.1-SNAPSHOT.jar" "$tools/a1.jar"
New-Item -ItemType Directory -Force "$tools/a1-gate"|Out-Null
Copy-Item "$source/target/surefire-reports/TEST-*.xml" "$tools/a1-gate/"
@{commit='17e6b66ad0bda127113173d917faa91c47b98abc';jarSha256=(Get-FileHash "$tools/a1.jar" -Algorithm SHA256).Hash.ToLowerInvariant();sourceArchiveSha256=(Get-FileHash "$tools/a1-source.zip" -Algorithm SHA256).Hash.ToLowerInvariant();builtAt=[DateTimeOffset]::UtcNow.ToString('o');verifyFresh=$true}|ConvertTo-Json|Set-Content -Encoding utf8 "$tools/a1-build.json"
Get-Content "$tools/a1-build.log" -Tail 16
