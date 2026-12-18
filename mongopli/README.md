# Mongopli

Part of **[DevRoi](../)** — developer tools by Empire Tech Labs.

Browse MongoDB like folders on your phone. Paste a `mongodb://` or `mongodb+srv://` URI — list databases, collections and documents, with filters, indexes, and JSON edit.

UI follows the same Material 3 / dynamic-color feel as [Wrappli](https://github.com/empiretechlabs/wrappli).

## Features

- Connect with a MongoDB URI (masked field; optional save)
- Saved connections on the home screen
- Databases → collections → documents (paginated)
- JSON filter, document view / edit / insert / delete
- Index list per collection
- Hide system databases (`admin`, `local`, `config`) by default

## Build

```bash
export ANDROID_HOME=/path/to/Android/sdk
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Android 10+. Needs network access to your cluster.

## License

MIT — Empire Tech Labs.
