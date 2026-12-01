package com.adhook.inspector;

import android.app.Activity;
import android.app.Dialog;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * 弹窗拾取：命中层注入到宿主 Dialog 窗口、点按回调携带命中根与最佳目标、
 * 退出拾取后移除命中层，并且可以按用户选择关闭被拾取的弹窗。
 */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class InspectorTargetsTest {

    private ActivityController<Activity> controller;
    private Activity activity;
    private Dialog dialog;
    private TextView label;

    @Before
    public void setUp() {
        clearEntries();
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        dialog = new Dialog(activity);
        FrameLayout content = new FrameLayout(activity);
        label = new TextView(activity);
        label.setText("广告卡片");
        content.addView(label, new FrameLayout.LayoutParams(200, 80));
        dialog.setContentView(content);
        dialog.show();
    }

    @After
    public void tearDown() {
        InspectorTargets.disable();
        clearEntries();
        try {
            dialog.dismiss();
        } catch (Throwable ignored) {
        }
        controller.pause().stop().destroy();
    }

    @SuppressWarnings("unchecked")
    private static void clearEntries() {
        List<Object> entries = (List<Object>) ReflectionHelpers.getStaticField(InspectorTargets.class, "ENTRIES");
        entries.clear();
    }

    private View decor() {
        return dialog.getWindow().getDecorView();
    }

    private void track() throws Exception {
        Method trackDialog = InspectorTargets.class.getDeclaredMethod("trackDialog", Dialog.class);
        trackDialog.setAccessible(true);
        trackDialog.invoke(null, dialog);
    }

    private View findCatcher() {
        View decor = decor();
        if (!(decor instanceof ViewGroup group)) return null;
        for (int index = 0; index < group.getChildCount(); index++) {
            View child = group.getChildAt(index);
            if (child.getTag() == InspectorUi.OWN_TAG) return child;
        }
        return null;
    }

    private void layoutDecor() {
        View decor = decor();
        int width = 1080;
        int height = 1920;
        decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, width, height);
    }

    @Test
    public void dialogGetsCatcherOnlyWhileInspectorEnabled() throws Exception {
        AtomicReference<View> picked = new AtomicReference<>();
        track();
        assertNull("未启用拾取时不应注入命中层", findCatcher());

        InspectorTargets.enable((root, result, rawX, rawY) -> picked.set(result.best));
        layoutDecor();
        View catcher = findCatcher();
        assertNotNull(catcher);
        assertSame(decor(), catcher.getParent());

        InspectorTargets.disable();
        assertNull("退出拾取后命中层必须移除", findCatcher());
    }

    @Test
    public void tapInDialogReportsHitAndSurvivesToggle() throws Exception {
        AtomicReference<View> picked = new AtomicReference<>();
        AtomicReference<View> pickedRoot = new AtomicReference<>();
        InspectorTargets.enable((root, result, rawX, rawY) -> {
            pickedRoot.set(root);
            picked.set(result.best);
        });
        track();
        layoutDecor();
        View catcher = findCatcher();
        assertNotNull(catcher);

        int[] location = new int[2];
        label.getLocationOnScreen(location);
        int x = location[0] + label.getWidth() / 2;
        int y = location[1] + label.getHeight() / 2;
        MotionEvent down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(0L, 60L, MotionEvent.ACTION_UP, x, y, 0);
        assertTrue(catcher.dispatchTouchEvent(down));
        assertTrue(catcher.dispatchTouchEvent(up));
        down.recycle();
        up.recycle();

        assertSame(decor(), pickedRoot.get());
        assertNotNull(picked.get());
        assertTrue("命中的应是带文案的控件或其父容器",
                picked.get() == label || picked.get() instanceof ViewGroup);
    }

    @Test
    public void requestCloseDismissesTrackedDialog() throws Exception {
        InspectorTargets.enable((root, result, rawX, rawY) -> {
        });
        track();
        assertTrue(InspectorTargets.dismissibleForRoot(decor()));
        assertEquals("弹窗", InspectorTargets.labelForRoot(decor()));
        assertTrue(InspectorTargets.requestClose(decor()));
        assertFalse(dialog.isShowing());
    }
}
