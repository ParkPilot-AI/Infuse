# Umbra

A minimal media player for the Nvidia Shield TV Pro that streams straight from an SMB2/SMB3 share. No media server needed.

**Status: phase 1.** The SMB streaming engine works. The current screen is a plain test screen, not the final interface.

## Install on the Shield

1. Download `Umbra.apk` from the [latest release](../../releases/latest). On the Shield, the Downloader app can open this address directly:
   `https://github.com/ParkPilot-AI/Infuse/releases/latest/download/Umbra.apk`
2. Allow Downloader to install unknown apps when Android asks.

Or from a computer, with network debugging turned on in the Shield's developer options:

```
adb connect <shield-ip>
adb install Umbra.apk
```

### Keep one signing key

Until you add a signing key, every build is signed with a throwaway one. Android then refuses to update over an older build, so you have to uninstall first. To fix that, create a key once and keep a backup:

```
keytool -genkeypair -keystore umbra.jks -alias umbra -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 umbra.jks     # macOS: base64 -i umbra.jks
```

Add three repository secrets under Settings > Secrets and variables > Actions: `UMBRA_KEYSTORE_BASE64`, `UMBRA_KEYSTORE_PASSWORD` and `UMBRA_KEY_ALIAS`. Never commit the `.jks` file.

## Build

JDK 17 or newer and the Android SDK:

```
./gradlew assembleRelease
```

Each push to `main` is built by GitHub Actions, tested against a real Samba server, played on an Android TV emulator, and only then released.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the design.
