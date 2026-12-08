package io.github.christian1297.pairspot.starter

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import io.github.christian1297.pairspot.starter.core.Rules
import io.github.christian1297.pairspot.starter.core.StartCommands
import java.io.File
import java.security.MessageDigest

/** Reads the device state the Starter needs (SPEC 2.8.2–2.8.4). */
object DeviceChecks {
    const val PAIRSPOT_PACKAGE = "io.github.christian1297.pairspot"
    private const val ADB_WIFI_ENABLED = "adb_wifi_enabled"

    fun usbDebugging(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1

    fun wirelessDebugging(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, ADB_WIFI_ENABLED, 0) == 1

    val wirelessDebuggingUri = Settings.Global.getUriFor(ADB_WIFI_ENABLED)!!

    /** The installed PairSpot, if the Starter would accept it. */
    class PairSpot(val state: Rules.PairSpotState, val apkPath: String?)

    fun pairSpot(context: Context): PairSpot {
        val pm = context.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val own = pm.getPackageInfo(context.packageName, flags).signingInfo
        val theirs = try {
            pm.getPackageInfo(PAIRSPOT_PACKAGE, flags)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        val info = theirs?.applicationInfo
        val state = Rules.checkPairSpot(
            ownSigners = own?.apkContentsSigners?.map { it.toByteArray() }.orEmpty(),
            pairSpotSigners = theirs?.signingInfo?.apkContentsSigners?.map { it.toByteArray() },
            pairSpotHasMultipleSigners = theirs?.signingInfo?.hasMultipleSigners() ?: false,
            sourceDir = info?.sourceDir,
            hasSplits = !info?.splitSourceDirs.isNullOrEmpty(),
        )
        return PairSpot(state, info?.sourceDir.takeIf { state == Rules.PairSpotState.OK })
    }

    /** SHA-256 of the APK, computed by the Starter itself (SPEC 2.8.4). */
    fun sha256(path: String): String {
        require(StartCommands.isValidApkPath(path))
        val md = MessageDigest.getInstance("SHA-256")
        File(path).inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return Rules.hex(md.digest())
    }

    /** Developer options, scrolled to Wireless Debugging (PoC-24). */
    fun openWirelessDebugging(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            // CLEAR_TASK: an already open Settings task would only be brought to the front, and then
            // the scroll target is ignored (S1 device test).
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    fun openPairSpot(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(PAIRSPOT_PACKAGE) ?: return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    private val DAEMON_STATUS_URI = Uri.parse("content://io.github.christian1297.pairspot.daemon")

    /**
     * Asks PairSpot whether its service is running (only the Starter may ask, same signing key).
     * Blocks up to a few seconds: call it off the main thread. Null if PairSpot gives no answer.
     */
    fun daemonRunning(context: Context): Boolean? = runCatching {
        context.contentResolver.call(DAEMON_STATUS_URI, "daemonStatus", null, null)?.getBoolean("running")
    }.getOrNull()
}
