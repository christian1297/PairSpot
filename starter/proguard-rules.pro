# JNI: native method names must stay (also covered by the default rules, kept explicit).
-keepclasseswithmembernames class io.github.christian1297.pairspot.starter.adb.PairingNative {
    native <methods>;
}

# Open source: no renaming, so that stack traces in logcat stay readable.
-dontobfuscate
