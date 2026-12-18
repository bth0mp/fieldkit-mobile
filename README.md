# Fieldkit AI

A notebook for questions you want to answer on your own phone.

Start with the words you saved. Find the original passage even without a model. When local inference arrives, you should be able to check an answer against that same passage.

## Follow the build

- [Open work](https://github.com/bth0mp/fieldkit-mobile/issues) defines what each feature must do.
- [Pull requests](https://github.com/bth0mp/fieldkit-mobile/pulls) show the changes and verification evidence.
- [Merged work](https://github.com/bth0mp/fieldkit-mobile/pulls?q=is%3Apr+is%3Amerged) records what reached `main`.

## Android review build

Use JDK 17, Android SDK 36 and `ANDROID_HOME`. From the repository root:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

On Windows use `gradlew.bat`. The output is `app/build/outputs/apk/debug/app-debug.apk`. The only configured app ID is `com.bth0mp.fieldkit.mobile.review`. This is a debug build, not a release.

**Try it:** Save two lines: `Workshop` and `Filter K42`. Relaunch, search for `k42`, and tap the result. Line 2 should be marked in the original. Try canceling deletion, then confirm it to remove the test note.

This first version stores up to 100 notes (8,000 UTF-16 units each) in an app-private SQLite database. It has no Internet permission, no account and no model. Search is literal, case-insensitive and returns the first matching line per note. No editing, sync, recovery or app-level encryption yet. Drafts live in memory. Use test data only.

**Field kit:** Choose Quick reference to spell words in a radio alphabet, or Unit converter for miles/kilometers, pounds/kilograms and Celsius/Fahrenheit. Swap reverses the direction, keeping the entered number. Results round to six decimal places. These tools work without a model.

## Build inputs

- [Gradle](https://gradle.org/) 8.13 (Apache-2.0); generated wrapper with a pinned distribution checksum. [Android Gradle plugin](https://developer.android.com/build) 8.13.0 (Apache-2.0).
- [Kotlin](https://kotlinlang.org/) and the Compose compiler 2.2.0 (Apache-2.0); [AndroidX](https://developer.android.com/jetpack/androidx) Activity, Lifecycle and Compose Material 3 (Apache-2.0). Versions are in `app/build.gradle.kts`.
- [JUnit](https://junit.org/junit4/) 4.13.2 (EPL-1.0) for local tests only. System fonts and original vector drawing. Review transitive notices before distribution.

## Development rules

Write the application and artwork from scratch. Do not import previous application sources, history, content or assets. Standard tooling and independently selected libraries must have a known origin and license. Keep the search and evidence rules independent of platform APIs. Android is the first client.

Use one feature branch per reviewable change. Test with synthetic data. Never commit private notebooks, credentials, signing materials, model weights, phone captures or build outputs. Merge by pull request after approval, preserving the review history. A merge is not a release.
