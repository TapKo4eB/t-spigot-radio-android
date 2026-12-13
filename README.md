<img align="top" width="256" alt="ic_launcher" src="https://github.com/user-attachments/assets/c59d95e9-ca8e-440d-b69d-55c0013d3418" />

<img width="256" alt="glorious glorious thing" src="https://github.com/user-attachments/assets/1cb82b46-b878-42aa-a357-f1aff44a54dc" />

imagine an app, and you can listen MUSIC in it.<br>
of course its just a single internet radiostation, but who cares?

## Features
- Live audio streaming with background Media3 playback controls and home screen widget
- Built-in live WebSocket chat with optional Text-to-Speech
- Track history, song bookmarks, and configurable cover art providers
- Optional custom radio stream and chat URLs, so *technically* you are not limited to single station

## Download
Download signed release APKs from [GitHub Releases](https://github.com/lfwb/t-spigot-radio-android/releases):
- `tspigotradio-v*.apk` — standard GitHub build (includes in-app update checker)
- `tspigotradio-fdroid-v*.apk` — F-Droid flavor (no in-app self-updater)

## Building
Requires JDK 21 and the Android SDK (`ANDROID_HOME` or `local.properties`).

```bash
# Build F-Droid flavor release APK
./gradlew assembleFdroidRelease

# Build GitHub flavor release APK
./gradlew assembleGithubRelease

# Run unit tests and lint and whatever
./gradlew testGithubDebugUnitTest testFdroidDebugUnitTest lintGithubDebug lintFdroidDebug
```

## License
Licensed under the [MIT License](LICENSE).
