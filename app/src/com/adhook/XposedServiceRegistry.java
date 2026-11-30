package com.adhook;

import com.adhook.core.AdHookLog;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * Process-wide fan-out for {@link XposedServiceHelper}.
 * <p>
 * {@link XposedServiceHelper#registerListener} keeps only a single static listener slot and
 * overwrites any earlier listener. Registering both {@code RemoteConfigPublisher} and
 * {@code PluginArtifactPublisher} directly silently dropped config publication. All app-side
 * consumers must register here instead.
 */
public final class XposedServiceRegistry {

    private static final Object LOCK = new Object();
    private static final List<XposedServiceHelper.OnServiceListener> LISTENERS = new ArrayList<>();
    private static final Map<XposedService, Boolean> BOUND_SERVICES = new IdentityHashMap<>();
    private static boolean frameworkRegistered = false;

    private XposedServiceRegistry() {
    }

    public static void register(XposedServiceHelper.OnServiceListener listener) {
        if (listener == null) {
            return;
        }
        List<XposedService> replay;
        boolean needFrameworkRegister = false;
        synchronized (LOCK) {
            if (!LISTENERS.contains(listener)) {
                LISTENERS.add(listener);
            }
            replay = new ArrayList<>(BOUND_SERVICES.keySet());
            if (!frameworkRegistered) {
                frameworkRegistered = true;
                needFrameworkRegister = true;
            }
        }
        for (XposedService service : replay) {
            notifyBind(listener, service);
        }
        if (needFrameworkRegister) {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override
                public void onServiceBind(XposedService service) {
                    dispatchBind(service);
                }

                @Override
                public void onServiceDied(XposedService service) {
                    dispatchDied(service);
                }
            });
        }
    }

    static void dispatchBind(XposedService service) {
        if (service == null) {
            return;
        }
        List<XposedServiceHelper.OnServiceListener> snapshot;
        synchronized (LOCK) {
            BOUND_SERVICES.put(service, Boolean.TRUE);
            snapshot = new ArrayList<>(LISTENERS);
        }
        for (XposedServiceHelper.OnServiceListener listener : snapshot) {
            notifyBind(listener, service);
        }
    }

    static void dispatchDied(XposedService service) {
        if (service == null) {
            return;
        }
        List<XposedServiceHelper.OnServiceListener> snapshot;
        synchronized (LOCK) {
            BOUND_SERVICES.remove(service);
            snapshot = new ArrayList<>(LISTENERS);
        }
        for (XposedServiceHelper.OnServiceListener listener : snapshot) {
            notifyDied(listener, service);
        }
    }

    private static void notifyBind(XposedServiceHelper.OnServiceListener listener, XposedService service) {
        try {
            listener.onServiceBind(service);
        } catch (Throwable failure) {
            AdHookLog.e("[XposedServiceRegistry] onServiceBind listener failed", failure);
        }
    }

    private static void notifyDied(XposedServiceHelper.OnServiceListener listener, XposedService service) {
        try {
            listener.onServiceDied(service);
        } catch (Throwable failure) {
            AdHookLog.e("[XposedServiceRegistry] onServiceDied listener failed", failure);
        }
    }

    static void resetForTests() {
        synchronized (LOCK) {
            LISTENERS.clear();
            BOUND_SERVICES.clear();
            frameworkRegistered = true;
        }
    }
}
