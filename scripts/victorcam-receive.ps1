<#
.SYNOPSIS
  Receive the VictorCam stream-out feed on a Windows PC.

.DESCRIPTION
  VictorCam (the phone) is the sender. This helper listens for SRT or RTMP, or pulls the phone's
  local MJPEG preview, then shows it in ffplay, records it, or prints the OBS Media Source settings.
  For a Windows webcam, add the feed to OBS and press "Start Virtual Camera".
  Needs ffmpeg/ffplay on PATH (for example: winget install Gyan.FFmpeg). Optional: mediamtx.
  User-owned content only. Not for fraud, KYC or biometric bypass, or impersonation.

.EXAMPLE
  .\victorcam-receive.ps1 -Mode srt                 # print OBS settings and the phone URL
.EXAMPLE
  .\victorcam-receive.ps1 -Mode srt -Play           # watch it in ffplay
.EXAMPLE
  .\victorcam-receive.ps1 -Mode rtmp -Record demo.mkv
.EXAMPLE
  .\victorcam-receive.ps1 -Mode mjpeg -Url 'http://192.168.1.9:8080/stream.mjpg?k=...' -Play
#>
param(
  [Parameter(Mandatory = $true)][ValidateSet('srt', 'rtmp', 'mjpeg', 'mediamtx')][string]$Mode,
  [int]$Port = 0,
  [switch]$Play,
  [string]$Record = '',
  [string]$Url = '',
  [string]$AppPath = 'live/victorcam',
  [int]$LatencyMs = 120,
  [switch]$DryRun
)
$ErrorActionPreference = 'Stop'

function Get-LanIp {
  try {
    $ip = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction Stop |
      Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' } |
      Select-Object -First 1 -ExpandProperty IPAddress
    if ($ip) { return $ip }
  } catch { }
  return '<this-PC-IP>'
}

function Assert-Tool([string]$exe) {
  if (-not (Get-Command $exe -ErrorAction SilentlyContinue)) {
    throw "Missing '$exe'. Install it first (see docs/STREAM_OUT.md)."
  }
}

function Invoke-Tool([string]$exe, [string[]]$argv) {
  Write-Host ('+ ' + $exe + ' ' + ($argv -join ' '))
  if (-not $DryRun) { & $exe @argv }
}

$ip = Get-LanIp
switch ($Mode) {
  'srt' {
    if ($Port -eq 0) { $Port = 9000 }
    $in = "srt://0.0.0.0:$($Port)?mode=listener&latency=$($LatencyMs * 1000)"
    $phone = "srt://$($ip):$($Port)"
  }
  'rtmp' {
    if ($Port -eq 0) { $Port = 1935 }
    $in = "rtmp://0.0.0.0:$($Port)/$AppPath"
    $phone = "rtmp://$($ip):$($Port)/$AppPath"
  }
  'mjpeg' {
    if (-not $Url) { throw 'mjpeg mode needs -Url (copy the MJPEG link from VictorCam)' }
    $in = $Url
    $phone = '(phone serves the preview; nothing to type on the phone)'
  }
  'mediamtx' {
    Assert-Tool 'mediamtx'
    Write-Host 'MediaMTX accepts the phone on any of these (pick one in VictorCam):'
    Write-Host "  rtmp://$($ip):1935/victorcam"
    Write-Host "  srt://$($ip):8890?streamid=publish:victorcam"
    Write-Host "  rtsp://$($ip):8554/victorcam"
    Write-Host 'Then in OBS: Media Source, untick Local File, Input: rtsp://127.0.0.1:8554/victorcam'
    Invoke-Tool 'mediamtx' @()
    return
  }
}

Write-Host "VictorCam receiver: mode=$Mode"
Write-Host "In VictorCam, set Stream URL to: $phone"
Write-Host 'Allow the port through Windows Defender Firewall when Windows asks (private networks only).'

$listen = @()
if ($Mode -eq 'rtmp') { $listen = @('-listen', '1') }

if ($Play) {
  Assert-Tool 'ffplay'
  Invoke-Tool 'ffplay' (@('-hide_banner', '-fflags', 'nobuffer', '-flags', 'low_delay') + $listen + @('-i', $in, '-window_title', "VictorCam ($Mode)"))
} elseif ($Record) {
  Assert-Tool 'ffmpeg'
  Invoke-Tool 'ffmpeg' (@('-hide_banner', '-y') + $listen + @('-i', $in, '-c', 'copy', $Record))
} else {
  $fmt = '(leave empty)'
  if ($Mode -eq 'mjpeg') { $fmt = 'mpjpeg' }
  Write-Host ''
  Write-Host 'OBS: Sources > + > Media Source'
  Write-Host '  - untick "Local File"'
  Write-Host "  - Input: $in"
  Write-Host "  - Input Format: $fmt"
  Write-Host '  - tick "Restart playback when source becomes active"; Network Buffering 0-1 MB'
  Write-Host 'Then OBS > Start Virtual Camera makes it a webcam for Zoom, Meet, Teams and others.'
  if ($Mode -eq 'rtmp') { Write-Host 'Note: OBS cannot listen for RTMP by itself. Use -Mode srt, -Play or -Record, or -Mode mediamtx.' }
}
