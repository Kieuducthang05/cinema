$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$root="$repo/target/a4-f4"
if(Test-Path -LiteralPath "$root/after.jar"){throw 'Preserve existing candidate build'}
$env:JAVA_HOME='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot'
$env:Path="$env:JAVA_HOME/bin;$env:Path"
./mvnw.cmd -o verify *> "$root/after-verify.log"
if($LASTEXITCODE -ne 0){Get-Content "$root/after-verify.log" -Tail 35;throw 'Candidate verify failed'}
Copy-Item "$repo/target/cinema-0.0.1-SNAPSHOT.jar" "$root/after.jar"
New-Item -ItemType Directory "$root/after-gate"|Out-Null
Copy-Item "$repo/target/surefire-reports/TEST-*.xml" "$root/after-gate/"
$sources=@{}
Get-ChildItem "$repo/src/main" -Recurse -File | ForEach-Object {
 $relative=[IO.Path]::GetRelativePath($repo,$_.FullName).Replace('\','/')
 $sources[$relative]=(Get-FileHash -LiteralPath $_.FullName).Hash.ToLowerInvariant()
}
@{applicationBaseCommit=(git rev-parse HEAD);uncommitted=$true;jarSha256=(Get-FileHash "$root/after.jar").Hash.ToLowerInvariant();sources=$sources;verifiedAt=[DateTimeOffset]::UtcNow.ToString('o');verifyFresh=$true}|ConvertTo-Json -Depth 5|Set-Content -Encoding utf8 "$root/after-build.json"
Get-Content "$root/after-verify.log" -Tail 10
