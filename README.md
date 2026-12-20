# tvguide

`tvguide` is a fast Android TV/Google TV EPG app focused on smooth D-pad navigation and quick channel handoff into installed provider apps.
Current supported provider apps are BBC iPlayer, Channel 4, Channel 5, ITVX and NOW.

![tvguide current UI](docs/screenshots/tvguide-current.png)

## What it does

- Shows a UK TV guide with current/next listings.
- Supports fast D-pad navigation (vertical channel movement + horizontal programme timeline).
- Opens the selected provider app/channel when you choose a programme.
- Refreshes listings on app open when cached feed data is older than 5 minutes.


## Build

Use JDK 17 and Android SDK 35.

```sh
./gradlew :app:assembleRelease
```

Install to a connected TV/device:

```sh
adb install -r app/build/outputs/apk/release/app-release.apk
```

## Optional override

You can override the default EPG URL at build time:

```sh
./gradlew :app:assembleRelease -PEPG_URL="https://example.com/guide.xml"
```
