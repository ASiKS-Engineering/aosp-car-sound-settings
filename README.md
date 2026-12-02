# Car Sound Settings

Sound settings app for the ASiKS Raspberry Pi 5 head unit (AOSP 17, Android Automotive,
HiFiBerry DAC8x).

- **Equalizer:** 10 bands (31 Hz to 16 kHz, ±12 dB) with presets (Flat, Rock, Pop, Jazz,
  Classical, Vocal, Bass boost, Treble boost, Speech).
- **Tone:** bass, treble (±10 dB), balance, and a volume-dependent loudness contour.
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

### Not supported (yet)

- **Fader (front/rear):** the primary output is stereo (`audio_policy_configuration.xml`,
  `AUDIO_CHANNEL_OUT_STEREO`), so there are no rear channels to fade to. The DAC8x has
  8 channels; a fader needs a 4-channel (or 8-channel) primary output in the audio HAL and
  policy configuration first. Balance is already a per-channel input gain, so the fader is
  then a small engine change.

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
```

Set a configuration from the shell (the engine applies it immediately):

```bash
adb shell settings put global asiks_car_sound_config \
  '{"v":1,"enabled":true,"preset":"rock","eq":[5,4,3,1,-1,-1,1,3,4,5],"bass":0,"treble":0,"loudness":false,"balance":0}'
```
