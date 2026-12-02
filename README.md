# Folder Wallpaper

A live wallpaper that cycles through images from folders you choose, with 156
transitions. Runs on Android 7.0 and later, and is written with the Redmi 8 (MIUI) in mind.

## Build on GitHub

1. Create a new GitHub repository and upload everything in this folder
   (including the `.github` folder).
2. Open the **Actions** tab. The "Build APK" workflow runs on each push.
   You can also press **Run workflow** to start it by hand.
3. When it finishes, open the run and download the `FolderWallpaper-debug-apk`
   artifact. Unzip it and copy the `.apk` to the phone.
4. On the phone, allow installs from your file manager, then install the APK.

## Use

1. Open **Folder Wallpaper** and tap **Add folder**. Pick as many folders as you like.
2. Set the interval, transition speed, and the other options.
3. Tap **Enabled transitions** to turn individual effects on or off. Keep "Random transition" on to mix them.
4. Tap **Set as live wallpaper** and choose Folder Wallpaper.

## Notes

- **Lock screen:** on MIUI, a live wallpaper may not show on the lock screen. If it doesn't, the lock screen keeps a plain wallpaper. This is a phone limit, not something the app can change.
- **Drawing:** the app draws with Android's Canvas rather than OpenGL shaders. That is simpler to build without testing, and it runs smoothly for slideshow transitions.
- **Transitions:** the 156 effects are original code built from 16 parameter families (for example slide, wipe, blinds, dissolve, shape reveal, clock sweep). Some variants of a family differ mainly in direction, size or easing rather than in the drawing itself. They are not copies of any other app's code.
- **Images:** each photo is decoded at about screen size and then preloaded, so transitions do not stutter.
- **Not included:** cropping, red-eye and resizing tools, which are not part of a wallpaper app.

## Project layout

- `app/src/main/java/com/example/folderwallpaper/SlideshowWallpaperService.java`: the live wallpaper, loading and preloading
- `Transitions.java`: the 156 transitions and their drawing
- `SettingsActivity.java`: the settings screen, folder picking, transition on/off list
- `Prefs.java`: all saved settings
