# DevRoi

Empire Tech Labs hub for **developer tools** — small, focused Android/Kotlin apps you can install and use day to day.

## Tools

| Tool | What it does |
| --- | --- |
| [**Mongopli**](mongopli/) | Paste a MongoDB URI → browse databases, collections and documents like folders. Wrappli-inspired UI. |

More tools will land here as their own folders under this repo.

## Mongopli quick start

```bash
cd mongopli
export ANDROID_HOME=/path/to/Android/sdk
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## License

Unless a tool folder says otherwise: MIT — Empire Tech Labs.
