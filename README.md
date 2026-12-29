# LUX NOVA AI Clip Master

## Build the APK
1. Install a current Android Studio (includes JDK 17).
2. Unzip, then File > Open the `LuxNova` folder. Let Gradle sync (needs internet).
3. If asked, install Android SDK Platform 35.
4. Build > Build APK(s) (newer versions: Build > Generate App Bundles or APKs > Generate APKs).
5. APK: `app/build/outputs/apk/debug/app-debug.apk`

To run on a phone: enable Developer options > USB debugging, plug in, press Run.
Command line (with Gradle installed): `gradle wrapper && ./gradlew assembleDebug`

## Use
Choose video > set length (20-60 s) > Find highlights > Export > Share.
Clips are saved in Movies/LuxNova. Requires Android 10+.

## Limits
- Detection is audio-based (sudden loudness), not a trained vision model. Loud music,
  radio or voice chat can cause false picks, so turn game radio off when recording.
- Center crop can cut the minimap and HUD; switch to Full frame to keep them.
- Keep the app open while it analyzes or exports.
- The debug APK is for testing. For Play Store release, use Generate Signed App Bundle.
