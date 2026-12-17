package org.annibale.xoscompat;

import android.util.Log;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Xiaomi Share 5.5.1_20261126_2148 keeps "Everyone" receive mode for only
 * 10 minutes through s1.b (log tag "AutoClose"). Keeping f(), i() and d()
 * from running leaves the stock switch state untouched.
 */
final class KeepEveryone {
    private static final String TAG = "AnnibaleXosCompat";
    private static final String AUTO_CLOSE_CLASS = "s1.b";

    private KeepEveryone() {
    }

    static void install(XposedModule module, ClassLoader classLoader) {
        try {
            Class<?> autoClose = Class.forName(AUTO_CLOSE_CLASS, false, classLoader);
            int hooked = 0;
            for (String name : new String[]{"f", "i", "d"}) {
                Method method = null;
                for (Method candidate : autoClose.getDeclaredMethods()) {
                    if (candidate.getName().equals(name) && candidate.getParameterCount() == 0) {
                        method = candidate;
                        break;
                    }
                }
                if (method == null) {
                    Log.w(TAG, "KEEP_EVERYONE method not found: " + AUTO_CLOSE_CLASS + "." + name + "()");
                    continue;
                }
                final String methodName = name;
                try {
                    module.hook(method)
                            .setId("annibale_keep_everyone_" + methodName)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Log.i(TAG, "KEEP_EVERYONE skip AutoClose." + methodName + "()");
                                return null;
                            });
                    hooked++;
                    Log.i(TAG, "KEEP_EVERYONE hooked " + AUTO_CLOSE_CLASS + "." + name + "()");
                } catch (Throwable error) {
                    Log.w(TAG, "KEEP_EVERYONE hook failed: " + AUTO_CLOSE_CLASS + "." + name + "()", error);
                }
            }
            Log.i(TAG, "KEEP_EVERYONE installed hooks=" + hooked);
        } catch (Throwable error) {
            Log.w(TAG, "KEEP_EVERYONE AutoClose class not found: " + AUTO_CLOSE_CLASS, error);
        }
    }
}
