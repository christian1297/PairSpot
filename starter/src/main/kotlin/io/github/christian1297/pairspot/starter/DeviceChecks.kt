package io.github.christian1297.pairspot.starter

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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

    // The Starter's own signers cannot change while it runs: read once.
    @Volatile private var ownSigners: List<ByteArray>? = null

    fun pairSpot(context: Context): PairSpot {
        val pm = context.packageManager
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val own = ownSigners ?: pm.getPackageInfo(context.packageName, flags).signingInfo
            ?.apkContentsSigners?.map { it.toByteArray() }.orEmpty().also { ownSigners = it }
        val theirs = try {
            pm.getPackageInfo(PAIRSPOT_PACKAGE, flags)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        val info = theirs?.applicationInfo
        val state = Rules.checkPairSpot(
            ownSigners = own,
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

    /**
     * Connected to a Wi-Fi network (SPEC 2.8.7, ACCESS_NETWORK_STATE). Initial value when the Starter
     * comes to the foreground; MainActivity then follows changes with a callback until it pauses.
     * Nothing in the background. Wireless debugging needs it.
     */
    @Suppress("DEPRECATION") // allNetworks: the only synchronous way to see a Wi-Fi that is not the default network.
    fun wifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        return runCatching {
            cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        }.getOrDefault(true)
    }

    /** Keys of the switches in the developer options, used as scroll target (PoC-24). */
    const val KEY_WIRELESS_DEBUGGING = "toggle_adb_wireless"
    const val KEY_USB_DEBUGGING = "enable_adb"

    /** Developer options, scrolled to the switch [scrollTo] (Settings highlights it). */
    fun openDeveloperOptions(context: Context, scrollTo: String = KEY_WIRELESS_DEBUGGING): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", scrollTo)
        // CLEAR_TASK: an already open Settings task would only be brought to the front, and then
        // the scroll target is ignored (S1 device test).
        return open(context, intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    fun openAppSettings(context: Context): Boolean =
        open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))

    fun openWifiSettings(context: Context): Boolean = open(context, Intent(Settings.ACTION_WIFI_SETTINGS))

    fun openNotificationSettings(context: Context): Boolean =
        open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))

    private fun open(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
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
