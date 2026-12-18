# DevRoi

Empire Tech Labs hub for **developer tools** — small, focused Android/Kotlin apps you can install and use day to day.

## Tools

| Tool | What it does |
| --- | --- |
| [**Mongopli**](mongopli/) | Paste a MongoDB URI → browse databases, collections and documents like folders. Wrappli-inspired UI. |

More tools will land here as their own folders under this repo.

## Mongopli

**Install:** [mongopli.apk](https://github.com/empiretechlabs/DevRoi/releases/latest/download/mongopli.apk) from [Releases](https://github.com/empiretechlabs/DevRoi/releases/latest).

```bash
cd mongopli
export ANDROID_HOME=/path/to/Android/sdk
# optional: keystore.properties or MONGOPLI_KEYSTORE for a signed release
./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

## License

Unless a tool folder says otherwise: MIT — Empire Tech Labs.
