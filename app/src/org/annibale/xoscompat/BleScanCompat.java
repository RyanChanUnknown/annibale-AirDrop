package org.annibale.xoscompat;

import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanSettings;
import android.os.ParcelUuid;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.List;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Share-related BLE scans (Apple 0x004C / Xiaomi service UUIDs) are raised to
 * SCAN_MODE_LOW_LATENCY. Other scans keep the stock scan mode.
 */
final class BleScanCompat {
    private static final String TAG = "AnnibaleXosCompat";
    private static final int APPLE_COMPANY_ID = 0x004C;

    private BleScanCompat() {
    }

    static void install(XposedModule module) {
        try {
            int hooked = 0;
            for (Method method : BluetoothLeScanner.class.getDeclaredMethods()) {
                if (!"startScan".equals(method.getName())) continue;

                boolean takesSettings = false;
                for (Class<?> type : method.getParameterTypes()) {
                    if (type == ScanSettings.class) {
                        takesSettings = true;
                        break;
                    }
                }
                if (!takesSettings) continue;

                try {
                    module.hook(method)
                            .setId("annibale_ble_scan_" + hooked)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object[] args = chain.getArgs().toArray(new Object[0]);
                                int index = -1;
                                ScanSettings settings = null;
                                List<?> filters = null;
                                for (int i = 0; i < args.length; i++) {
                                    Object arg = args[i];
                                    if (arg instanceof ScanSettings) {
                                        settings = (ScanSettings) arg;
                                        index = i;
                                    } else if (arg instanceof List) {
                                        filters = (List<?>) arg;
                                    }
                                }
                                if (settings == null || index < 0) return chain.proceed();
                                if (settings.getScanMode() == ScanSettings.SCAN_MODE_LOW_LATENCY) {
                                    return chain.proceed();
                                }
                                if (!shareScan(filters)) return chain.proceed();
                                try {
                                    args[index] = new ScanSettings.Builder()
                                            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                                            .setReportDelay(0)
                                            .setCallbackType(settings.getCallbackType())
                                            .setLegacy(settings.getLegacy())
                                            .setPhy(settings.getPhy())
                                            .build();
                                    Log.i(TAG, "BLE_SHARE_SCAN_UPGRADED from=" + settings.getScanMode());
                                } catch (Throwable error) {
                                    Log.w(TAG, "BLE_SHARE_SCAN_UPGRADE_FAILED", error);
                                    return chain.proceed();
                                }
                                return chain.proceed(args);
                            });
                    hooked++;
                } catch (Throwable error) {
                    Log.w(TAG, "BLE_SCAN_HOOK_FAILED " + method, error);
                }
            }
            Log.i(TAG, "BLE_SCAN_HOOK_INSTALLED methods=" + hooked);
        } catch (Throwable error) {
            Log.w(TAG, "BLE_SCAN_HOOK_FAILED", error);
        }
    }

    private static boolean shareScan(List<?> filters) {
        if (filters == null) return false;
        for (Object item : filters) {
            if (!(item instanceof ScanFilter)) continue;
            ScanFilter filter = (ScanFilter) item;
            if (manufacturerId(filter) == APPLE_COMPANY_ID) return true;
            if (shareUuid(serviceData(filter))) return true;
            if (shareUuid(service(filter))) return true;
        }
        return false;
    }

    private static int manufacturerId(ScanFilter filter) {
        try {
            return filter.getManufacturerId();
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static ParcelUuid serviceData(ScanFilter filter) {
        try {
            return filter.getServiceDataUuid();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static ParcelUuid service(ScanFilter filter) {
        try {
            return filter.getServiceUuid();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean shareUuid(ParcelUuid parcel) {
        if (parcel == null) return false;
        int shortId = (int) ((parcel.getUuid().getMostSignificantBits() >>> 32) & 0xFFFF);
        switch (shortId) {
            case 0xFD2D: // Apple / Xiaomi proximity
            case 0xFE95: // Xiaomi MiBeacon
            case 0xFDAA: // Xiaomi
            case 0xFDEE: // Xiaomi
            case 0xFDB1: // Xiaomi
                return true;
            default:
                return false;
        }
    }
}
