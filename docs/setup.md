# Setup guide

You have a Govee TV Backlight 3 that already works with the Govee Home app, and want it to follow the picture on
your TV. There's no ready-made download yet, so you build the app yourself. These steps come from the one setup we
tested, and haven't been followed from scratch on another computer or TV. Menu names vary by brand.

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

1. Download a [JDK 17 for Linux](https://adoptium.net/temurin/releases/?version=17) and Google's
   ["command line tools only"](https://developer.android.com/studio#command-line-tools-only), and unpack both.
2. Put the tools where the build script looks. Replace the two paths with yours:

   ```sh
   T=~/.local/share/govee-tv
   mkdir -p "$T"
   mv /path/to/unpacked/jdk-17-folder "$T/jdk"
   export JAVA_HOME="$T/jdk"
   /path/to/cmdline-tools/bin/sdkmanager --sdk_root="$T" "platforms;android-34" "build-tools;34.0.0" "platform-tools"
   mv "$T/platforms" "$T/plat"
   mv "$T/build-tools" "$T/bt"
   export PATH="$T/platform-tools:$PATH"    # adb
   ```

3. In this repository, run `./build.sh`. It runs the tests and creates `~/.local/share/govee-tv/out/glowsync.apk`.

Keep `debug.jks` in that folder. Without it, a later build can't be installed over this one.

## 4. Connect the computer to the TV

1. On the TV, open Settings > System > About and press OK on the **build number** seven times.
2. In the new **Developer options**, turn on **Wireless debugging** and choose **Pair device with pairing code**.
3. Use the address and code the TV shows. The two ports are different:

   ```sh
   adb pair TV_ADDRESS:PAIRING_PORT       # asks for the code
   adb connect TV_ADDRESS:DEBUGGING_PORT  # the port on the main Wireless debugging page
   adb devices                            # should list the TV as "device"
   ```

## 5. Install and allow

```sh
adb install -r -g ~/.local/share/govee-tv/out/glowsync.apk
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
2. Press **Turn on**. The status should become **Following the screen**.
3. Go to the home screen or play something colourful. The left and right sides should match the picture.
4. Switch to an HDMI input. After about 8 seconds, the Govee camera should take over.
5. Pick your **Brightness** and **Colours** in the app.
6. Restart the TV once. The sync should come back by itself.
7. Turn off **Wireless debugging** if you don't need it for anything else.

The sync stays on until you press **Turn off**. The app never switches the strip on or off, so do that in Govee Home
or with your smart home.

## If something doesn't work

| What you see | Try this |
|---|---|
| "couldn't reach the backlight" or "strip not heard" | Close Govee Home on all phones. Check the strip has power and the TV's Bluetooth is on. The app retries by itself |
| "Backlight is off" | Switch the strip on. The app checks about every 10 seconds |
| "Waiting for permission to read the screen" | Repeat step 5, or accept the question on the TV and choose the whole screen |
| Colours on the wrong side | The strip runs the other way or starts in another corner. That needs a code change for now |
| "The Govee camera is in charge" in a streaming app | The app probably blocks screen reading. Nothing can be done from here |
| "This video is too heavy to read" | The camera is in charge so 4K stays smooth. Choose a lower quality, or change **When 4K video slows down** in the app |
| Doesn't start after a restart | Repeat the `appops` commands |
| Govee Home changes don't stick | Press **Turn off** in Backlight Sync first |

More detail is in the log: `adb shell cat /sdcard/Android/data/local.glowsync/files/log.txt`

## Remove it

Press **Turn off** in the app, then run `adb uninstall local.glowsync`. The strip goes back to Govee's Video mode. If
you used the option to hide the recording icon, turn that off first.
