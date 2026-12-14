# Recite Quest — KMM (Android & iOS)

Kotlin Multiplatform Mobile + Compose Multiplatform app targeting Android and iOS, sharing the Arabic normalizer, recitation matcher, bundled Qur'an/stories data, and Compose UI.

## Layout

```
kmm/
├── composeApp/
│   └── src/
│       ├── commonMain/    Shared UI (Compose Multiplatform), ArabicNormalizer,
│       │                  RecitationMatcher, Quran/Stories/Progress data, and
│       │                  bundled JSON assets (composeResources/files/).
│       ├── commonTest/    Shared unit tests (run on both Android JVM and iOS Simulator).
│       ├── androidMain/   Android MainActivity + SpeechRecognizer, MediaPlayer,
│       │                  TextToSpeech, and SharedPreferences implementations.
│       └── iosMain/       iOS MainViewController + SFSpeechRecognizer/AVAudioEngine,
│                          AVPlayer, AVSpeechSynthesizer, and NSUserDefaults.
└── iosApp/                Xcode SwiftUI host project embedding ComposeApp.framework.
```

Bundled Qur'an text (`quran.json`, `story_verses.json`) and stories (`stories.json`) are copied verbatim from `../app/src/main/assets/`. Never type Qur'anic text by hand.

## Build and test

From `kmm/`:

```bash
# Run shared unit tests on Android (JVM)
./gradlew :composeApp:testDebugUnitTest

# Build Android debug APK
./gradlew :composeApp:assembleDebug

# Run shared unit tests on iOS Simulator (macOS + Xcode required)
./gradlew :composeApp:iosSimulatorArm64Test

# Build iOS Simulator app (macOS + Xcode required)
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -configuration Debug -sdk iphonesimulator build
```

Or open `kmm/iosApp/iosApp.xcodeproj` in Xcode to run on an iPhone or Simulator, and open `kmm/` in Android Studio for Android.

Requirements:
- JDK 17
- Android SDK (`ANDROID_HOME` set, compileSdk 35, minSdk 26)
- macOS with Xcode 15+ for iOS builds and Simulator tests
