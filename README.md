# DevRoi

Empire Tech Labs hub for **developer tools** — small, focused Android/Kotlin apps you can install and use day to day.

## Install

**[devroi.apk](https://github.com/empiretechlabs/DevRoi/releases/latest/download/devroi.apk)** · [Releases](https://github.com/empiretechlabs/DevRoi/releases/latest)

Paste a MongoDB URI → browse databases, collections and documents. More tools will land here as sibling folders under this repo.

## Build

```bash
cd devroi
export ANDROID_HOME=/path/to/Android/sdk
# optional: keystore.properties or DEVROI_KEYSTORE for a signed release
./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

## License

Unless a tool folder says otherwise: MIT — Empire Tech Labs.
