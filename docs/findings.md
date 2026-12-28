# What we found

Measured on 27 December 2026 with a TCL QM8L (Android 14) and a Govee TV Backlight 3 H2A41 (75-85").
One TV and one strip, so treat the numbers as an example, not a promise.

## Reading the screen

| Source | Result |
|---|---|
| Google TV home screen and menus | Works |
| Plex, 1080p | Works, up to 23.9 pictures per second |
| Plex, 4K Dolby Vision | Too slow: 0.8-0.9 s to copy one picture. Plays at a steady 24 with the camera in charge |
| YouTube, 1080p | Works, 28.2 pictures per second |
| YouTube, 1440p | Too slow: the video itself drops to about 5 pictures per second. See below |
| YouTube, 4K | Too slow: the video itself drops to 2-3 pictures per second. See below |
| PS5 and Nintendo Switch over HDMI | Black. The TV sends HDMI straight to the panel |
| Netflix and other protected apps | Not tested, expected to be black |

- Some TCL TVs reportedly give a black picture to apps that read the screen directly. This app records through the
  video encoder and decodes that again, which works on this TV.
- Decoding is done in software, so the TV's own video decoder stays free for the player. No stutter was seen in Plex.

## 1440p and 4K video

The same YouTube video, in AV1 at 30 pictures per second:

| | Video on screen | TV's copy of one picture |
|---|---|---|
| 4K, app reading | 2-3 per second | about 600 ms |
| 1440p, app reading | about 5 per second | about 290 ms |
| 1080p, app reading | 30 per second | about 10 ms |
| 4K or 1440p, camera in charge | 30 per second | none |

In 4K, the TV's video codec service used about 195% of a processor core while the app was reading, and about 8% when not.

- The TV unpacks each full-size picture before shrinking it, and the video waits for that. The app already asks for only
  640x360, so asking for less doesn't help.
- The TV's log shows why: 1080p pictures arrive uncompressed and are copied by hardware. The 1440p and 4K ones are stored
  compressed, and the TV copies those in software.
- The app's switch to the camera worked in both: it stopped reading 3-9 seconds after it started.
- Reading less often doesn't solve it. Every single screenshot in 4K froze the video for about half a second.
- TCL's `screencap` has a video-only option that didn't disturb the video, but the TV refuses it, even to `adb`.

- Anime fooled the first version of this check. It often holds one drawing for several pictures, which looked like a
  struggling TV. The app now also checks whether pictures keep arriving.

### Ways around it

| Idea | What we know |
|---|---|
| A box with more memory | Memory wasn't the cause on our TV. What matters is whether the box copies 4K video in hardware. No box was tested |
| A computer reads the same film file and sends tiny pictures to the TV app | A prototype stayed in step with a 1080p Plex episode. 4K is untested, and it isn't in this repository yet |
| Small second copy of a YouTube video | YouTube has no official way to get its pictures, and its rules don't allow hidden players |
| HDMI splitter and capture device | Not tried. It would also cover consoles, but not the TV's own apps |

For the film prototype, Plex's reported position was off by up to 0.85 s. The TV's own video log (`DispLink`, `flipToPq`)
gives the exact time of a picture every 5 seconds, steady to 1 ms.

## Speed

| | PC over Bluetooth | TV app, 15 per second | TV app, 30 per second |
|---|---|---|---|
| Best measured minute (PC: best stretch) | 12.8 updates/s, then the link dropped | 14.4 updates/s | 19.4 updates/s |
| Delay reading the picture | not measured | 0.17-0.24 s | 0.11-0.16 s |
| Typical reply from the strip | about 0.1 s | about 0.06 s | about 0.06 s |

- Updates are only sent when colours change, so calm scenes show lower numbers.
- Bluetooth from the PC was unreliable: it often needed several tries and dropped under load. From the TV, right next
  to the strip, a test connection held for 206 seconds without a drop.
- One "paint" command per four segments updates the whole strip in 4 messages. Sending one colour at a time was slower.

## The H2A41

- It uses Govee's encrypted "V2" Bluetooth protocol, documented for the H66A0. The same handshake, colour and
  video mode commands work on the H2A41.
- It reports 14 segments and 100 chips. Four segments lit in different colours confirmed the order.
- The official cloud API offers no segment control for this model, Matter treats the strip as one light, and it
  didn't answer on Govee's local network API.
- Video mode can be read and written back exactly. That's how the camera gets its own settings back.

## Colours

Averaging each zone made mixed scenes muddy. In one scene of blue sky and orange windows, the average had 46-73%
saturation in the mixed zones. Letting the strongest hue win, then boosting it, gave 75-100% in the same zones.

Black bars are only learned from clear evidence, so dark scenes, subtitles and icons don't move them.

## TCL and Google TV surprises

- **Auto-start is blocked by default** by a TCL permission that isn't shown in the app's settings. Without
  `appops set local.glowsync AUTO_START allow`, the app doesn't start after a restart.
- **The recording icon keeps coming back.** Google's settings sync overwrites the setting that hides it, once within
  two minutes. It has to be repeated, which is why the app's option runs every 5 minutes.
- **`adb tcpip 5555` ends when the TV restarts.** Wireless debugging stays on, but its port changes.
- The TV closed an idle test app once to free memory. The sync runs as a foreground service, which is better protected.

## Hiding the icon with Home Assistant

If the Android Debug Bridge integration is already connected to the TV, it can do this without giving the app any
access. It has the same drawback: no app's screen recording is shown any more.

```yaml
alias: "TV: keep the screen-recording icon off"
mode: restart
triggers:
  - trigger: state
    entity_id: media_player.my_android_tv   # your ADB media player
    from: unavailable
  - trigger: time_pattern
    minutes: /5
conditions:
  - condition: not
    conditions:
      - condition: state
        entity_id: media_player.my_android_tv
        state: ["unavailable", "unknown", "off"]
actions:
  - action: androidtv.adb_command
    target:
      entity_id: media_player.my_android_tv
    data:
      command: device_config put privacy media_projection_indicators_enabled false default
```
