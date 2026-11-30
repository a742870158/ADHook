package com.adhook.core;

import com.adhook.runtime.HookCallback;

/**
 * Package-private callback factory kept out of {@link FeatureGuard}'s own classfile so host-plugin
 * build-time feature extraction can link and execute {@link FeatureGuard#registerAlias} against the
 * trimmed {@code plugin-api} jar without needing anonymous implementation classes on the classpath.
 */
final class FeatureGuardSupport {
    private FeatureGuardSupport() {}

    static HookCallback blockCallback(String packageName, String featureId, Object result) {
        return new HookCallback() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!FeatureGuard.isEnabled(packageName, featureId)) return;
                if (!(param.method instanceof java.lang.reflect.Method method)) return;
                // A defensive guard, not a lifecycle bypass helper.
                if ("onCreate".equals(method.getName())
                        && android.app.Activity.class.isAssignableFrom(method.getDeclaringClass())) return;
                Object value = FeatureGuard.blockResult(method.getReturnType(), result);
                if (value == FeatureGuard.INCOMPATIBLE_RESULT) return;
                param.setResult(value);
                FeatureGuard.hit(FeatureGuard.canonicalFeatureId(packageName, featureId));
            }
        };
    }
}
