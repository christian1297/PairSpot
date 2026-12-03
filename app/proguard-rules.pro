# The daemon is started by class name via app_process from the installed APK
# (io.github.christian1297.pairspot.daemon.Main) and builds its binder and callbacks with reflection against
# framework classes. Keep the whole package unchanged.
-keep class io.github.christian1297.pairspot.daemon.** { *; }

# Open source: no renaming, so that stack traces in logcat stay readable.
-dontobfuscate
