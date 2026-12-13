# StyleWithin

StyleWithin is a fashion app for Android. You build a digital wardrobe, then get outfit ideas
based on style, occasion and the weather.

Module: CIS4034-N Mobile App Development.
Built with Kotlin, the Android SDK and Jetpack Compose.

## What the app does (by sprint)

| Sprint | What was built |
| --- | --- |
| 1 | Splash screen, register and login with validation, welcome screen with logo, logout (first a demo login, later Firebase Authentication) |
| 2 | Digital wardrobe: add items, categories, camera photo, gallery (Android Photo Picker), SQLite storage |
| 3 | Outfit recommendations: styles, occasions, colour matching, accessories |
| 4 | Weather: current location or typed city, weather + occasion suggestions |
| 5 | Testing, bug fixes, privacy and security review, Firebase Authentication for real sign-in |

## How to run it

1. Install a recent version of Android Studio.
2. Open the `StylewithinApp` folder (the one with `settings.gradle.kts`) and let Gradle sync.
3. Pick an emulator or a phone (Android 7.0 / API 24 or newer) and press Run.
   - Min SDK: 24, Target SDK: 37.
4. Weather needs no API key (free Open-Meteo service).
5. Login uses Firebase Authentication. The `app/google-services.json` file is already in the project.
   In the Firebase Console go to Authentication, then Sign-in method, and make sure Email/Password is enabled.
6. Use JDK 17 or newer for Gradle (Android Studio: Settings > Build Tools > Gradle > Gradle JDK).

If Android Studio asks for the SDK path it creates `local.properties` by itself.
That file is not part of the project, so it is not shared.

## Permissions (and why)

| Permission | Why | When it is asked |
| --- | --- | --- |
| INTERNET | Get the weather from Open-Meteo (HTTPS only) | Not asked, normal permission |
| ACCESS_COARSE_LOCATION | Approximate location for city-level weather | Only when the user taps "Use My Current Location" |
| CAMERA | Take a clothing photo | Only when the user taps "Take a Photo" |

Gallery photos use the Android Photo Picker, so no storage permission is needed.
If a permission is denied, the app still works (type a city, use the gallery or enter items by hand).

## Where data is stored

- Wardrobe items: SQLite database on the phone.
- Clothing photos: the app's private folder, which other apps can't read.
- Accounts (email, display name, password) are held by Firebase Authentication, not in the app. The app never stores the password.
- Last weather result: private preferences, so it can be shown offline. Location coordinates are not saved.
- Backup is switched off, so none of this is copied to the cloud.

## Security notes

- Network traffic is HTTPS only (plain http is blocked by the network security config).
- Login and registration go to Firebase Authentication over HTTPS. The app never saves the password.
- The wardrobe is still saved in the local SQLite database and is not split by account, so treat the app as one user per phone.
- Personal data (GDPR): Firebase holds the email address and display name. Wardrobe data and photos stay on the phone.

## Tests

- Android Studio: right-click `app/src/androidTest` and choose Run (needs an emulator or phone).
- Command line: `./gradlew connectedAndroidTest` (with a device or emulator running).

## Third-party services and libraries

- Open-Meteo (weather and geocoding): free, no key needed.
- Firebase Authentication (Google): sign-in and accounts.
- AndroidX and Jetpack Compose (Apache 2.0 licence).
