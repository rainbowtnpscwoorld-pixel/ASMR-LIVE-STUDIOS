# ASMR LIVE STUDIO

Android ASMR live-streaming application source project.

## Included
- CameraX camera preview and tap-to-focus support
- RTMP streaming through RootEncoder
- YouTube authorization and live-event creation
- Microphone selection and ASMR audio processing
- 10-band equalizer, noise gate and low-level noise reduction
- Microphone mute/unmute
- Limited automatic RTMP reconnect attempts after an unexpected disconnect
- Saved YouTube live title, description, privacy and audience settings
- Live chat/viewer monitor
- App launcher icon

## Build
Open this project in Android Studio or run `gradle assembleDebug` with Android SDK Platform 35 and Java 17 installed.

The debug APK is created under `app/build/outputs/apk/debug/`.

## Optional permanent release signing
The build workflow uses a debug APK by default. To create a consistently signed release APK, configure these GitHub Actions repository secrets:
- `SIGNING_KEYSTORE_BASE64`: Base64-encoded JKS file
- `KEYSTORE_PASSWORD`: keystore password
- `KEY_ALIAS`: `asmr-live-studio` (or the alias used in the JKS)
- `KEY_PASSWORD`: key password (may match the keystore password)

The signing key is private. Never commit the JKS file or passwords to the repository.
