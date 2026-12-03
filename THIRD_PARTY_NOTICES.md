# Third-party notices

PairSpot includes the following third-party components. All of them are licensed under the
[Apache License, Version 2.0](https://www.apache.org/licenses/LICENSE-2.0). The full license text
is shipped with the app (`app/src/main/res/raw/apache_2_0.txt`) and shown under
"Open source licenses" in the app.

| Component | Copyright holder |
|---|---|
| AndroidX libraries (Activity, Compose UI, Foundation, Material 3, Lifecycle, Core and their transitive AndroidX dependencies) | The Android Open Source Project |
| Kotlin standard library | JetBrains s.r.o. and Kotlin contributors |
| kotlinx.coroutines, kotlinx.serialization | JetBrains s.r.o. and contributors |
| JetBrains annotations | JetBrains s.r.o. |
| Guava ListenableFuture | The Guava Authors |
| JSpecify annotations | The JSpecify Authors |
| Material icons (vector paths in `app/src/main/res/drawable/ic_*.xml`) | Google LLC |

Build-time tools (Gradle, Android Gradle Plugin, JUnit for tests) are not part of the app.

To regenerate the list of bundled libraries:

```
gradlew :app:dependencies --configuration releaseRuntimeClasspath
```
