# Chairlift

A personal, fold-centric, iOS-inspired Android launcher forked from [LawnchairLauncher/lawnchair](https://github.com/LawnchairLauncher/lawnchair) (`16-dev`).

## Features

### App Library
- **Far-right iOS-style App Library** with 120Hz spring-physics horizontal swipe and instant vertical scrolling.
- **Smart categorization** into grouped folders with customizable folded/unfolded column counts.
- **Full-screen fade-in blur** combining a cached heavy wallpaper blur with Android 12+ real-time window blur—dissolving smoothly across the screen with zero vertical seam.
- **Long-press app menu** with **Add to Home Screen**, **Customize** (icon & label editor), **Hide app**, **App Info**, and **Uninstall**, backed by live hidden-app filtering.

### Spotlight Search
- **Swipe-down Spotlight overlay** anchored cleanly to the home screen top row on both folded and unfolded displays.
- **Separated per-category cards** (**Calculator**, **Apps**, **Shortcuts**, **Contacts**, **Settings**, **Files**, **Recent**, **Suggestions**) with category-specific icons, circular contact avatars, and trailing `↗` arrows on web suggestions.
- **Consolidated Spotlight settings** (**Settings → Spotlight**) with corner radius, opacity, and top padding sliders, live Search Engine switching (`App search`, `On-device global`, `ASI`), all result-type toggles, and one-tap Contacts permission setup.
- **One UI-safe Contacts search** using `ContactsContract.Contacts.CONTENT_FILTER_URI` with automatic letter-initial avatar fallbacks.

### Home Screen, Folders & Foldables
- **Clipped folder background blur** on both closed folder previews and open folders, with an adjustable **Folder background blur** slider (`0–25`) in Folder settings.
- **Layered frosted-glass dock** with customizable shape, corner radius, opacity, and margins.
- **Foldable-ready layout** with decoupled cover/inner grid controls and automatic top-row alignment across screen transitions.
- **Widget auto-recovery** that rebinds or preserves placed widgets in-place if Android/One UI drops their `appWidgetId` after an update or restart, instead of wiping them from the home screen.

## Builds & Installation

Debug APKs are built automatically via [GitHub Actions](https://github.com/cmdzero-julian/chairlift/actions) with persistent signing so updates install cleanly over previous builds without losing your layout.

1. Open the latest green workflow run under **Actions**.
2. Download the **`Chairlift-debug-apk`** artifact and install the APK.

## License

Licensed under GPL-3.0 (see `LICENSE.txt`).
