param([string]$Jar = "pulse-baseline.jar", [string]$Heap = "10G", [int]$Affinity = 0x00FF)
# Server pinned to logical CPUs 0-7 (Zen5 cores); bots go on 8-15.
Set-Location $PSScriptRoot\run
$args = @("-Xms$Heap","-Xmx$Heap","-XX:+UseG1GC","-XX:+ParallelRefProcEnabled","-XX:MaxGCPauseMillis=200",
  "-XX:+UnlockExperimentalVMOptions","-XX:+DisableExplicitGC","-XX:+AlwaysPreTouch","-XX:G1NewSizePercent=30",
  "-XX:G1MaxNewSizePercent=40","-XX:G1HeapRegionSize=8M","-XX:G1ReservePercent=20","-XX:G1HeapWastePercent=5",
  "-XX:G1MixedGCCountTarget=4","-XX:InitiatingHeapOccupancyPercent=15","-XX:G1MixedGCLiveThresholdPercent=90",
  "-XX:G1RSetUpdatingPauseTimePercent=5","-XX:SurvivorRatio=32","-XX:+PerfDisableSharedMem","-XX:MaxTenuringThreshold=1",
  "-Dcom.mojang.eula.agree=true","-jar",$Jar,"--nogui")
# PULSE_GC=zgc: generational ZGC (sub-millisecond pauses) instead of Aikar's G1 flags.
if ($env:PULSE_GC -eq "zgc") {
  $args = @("-Xms$Heap","-Xmx$Heap","-XX:+UseZGC","-XX:+AlwaysPreTouch","-XX:+PerfDisableSharedMem",
    "-Dcom.mojang.eula.agree=true","-jar",$Jar,"--nogui")
}
$p = Start-Process -FilePath "C:\Program Files\Java\jdk-25.0.2\bin\java.exe" -ArgumentList $args -NoNewWindow -PassThru -RedirectStandardOutput server-out.log -RedirectStandardError server-err.log
$p.ProcessorAffinity = [IntPtr]$Affinity
$p.Id | Out-File server.pid
Write-Output "server pid $($p.Id)"
