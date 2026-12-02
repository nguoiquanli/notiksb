# Notik SB

Notik SB is an LSPosed module for notifications, the status bar, and progress indicators on Samsung One UI. It provides a Vietnamese and English settings UI with system, light, and dark appearance modes. The package name is `com.nguoiquanli.notiksb`.

> The SystemUI layout and AOD integrations depend on internal One UI views. They are intended for the author's Android 16 / One UI 9 configuration; other versions and devices may need adaptation. Test a release on your device before distributing it widely.

## Features

- **Notifications:** select individual notifications to keep pinned or expanded. The notification listener shows active items and remembers selected entries when their original notifications disappear. Pinning uses SystemUI and Android framework hooks.
- **Dual status bar:** independently configure the left clock, date and notification icons and the right battery and indicator icons. Controls include row order, spacing, padding, icon size, date formatting, font weight, and battery icon scale.
- **Gestures:** swipe horizontally on the status bar to adjust brightness; double tap to turn off the screen. The brightness gesture allows SystemUI to continue handling touch events.
- **Network speed:** show upload and download speed with selectable units, layout, arrows, update interval, text size and weight. Text is rendered inside Samsung's native `NetspeedView`, which follows SystemUI's own shade visibility and tint.
- **Progress:** display determinate download progress, active media sessions and supported Google Clock timers as a linear bar or a circle. Configure sources, colors, orientation, position, and lock-screen display. SystemUI scope draws on the status bar, lock screen and supported AOD surfaces. Without SystemUI scope, an application overlay can draw in ordinary apps; the optional Accessibility service covers the lock screen.
- **Settings:** export all settings and notification rules as JSON in a `.txt` file, or restore them through Android's file picker. The UI follows the system language by default (Vietnamese for `vi`, English otherwise).

## Requirements and installation

- Android 14 or later (`minSdk 34`), with LSPosed supporting libxposed API 102 for hook features.
- Install the signed APK from [Releases](https://github.com/nguoiquanli/notiksb/releases), enable the module in LSPosed, and select `com.android.systemui`. Select `android` as well to protect pinned notifications against framework clear-all operations. Restart the affected processes or reboot after changing scope.
- Grant Notification access to list active notifications and read progress from them. The progress indicator without LSPosed can require Android's “Display over other apps” permission. Accessibility is optional and is only needed for lock-screen progress when SystemUI scope is absent.
- Some layout changes require a SystemUI restart; the app shows a prompt when one is pending. Its restart button needs root. You can also restart SystemUI manually.

A module that is installed but has no active SystemUI scope leaves notification settings unavailable; progress controls remain usable through the alternative overlay path.

## Build

The project uses Android Gradle Plugin 8.11.1, Gradle 8.13, Java 17, Android SDK 35, Material Components 1.14.0, and libxposed API 102. To build locally:

```sh
gradle :app:assembleRelease
```

The Gradle output is **unsigned**. Sign it with your own release keystore using `zipalign` and `apksigner`. Keep the same signing certificate for every update to preserve Android's upgrade path. The companion [Colab notebook](Notik_SB_2.0.0.ipynb) is an alternative build path with a restored JKS and signature verification; its `VERSION_CODE` is fixed at `2147483647`.

### Manual GitHub Actions release

The [Build and release APK](.github/workflows/release.yml) workflow runs only when started with **Actions → Build and release APK → Run workflow**. Before running it, add these four GitHub Actions repository secrets under **Settings → Secrets and variables → Actions**:

| Secret | Value |
| --- | --- |
| `KEYSTORE_B64` | Base64 encoding of the complete JKS/keystore file, on one line. |
| `KEYSTORE_PASSWORD` | Keystore password. |
| `KEYSTORE_ALIAS` | Alias of the release signing key. |
| `KEYSTORE_ENTRY_PASSWORD` | Password for that key entry. |

For example, generate the first secret locally with `base64 -w 0 release.jks` on Linux, or `base64 release.jks | tr -d '\n'` on macOS. Do **not** commit the JKS, base64 output, passwords, or a signed APK to Git. The workflow builds the APK, aligns it, signs it, checks its signature and LSPosed entry, and publishes it to a GitHub Release tagged `<versionCode>-<versionName>`. The version code is fixed at `2147483647`; change only `versionName` for a new release. A rerun for the same version replaces that release's APK asset. Since the code is already Android's maximum integer, automatic updaters that require a higher version code may not offer later releases; users may need to install a newer signed APK manually.

The repository's Actions setting must allow `GITHUB_TOKEN` to write repository contents for release publication. Never replace the signing key after users have installed a release unless you intentionally require a fresh installation.

## Privacy and permissions

Notik SB has no internet permission and does not upload notification contents. `QUERY_ALL_PACKAGES` lets the notification listener resolve installed app names and icons. `SYSTEM_ALERT_WINDOW` supports the optional application overlay. The optional Accessibility service only hosts a drawing layer; it does not inspect window content. Notification rules and settings stay in device-protected app storage unless you export them yourself.

## Known limits

- A notification must publish determinate progress, a supported media session, or supported timer metadata for the progress indicator to track it. Percentages mentioned only in notification text are not parsed.
- Samsung may change private SystemUI classes, Compose battery views, and FaceWidget AOD hierarchy between versions. Battery scaling, AOD alignment, and status-bar icon placement must be confirmed on each target build.
- Enabling SystemUI scope requires that process to restart; changing scope in LSPosed cannot inject hooks into an already running process.

## Credits and license

Created by [nguoiquanli](https://github.com/nguoiquanli/). The `noti_ic_*.xml` vector assets are adapted from [GustavoASantos/Noti](https://github.com/GustavoASantos/Noti), whose README identifies GPL-3.0 as the source license; the GPL-3.0 text is included in [COPYING.GPL-3.0.txt](COPYING.GPL-3.0.txt). The project owner has stated they have permission to use those assets. The double-tap gesture, One UI notification overflow approach, and native network view strategy were informed by [SoClear/OneUIX](https://github.com/SoClear/OneUIX). Notik SB formats its traffic samples inside SystemUI's native view.
