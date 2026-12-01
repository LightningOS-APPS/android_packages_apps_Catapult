# Catapult

## LightningOS: Material 3 Expressive

<p align="center"><img src="screenshots/catapult_demo.gif" width="560"></p>

![Catapult screenshots](screenshots/catapult_screenshots.jpg)

This fork of the LineageOS Android TV launcher has a Material 3 Expressive redesign.

**Home screen**
- Apps without a TV banner get a card tinted with their icon's colour, with the app name inside
- Rounder cards; the focused card grows and gets a coloured ring
- Continue card at the top reopens the last app you launched from Catapult
- Pill-shaped search, notifications and settings buttons, and a bigger clock
- Larger row titles with their own space above the cards
- Blurred backdrop of the focused app's banner or icon behind the rows
- Weather pill on the top bar: choose your city once; current temperature and conditions from Open-Meteo (free, no account or location permission), refreshed every 30 minutes

**All apps**
- Hide apps: long-press an app and choose Hide. Long-press any app and choose Hidden apps to bring them back
- Sort apps A to Z, by most used, or by recently installed (long-press an app, then Sort apps)

**Quick panel**
- Rounder, taller tiles and a bigger clock
- Frosted glass: a blurred, slowly drifting backdrop in your wallpaper colours behind frosted, translucent cards and tiles (lit up while on). Remembered
- Screensaver: start it straight away
- Inputs: switch to an HDMI or other input (shown only on devices with TV inputs)
- Kids profile: choose the apps kids can use and set a 4-digit PIN. While it's on, only those apps show, TV rows and app menus are hidden, and settings, search, the quick panel and the weather location need the PIN. It limits what the launcher shows; it can't block every way out of it
- Sleep timer: turn the TV off after 15, 30, 60, 90 or 120 minutes (system builds only)
- What's new button

**What's new**
- A changelog screen, opened from the quick panel, that also opens once after each update
- To add a release, add a string array to `res/values/changelog.xml`, list it at the top of `RELEASES` in `ChangelogActivity.kt`, and raise `versionCode`

**Crash reports**
- If Catapult crashes, a screen shows the error with a Copy button, so it can be reported without adb

**Building**
- In the ROM tree: `m Catapult` (platform-signed, privileged, as before)
- For quick testing: `./gradlew :app:assembleDebug`. This builds a separate `org.lineageos.tv.launcher.dev` app
- The debug build also installs on phones for UI testing: Android TV isn't required, it has an app drawer icon, and it runs in landscape. TV rows (Watch Next, channels) are empty on phones. The ROM build is unchanged
