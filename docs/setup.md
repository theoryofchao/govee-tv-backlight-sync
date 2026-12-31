# Setup guide

For live sync, start with a strip that already works in Govee Home. The steps below
come from one TV and menu names vary by brand. For Java tests or an Android video
test without a strip, [start at step 3](#3-build-the-app). The video test
ends at step 5. Use an Android 14 or newer device or emulator.

## 1. Check that it can work for you

| You need | How to check |
|---|---|
| A TV that runs **Android TV or Google TV, version 14 or newer** | Settings > System > About. Other systems, such as Samsung's, LG's, Roku and Apple TV, can't run this app |
| **Govee TV Backlight 3, model H2A41** | The model number in Govee Home or on the control box. The app looks for this model only |
| The strip starting at the **bottom left, running clockwise** (seen from the front) | Look behind the TV. Otherwise the colours end up in the wrong places |
| A Linux computer, or Windows with WSL, on the same network | Only for building and installing |

The app isn't tied to one TV brand, but only a TCL QM8L has been tested.

## 2. Prepare the strip in Govee Home

1. Set up the strip and its camera as Govee describes, including the camera calibration.
2. Choose **Video** mode and set it the way you like. This is what you get for HDMI inputs and other pictures the
   app can't read. The app remembers these settings if the strip is in Video mode when it first connects.
3. Leave the strip **on**, then **close Govee Home completely** on every phone. It can keep the app from connecting.

Keep the camera plugged in if you want colours for consoles and other HDMI devices.

## 3. Build the app

Use Bash on Linux or WSL. From the repository root, with JDK 17 on your PATH or
`JAVA_HOME` set to the JDK directory, run `./build.sh --test`. All suites should pass.
This needs no Android SDK or hardware. The ADB and Home Assistant tests open temporary loopback sockets.

For the APK, use the standard Android SDK layout. Set `ANDROID_HOME` to your SDK directory.
Install SDK Platform 34, Build Tools 34.0.0 and Platform Tools with Android Studio or
[Google's sdkmanager](https://developer.android.com/tools/sdkmanager). For example, with
the command-line tools installed in the SDK's `cmdline-tools/latest` directory, run

```sh
export ANDROID_HOME="$HOME/Android/Sdk"  # adjust for your installation
export PATH="$ANDROID_HOME/platform-tools:$PATH"
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$ANDROID_HOME" \
  "platforms;android-34" "build-tools;34.0.0" "platform-tools"
./build.sh
```

The build runs the tests, signs the APK and verifies it. Keep the generated
`~/.local/share/govee-tv/debug.jks` private so you can install updates over your build.
`GOVEE_TV_TOOLS` overrides this directory for both the key and the `out/` folder.
The old `jdk/`, `plat/` and `bt/` layout still works with `ANDROID_HOME` and `ANDROID_SDK_ROOT` unset.

## 4. Connect the computer to the TV

For a local Android 14+ emulator already listed by `adb devices`, skip to step 5.
If several devices are connected, set `ANDROID_SERIAL` to the intended serial before installing.

1. On the TV, open Settings > System > About and press OK on the **build number** seven times.
2. In the new **Developer options**, turn on **Wireless debugging** and choose **Pair device with pairing code**.
3. Use the address and code the TV shows. The two ports are different:

   ```sh
   adb pair TV_ADDRESS:PAIRING_PORT       # asks for the code
   adb connect TV_ADDRESS:DEBUGGING_PORT  # the port on the main Wireless debugging page
   adb devices                            # should list the TV as "device"
   ```

## 5. Install and test

Install on your own test device. The `-g` option grants runtime permissions including nearby devices and notifications.

```sh
adb install -r -g "${GOVEE_TV_TOOLS:-$HOME/.local/share/govee-tv}/out/glowsync.apk"
adb shell am start -n local.glowsync/.MainActivity
```

**Without a strip**, leave sync off and run this synthetic video test. It uses the
device's AVC encoder and decoder without capturing your screen or scanning Bluetooth.
The service still needs the runtime grants above. Check the latest result after about five seconds.

```sh
adb shell am start-foreground-service -n local.glowsync/.SyncService -a check-video
sleep 5
adb logcat -d -s GlowSync:I | tail -n 5
```

Look for a new `Self-test` line with a positive frame count, red on the left and blue on the right.
A `STOPPED` line indicates an error. Some emulator images lack suitable codecs.
This test does not verify screen capture, BLE or performance during playback.

**With a strip**, skip to step 6 for a first run. The app selects the first nearby H2A41 it hears.
Only test with your own strip in range. Accept Android's screen-sharing prompt when ready.
[Android may ask again for each session](https://developer.android.com/media/grow/media-projection).

### Optional automatic startup

The following settings worked on the tested TV. They can allow ongoing screen access and
background startup. Skip them for manual testing. Other firmware may reject or ignore them.

```sh
adb shell appops set local.glowsync PROJECT_MEDIA allow
adb shell appops set local.glowsync SYSTEM_ALERT_WINDOW allow
adb shell appops set local.glowsync AUTO_START allow     # TCL only; an error on other brands is fine
```

| Permission | Why |
|---|---|
| `PROJECT_MEDIA` | Read the screen without asking each time |
| `SYSTEM_ALERT_WINDOW` | Start reading again after a TV restart. The app draws nothing over other apps |
| `AUTO_START` | TCL blocks apps from starting by themselves without it |

## 6. Turn it on and check

1. Open **Backlight Sync** on the TV. If it isn't on the home screen, look under Settings > Apps > See all apps.
2. Press **Turn on** and accept the screen-sharing prompt if shown. The status should become **Following the screen**.
3. Go to the home screen or play something colourful. The left and right sides should match the picture.
4. Switch to an HDMI input. After about 8 seconds, the Govee camera should take over. If the TV keeps a small
   badge or icon on screen, it takes about 20 seconds.
5. Pick your **Brightness** and **Colours** in the app. For brightness, choose a preset or **Other** to type 1 to 100.
6. If testing automatic startup, restart once and check whether sync resumes.
7. Turn off **Wireless debugging** if you don't need it for anything else.

The sync stays on until you press **Turn off**. The app never switches the strip on or off, so do that in Govee Home
or with your smart home.

## Optional: Home Assistant

Useful if the camera doesn't always take over on HDMI inputs. You choose which of your own sensors mean the camera is needed.

1. In Home Assistant, add a separate user without administrator rights and sign in as that user.
2. Under the user's profile > Security, create a **long-lived access token**.
3. In Backlight Sync, choose **Home Assistant** and enter the server's address, your rules and the token.
   The Google TV app on a phone can paste text into the fields.
4. With the sync on, the button shows whether a rule wants the camera, and which entity it was.

Separate rules with `;`, at most 10. The camera takes over when any of them matches:

| Rule | The camera takes over when |
|---|---|
| `binary_sensor.console_on_tv` | the state is `on` |
| `media_player.console = on, playing` | the state is one of these |
| `media_player.tv source = HDMI 1, HDMI 2` | the attribute `source` is one of these |
| `media_player.tv app_id = com.tcl.tv` | a TCL TV shows any HDMI input (Android TV Remote integration) |

Prefer a sensor for what the **TV shows**. A console that is on while you watch something else also counts as a match.
You can see states and attributes under Settings > Tools > States (Developer tools in older versions). When no rule
matches, or the server can't be reached, the app goes by the picture as usual.

**Disconnect** in the same form deletes the details from the TV. Also delete the token in Home Assistant.

## If something doesn't work

| What you see | Try this |
|---|---|
| "couldn't reach the backlight" or "strip not heard" | Close Govee Home on all phones. Check the strip has power and the TV's Bluetooth is on. The app retries by itself |
| "Backlight is off" | Switch the strip on. The app checks about every 10 seconds |
| "Waiting for permission to read the screen" | Accept the prompt on the TV and choose the whole screen |
| Colours on the wrong side | The strip runs the other way or starts in another corner. That needs a code change for now |
| "The Govee camera is in charge" in a streaming app | The app probably blocks screen reading. Nothing can be done from here |
| "This video is too heavy to read" | The camera is in charge so 4K stays smooth. Choose a lower quality, or change **When 4K video slows down** in the app |
| "Home Assistant refused the token" | Create a new token and enter it. The app stops asking until then |
| Doesn't start after a restart | Repeat the `appops` commands |
| Govee Home changes don't stick | Press **Turn off** in Backlight Sync first |

Review logs locally and redact timestamps, device identifiers, Home Assistant entity names, paths and network details before sharing any excerpt. To inspect the log, run `adb shell cat /sdcard/Android/data/local.glowsync/files/log.txt`

## Share results

Use the [compatibility form](https://github.com/theoryofchao/govee-tv-backlight-sync/issues/new?template=compatibility.yml)
for hardware results. Run `git rev-parse --short HEAD` in your checkout to identify the tested commit.
Mention local modifications and distinguish app-driven colours from the camera taking over.

## Remove it

Press **Turn off** in the app, then run `adb uninstall local.glowsync`. The strip goes back to Govee's Video mode. If
you used the option to hide the recording icon, turn that off first.
