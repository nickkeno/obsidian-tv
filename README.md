# Obsidian TV

A custom home screen for Fire TV (Fire OS 7/8, built for a Hisense 43QD6QF on Fire OS 8.1).

## What it does
- **Clean mode**: wallpaper, big clock, date, weather, live scores and your teams' next games. Any button opens Home; it fades back after 45 s idle. Also replaces Amazon's screensaver.
- **Home**: Dock / Grid / Sidebar layouts, folders, rename/hide apps, tile size and shape, background color follows the focused app, Now Playing card.
- **Cinema**: Jump back in (apps you watched this week), recommendations filtered to your services (TMDB), your library (Netflix history import + manual adds), trending.
- **Sports**: live scores for NFL, NBA, MLB, NHL, college and soccer from ESPN; your teams first.
- **Music**: Now Playing with controls for Apple Music (or anything that plays media), music apps.
- **Phone companion**: scan the QR code in Settings to manage everything from your phone.
- **TV clean-up**: Home button takeover, debloat (disable only, reversible), restore points, undo everything.

## Install on the TV
1. Fire TV: Settings > My Fire TV > Developer Options: **ADB debugging ON**, Install unknown apps: **Downloader ON**.
2. In Downloader, enter the APK link and install.
3. Open Obsidian > Settings > **Set up everything**. When the TV asks "Allow USB debugging?", tick **Always allow** and press OK.
4. Scan the QR code on the Settings page with your phone. Set your city, teams, and services.

## Remote
- Any button on clean mode: open Home. Back on Home: clean mode.
- Hold OK on an app: move, folder, rename, hide, app info.
- "Inputs & Amazon" tile: Amazon's home for HDMI inputs. Press Home to come back.

## If something breaks
- Home button stops working after a Fire TV update: Settings > Set up everything again.
- Settings > Restore points > **Undo everything** puts Amazon's home, screensaver and disabled apps back. Then uninstall Obsidian from Fire TV settings if you want.

## Updates
Bump `versionCode` and `versionName` in `app/build.gradle.kts`, commit and push to `main`. GitHub Actions sees the new version, builds the APK and makes a Release; the TV shows "Update to ..." in Settings (or press Check for updates).

First install link for Downloader: `https://github.com/nickkeno/obsidian-tv/releases/latest/download/Obsidian-TV.apk`

## Build
```
./gradlew :app:assembleRelease          # app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest        # parser tests + screenshots into screenshots/
```
The signing key in `app/obsidian.keystore` stays fixed so new builds install over old ones.
