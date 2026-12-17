package org.annibale.xoscompat;

import android.util.Log;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketAddress;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Fixes the mDNS IPv6 multicast socket's outbound interface and hop limit
 * when it joins on xos0.
 */
final class MdnsCompat {
    private static final String TAG = "AnnibaleXosCompat";

    private MdnsCompat() {
    }

    static void install(XposedModule module) throws NoSuchMethodException {
        module.hook(MulticastSocket.class.getDeclaredMethod(
                        "joinGroup", SocketAddress.class, NetworkInterface.class))
                .setId("annibale_mdns_xos_join_group")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        Object arg0 = chain.getArg(0);
                        Object arg1 = chain.getArg(1);
                        if (!(arg0 instanceof InetSocketAddress) || !(arg1 instanceof NetworkInterface)) {
                            return result;
                        }
                        InetSocketAddress group = (InetSocketAddress) arg0;
                        NetworkInterface nic = (NetworkInterface) arg1;
                        Object self = chain.getThisObject();
                        if (!(self instanceof MulticastSocket)) return result;
                        MulticastSocket socket = (MulticastSocket) self;
                        if (group.getPort() != 5353 || socket.getLocalPort() != 5353
                                || !"xos0".equals(nic.getName())) {
                            return result;
                        }
                        if (!InetAddress.getByName("ff02::fb").equals(group.getAddress())) return result;
                        socket.setNetworkInterface(nic);
                        socket.setTimeToLive(255);
                        Log.i(TAG, "MDNS_XOS_OUTBOUND_INTERFACE_FIXED hop=255");
                    } catch (IOException error) {
                        Log.w(TAG, "MDNS_XOS_BIND_FAILED", error);
                    }
                    return result;
                });
    }
}
