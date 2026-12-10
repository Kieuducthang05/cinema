$ErrorActionPreference='Stop'
$java='C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/bin'
$repo=(Resolve-Path "$PSScriptRoot/../..").Path
$dest="$repo/target/a4-f2-tools"
New-Item -ItemType Directory -Force "$dest/classes","$dest/calibration"|Out-Null
Copy-Item 'C:/Users/ADMIN/.m2/repository/net/bytebuddy/byte-buddy/1.18.11/byte-buddy-1.18.11.jar' "$dest/byte-buddy.jar"
Copy-Item 'C:/Users/ADMIN/.m2/repository/org/postgresql/postgresql/42.7.13/postgresql-42.7.13.jar' "$dest/postgresql.jar"
Copy-Item 'C:/Users/ADMIN/.m2/repository/com/zaxxer/HikariCP/7.0.2/HikariCP-7.0.2.jar' "$dest/hikari.jar"
$slf4j=Get-ChildItem 'C:/Users/ADMIN/.m2/repository/org/slf4j/slf4j-api' -Recurse -Filter 'slf4j-api-2*.jar'|Sort-Object FullName|Select-Object -Last 1
if(-not $slf4j){throw 'slf4j not cached'}
Copy-Item $slf4j.FullName "$dest/slf4j.jar"
$cp="$dest/byte-buddy.jar;$dest/postgresql.jar;$dest/hikari.jar;$dest/slf4j.jar"
& "$java/javac.exe" -cp $cp -d "$dest/classes" "$PSScriptRoot/F2Agent.java" "$PSScriptRoot/F2Export.java" "$PSScriptRoot/F2Calibration.java" "$PSScriptRoot/F2Monitor.java"
if($LASTEXITCODE -ne 0){throw 'Compilation failed'}
@'
Premain-Class: cinema.f2.F2Agent
Class-Path: byte-buddy.jar

'@ | Set-Content -Encoding ascii "$dest/MANIFEST.MF"
& "$java/jar.exe" cfm "$dest/f2-agent.jar" "$dest/MANIFEST.MF" -C "$dest/classes" .
if($LASTEXITCODE -ne 0){throw 'Agent packaging failed'}
$jfc=[xml](Get-Content 'C:/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot/lib/jfr/profile.jfc' -Raw)
foreach($name in @('jdk.InitialEnvironmentVariable','jdk.InitialSystemProperty','jdk.SystemProcess')){
 $e=$jfc.configuration.event|Where-Object name -eq $name
 if($e){($e.setting|Where-Object name -eq 'enabled').InnerText='false'}
}
foreach($name in @('jdk.SocketRead','jdk.ThreadPark','jdk.JavaMonitorEnter')){
 $e=$jfc.configuration.event|Where-Object name -eq $name
 ($e.setting|Where-Object name -eq 'threshold').InnerText='1 ms'
}
foreach($name in @('cinema.f2.Request','cinema.f2.Span')){
 $e=$jfc.CreateElement('event');$e.SetAttribute('name',$name)
 $s=$jfc.CreateElement('setting');$s.SetAttribute('name','enabled');$s.InnerText='true';[void]$e.AppendChild($s)
 $s=$jfc.CreateElement('setting');$s.SetAttribute('name','threshold');$s.InnerText='0 ms';[void]$e.AppendChild($s)
 [void]$jfc.configuration.AppendChild($e)
}
$jfc.Save("$dest/f2-profile.jfc")
Write-Output "BUILT $dest"
