package org.annibale.xoscompat;

import android.os.Bundle;
import android.util.Log;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Promotes the system share sheet's Apple-style MiShare discovery request to
 * an AirDrop-enabled one so Xiaomi and AirDrop peers are shown in the same row.
 */
final class ShareMenuApple {
    private static final String TAG = "AnnibaleXosCompat";
    private static final String SERVICE_INNER = "com.miui.mishare.connectivity.MiShareService$b";
    private static final String FLAG_APPLE_STYLE = "UI_MISHARE_SUPPORT_APPLE_STYLE";
    private static final String FLAG_AIRDROP_ONLY = "UI_MISHARE_AIRDROP_ONLY";

    private ShareMenuApple() {
    }

    static void install(XposedModule module, ClassLoader classLoader) {
        try {
            Class<?> inner = Class.forName(SERVICE_INNER, false, classLoader);
            Method target = null;
            for (Method candidate : inner.getDeclaredMethods()) {
                Class<?>[] args = candidate.getParameterTypes();
                if (candidate.getName().equals("r") && args.length == 3
                        && args[1] == String.class && args[2] == Bundle.class) {
                    target = candidate;
                    break;
                }
            }
            if (target == null) {
                Log.w(TAG, "SHARE_MENU_APPLE discover method r(...) not found in " + SERVICE_INNER);
                return;
            }

            module.hook(target)
                    .setId("annibale_share_menu_apple")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        try {
                            Object arg = chain.getArg(2);
                            Bundle bundle = arg instanceof Bundle ? (Bundle) arg : null;
                            if (bundle != null
                                    && bundle.getBoolean(FLAG_APPLE_STYLE, false)
                                    && !bundle.getBoolean(FLAG_AIRDROP_ONLY, false)) {
                                bundle.putBoolean(FLAG_AIRDROP_ONLY, true);
                                Log.i(TAG, "SHARE_MENU_APPLE promoted MiShare row discovery to include AirDrop peers");
                            }
                        } catch (Throwable error) {
                            Log.w(TAG, "SHARE_MENU_APPLE promote failed", error);
                        }
                        return chain.proceed();
                    });
            Log.i(TAG, "SHARE_MENU_APPLE hooked " + SERVICE_INNER + ".r("
                    + "IMiShareDiscoverCallback,String,Bundle)");
        } catch (Throwable error) {
            Log.w(TAG, "SHARE_MENU_APPLE install failed", error);
        }
    }
}
