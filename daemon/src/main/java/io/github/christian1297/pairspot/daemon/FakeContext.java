package io.github.christian1297.pairspot.daemon;

import android.annotation.SuppressLint;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.net.TetheringManager;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Supplier;

/**
 * Context for a process started via app_process that correctly identifies itself to the system
 * as the shell package (com.android.shell, UID 2000).
 *
 * <p>Same approach as scrcpy: an ActivityThread is created via reflection to obtain the system
 * context. Package name and attribution are redirected to the shell so that system services can
 * verify the caller package name against the UID.
 *
 * <p>Hidden APIs (reflection): ActivityThread constructor/fields, ServiceManager.getService,
 * TetheringManager(Context, Supplier). See SPEC, PoC-2.
 */
// Hidden APIs are the point of this class; the shell user is allowed to use them.
@SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi"})
final class FakeContext extends ContextWrapper {
    static final String SHELL_PACKAGE = "com.android.shell";
    private static final String TETHERING_SERVICE = "tethering";

    private TetheringManager tetheringManager;

    private FakeContext(Context base) {
        super(base);
    }

    // prepareMainLooper() is deprecated for apps (the framework does it for them); a process
    // started via app_process has no framework, so it must be called here.
    @SuppressWarnings("deprecation")
    static FakeContext create() throws ReflectiveOperationException {
        if (Looper.getMainLooper() == null) {
            Looper.prepareMainLooper();
        }
        Class<?> activityThreadClass = Class.forName("android.app.ActivityThread");
        Constructor<?> constructor = activityThreadClass.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object activityThread = constructor.newInstance();

        Field current = activityThreadClass.getDeclaredField("sCurrentActivityThread");
        current.setAccessible(true);
        current.set(null, activityThread);

        Field systemThread = activityThreadClass.getDeclaredField("mSystemThread");
        systemThread.setAccessible(true);
        systemThread.setBoolean(activityThread, true);

        Method getSystemContext = activityThreadClass.getDeclaredMethod("getSystemContext");
        Context systemContext = (Context) getSystemContext.invoke(activityThread);
        return new FakeContext(systemContext);
    }

    @Override
    public String getPackageName() {
        return SHELL_PACKAGE;
    }

    @Override
    public String getOpPackageName() {
        return SHELL_PACKAGE;
    }

    @Override
    public String getAttributionTag() {
        return null;
    }

    @Override
    public AttributionSource getAttributionSource() {
        return new AttributionSource.Builder(Protocol.SHELL_UID).setPackageName(SHELL_PACKAGE).build();
    }

    @Override
    public Context getApplicationContext() {
        return this;
    }

    /**
     * Build the TetheringManager with this context instead of via getSystemService(): the system
     * context would otherwise identify itself as package "android", which fails the package/UID
     * check in the tethering service.
     */
    synchronized TetheringManager tetheringManager() throws ReflectiveOperationException {
        if (tetheringManager == null) {
            Method getService =
                    Class.forName("android.os.ServiceManager").getMethod("getService", String.class);
            Supplier<IBinder> connector =
                    () -> {
                        try {
                            return (IBinder) getService.invoke(null, TETHERING_SERVICE);
                        } catch (ReflectiveOperationException e) {
                            Log.e(Main.TAG, "Tethering service not reachable", e);
                            return null;
                        }
                    };
            Constructor<TetheringManager> constructor =
                    TetheringManager.class.getDeclaredConstructor(Context.class, Supplier.class);
            constructor.setAccessible(true);
            tetheringManager = constructor.newInstance(this, connector);
        }
        return tetheringManager;
    }
}
