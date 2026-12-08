# Third-party notices

PairSpot and the optional PairSpot Starter include the following third-party components. All of
them are licensed under the [Apache License, Version 2.0](https://www.apache.org/licenses/LICENSE-2.0).
The full license text is shipped with both apps (`app/src/main/res/raw/apache_2_0.txt`,
`starter/src/main/res/raw/apache_2_0.txt`) and shown under "Open source licenses" in each app.

## PairSpot app

| Component | Copyright holder |
|---|---|
| AndroidX libraries (Activity, Compose UI, Foundation, Material 3, Lifecycle, Core and their transitive AndroidX dependencies) | The Android Open Source Project |
| Kotlin standard library | JetBrains s.r.o. and Kotlin contributors |
| kotlinx.coroutines, kotlinx.serialization | JetBrains s.r.o. and contributors |
| JetBrains annotations | JetBrains s.r.o. |
| Guava ListenableFuture | The Guava Authors |
| JSpecify annotations | The JSpecify Authors |
| Material icons (vector paths in `app/src/main/res/drawable/ic_*.xml`) | Google LLC |

## PairSpot Starter

| Component | Copyright holder |
|---|---|
| AndroidX libraries (Activity, Compose UI, Foundation, Material 3, Lifecycle, Core and their transitive AndroidX dependencies) | The Android Open Source Project |
| Kotlin standard library | JetBrains s.r.o. and Kotlin contributors |
| kotlinx.coroutines, kotlinx.serialization | JetBrains s.r.o. and contributors |
| JetBrains annotations | JetBrains s.r.o. |
| Guava ListenableFuture | The Guava Authors |
| JSpecify annotations | The JSpecify Authors |
| [BoringSSL](https://boringssl.googlesource.com/boringssl) (only `libcrypto`, statically linked; pinned commit as git submodule `starter/third_party/boringssl`), including fiat-crypto | Google LLC, the BoringSSL authors, the fiat-crypto authors |
| ADB pairing and connection (`starter/src/main/cpp/pairing_jni.cpp`, `starter/src/main/kotlin/.../starter/adb/`): written from the AOSP `packages/modules/adb` sources and changed for the Starter | The Android Open Source Project |
| Material icons (vector paths in `starter/src/main/res/drawable/ic_*.xml`) | Google LLC |

BoringSSL's `LICENSE` also mentions Go-licensed parts of its TLS test suite. They are not built
into the Starter.

Build-time tools (Gradle, Android Gradle Plugin, NDK, CMake, JUnit for tests) are not part of the apps.

To regenerate the list of bundled libraries:

```
gradlew :app:dependencies --configuration releaseRuntimeClasspath
gradlew :starter:dependencies --configuration releaseRuntimeClasspath
```
