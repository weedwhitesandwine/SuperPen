<p align="center"><img src="icon/superpen.svg" width="120" alt="SuperPen icon"></p>

# SuperPen

Use your **Supernote as a wireless pen tablet for Linux**, over Bluetooth.

Supernote's own InkFlow app turns the tablet into a drawing tablet, but only over a USB cable and only with Windows or macOS. SuperPen does it over Bluetooth, with Linux. You draw on the Supernote and the cursor moves on your computer, with pen pressure, the eraser and the pen's side button. Nothing is drawn on the tablet itself.

To the computer it looks like an ordinary Bluetooth pen tablet, so no driver is needed and it works on any desktop, Wayland or X11. It has been tested with GIMP, which handles it perfectly, and Inkscape. Pinta on Wayland only draws the start of each stroke; GIMP gets the same pen data, so that's Pinta's own pen handling.

*Not made by or affiliated with Ratta / Supernote.*

## What you need

- **A Supernote Manta or Nomad** (A5 X2 / A6 X2) with **Sideloading** switched on (Settings → Security & Privacy → Sideloading). Tested on a Manta and a Nomad running Chauvet 3.31.45. Other Android 9+ tablets with a pen may work too; the tablet's Bluetooth has to support acting as a "HID device", and the Supernote's does.
- **A Linux computer with Bluetooth**, BlueZ (`bluetoothctl`), Python 3 and polkit (`pkexec`). Almost every desktop Linux has these already.

## Install

**On the tablet**, the app goes on with `adb` over the USB cable. (Copying the APK to the tablet and tapping it doesn't work: Supernote's file manager won't install apps.)

1. Install adb on the computer if you don't have it: `sudo pacman -S android-tools` (Arch), `sudo apt install adb` (Debian/Ubuntu) or `sudo dnf install android-tools` (Fedora).
2. Download `SuperPen.apk` from the [latest release](../../releases/latest).
3. On the tablet, switch on **Settings → Security & Privacy → Sideloading**, then plug it into the computer. If it asks to allow USB debugging, tap **Allow**.
4. Run `adb install SuperPen.apk` (from the folder you downloaded it to). It says **Success**.

**On the computer:**

```
git clone https://github.com/weedwhitesandwine/SuperPen.git
cd SuperPen
sudo ./install.sh
```

This adds the `superpen` command, a **SuperPen** entry in your app launcher, and its icon, all under `/usr/local`. `sudo ./uninstall.sh` removes them again.

## First time: pair the tablet

1. On the tablet, turn Bluetooth on, open **SuperPen**, tap **Pair**, then **Allow**. That makes the tablet visible to other devices for two minutes. (Supernote's own Bluetooth page does not.)
2. On the computer, run `superpen pair` in a terminal and pick your tablet from the list. If it isn't listed, press Enter to look again.
3. Tap **Pair** on the tablet when it asks, and type your password on the computer when asked. It connects straight away, and you can draw.

## Every time

1. On the tablet, turn Bluetooth on and open **SuperPen**.
2. On the computer, open **SuperPen** from the app launcher (or run `superpen`) and type your password when asked.
3. Draw. To finish, tap **Close** in the app. (Supernote's home button only covers the app and leaves it connected.)

`superpen off` hangs up from the computer end, and `superpen list` shows your tablets.

**Why the password?** By default Linux checks a Bluetooth tablet for new pen positions only about every 25 ms, which makes drawing jerky. SuperPen asks the Bluetooth chip to check this one connection every 2.5 ms instead, and that needs administrator rights. The setting only lasts as long as the connection, so it's asked for each time you connect.

## Settings on the tablet

Tap **Settings** in the app:

<p align="center"><img src="docs/settings.png" width="360" alt="SuperPen settings screen"></p>

- **Pen area**: use the whole screen, or a box shaped like your monitor (16:10, 16:9, 4:3, 3:2), or a custom box. Drag its corners to resize it and drag the middle to move it. The pen does nothing outside the box.
- **Which way up**: upright, or the tablet turned on its side either way, so you can use the long edge as the width.
- **Side button**: hold it to erase (the default, handy for pens with no eraser end), make it a right-click, or switch it off.

## Supernote's own InkFlow over USB on Linux

If you'd rather use Supernote's InkFlow with the cable: Linux already sees the tablet, but ignores it because it doesn't report its size. `sudo ./install.sh --inkflow` adds a one-line fix (`linux/61-supernote-inkflow.hwdb`). Then replug the tablet and open InkFlow.

## If something goes wrong

- **"Couldn't reach a tablet"**: SuperPen must be open on the tablet's screen, with Bluetooth on. Android disconnects it whenever another app is in front.
- **Drawing feels jerky**: the fast setting wasn't applied (you cancelled the password, or the tablet reconnected). Run `superpen` again.
- **The cursor moves but nothing draws**: check that your program is set to use a pen or tablet. GIMP, for example, needs its input device set under *Edit → Input Devices*.
- **The side button doesn't erase in Inkscape**: turn on *Edit → Preferences → Input/Output → Input devices → Switch tool based on tablet device* and restart Inkscape. The first time, pick the Eraser tool once while holding the button; Inkscape remembers it.
- **Starting again**: `bluetoothctl remove <address>` forgets the pairing. Then delete the line from `~/.config/superpen/tablets` and run `superpen pair` again.

## How it works

- **The app on the tablet** (`android/`) registers with Android as a Bluetooth HID pen digitizer, the same kind of device as a Bluetooth drawing tablet. It describes the tablet's real size, reads the pen from Android, and sends position, pressure, eraser and button about 125 times a second. It never draws on the e-ink screen.
- **On the computer** the kernel's ordinary Bluetooth HID support turns that into a pen tablet, so no driver is needed. `superpen` connects to the tablet and runs `fastlink.py` as root to shorten the Bluetooth polling interval (HCI QoS Setup, 2.5 ms) and turn off power-saving naps (sniff mode) for that one link.

## Building the app yourself

You need a JDK (17 or newer) and the Android SDK with build-tools 35.0.0 and platform android-35. No Gradle is needed:

```
ANDROID_HOME=~/Android/Sdk android/build.sh
```

This produces `android/build/SuperPen.apk`, signed with a throwaway key unless you set `SUPERPEN_KEYSTORE` and `SUPERPEN_KS_PASS`.

## Licence

MIT. See [LICENSE](LICENSE).
