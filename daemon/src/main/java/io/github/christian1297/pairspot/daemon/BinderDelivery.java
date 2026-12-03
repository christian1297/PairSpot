package io.github.christian1297.pairspot.daemon;

import android.annotation.SuppressLint;
import android.content.AttributionSource;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;
import java.lang.reflect.Method;

/**
 * Hands the daemon binder to the app by calling {@code call()} on the app's ContentProvider, just
 * like the shell command {@code content call} does. The app checks
 * {@code Binder.getCallingUid() == 2000}.
 *
 * <p>Hidden APIs (reflection): ActivityManager.getService, IActivityManager
 * .getContentProviderExternal/.removeContentProviderExternalAsUser, ContentProviderHolder
 * .provider, IContentProvider.call.
 */
@SuppressLint("PrivateApi") // see class comment; runs as the shell user
final class BinderDelivery {
    private static final int USER_SYSTEM = 0;

    private final Object activityManager;
    private final Method getProviderExternal;
    private final Method removeProviderExternal;
    private final Method call;

    BinderDelivery() throws ReflectiveOperationException {
        activityManager =
                Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        Class<?> iActivityManager = Class.forName("android.app.IActivityManager");
        getProviderExternal =
                iActivityManager.getMethod(
                        "getContentProviderExternal",
                        String.class, int.class, IBinder.class, String.class);
        removeProviderExternal =
                iActivityManager.getMethod(
                        "removeContentProviderExternalAsUser", String.class, IBinder.class, int.class);
        call =
                Class.forName("android.content.IContentProvider")
                        .getMethod(
                                "call",
                                AttributionSource.class,
                                String.class,
                                String.class,
                                String.class,
                                Bundle.class);
    }

    /** @return true on success; false if the app is not installed or not reachable. */
    boolean deliver(IBinder daemon) {
        IBinder token = new Binder();
        try {
            Object holder =
                    getProviderExternal.invoke(activityManager, Protocol.AUTHORITY, USER_SYSTEM, token, "*pairspot*");
            if (holder == null) {
                Log.w(Main.TAG, "App provider not found");
                return false;
            }
            try {
                Object provider = holder.getClass().getField("provider").get(holder);
                Bundle extras = new Bundle();
                extras.putBinder(Protocol.KEY_BINDER, daemon);
                AttributionSource shell =
                        new AttributionSource.Builder(Protocol.SHELL_UID)
                                .setPackageName(FakeContext.SHELL_PACKAGE)
                                .build();
                call.invoke(provider, shell, Protocol.AUTHORITY, Protocol.METHOD_DELIVER, null, extras);
                return true;
            } finally {
                removeProviderExternal.invoke(activityManager, Protocol.AUTHORITY, token, USER_SYSTEM);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.e(Main.TAG, "Binder delivery failed", e);
            return false;
        }
    }
}
