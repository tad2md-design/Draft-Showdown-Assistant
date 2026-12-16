# Draft Showdown Assistant

An Android companion app with a floating quick-pick panel.

## Included in this first version
- Android app (minimum Android 6.0 / API 23).
- Dark mobile interface.
- Add and remove owned unit names; the list is stored locally on the phone.
- Set separate Main Pick and Left Pick values.
- Draggable floating bubble that stays above other apps after overlay permission is granted.
- Tap the bubble to open the panel, use the down arrow to minimize it, or × to stop it.

## Download the APK
1. Open the **Actions** tab in this repository.
2. Open the latest **Build Android APK** workflow run.
3. When the run succeeds, download **draft-showdown-assistant-debug-apk** under Artifacts.
4. Extract the downloaded ZIP and install `app-debug.apk` on your Android phone.

The first time you open the app, tap **SPUSTIT PLOVOUCÍ PANEL** and allow **Display over other apps** in Android settings.

## Build
GitHub Actions builds a debug APK on pushes to `main`, pull requests, and manual workflow runs. Local builds require JDK 17 and Android SDK 35.

## Important limits
This is currently a companion overlay, not a game modification. It does not sign in to Google, read the game's account or inventory, inspect the game screen, or automatically tap a choice in Draft Showdown. Those features need a documented and permitted integration from the game developer. Do not enter your Google password into this app.

## Permissions
The app requests permission to display the floating control over other apps. It does not request Accessibility, screen-capture, or account permissions.
