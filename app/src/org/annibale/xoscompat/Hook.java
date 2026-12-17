package org.annibale.xoscompat;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.WifiManager;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * K90 AirDrop compatibility hooks, ported from the original legacy Xposed API
 * implementation to the libxposed API 102. MiAirDrop's CoexModule remains a
 * second entry class in the same APK (see META-INF/xposed/java_init.list).
 */
public final class Hook extends XposedModule {
    private static final String TAG = "AnnibaleXosCompat";
    private static final String PACKAGE = "com.miui.mishare.connectivity";
    private static final String RADIO_PROPERTY = "sys.xos.exclusive";
    private static final Set<String> BT_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.bluetooth", "com.xiaomi.bluetooth"));

    private final AtomicBoolean installed = new AtomicBoolean();
    private final Set<Method> hookedReceivers = new HashSet<>();
    private Method getProperty;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        String pkg = param.getPackageName();
        if (BT_PACKAGES.contains(pkg)) {
            if (!installed.compareAndSet(false, true)) return;
            Log.i(TAG, "BT_SCAN_HOOK_ACTIVE package=" + pkg);
            BleScanCompat.install(this);
            return;
        }
        if (!PACKAGE.equals(pkg)) return;
        if (!installed.compareAndSet(false, true)) return;

        Log.i(TAG, "HOOK_ACTIVE version=0.4.8-merged");
        try {
            getProperty = Class.forName("android.os.SystemProperties")
                    .getDeclaredMethod("get", String.class, String.class);
        } catch (Throwable error) {
            Log.w(TAG, "SystemProperties unavailable", error);
        }

        try {
            ReceiveShortcut.install(this);
        } catch (Throwable error) {
            Log.w(TAG, "RECEIVE_SHORTCUT_INSTALL_FAILED", error);
        }
        try {
            KeepEveryone.install(this, param.getClassLoader());
        } catch (Throwable error) {
            Log.w(TAG, "KEEP_EVERYONE_INSTALL_FAILED", error);
        }
        try {
            ShareMenuApple.install(this, param.getClassLoader());
        } catch (Throwable error) {
            Log.w(TAG, "SHARE_MENU_APPLE_INSTALL_FAILED", error);
        }
        try {
            MdnsCompat.install(this);
        } catch (Throwable error) {
            Log.w(TAG, "MDNS_INSTALL_FAILED", error);
        }
        try {
            installWifiCompat();
        } catch (Throwable error) {
            Log.w(TAG, "WIFI_COMPAT_INSTALL_FAILED", error);
        }
    }

    private void installWifiCompat() throws Exception {
        reportWhileExclusive("getWifiState", WifiManager.WIFI_STATE_ENABLED);
        reportWhileExclusive("isWifiEnabled", Boolean.TRUE);

        hook(WifiManager.class.getDeclaredMethod("setWifiEnabled", boolean.class))
                .setId("annibale_wifi_set_enabled")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    if (Boolean.TRUE.equals(chain.getArg(0)) && ownsRadio()) return Boolean.TRUE;
                    return chain.proceed();
                });

        XposedInterface.Hooker register = chain -> {
            Object receiver = chain.getArg(0);
            Object filter = chain.getArg(1);
            if (receiver instanceof BroadcastReceiver && filter instanceof IntentFilter
                    && ((IntentFilter) filter).hasAction(WifiManager.WIFI_STATE_CHANGED_ACTION)) {
                watchReceiver((BroadcastReceiver) receiver);
            }
            return chain.proceed();
        };

        for (Method method : Class.forName("android.app.ContextImpl").getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (method.getName().startsWith("registerReceiver") && types.length >= 2
                    && types[0] == BroadcastReceiver.class && types[1] == IntentFilter.class) {
                try {
                    hook(method)
                            .setId("annibale_register_receiver")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(register);
                } catch (Throwable error) {
                    Log.w(TAG, "Could not hook registerReceiver " + method, error);
                }
            }
        }
    }

    private boolean ownsRadio() {
        try {
            return getProperty != null && "1".equals(getProperty.invoke(null, RADIO_PROPERTY, ""));
        } catch (ReflectiveOperationException exception) {
            return false;
        }
    }

    private void reportWhileExclusive(String name, Object value) throws NoSuchMethodException {
        hook(WifiManager.class.getDeclaredMethod(name))
                .setId("annibale_wifi_report_" + name)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> ownsRadio() ? value : chain.proceed());
    }

    private synchronized void watchReceiver(BroadcastReceiver receiver) {
        try {
            Method method = receiver.getClass().getMethod("onReceive", Context.class, Intent.class);
            if (hookedReceivers.contains(method)) return;

            hook(method)
                    .setId("annibale_wifi_state_receiver")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object arg = chain.getArg(1);
                        Intent intent = arg instanceof Intent ? (Intent) arg : null;
                        if (intent != null
                                && WifiManager.WIFI_STATE_CHANGED_ACTION.equals(intent.getAction())
                                && ownsRadio()) {
                            return null;
                        }
                        return chain.proceed();
                    });
            hookedReceivers.add(method);
        } catch (NoSuchMethodException | RuntimeException exception) {
            Log.w(TAG, "Could not hook a Wi-Fi receiver", exception);
        }
    }
}
