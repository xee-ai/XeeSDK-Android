# XeeSDK-Android

Android SDK for the Xee subscription server, in preview. It builds on MIT-licensed open-source code; `LICENSE` carries the upstream copyright notice.

- Module `xee`: Kotlin, Play Billing 9.1, Android 6 (API 23) and later. `example`: an app that shows a paywall, buys and restores.
- Public keys start with `xee_`. Requests send `Authorization: Api-Key <key>` and `xee-*` headers.

```kotlin
Xee.activate(this, "YOUR_SDK_KEY")
Xee.identify("customer-1")
val profile = Xee.getProfile()
```

## Build and test

Needs JDK 17 and the Android SDK.

```bash
./gradlew :xee:testDebugUnitTest          # unit tests, no device
./gradlew :xee:publishToMavenLocal        # ai.xee:xee-android:0.1.0-preview in ~/.m2
scripts/audit.sh                          # no upstream name outside LICENSE
python3 scripts/check-doc-snippets.py ../../xee-skills/plugin/skills/xee-docs/docs
```

End to end on a running emulator, with Google faked: in `server/`, `cargo run --example android_e2e`; then `scripts/e2e.sh`.

Real purchases need a Play Console account: see the docs page `android-sandbox-testing`. Until its checklist passes, the SDK stays a preview.
