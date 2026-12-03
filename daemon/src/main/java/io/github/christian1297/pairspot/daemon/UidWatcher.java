package io.github.christian1297.pairspot.daemon;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Handler;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Reports when an app process becomes active or goes away - so that the daemon can re-deliver
 * its binder to the app after every process start.
 *
 * <p>Uses ActivityManager.addOnUidImportanceListener (SystemApi). The framework builds the
 * version-dependent IUidObserver implementation itself; we only attach to the listener interface
 * via java.lang.reflect.Proxy. Requires PACKAGE_USAGE_STATS (the shell has it).
 */
@SuppressLint("PrivateApi") // see class comment; runs as the shell user
final class UidWatcher {
    interface Listener {
        void onImportance(int uid, int importance);
    }

    private UidWatcher() {}

    static void register(Context context, Handler handler, int importanceCutpoint, Listener listener)
            throws ReflectiveOperationException {
        Constructor<ActivityManager> constructor =
                ActivityManager.class.getDeclaredConstructor(Context.class, Handler.class);
        constructor.setAccessible(true);
        ActivityManager activityManager = constructor.newInstance(context, handler);

        Class<?> listenerType = Class.forName("android.app.ActivityManager$OnUidImportanceListener");
        Object proxy =
                Proxy.newProxyInstance(
                        listenerType.getClassLoader(),
                        new Class<?>[] {listenerType},
                        (self, method, args) -> {
                            switch (method.getName()) {
                                case "onUidImportance":
                                    listener.onImportance((Integer) args[0], (Integer) args[1]);
                                    return null;
                                case "hashCode":
                                    return System.identityHashCode(self);
                                case "equals":
                                    return self == args[0];
                                case "toString":
                                    return "PairSpotUidWatcher";
                                default:
                                    return null;
                            }
                        });
        Method add = ActivityManager.class.getMethod("addOnUidImportanceListener", listenerType, int.class);
        add.invoke(activityManager, proxy, importanceCutpoint);
    }
}
