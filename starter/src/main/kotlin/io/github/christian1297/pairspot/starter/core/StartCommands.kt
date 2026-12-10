package io.github.christian1297.pairspot.starter.core

/**
 * The fixed command list of the Starter (SPEC 2.8.4). These are the only shell commands it ever sends.
 * The only variable parts are the validated APK path and its SHA-256, both passed in single quotes.
 * Pure Kotlin, unit-tested.
 */
object StartCommands {
    const val DAEMON_CLASS = "io.github.christian1297.pairspot.daemon.Main"
    const val NICE_NAME = "pairspotd"

    /** Same rule as the SPEC: an APK path below /data/app with harmless characters only; no "." or ".." folder. */
    private val PATH_REGEX =
        Regex("^/data/app/(?!\\.{1,2}/)[A-Za-z0-9._=+~-]+/(?!\\.{1,2}/)[A-Za-z0-9._=+~-]+/base\\.apk$")
    private val HASH_REGEX = Regex("^[0-9a-f]{64}$")

    fun isValidApkPath(path: String): Boolean = PATH_REGEX.matches(path)

    fun isValidHash(hash: String): Boolean = HASH_REGEX.matches(hash)

    /** PIDs of shell-user processes named pairspotd, one per line. */
    private const val LIST_PIDS =
        "ps -A -o PID=,USER=,NAME= | while read p u n; do " +
            "[ \"\$u\" = shell ] && [ \"\$n\" = $NICE_NAME ] && echo \"\$p\"; done"

    /** C1 and C3: list the daemon's processes. */
    const val LIST: String = LIST_PIDS

    /** C2: hash check, stop the old daemon, start the new one, in one shell invocation (no gap). */
    fun start(apkPath: String, sha256: String): String {
        require(isValidApkPath(apkPath)) { "invalid APK path" }
        require(isValidHash(sha256)) { "invalid hash" }
        val p = "'$apkPath'"
        return "[ \"\$(sha256sum $p | cut -d' ' -f1)\" = '$sha256' ] || { echo HASH_MISMATCH; exit 3; }; " +
            "for x in \$($LIST_PIDS); do kill \$x; done; sleep 1; " +
            "setsid nohup app_process -Djava.class.path=$p /system/bin --nice-name=$NICE_NAME $DAEMON_CLASS " +
            "</dev/null >/dev/null 2>&1 & " +
            // Without the shell protocol v2, adbd kills the process group when this stream ends; wait until
            // the daemon has detached (setsid done, nice name set) before returning (S1 device test).
            "for i in 1 2 3 4 5 6 7 8 9 10; do [ -n \"\$($LIST_PIDS)\" ] && break; sleep 0.5; done; echo STARTED"
    }

    /** C4: switch Wireless Debugging off again. */
    const val WIRELESS_DEBUGGING_OFF = "settings put global adb_wifi_enabled 0"

    /** Parses the output of C1/C3 into PIDs; anything else is ignored. */
    fun parsePids(output: String): List<Int> =
        output.lineSequence().map { it.trim() }.filter { it.matches(Regex("^\\d{1,7}$")) }.map { it.toInt() }.toList()
}
