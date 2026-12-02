$ErrorActionPreference='Stop'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$dest="$repo/target/a4-f2-tools"
$name='cinema-a4-f2-calibration-02'
$taskPassword=[Guid]::NewGuid().ToString('n')
if(docker ps -a --filter "name=^/$name`$" --format '{{.Names}}'){throw 'Calibration container exists'}
$owned=$false
try{
 docker run -d --name $name --label cinema.task=A4-F2 --cpus=2 --memory=1536m -p 127.0.0.1:15473:5432 -e POSTGRES_DB=cinema -e POSTGRES_USER=cinema -e "POSTGRES_PASSWORD=$taskPassword" postgres:17-alpine | Out-Null
 if($LASTEXITCODE -ne 0){throw 'Cannot start calibration DB'}
 $owned=$true
 for($i=0;$i -lt 60;$i++){docker exec $name pg_isready -U cinema -d cinema *> $null;if($LASTEXITCODE -eq 0){break};Start-Sleep -Milliseconds 250}
 $env:DB_URL='jdbc:postgresql://127.0.0.1:15473/cinema'
 $env:DB_PASSWORD=$taskPassword
 $monitor=Start-Process 'C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin/java.exe' -ArgumentList @('-cp',"$dest/classes;$dest/postgresql.jar",'cinema.f2.F2Monitor',"$dest/calibration/waits-jdbc.csv","$dest/calibration/no-stop",'12') -PassThru -WindowStyle Hidden -RedirectStandardOutput "$dest/calibration/sampler-jdbc.log" -RedirectStandardError "$dest/calibration/sampler-jdbc-error.log"
 $env:F2_CALIBRATION_PASSWORD=$taskPassword
 & 'C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin/java.exe' "-javaagent:$dest/f2-agent.jar" "-XX:StartFlightRecording=name=A4,settings=$dest/f2-profile.jfc,filename=$dest/calibration/calibration.jfr,dumponexit=true" -cp "$dest/classes;$dest/byte-buddy.jar;$dest/postgresql.jar;$dest/hikari.jar;$dest/slf4j.jar" cinema.f2.F2Calibration *> "$dest/calibration/calibration.log"
 if($LASTEXITCODE -ne 0){Get-Content "$dest/calibration/calibration.log" -Tail 30;throw 'Calibration failed'}
 $monitor.WaitForExit()
 if($monitor.ExitCode -ne 0){throw 'Calibration sampler failed'}
 & 'C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin/java.exe' -cp "$dest/classes" cinema.f2.F2Export "$dest/calibration/calibration.jfr" "$dest/calibration/export"
 if($LASTEXITCODE -ne 0){throw 'Calibration export failed'}
 Get-Content "$dest/calibration/calibration.log" -Tail 10
}finally{
 Remove-Item Env:F2_CALIBRATION_PASSWORD,Env:DB_URL,Env:DB_PASSWORD -ErrorAction SilentlyContinue
 if($owned){docker stop $name|Out-Null}
}
