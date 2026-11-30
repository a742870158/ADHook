package com.adhook;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

import static org.junit.Assert.assertEquals;

public class XposedServiceRegistryTest {

    @Before
    public void setUp() {
        XposedServiceRegistry.resetForTests();
    }

    @After
    public void tearDown() {
        XposedServiceRegistry.resetForTests();
    }

    @Test
    public void fanOutDeliversBindAndDiedToAllListenersAndReplaysLateRegistrations() throws Exception {
        List<String> events = new ArrayList<>();
        XposedServiceRegistry.register(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(XposedService service) { events.add("first:bind"); }
            @Override public void onServiceDied(XposedService service) { events.add("first:died"); }
        });
        XposedServiceRegistry.register(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(XposedService service) {
                events.add("throwing:bind");
                throw new RuntimeException("simulated failure");
            }
            @Override public void onServiceDied(XposedService service) { events.add("throwing:died"); }
        });
        XposedServiceRegistry.register(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(XposedService service) { events.add("second:bind"); }
            @Override public void onServiceDied(XposedService service) { events.add("second:died"); }
        });

        XposedService service = fakeService();
        XposedServiceRegistry.dispatchBind(service);

        XposedServiceRegistry.register(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(XposedService s) { events.add("late:bind"); }
            @Override public void onServiceDied(XposedService s) { events.add("late:died"); }
        });

        XposedServiceRegistry.dispatchDied(service);

        assertEquals(List.of(
                "first:bind", "throwing:bind", "second:bind",
                "late:bind",
                "first:died", "throwing:died", "second:died", "late:died"
        ), events);
    }

    private static XposedService fakeService() throws Exception {
        Class<?> iface = Class.forName("io.github.libxposed.service.IXposedService");
        Object proxy = Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (p, method, args) -> null
        );
        Constructor<XposedService> ctor = XposedService.class.getDeclaredConstructor(iface);
        ctor.setAccessible(true);
        return ctor.newInstance(proxy);
    }
}
