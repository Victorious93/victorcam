#!/usr/bin/env bash
# victorcam-receive.sh: receive the VictorCam stream-out feed on a Linux or macOS PC.
#
# VictorCam (the phone) is always the sender. This helper is the receiver: it listens for SRT or
# RTMP, or pulls the phone's local MJPEG preview, and then shows it, records it, feeds a Linux
# v4l2loopback virtual webcam, or prints the exact OBS Media Source settings.
#
# Needs: ffmpeg (and ffplay for --play). Optional: v4l2loopback (Linux webcam), mediamtx.
# User-owned content only. Not for fraud, KYC or biometric bypass, or impersonation.
#
# Examples:
#   scripts/victorcam-receive.sh srt --obs                 # print OBS settings, phone URL
#   scripts/victorcam-receive.sh srt --play                # watch it in ffplay
#   scripts/victorcam-receive.sh srt --v4l2 /dev/video10   # becomes a webcam for Zoom/Meet/OBS
#   scripts/victorcam-receive.sh rtmp --record demo.mkv    # save what the phone sends
#   scripts/victorcam-receive.sh mjpeg --url 'http://192.168.1.9:8080/stream.mjpg?k=...' --play
#   scripts/victorcam-receive.sh mediamtx                  # one server for RTMP+SRT+RTSP (needs mediamtx)
set -euo pipefail

MODE="${1:-}"
[ $# -gt 0 ] && shift
PORT=""
ACTION="obs"
V4L2_DEV=""
RECORD_FILE=""
MJPEG_URL=""
APP_PATH="live/victorcam"
LATENCY_MS=120
DRY_RUN=0
ONCE=0

usage() {
  cat <<'EOF'
Usage: victorcam-receive.sh <srt|rtmp|mjpeg|mediamtx> [options]
  --port N          listen port (srt 9000, rtmp 1935)
  --obs             print OBS Media Source settings (default)
  --play            show the feed in ffplay
  --v4l2 DEVICE     write into a v4l2loopback device, e.g. /dev/video10 (Linux)
  --record FILE     save the incoming stream to FILE (.mkv or .ts recommended)
  --url URL         mjpeg mode: the phone's MJPEG link from VictorCam (includes ?k=...)
  --path APP/NAME   rtmp app and stream name (default live/victorcam)
  --latency MS      srt latency in milliseconds (default 120)
  --once            exit after the first session instead of waiting for the phone again
  --dry-run         print the commands without running them
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --port) PORT="$2"; shift 2 ;;
    --obs) ACTION="obs"; shift ;;
    --play) ACTION="play"; shift ;;
    --v4l2) ACTION="v4l2"; V4L2_DEV="$2"; shift 2 ;;
    --record) ACTION="record"; RECORD_FILE="$2"; shift 2 ;;
    --url) MJPEG_URL="$2"; shift 2 ;;
    --path) APP_PATH="$2"; shift 2 ;;
    --latency) LATENCY_MS="$2"; shift 2 ;;
    --once) ONCE=1; shift ;;
    --dry-run) DRY_RUN=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
  esac
done

lan_ip() {
  local ip=""
  if command -v hostname >/dev/null 2>&1; then ip="$(hostname -I 2>/dev/null | awk '{print $1}')" || true; fi
  if [ -z "$ip" ] && command -v ipconfig >/dev/null 2>&1; then
    ip="$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || true)"
  fi
  echo "${ip:-<this-PC-IP>}"
}

need() {
  command -v "$1" >/dev/null 2>&1 || { echo "Missing '$1'. Install it first (see docs/STREAM_OUT.md)." >&2; exit 1; }
}

run() {
  echo "+ $*"
  if [ "$DRY_RUN" -eq 0 ]; then "$@"; fi
}

case "$MODE" in
  srt)
    PORT="${PORT:-9000}"
    # ffmpeg's SRT latency option is in microseconds.
    IN="srt://0.0.0.0:${PORT}?mode=listener&latency=$((LATENCY_MS * 1000))"
    PHONE_URL="srt://$(lan_ip):${PORT}"
    ;;
  rtmp)
    PORT="${PORT:-1935}"
    IN="rtmp://0.0.0.0:${PORT}/${APP_PATH}"
    PHONE_URL="rtmp://$(lan_ip):${PORT}/${APP_PATH}"
    ;;
  mjpeg)
    [ -n "$MJPEG_URL" ] || { echo "mjpeg mode needs --url (copy the MJPEG link from VictorCam)" >&2; exit 2; }
    IN="$MJPEG_URL"
    PHONE_URL="(phone serves the preview; nothing to type on the phone)"
    ;;
  mediamtx)
    need mediamtx
    IP="$(lan_ip)"
    echo "MediaMTX accepts the phone on any of these (pick one in VictorCam):"
    echo "  rtmp://${IP}:1935/victorcam"
    echo "  srt://${IP}:8890?streamid=publish:victorcam"
    echo "  rtsp://${IP}:8554/victorcam"
    echo "Then in OBS: Sources > + > Media Source > untick Local File > Input: rtsp://127.0.0.1:8554/victorcam"
    run mediamtx
    exit 0
    ;;
  ""|-h|--help) usage; exit 0 ;;
  *) echo "Unknown mode '$MODE' (use srt, rtmp, mjpeg or mediamtx)" >&2; exit 2 ;;
esac

echo "VictorCam receiver: mode=$MODE"
echo "In VictorCam, set Stream URL to: $PHONE_URL"

if [ "$ACTION" = "obs" ]; then
  FORMAT="(leave empty)"
  [ "$MODE" = "mjpeg" ] && FORMAT="mpjpeg"
  cat <<EOF

OBS (any OS): Sources > + > Media Source
  - untick "Local File"
  - Input: $IN
  - Input Format: $FORMAT
  - tick "Restart playback when source becomes active"; Network Buffering: 0-1 MB for low delay
Then OBS > Start Virtual Camera turns it into a PC webcam for Zoom, Meet, Teams and others.
EOF
  if [ "$MODE" = "rtmp" ]; then
    echo "Note: OBS cannot listen for RTMP by itself. Use 'srt' mode, run this script with --v4l2/--record/--play, or use 'mediamtx'."
  fi
  exit 0
fi

need ffmpeg
LISTEN=()
[ "$MODE" = "rtmp" ] && LISTEN=(-listen 1)
LOWLAT=(-fflags nobuffer -flags low_delay)

session() {
  case "$ACTION" in
    play)
      need ffplay
      run ffplay -hide_banner "${LOWLAT[@]}" "${LISTEN[@]}" -i "$IN" -window_title "VictorCam ($MODE)"
      ;;
    v4l2)
      if [ ! -e "$V4L2_DEV" ] && [ "$DRY_RUN" -eq 0 ]; then
        echo "$V4L2_DEV not found. Load it: sudo modprobe v4l2loopback video_nr=10 card_label=VictorCam exclusive_caps=1" >&2
        exit 1
      fi
      run ffmpeg -hide_banner "${LOWLAT[@]}" "${LISTEN[@]}" -i "$IN" -an -vf format=yuv420p -f v4l2 "$V4L2_DEV"
      ;;
    record)
      run ffmpeg -hide_banner -y "${LISTEN[@]}" -i "$IN" -c copy "$RECORD_FILE"
      ;;
  esac
}

if [ "$ONCE" -eq 1 ] || [ "$DRY_RUN" -eq 1 ] || [ "$MODE" = "mjpeg" ] || [ "$ACTION" = "record" ]; then
  session
else
  echo "Waiting for the phone. Ctrl+C to quit; the receiver restarts after each session."
  while true; do session || true; sleep 1; done
fi
