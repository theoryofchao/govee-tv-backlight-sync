# Govee TV Backlight Sync

An Android TV app that makes a Govee TV Backlight 3 (H2A41) follow the picture on the screen.
The TV reads its own picture and sends the colours to the strip over Bluetooth, so the Govee
camera isn't needed for apps the TV can read. No PC, cloud or account.

**Early version, tested on one setup only.** This is not an official Govee app.

## Tested setup

| | |
|---|---|
| TV | TCL QM8L (4K, Google TV, Android 14) |
| Backlight | Govee TV Backlight 3, model **H2A41**, for 75-85" TVs, firmware 1.00.17 |
| Strip | 14 segments the app can colour separately, 100 LED chips |
| Mounting | Starts at the bottom left (seen from the front) and runs clockwise |
| Look | "Extra vivid" colours, 75% brightness |

## Will it work for you?

- **TV:** the app isn't tied to TCL, but it only runs on Android TV or Google TV 14 or newer. TVs with another system,
  such as Samsung's, LG's, Roku or Apple TV, can't run it. Other Android TVs are untested and may have limits of their own.
- **Backlight:** only the H2A41. The app asks the strip how many segments it has, so other H2A41 sizes may work, but
  that's untested. Other models, or a strip mounted in another direction, need changes in the code.

## What it can follow

| On the TV | Who drives the backlight |
|---|---|
| Home screen, menus, Plex and YouTube in 1080p | This app |
| 1440p and 4K video that slows down when the TV copies it | The Govee camera, unless you turn that setting off |
| HDMI inputs (consoles, set-top boxes) | The Govee camera: Android doesn't get that picture |
| Copy-protected apps such as Netflix | Expected to be the Govee camera too (not tested) |

When the picture stays black for 8 seconds, the app puts the strip back in Govee's own video mode.

**1440p and 4K video:** on our TV, YouTube dropped from 30 to about 5 (1440p) or 2-3 (4K) pictures per second while the
screen was being read. The app
notices this within a few seconds, stops reading, and lets the camera take over. It can't see the screen after that, so it
checks again once the sound has been off for a few seconds. After choosing a lower quality, pause for about 10 seconds, or
turn the sync off and on. The button **When 4K video slows down** switches this off.

## How it works

1. The screen is mirrored into a small video, decoded in memory and shrunk to 64x36 pixels.
2. Black bars are found from bright scenes and kept through dark ones.
3. The edge of the picture is split into 14 zones, one per strip segment, starting at the bottom
   left and going clockwise. The strongest colour in each zone wins, instead of an average.
4. Only the parts that changed are sent over Govee's encrypted Bluetooth protocol.

## Tried it on something else?

Reports from other TVs, streaming boxes and strip sizes are very welcome as an issue. Useful to include:

- TV or box model and Android version
- Backlight model, size, and where the strip starts
- What you watched (app and resolution), and whether the video stayed smooth
- The last lines of the app's log (the setup guide shows how). Read them first and remove anything you don't want to share

What we'd most like to know: **can any Android TV or box follow 4K video without slowing it down?**

## Setup

Follow the [setup guide](docs/setup.md). In short:

1. Set up the strip in Govee Home, choose Video mode, then close Govee Home.
2. Build the app with `./build.sh` and install it on the TV with `adb`.
3. Give it three permissions with `adb`, so it can start by itself.
4. Open **Backlight Sync** on the TV and press **Turn on**.

To undo it all, uninstall the app.

## The recording icon

Android shows a "screen is being recorded" icon while the app runs. **Keep it unless it really bothers
you:** it warns you about every app, not just this one.

The app has an option to hide it, off by default and behind a warning, because Android only lets its
debugging system do this:

- It gives the app ADB access to the TV: enough to change settings, read data, and install or remove apps.
  The app only uses it to show or hide the icon (`RecordingIcon.java`, `Adb.java`).
- The icon is hidden for every app.
- Network debugging has to stay on (`adb tcpip 5555`, again after each TV restart).

Turning the option off brings the icon back and deletes the app's debugging key. The app has Android's
network permission for this option only. It connects to the TV itself (127.0.0.1) and nothing else.

To do it from a computer instead, without giving the app that access:

```sh
adb shell device_config put privacy media_projection_indicators_enabled false default
adb shell device_config delete privacy media_projection_indicators_enabled   # undo
```

The icon disappears at once, but Google's settings sync brings it back, sometimes within minutes. The app's
option repeats the change every 5 minutes; from a computer you'd have to schedule it yourself.

## Known limits

- **1440p and 4K video may be too heavy to follow.** The TV unpacks every full-size picture before shrinking it for the app. Expect a
  few slow seconds when such a video starts or resumes. A 4K Dolby Vision film in Plex had the
  same problem as YouTube.
- **HDMI inputs can't be followed.** Consoles and set-top boxes go straight to the panel, so Android never has
  the picture. Copy-protected apps are expected to be black as well. The Govee camera takes over for both.
- **The app overrides Govee Home** while it follows the screen. To use a scene or a fixed colour, turn the sync off first.
- **14 zones, not one per LED.** Small details at the edge of the picture don't show up separately.
- **There is some delay:** about 0.11-0.16 s to read the picture, plus Bluetooth.
- **Very dark scenes:** 8 seconds of fully black picture counts as "nothing to read", and the camera takes over.
- **After a TV restart**, `adb tcpip 5555` has to be run again. Only the icon option and `adb` itself need it.
- **Installing needs a computer** and `adb`.
- **Not tested yet:** a full-length film in one go, Netflix and other protected apps, and the icon option from start
  to finish on the TV (its debugging client was only tested from a PC).

What we ran into while building it, with measurements: [docs/findings.md](docs/findings.md).

## Security notes

- The picture is only handled in memory. It isn't saved or sent anywhere, and the log holds only speeds and events.
- Network access is used only by the icon option, and only to reach the TV itself.
- The two keys in `Protocol.java` ship inside Govee's own app, are the same for every device, and were already
  public. They aren't tied to an account. They also mean that anyone in Bluetooth range can control these strips,
  with or without this app.
- `build.sh` signs with a throwaway key for your own TV. Don't publish APKs signed with it.

## Credits

The Bluetooth protocol was worked out by others. This app is a new implementation based on the notes in
[Fredde87/ha-govee-led-ble](https://github.com/Fredde87/ha-govee-led-ble) and
[teh-hippo/ha-govee-led-ble](https://github.com/teh-hippo/ha-govee-led-ble) (MIT).

MIT licensed. Govee is a trademark of its owner, which has no part in this project.
