package org.annibale.xoscompat;

import android.app.Activity;
import android.content.Intent;
import android.util.Log;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Routes the legacy Apple receive shortcut trampoline to the stock AirDrop
 * settings gate.
 */
final class ReceiveShortcut {
    private static final String TAG = "AnnibaleXosCompat";

    private ReceiveShortcut() {
    }

    static void install(XposedModule module) throws NoSuchMethodException {
        module.hook(Activity.class.getDeclaredMethod("startActivity", Intent.class))
                .setId("annibale_receive_shortcut")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object self = chain.getThisObject();
                    if (!(self instanceof Activity)) return chain.proceed();
                    Activity activity = (Activity) self;
                    if (!"com.xiaomi.sharop.AirDropShareTrampolineActivity"
                            .equals(activity.getClass().getName())) {
                        return chain.proceed();
                    }
                    Intent source = activity.getIntent();
                    if (source == null
                            || !source.getBooleanExtra("org.annibale.xoscompat.OPEN_RECEIVE", false)) {
                        return chain.proceed();
                    }
                    Object arg = chain.getArg(0);
                    if (!(arg instanceof Intent)) return chain.proceed();
                    Intent target = (Intent) arg;
                    if (!"com.miui.mishare.action.AIRDROP_SHARE_GATE".equals(target.getAction())) {
                        return chain.proceed();
                    }
                    Intent receive = new Intent(target)
                            .setAction("com.miui.mishare.action.AIRDROP_SETTING_GATE");
                    receive.removeExtra("com.miui.mishare.extra.AIRDROP_SHARE_EXTRAS");
                    receive.removeExtra("com.miui.mishare.extra.AIRDROP_SOURCE_ACTION");
                    Log.i(TAG, "RECEIVE_SHORTCUT_ROUTE");
                    return chain.proceed(new Object[]{receive});
                });
    }
}
