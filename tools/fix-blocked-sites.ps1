# AdRaid PC fix: some internet providers can't reach certain Cloudflare IPs
# (e.g. cimanow's watch gate rm.freex2line.online -> 188.114.96.6). Any
# Cloudflare IP can serve any Cloudflare site, so this points such domains at
# one that answers, via the Windows hosts file. Lines are tagged "# AdRaid".
#
#   fix-blocked-sites.ps1                 fix the default domains
#   fix-blocked-sites.ps1 a.com b.net     fix these domains
#   fix-blocked-sites.ps1 -Undo           remove every AdRaid line
param([string[]]$Domains = @('rm.freex2line.online'), [switch]$Undo)

$hosts = "$env:SystemRoot\System32\drivers\etc\hosts"
$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
  # Re-launch elevated (Windows shows a UAC prompt) and wait for it.
  $argList = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$PSCommandPath`"")
  if ($Undo) { $argList += '-Undo' } else { $argList += $Domains }
  $exe = (Get-Process -Id $PID).Path
  Start-Process $exe -Verb RunAs -ArgumentList $argList -Wait
  exit
}

$candidates = @('172.67.73.241', '104.26.10.137', '104.26.11.137')

function Test-Port443([string]$ip) {
  $c = New-Object System.Net.Sockets.TcpClient
  try { return $c.ConnectAsync($ip, 443).Wait(2000) -and $c.Connected } catch { return $false } finally { $c.Dispose() }
}

$lines = @(Get-Content $hosts -ErrorAction SilentlyContinue)
if ($Undo) {
  $lines | Where-Object { $_ -notmatch '#\s*AdRaid\s*$' } | Set-Content $hosts -Encoding ascii
  ipconfig /flushdns | Out-Null
  Write-Host 'AdRaid: all hosts-file fixes removed.'
  Start-Sleep 3
  exit
}

foreach ($d in $Domains) {
  $lines = @($lines | Where-Object { $_ -notmatch "\s$([regex]::Escape($d))\s+#\s*AdRaid\s*$" })
  $ips = @(Resolve-DnsName $d -Type A -DnsOnly -ErrorAction SilentlyContinue | Where-Object IPAddress | ForEach-Object IPAddress)
  if (-not $ips) { Write-Host "$d : not found in DNS, skipped"; continue }
  if (@($ips | Where-Object { Test-Port443 $_ }).Count) { Write-Host "$d : reachable ($($ips -join ', ')), nothing to fix"; continue }
  $good = $candidates | Where-Object { Test-Port443 $_ } | Select-Object -First 1
  if (-not $good) { Write-Host "$d : blocked, and no working Cloudflare IP found"; continue }
  $lines += "$good $d # AdRaid"
  Write-Host "$d : blocked ($($ips -join ', ')) -> fixed via $good"
}
$lines | Set-Content $hosts -Encoding ascii
ipconfig /flushdns | Out-Null
Write-Host 'Done. Restart the browser if the page still does not open.'
Start-Sleep 4
