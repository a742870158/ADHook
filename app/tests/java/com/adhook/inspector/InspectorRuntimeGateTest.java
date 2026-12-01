package com.adhook.inspector;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

import com.adhook.config.ConfigClient;
import com.adhook.config.model.AppConfig;
import com.adhook.core.ViewCollapser;
import com.adhook.sdk.HookTestShadows;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;

import static org.junit.Assert.*;

/**
 * 拾取器运行态门禁：开关关闭不挂任何窗口；开启后绘制层/控制面板就绪；退出只释放自己的折叠 lease。
 *
 * 触摸 hook 本身由 Robolectric 下的 Activity.dispatchTouchEvent 直接调用覆盖（见 {@link InspectorTapGestureTest}），
 * 这里只验证窗口与规则所有权边界。
 */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, shadows = {InspectorRuntimeGateTest.Client.class, HookTestShadows.Bridge.class})
public class InspectorRuntimeGateTest {
    private ActivityController<Activity> controller;
    private Activity activity;
    private boolean visibilityHookInstalled;

    @Implements(value = ConfigClient.class, isInAndroidSdk = false)
    public static class Client {
        static AppConfig app;

        @Implementation
        protected static boolean isHookEnabledCached(String pkg) {
            return app != null && app.isHookEnabled();
        }

        @Implementation
        protected static AppConfig getAppConfigCached(String pkg) {
            return app;
        }

        @Implementation
        protected static boolean isInspectorEnabledFresh(String pkg) {
            throw new AssertionError("Inspector callback must not use config transport");
        }

        @Implementation
        protected static AppConfig getAppConfig(String pkg) {
            throw new AssertionError("Inspector callback must not use config transport");
        }
    }

    @Before
    public void setUp() {
        visibilityHookInstalled = ReflectionHelpers.getStaticField(ViewCollapser.class, "visibilityHookInstalled");
        ReflectionHelpers.setStaticField(ViewCollapser.class, "visibilityHookInstalled", true);
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        Client.app = new AppConfig(activity.getPackageName());
        Client.app.setInspectorEnabled(true);
    }

    @After
    public void tearDown() {
        VisualInspector.dismissAll(activity);
        ReflectionHelpers.setStaticField(VisualInspector.class, "sLastScheduledActivityRef", null);
        ReflectionHelpers.setStaticField(ViewCollapser.class, "visibilityHookInstalled", visibilityHookInstalled);
        Client.app = null;
        controller.pause().stop().destroy();
    }

    @Test
    public void unknownConfigOrInspectorDisabledNeverAttachesWindows() {
        String pkg = activity.getPackageName();
        Client.app = null;
        VisualInspector.scheduleAttachFab(activity, pkg, true);
        VisualInspector.startInspectMode(activity, pkg);
        assertNull(VisualInspector.sessionForTest());
        assertNull(VisualInspector.panelForTest());
        assertNull(VisualInspector.drawLayerForTest());
        assertNull(VisualInspector.fabForTest());

        Client.app = new AppConfig(pkg);
        Client.app.setInspectorEnabled(false);
        VisualInspector.startInspectMode(activity, pkg);
        assertNull(VisualInspector.sessionForTest());
    }

    @Test
    public void enabledStartAttachesDrawLayerAndPanelThenDismissDetaches() {
        String pkg = activity.getPackageName();
        VisualInspector.startInspectMode(activity, pkg);
        assertNotNull(VisualInspector.sessionForTest());
        assertNotNull(VisualInspector.drawLayerForTest());
        assertNotNull(VisualInspector.panelForTest());
        assertTrue(VisualInspector.panelForTest().isAttached());
        assertTrue(VisualInspector.drawLayerForTest().isAttached());
        assertTrue(VisualInspector.panelInfoForTest().contains("点一下"));

        VisualInspector.dismissAll(activity);
        assertNull(VisualInspector.sessionForTest());
        assertNull(VisualInspector.drawLayerForTest());
        assertNull(VisualInspector.panelForTest());
    }

    @Test
    public void previewExecutionIsGatedAndDismissalReleasesOnlyItsOwnLease() {
        String pkg = activity.getPackageName();
        VisualInspector.startInspectMode(activity, pkg);
        InspectorSession session = VisualInspector.sessionForTest();
        assertNotNull(session);

        View selected = new View(activity);
        selected.setLayoutParams(new ViewGroup.LayoutParams(100, 80));
        View root = activity.getWindow().getDecorView();
        session.setSelection(root, selected, List.of(selected));
        assertTrue(session.toggleCollapsePreview());
        assertEquals(View.GONE, selected.getVisibility());

        Object otherOwner = new Object();
        ViewCollapser.preventExpansion(selected, otherOwner);
        VisualInspector.dismissAll(activity);
        assertEquals(View.GONE, selected.getVisibility());

        ViewCollapser.restore(selected, otherOwner);
        assertEquals(View.VISIBLE, selected.getVisibility());
        assertEquals(80, selected.getLayoutParams().height);
    }

    @Test
    public void toggleEntersAndExitsInspectMode() {
        String pkg = activity.getPackageName();
        VisualInspector.toggleInspectMode(activity, pkg);
        assertNotNull(VisualInspector.sessionForTest());
        VisualInspector.toggleInspectMode(activity, pkg);
        assertNull(VisualInspector.sessionForTest());
    }
}
