# Govee TV Backlight Sync

An Android TV app that makes a Govee TV Backlight 3 (H2A41) follow the picture on the screen.
The TV reads its own picture and sends the colours to the strip over Bluetooth, so the Govee
camera isn't needed for apps the TV can read. Once installed, Backlight Sync runs locally without a PC, cloud service or account.

**Early version, tested on one setup only.** This is not an official Govee app.

## Get started

Build from source on Linux or WSL. There is no official APK download yet.

```sh
git clone https://github.com/theoryofchao/govee-tv-backlight-sync.git
cd govee-tv-backlight-sync
./build.sh --test
```

The Java test suites need JDK 17 and a local loopback socket. They simulate the strip
protocol, debugging connection and Home Assistant server. Choose the next step for your equipment.

| What you have | What you can try |
|---|---|
| Android SDK | [Build a signed test APK](docs/setup.md#3-build-the-app) with Platform 34 and Build Tools 34.0.0 |
| Android 14+ device or emulator | [Install and run the video test](docs/setup.md#4-connect-the-computer-to-the-tv) with generated red and blue frames. No strip or screen sharing needed |
| Android TV or Google TV 14+ and an H2A41 | [Follow the full setup guide](docs/setup.md) to test live screen sync and camera fallback |

For the first live test, choose **Video** in Govee Home, close it, then open **Backlight Sync**
on the TV. Press **Turn on** and accept Android's screen-sharing prompt. Keep the recording
indicator visible and skip the optional startup permissions. Press **Turn off** to stop.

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

## Home Assistant integration (optional)

This is a custom integration built into the app, so there is nothing to install in Home Assistant. It lets your own
[Home Assistant](https://www.home-assistant.io/) server pass extra information to the app, for more precise checks than
the picture alone allows: which input the TV shows, whether a console is on, or anything else you have a sensor for.

You choose which sensors mean the camera is needed. It isn't tied to particular devices: any entity's state or attribute works, such as a console, a
karaoke machine, a set-top box or the TV's current input.

```
binary_sensor.console_on_tv; media_player.tv source = HDMI 1, HDMI 2
```

When a rule matches, the Govee camera takes over within a few seconds, whatever picture Android gives the app.
Otherwise, or when the server can't be reached, the app goes by the picture as usual. It only reads from Home
Assistant and never controls anything there. [How to set it up](docs/setup.md#optional-home-assistant).

Tested on the TCL QM8L with a rule for the TV's current app, which covers its HDMI inputs. Other sensors should work the
same way but haven't been tried on a TV.

## How it works

1. The screen is mirrored into a small video, decoded in memory and shrunk to 64x36 pixels.
2. Black bars are found from bright scenes and kept through dark ones.
3. The edge of the picture is split into 14 zones, one per strip segment, starting at the bottom
   left and going clockwise. The strongest colour in each zone wins, instead of an average.
4. Only the parts that changed are sent over Govee's encrypted Bluetooth protocol.

## Compatibility and feedback

| TV | Android | Strip | 1080p | 1440p and 4K | HDMI |
|---|---|---|---|---|---|
| TCL QM8L | 14 | H2A41, 75–85" | Smooth in Plex and YouTube | Slow during capture, camera fallback | Camera fallback |

Only confirmed setups are listed. Does your TV or box keep 4K playback smooth while the app
drives the strip? [Share a compatibility report](https://github.com/theoryofchao/govee-tv-backlight-sync/issues/new?template=compatibility.yml).
Partial results and failed tests are useful too.

- [Report a bug](https://github.com/theoryofchao/govee-tv-backlight-sync/issues/new?template=bug.yml) or [suggest a feature](https://github.com/theoryofchao/govee-tv-backlight-sync/issues/new?template=feature.yml).
- [Report security concerns privately](SECURITY.md). Keep keys, device identifiers, private media and raw logs out of public posts.
- [Contribute a change](CONTRIBUTING.md) or [see what changed](CHANGELOG.md). The maintainer reviews and merges pull requests manually.

## The recording icon

Android shows an indicator during screen capture. **Keep it visible** so you can tell when any app records the screen.

The app has an option to hide it, off by default and behind a warning, because Android only lets its
debugging system do this:

- It gives the app ADB access to the TV: enough to change settings, read data, and install or remove apps.
  The app only uses it to show or hide the icon (`RecordingIcon.java`, `Adb.java`).
- The icon is hidden for every app.
- Network debugging has to stay on (`adb tcpip 5555`, again after each TV restart).

Turning the option off brings the icon back and deletes the app's debugging key. For this option the app
only connects to the TV itself (127.0.0.1).

## Known limits

- **1440p and 4K video may be too heavy to follow.** The TV unpacks every full-size picture before shrinking it for the app. Expect a
  few slow seconds when such a video starts or resumes. A 4K Dolby Vision film in Plex had the
  same problem as YouTube.
- **HDMI inputs can't be followed.** Consoles and set-top boxes go straight to the panel, so Android never has
  the picture. Copy-protected apps are expected to be black as well. The Govee camera takes over for both.
- **The app overrides Govee Home** while it follows the screen. To use a scene or a fixed colour, turn the sync off first.
- **14 zones, not one per LED.** Small details at the edge of the picture don't show up separately.
- **There is some delay:** about 0.11-0.16 s to read the picture, plus Bluetooth.
- **Very dark scenes:** 8 seconds of fully black picture, or 20 seconds of nearly black picture,
  counts as "nothing to read", and the camera takes over.
- **After a TV restart**, `adb tcpip 5555` has to be run again. Only the icon option and `adb` itself need it.
- **Installing needs a computer** and `adb`.
- **Not tested yet:** a full-length film in one go, Netflix and other protected apps, and the icon option from start
  to finish on the TV (its debugging client was only tested from a PC).

What we ran into while building it, with measurements: [docs/findings.md](docs/findings.md).

## Security notes

- The picture is only handled in memory. It isn't saved or sent anywhere, and the strip receives segment colours. Diagnostics in
  logcat and the app-specific log file include timestamps, performance, picture brightness, bar sizes,
  Bluetooth signal strength, the Home Assistant entity that asked for the camera, and errors. Review excerpts before posting.
- Network access is used by two options, both off by default: the icon option reaches only the TV itself, and the Home
  Assistant option reaches only the server you enter. It reads the entities you choose and sends nothing about the picture.
- The Home Assistant token is kept in the app's private storage and can do whatever its user can, so use a separate
  user without administrator rights. Over `http` the token isn't encrypted, so the app only allows that to private addresses.
- The two keys in `Protocol.java` ship inside Govee's own app, are the same for every device, and were already
  public. They aren't tied to an account. They also mean that anyone in Bluetooth range can control these strips,
  with or without this app.
- `build.sh` signs with a throwaway key for your own TV. Don't publish APKs signed with it.

## Credits

The Bluetooth protocol was worked out by others. This app is a new implementation based on the notes in
[Fredde87/ha-govee-led-ble](https://github.com/Fredde87/ha-govee-led-ble) and
[teh-hippo/ha-govee-led-ble](https://github.com/teh-hippo/ha-govee-led-ble) (MIT).

Released under the [MIT license](LICENSE). Govee is a trademark of its owner, which has no part in this project.
