$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$root="$repo/target/a4-f4"
$source="$root/a1-source"
if(Test-Path -LiteralPath $source){throw 'Preserve existing A1 build'}
git -C $repo archive --format=zip --output="$root/a1-source.zip" 17e6b66ad0bda127113173d917faa91c47b98abc
if($LASTEXITCODE -ne 0){throw 'A1 archive failed'}
Expand-Archive -LiteralPath "$root/a1-source.zip" -DestinationPath $source
$env:JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot'
$env:Path="$env:JAVA_HOME/bin;$env:Path"
Push-Location $source
try{
 ./mvnw.cmd -o verify *> "$root/a1-verify.log"
 if($LASTEXITCODE -ne 0){Get-Content "$root/a1-verify.log" -Tail 25;throw 'A1 verify failed'}
}finally{Pop-Location}
Copy-Item "$source/target/cinema-0.0.1-SNAPSHOT.jar" "$root/a1.jar"
New-Item -ItemType Directory "$root/a1-gate"|Out-Null
Copy-Item "$source/target/surefire-reports/TEST-*.xml" "$root/a1-gate/"
@{commit='17e6b66ad0bda127113173d917faa91c47b98abc';jarSha256=(Get-FileHash "$root/a1.jar").Hash.ToLowerInvariant();verifiedAt=[DateTimeOffset]::UtcNow.ToString('o');verifyFresh=$true}|ConvertTo-Json|Set-Content -Encoding utf8 "$root/a1-build.json"
Get-Content "$root/a1-verify.log" -Tail 10
