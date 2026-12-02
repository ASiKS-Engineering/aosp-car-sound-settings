# Car Sound Settings

Sound settings app for the ASiKS Raspberry Pi 5 head unit (AOSP 17, Android Automotive,
HiFiBerry DAC8x).

- **Equalizer:** 10 bands (31 Hz to 16 kHz, ±12 dB) with presets (Flat, Rock, Pop, Jazz,
  Classical, Vocal, Bass boost, Treble boost, Speech).
- **Tone:** bass, treble (±10 dB) and a volume-dependent loudness contour.
- **Speakers:** motorhome view with balance, fader, DAC8x channel mode (2/4/8) and a living
  area level.
- **Volume:** media, phone calls, ringtone, notifications, alarm and system sounds.
- A master switch turns all processing off.

The settings open from the app grid, and from the **sound button in the launcher audio widget**
(`aosp-car-launcher`, media card button panel).

AOSP path: `packages/apps/CarSoundSettings`, module `CarSoundSettings`, package
`com.asiks.carsound`.

## How it works

```
Settings UI (foreground user 10)          Engine (persistent process, system user 0)
  SoundSettingsActivity                      CarSoundApp -> SoundEngine
        |  writes JSON                              ^  ContentObserver
        v                                           |
  Settings.Global "asiks_car_sound_config"  --------+
                                                    |
                                                    v
                              DynamicsProcessing on audio session 0 (output mix)
                              input gain (balance) -> 10 band pre-EQ -> limiter
```

- The engine attaches one `android.media.audiofx.DynamicsProcessing` instance to the output
  mix (audio session 0), so every app's audio is processed. It uses the effect library
  `libdynamicsprocessingaidl_rpi.so` from `device/brcm/rpi5/audio/audio_effects_config.xml`.
- Graphic EQ, bass/treble and loudness are summed into the 10 pre-EQ bands (clamped to
  ±18 dB). A limiter at -1 dBFS keeps boosts from clipping.
- Balance is a per-channel input gain on the stereo mix.
- Settings live in `Settings.Global` because global settings are shared by all users: the UI
  runs in the foreground user, the engine in the headless system user. The engine writes its
  state to `asiks_car_sound_status` (`active`, `disabled` or `error: ...`); the UI shows it.
- `CarSoundApp` starts the engine only in the system user for the system app, so the effect is
  never inserted twice. The engine recreates the effect when it loses control, when
  audioserver restarts (health check every 15 s), and retries while audioserver is not up yet
  during boot.
- Volumes use `AudioManager` stream volumes. CarAudioService runs in legacy mode on this
  device (no dynamic routing), so the car volume groups map onto these streams.

### Speaker zones (HiFiBerry DAC8x)

The **Speakers** page shows a top view of the motorhome. Dragging the listening point in the
cab sets balance and fader; every speaker shows its current level. The DAC output mode is
selectable: stereo, 4 or 8 channels.

| DAC8x pair | Zone | Control |
|---|---|---|
| 1/2 | cab front | fader |
| 3/4 | cab rear | fader (4 and 8 channels) |
| 5/6, 7/8 | living area | own level 0-100 % (8 channels) |

Balance stays in the effect (stereo mix) and so applies to every pair. Fader, living area
level and channel count are applied by the primary audio HAL
(`device/brcm/rpi5/audio/alsa/StreamAlsaMonoPipe.cpp`): it opens the DAC with 4 or 8 channels,
copies the stereo mix to every pair and ramps the pair gains per buffer. The app passes the
values as system properties (`vendor_public_prop` type `vendor_audio_zone_prop` in the device
sepolicy: `platform_app` sets them, `hal_audio_default` reads them):

| Property | Values | Applies |
|---|---|---|
| `persist.vendor.audio.asiks.channels` | 2, 4, 8 | next stream start (after ~3 s of silence) |
| `vendor.audio.asiks.fader` | -1 (rear) .. +1 (front) | immediately |
| `vendor.audio.asiks.living` | 0 .. 1 | immediately |

If the DAC cannot be opened with the requested channel count, the HAL logs a warning and falls
back to stereo. A side-loaded development build cannot set these properties.

## Build

### System image (Soong)

The app is included by `device/brcm/rpi5/aosp_rpi5_car.mk` (`PRODUCT_PACKAGES += CarSoundSettings`)
and fetched by the local manifest (`android_local_manifest/manifest_brcm_rpi.xml`).

```bash
cd ~/aosp/AOSP-17
git -C .repo/local_manifests pull --ff-only
repo sync -c packages/apps/CarSoundSettings device/brcm/rpi5 packages/apps/Car/Launcher
. build/envsetup.sh
lunch aosp_rpi5_car-cp2a-userdebug
m CarSoundSettings CarLauncher          # single modules, or the full image / update zip
```

The app is platform-signed (`WRITE_SECURE_SETTINGS`, unrestricted `Settings.Global` access)
and installed to `/system/app` as a persistent system app. `etc/preinstalled-packages-*.xml`
installs it for the system user (engine) and for full users (UI).

To update only the app on a running userdebug device:

```bash
adb root && adb remount
adb push $OUT/system/app/CarSoundSettings /system/app/
adb reboot
```

### Development build (Gradle)

For quick UI iterations without the AOSP tree. The debug APK is a normal side-loaded app; the
engine then runs in the foreground user's process while it is alive.

```powershell
$env:JAVA_HOME = "D:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug
adb install -t -r --user current build\outputs\apk\debug\CarSoundSettings-debug.apk
adb shell pm grant --user current com.asiks.carsound android.permission.WRITE_SECURE_SETTINGS
```

Uninstall it (`adb uninstall com.asiks.carsound`) before flashing a system image that contains
the app; the signatures differ.

Note: CarService applies display-compat scaling (density x0.7) to non-system apps, so the
side-loaded build looks larger than the system app.

## Debugging

```bash
adb shell settings get global asiks_car_sound_config
adb shell settings get global asiks_car_sound_status
adb logcat -s CarSound
adb shell dumpsys media.audio_flinger | grep -A6 "effects for session 0"
adb shell getprop | grep asiks
adb logcat -s AHAL_StreamAlsaMonoPipe   # "stereo expanded to N ALSA channels"
```

Set a configuration from the shell (the engine applies it immediately):

```bash
adb shell settings put global asiks_car_sound_config \
  '{"v":1,"enabled":true,"preset":"rock","eq":[5,4,3,1,-1,-1,1,3,4,5],"bass":0,"treble":0,"loudness":false,"balance":0,"fader":0,"channels":8,"living":1}'
```
