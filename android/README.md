# Qaseda for Android

The app runs the same bot as the desktop version (`../src`) inside an embedded
Node.js, kept alive by a foreground service. The interface is the web page in
`app/src/main/assets/ui`.

## Build

Needs JDK 17+, Node.js 22+ and the Android SDK with NDK 27.3.13750724 and CMake 3.22.1.

```
npm ci                      # in the repository root
cd android/engine && npm install --ignore-scripts
cd .. && ./gradlew assembleRelease
```

`assembleDebug` builds for x86_64 emulators only. A release is signed when
`android/keystore.properties` exists:

```
storeFile=qaseda.jks
storePassword=...
keyAlias=qaseda
keyPassword=...
```

Keep that key private and safe: Android only installs an update over the old
version when both are signed with the same key.

## How it fits together

- `engine/build.mjs` bundles the bot into `bot.js` and packs the game data into `data.pack`.
- `Engine.java` starts Node once and exchanges JSON lines with it over two pipes.
- `BotService.java` holds the notification and wake locks, and restarts the bot if Android ends the process.
- `../src/raknet.js` replaces the native RakNet library, which has no Android build.
