#!/usr/bin/env bash
# Optional helper to run INSIDE the user's NetHunter Kali desktop terminal.
# Usage: ./nethunter-dpi-sync.sh [DPI] [WIDTHxHEIGHT]
set -euo pipefail
DPI="${1:-160}"
MODE="${2:-}"

if ! [[ "$DPI" =~ ^[0-9]+$ ]] || (( DPI < 72 || DPI > 320 )); then
  echo "DPI must be an integer between 72 and 320." >&2
  exit 2
fi

if command -v xfconf-query >/dev/null 2>&1; then
  xfconf-query -c xsettings -p /Xft/DPI --create -t int -s "$((DPI * 1024))" 2>/dev/null || \
    xfconf-query -c xsettings -p /Xft/DPI -s "$((DPI * 1024))"
  echo "XFCE Xft DPI set to ${DPI}."
else
  echo "xfconf-query not found; skipping XFCE DPI setting."
fi

if [[ -n "$MODE" ]]; then
  if ! [[ "$MODE" =~ ^[0-9]{3,4}x[0-9]{3,4}$ ]]; then
    echo "Resolution must look like 1080x1920 or 1920x1080." >&2
    exit 2
  fi
  if ! command -v xrandr >/dev/null 2>&1; then
    echo "xrandr not found; cannot change the desktop resolution." >&2
    exit 1
  fi
  OUTPUT="$(xrandr | awk '/ connected/{print $1; exit}')"
  if [[ -z "$OUTPUT" ]]; then
    echo "No connected X11 display output was found." >&2
    exit 1
  fi
  xrandr --output "$OUTPUT" --mode "$MODE" 2>/dev/null || {
    echo "The requested mode is not available on $OUTPUT. Available modes:" >&2
    xrandr --query | sed -n '/ connected/,/ disconnected/p' >&2
    exit 1
  }
  echo "Resolution set to ${MODE} on ${OUTPUT}."
fi

echo "If your desktop does not update immediately, restart the VNC/KeX desktop session."
