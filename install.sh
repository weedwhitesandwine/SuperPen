#!/bin/bash
# Install the Linux side of SuperPen. Run with sudo:
#   sudo ./install.sh              superpen command, its helper, launcher entry and icon
#   sudo ./install.sh --inkflow    also the fix that lets Supernote's own InkFlow work over USB
# Everything goes under /usr/local (and /etc/udev/hwdb.d for --inkflow). ./uninstall.sh removes it.
set -euo pipefail
cd "$(dirname "$0")"
[ "$(id -u)" = 0 ] || { echo "Run with sudo: sudo $0 $*"; exit 1; }
P=/usr/local
install -Dm755 linux/superpen            "$P/bin/superpen"
install -Dm755 linux/fastlink.py         "$P/lib/superpen/fastlink.py"
install -Dm644 linux/superpen.desktop    "$P/share/applications/superpen.desktop"
install -Dm644 icon/superpen.svg         "$P/share/icons/hicolor/scalable/apps/superpen.svg"
gtk-update-icon-cache -q "$P/share/icons/hicolor" 2>/dev/null || true
update-desktop-database -q "$P/share/applications" 2>/dev/null || true
echo "Installed: superpen (run 'superpen pair' once, then 'superpen' each time)."
if [ "${1:-}" = --inkflow ]; then
    install -Dm644 linux/61-supernote-inkflow.hwdb /etc/udev/hwdb.d/61-supernote-inkflow.hwdb
    systemd-hwdb update
    echo "Installed the InkFlow USB fix. Unplug and replug the tablet."
fi
