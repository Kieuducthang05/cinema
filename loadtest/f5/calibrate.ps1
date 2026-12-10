$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$tools="$repo/target/a4-f5/tools"
$dest="$repo/target/a4-f5/calibration"
if(Test-Path -LiteralPath $dest){throw 'Preserve calibration evidence'}
New-Item -ItemType Directory $dest|Out-Null
$java='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin/java.exe'
$taskName='cinema-a4-f5-calibration'
$taskPassword=[Guid]::NewGuid().ToString('n')
if(docker ps -a --filter "name=^/$taskName`$" --format '{{.Names}}'){throw 'Calibration container exists'}
$owned=$false
try{
 docker run -d --name $taskName --label cinema.task=A4-F5 --cpus=2 --memory=1536m -p 127.0.0.1:15473:5432 -e POSTGRES_DB=cinema -e POSTGRES_USER=cinema -e "POSTGRES_PASSWORD=$taskPassword" postgres:17-alpine|Out-Null
 if($LASTEXITCODE -ne 0){throw 'Cannot start calibration DB'}
 $owned=$true
 for($i=0;$i -lt 60;$i++){docker exec $taskName pg_isready -U cinema -d cinema *> $null;if($LASTEXITCODE -eq 0){break};Start-Sleep -Milliseconds 250}
 $env:DB_URL='jdbc:postgresql://127.0.0.1:15473/cinema';$env:DB_PASSWORD=$taskPassword
 $monitor=Start-Process $java -ArgumentList @('-cp',"$tools/classes;$tools/postgresql.jar",'cinema.f5.F5Monitor',"$dest/waits.csv","$dest/monitor.stop",'15','50') -PassThru -WindowStyle Hidden -RedirectStandardOutput "$dest/monitor.log" -RedirectStandardError "$dest/monitor-error.log"
 $env:F5_CALIBRATION_PASSWORD=$taskPassword
 & $java "-javaagent:$tools/f5-agent.jar" "-XX:StartFlightRecording=name=A4,settings=$tools/f5-profile.jfc,filename=$dest/calibration.jfr,dumponexit=true" -cp "$tools/classes;$tools/byte-buddy.jar;$tools/postgresql.jar;$tools/hikari.jar;$tools/slf4j.jar" cinema.f5.F5Calibration *> "$dest/calibration.log"
 if($LASTEXITCODE -ne 0){Get-Content "$dest/calibration.log" -Tail 30;throw 'Calibration failed'}
 $monitor.WaitForExit();if($monitor.ExitCode -ne 0){throw 'Sampler failed'}
 & $java -cp "$tools/classes" cinema.f5.F5Export "$dest/calibration.jfr" "$dest/export"
 if($LASTEXITCODE -ne 0){throw 'Export failed'}
 Get-Content "$dest/calibration.log" -Tail 6
}finally{
 Remove-Item Env:F5_CALIBRATION_PASSWORD,Env:DB_URL,Env:DB_PASSWORD -ErrorAction SilentlyContinue
 if($owned){docker stop $taskName|Out-Null}
}
