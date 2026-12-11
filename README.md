# ✨ Notik SB

Customize notifications and the status bar on Samsung One UI with LSPosed.

![Android 14+](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white) ![LSPosed API 102](https://img.shields.io/badge/LSPosed-API%20102-blue)

[⬇️ Download APK](https://github.com/nguoiquanli/notiksb/releases/latest) · [🧩 LSPosed repository](https://github.com/Xposed-Modules-Repo/cv.nguoiquanli.notiksb)

## Features

| | What you can do |
| --- | --- |
| 📌 Notifications | Pin or automatically expand selected notifications. |
| 📶 Dual status bar | Arrange icons in two rows and customize the clock, date, indicators, and battery. |
| ⚡ Network speed | Display upload and download speeds with adjustable units, layout, and text. |
| 👆 Gestures | Swipe to adjust brightness; double-tap to turn off the screen. |
| 🔄 Progress bar | Show downloads, supported media, and timers as a bar or circle. Also works without LSPosed via an overlay. |
| 💾 Backup and restore | Export and restore settings and notification rules. |

## Compatibility

| One UI | Android | Status |
| --- | --- | --- |
| 6.x | 14 | Candidate; device testing needed. |
| 7.x | 15 | Candidate; device testing needed. |
| 8.x | 16 | Reference configuration. |

SystemUI internals can vary by device and firmware.

## Install

1. Install the [signed APK](https://github.com/nguoiquanli/notiksb/releases/latest).
2. Enable the module in LSPosed and select `com.android.systemui` as its scope.
3. Grant notification access and restart SystemUI when prompted.

The progress overlay may require **Display over other apps** permission. An optional Accessibility service supports the lock-screen overlay.

## Build from source

```sh
gradle :app:assembleRelease
```

This produces an unsigned APK. Sign it with your own key before installing it.

Licensed under [GPL-3.0](LICENSE.txt). Created by [nguoiquanli](https://github.com/nguoiquanli).
