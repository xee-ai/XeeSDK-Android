# XeeSDK-Android

Android SDK for the Xee subscription server. It builds on MIT-licensed open-source code; `LICENSE` carries the upstream copyright notice.

- Module `xee`: Kotlin, Play Billing 9.1, Android 6 (API 23) and later. `example`: an app that shows a paywall, buys and restores.
- Public keys start with `xee_`. Requests send `Authorization: Api-Key <key>` and `xee-*` headers.

## Install

```kotlin
// settings.gradle.kts, in dependencyResolutionManagement.repositories
maven("https://www.xee.ai/maven") { content { includeGroup("ai.xee") } }

// app/build.gradle.kts
implementation("ai.xee:xee-android:0.1.0")
```

```kotlin
Xee.activate(this, "YOUR_SDK_KEY")
Xee.identify("customer-1")
val profile = Xee.getProfile()
```

## Build and test

Needs JDK 17 and the Android SDK.

```bash
./gradlew :xee:testDebugUnitTest          # unit tests, no device
./gradlew :xee:publishToMavenLocal        # ai.xee:xee-android:0.1.0 in ~/.m2
./gradlew :xee:publishReleasePublicationToSiteRepository  # build/site-maven, copied to the website's maven/ folder
scripts/audit.sh                          # no upstream name outside LICENSE
python3 scripts/check-doc-snippets.py ../../xee-skills/plugin/skills/xee-docs/docs
```

End to end on a running emulator, with Google faked: in `server/`, `cargo run --example android_e2e`; then `scripts/e2e.sh`.

Real purchases need a Play Console account: see the docs page `android-sandbox-testing`.

## Release

Raise `version` in `xee/build.gradle.kts`, run the publish task above, copy `build/site-maven/ai` into `website/maven/` of the main repository and deploy the website. A published version is never replaced: apps and Gradle caches keep the files they downloaded.
