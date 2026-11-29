#!/bin/bash
# Remove what install.sh put in place. Run with sudo. Your list of paired tablets
# (~/.config/superpen) and the Bluetooth pairings themselves are left alone.
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "Run with sudo: sudo $0"; exit 1; }
P=/usr/local
rm -f "$P/bin/superpen" "$P/share/applications/superpen.desktop" "$P/share/icons/hicolor/scalable/apps/superpen.svg"
rm -rf "$P/lib/superpen"
if [ -f /etc/udev/hwdb.d/61-supernote-inkflow.hwdb ]; then
    rm -f /etc/udev/hwdb.d/61-supernote-inkflow.hwdb
    systemd-hwdb update
fi
gtk-update-icon-cache -q "$P/share/icons/hicolor" 2>/dev/null || true
echo "SuperPen removed."
