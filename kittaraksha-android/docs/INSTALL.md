# Install, build and back up

## Install on a phone (Android 8 or newer)
1. Copy `dist/KittaRaksha-0.1.0-debug.apk` to the phone and open it.
2. Allow installation from that source when Android asks.
3. Open the app and tap **Download market data**. Use Wi-Fi. It took about four minutes in testing.

This is a **debug build for testing**, not a production build.

## Build it yourself
All tools are inside `.tools` in the project folder.

```bash
source ../.tools/env.sh && gradle :engine:test :app:assembleDebug
```

Tests that use real provider data are skipped unless `KR_PROVIDERS` points to a folder holding copies of the two provider repositories, named `karki` and `nadin`.

## Make a production-signed build
The owner should create and keep the signing key. If it is lost, the installed app can never be updated. Never share it or add it to the source.

1. Create the key. It asks you to choose a password.

```bash
keytool -genkeypair -v -keystore kittaraksha-release.jks -alias kittaraksha -keyalg RSA -keysize 4096 -validity 10000
```

2. Create `keystore.properties` in `kittaraksha-android` with four lines: `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Git ignores this file.
3. Build. The signed file appears in `app/build/outputs/apk/release`.

```bash
source ../.tools/env.sh && gradle :app:assembleRelease
```

The debug and production versions install as separate apps. Move your records with an encrypted backup.

## Back up and restore
Go to More, then Backup and restore. Choose a password of 10 or more characters and save the file outside the phone too. The password is not stored and cannot be recovered.

## Remove the build tools
Delete the `.tools` folder. The source and APK are not affected, but `.tools` is needed to build again.
