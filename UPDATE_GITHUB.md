# GitHub auto-updates — Solar Designer PRO

The Android updater checks `https://api.github.com/repos/andriychigrin-maker/SolarDesignerPRO/releases/latest`.
Release tags use `vMAJOR.MINOR.PATCH`; Android `versionCode` is calculated as `MAJOR*10000 + MINOR*100 + PATCH` (for example, `v1.0.36` = `10036`).

## Important: APK signing

Android only installs an update when the APK is signed with the **same signing key** as the installed app. Never publish `app-release-unsigned.apk` as the update asset. The updater intentionally ignores APK assets whose filename contains `unsigned` and prefers `app-release.apk` or an asset containing `signed`.

If a previous build was installed using a different signing certificate (for example, an Android Studio debug build), a release signed with a new key cannot update it in place. Android will reject the update. Keep the original release keystore safe and use it for every future release.

## Configure GitHub Actions secrets

Create or use the long-term release keystore. Add these repository secrets under **Settings → Secrets and variables → Actions**:

- `SOLAR_KEYSTORE_BASE64` — Base64 text of the `.jks` / `.keystore` file
- `SOLAR_KEYSTORE_PASSWORD` — keystore password
- `SOLAR_KEY_ALIAS` — key alias
- `SOLAR_KEY_PASSWORD` — key password

Example PowerShell command to encode an existing keystore:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\keys\solar-release.jks")) | Set-Clipboard
```

Do not commit the keystore or passwords to GitHub. Keep an encrypted backup in a safe place; losing the key prevents in-place updates for existing installations.

## Publish an update

1. Push the complete Android project, including `.github/workflows/release-apk.yml`, to the repository.
2. Create and push a version tag, for example `v1.0.37`.
3. GitHub Actions builds a signed `app-release.apk`, verifies its signature and attaches it to the matching GitHub Release.
4. The installed app checks Releases at startup and prompts the user to download/install a newer signed APK. Android still requires the user to confirm installation.

The workflow can also be started manually for an existing tag using **Actions → Build and publish signed Android APK → Run workflow**.

## First installation / signing-key migration

The current public release `v1.0.36` lists `app-release-unsigned.apk`. That file is not suitable for Android installation or in-app updating. Before enabling automatic installation, publish a signed `app-release.apk` built with the same key used by the app already installed on the device.
