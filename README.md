# Live Walls

An offline Android 16 app for short lock-screen video wallpapers. Gallery videos can be trimmed, previewed, and saved to the app's library as silent, center-cropped portrait clips.

Boss Tom and Aurora Tide play once on wake. Crimson Eclipse, Gold Koi, and Midnight Jellyfish play twice and settle on a still frame by default. Turn off **Limit lock screen loops** in **Settings** to play continuously while the lock screen is awake and visible. Android Power saving limits playback to one pass.

New clips target the Galaxy S25 Ultra's native portrait resolution of 1440 × 3120. Re-import the original video to replace a clip saved at 1080 × 1920 by an earlier build.

## Build

Use Android Studio or set up JDK 17, Android SDK Platform 36, and Build Tools 35.0.0. Set `ANDROID_HOME` to your Android SDK or let Android Studio create `local.properties`.

```powershell
.\gradlew.bat :app:assembleDebug
```

The debug APK is built at `app/build/outputs/apk/debug/app-debug.apk`.

## Test on a Galaxy

1. Install the debug APK and open **Live Walls**.
2. Open an artwork in **Collection**, or switch to **My videos** and import and trim a video.
3. On the preview screen, play the clip and check how it looks with the clock overlay. Tap **Set lock screen wallpaper** and choose **Lock screen** if the system picker offers it.
4. With Always On Display active, wake the device with the side button. Verify that Boss Tom plays once and settles on a still frame. Switch to a looping wallpaper and verify that it settles after two plays by default. Check that sleep and unlock release the decoder.
5. To compare Samsung's built-in wallpaper flow, tap **Save to Gallery** and select the copy under **Movies/Live Walls** in Samsung's wallpaper picker.

Samsung firmware controls whether the picker offers lock-screen placement and when the wallpaper surface becomes available. These behaviors need physical-device testing on the relevant One UI builds. For timing diagnostics, run `adb logcat -s LiveWallsWake LiveWalls` and check the wake, visibility, first frame, and completion messages.

If One UI keeps the wallpaper selected but disconnects it after an app update, open the current wallpaper in Live Walls and tap **Reconnect lock screen**. Confirm the lock-screen placement in the system picker.
