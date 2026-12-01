package com.adhook.inspector;

import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.PopupWindow;

import com.adhook.core.AdHookLog;
import com.adhook.runtime.HookBridge;
import com.adhook.runtime.HookCallback;
import com.adhook.runtime.HookHelpers;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * 弹窗/浮层拾取支持：跟踪宿主 Dialog 与 PopupWindow，在拾取模式下向这些独立窗口注入
 * 透明命中层（因为它们不经过 Activity 的触摸 hook）。
 *
 * 命中层只消费本窗口内的触摸；Activity 自身仍由 dispatchTouchEvent hook 处理，两者互不干扰。
 */
final class InspectorTargets {

    interface PickListener {
        void onWindowPick(View root, InspectorHitTester.Result result, int rawX, int rawY);
    }

    private static final class Entry {
        final WeakReference<Object> window;
        final WeakReference<View> root;
        WeakReference<CatcherView> catcher;
        final String label;
        final boolean dismissible;

        Entry(Object window, View root, String label, boolean dismissible) {
            this.window = new WeakReference<>(window);
            this.root = new WeakReference<>(root);
            this.label = label;
            this.dismissible = dismissible;
        }
    }

    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static volatile PickListener listener;
    private static volatile boolean installed;

    private InspectorTargets() {
    }

    /** 只注册一次窗口生命周期 hook；与拾取开关无关，未启用时只记录不注入。 */
    static synchronized void install() {
        if (installed) return;
        installed = true;
        try {
            HookHelpers.findAndHookMethod(Dialog.class, "show", new HookCallback() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Dialog dialog) trackDialog(dialog);
                }
            });
            HookCallback removed = new HookCallback() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    removeWindow(param.thisObject);
                }
            };
            HookHelpers.findAndHookMethod(Dialog.class, "dismiss", removed);
            HookHelpers.findAndHookMethod(Dialog.class, "hide", removed);
            HookCallback shown = new HookCallback() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof PopupWindow popup) trackPopup(popup);
                }
            };
            HookBridge.hookAllMethods(PopupWindow.class, "showAsDropDown", shown);
            HookBridge.hookAllMethods(PopupWindow.class, "showAtLocation", shown);
            HookHelpers.findAndHookMethod(PopupWindow.class, "dismiss", removed);
        } catch (Throwable failure) {
            AdHookLog.w("[VisualInspector] dialog target hooks unavailable: " + failure.getMessage());
        }
    }

    /** 进入拾取模式：给当前存活的弹窗/浮层注入命中层。 */
    static void enable(PickListener pickListener) {
        listener = pickListener;
        List<Entry> snapshot;
        synchronized (ENTRIES) {
            ENTRIES.removeIf(entry -> entry.window.get() == null || entry.root.get() == null);
            snapshot = new ArrayList<>(ENTRIES);
        }
        for (Entry entry : snapshot) attach(entry);
    }

    /** 退出拾取模式：移除全部命中层与高亮。 */
    static void disable() {
        listener = null;
        List<Entry> snapshot;
        synchronized (ENTRIES) {
            snapshot = new ArrayList<>(ENTRIES);
        }
        for (Entry entry : snapshot) detach(entry);
    }

    static void clearHighlights() {
        List<Entry> snapshot;
        synchronized (ENTRIES) {
            snapshot = new ArrayList<>(ENTRIES);
        }
        for (Entry entry : snapshot) {
            CatcherView catcher = entry.catcher == null ? null : entry.catcher.get();
            if (catcher != null) catcher.clearHighlight();
        }
    }

    /** 让命中层跟随当前选中节点更新高亮（父级/切换后调用）。 */
    static void renderHighlight(View root, View target) {
        Entry entry = entryForRoot(root);
        if (entry == null) return;
        CatcherView catcher = entry.catcher == null ? null : entry.catcher.get();
        if (catcher != null) catcher.setHighlight(target);
    }

    /** 当前命中根对应的窗口是否可关闭、用什么文案展示。 */
    static String labelForRoot(View root) {
        Entry entry = entryForRoot(root);
        return entry == null ? "" : entry.label;
    }

    static boolean dismissibleForRoot(View root) {
        Entry entry = entryForRoot(root);
        return entry != null && entry.dismissible;
    }

    /** 保存规则后按用户选择关闭被拾取的弹窗/浮层。 */
    static boolean requestClose(View root) {
        Entry entry = entryForRoot(root);
        if (entry == null) return false;
        Object window = entry.window.get();
        try {
            if (window instanceof Dialog dialog) {
                android.view.Window dialogWindow = dialog.getWindow();
                if (dialogWindow != null) com.adhook.core.ViewCollapser.dimOff(dialogWindow);
                if (dialog.isShowing()) dialog.dismiss();
                return true;
            }
            if (window instanceof PopupWindow popup) {
                if (popup.isShowing()) popup.dismiss();
                return true;
            }
        } catch (Throwable failure) {
            AdHookLog.w("[VisualInspector] close target window failed: " + failure.getMessage());
        }
        return false;
    }

    private static void trackDialog(Dialog dialog) {
        if (dialog == null) return;
        try {
            View decor = dialog.getWindow() == null ? null : dialog.getWindow().getDecorView();
            if (decor == null) return;
            if (decor.getTag() == InspectorUi.OWN_TAG) return;
            removeWindow(dialog);
            Entry entry = new Entry(dialog, decor, "弹窗", true);
            synchronized (ENTRIES) {
                ENTRIES.add(entry);
            }
            if (listener != null) attach(entry);
        } catch (Throwable failure) {
            AdHookLog.w("[VisualInspector] track dialog failed: " + failure.getMessage());
        }
    }

    private static void trackPopup(PopupWindow popup) {
        if (popup == null) return;
        final View content;
        try {
            content = popup.getContentView();
        } catch (Throwable failure) {
            return;
        }
        if (content == null) return;
        // 浮层装饰视图在 show 之后才挂到窗口树上，等挂载完成再定位根视图。
        content.post(() -> {
            try {
                View root = content.getRootView();
                if (!(root instanceof ViewGroup)) return;
                if (root.getTag() == InspectorUi.OWN_TAG) return;
                if (root == content && !(root.getParent() instanceof View)) {
                    // getRootView 返回自身说明还没真正挂载，放弃本次注入。
                    if (!root.isAttachedToWindow()) return;
                }
                removeWindow(popup);
                Entry entry = new Entry(popup, root, "浮层", true);
                synchronized (ENTRIES) {
                    ENTRIES.add(entry);
                }
                if (listener != null) attach(entry);
            } catch (Throwable failure) {
                AdHookLog.w("[VisualInspector] track popup failed: " + failure.getMessage());
            }
        });
    }

    private static void removeWindow(Object window) {
        if (window == null) return;
        List<Entry> removed = new ArrayList<>();
        synchronized (ENTRIES) {
            for (int index = ENTRIES.size() - 1; index >= 0; index--) {
                Object candidate = ENTRIES.get(index).window.get();
                if (candidate == null || candidate == window) removed.add(ENTRIES.remove(index));
            }
        }
        for (Entry entry : removed) detach(entry);
    }

    private static Entry entryForRoot(View root) {
        if (root == null) return null;
        List<Entry> snapshot;
        synchronized (ENTRIES) {
            snapshot = new ArrayList<>(ENTRIES);
        }
        for (Entry entry : snapshot) {
            if (entry.root.get() == root) return entry;
        }
        return null;
    }

    private static void attach(Entry entry) {
        View root = entry.root.get();
        if (!(root instanceof ViewGroup group)) return;
        if (root.getTag() == InspectorUi.OWN_TAG) return;
        CatcherView existing = entry.catcher == null ? null : entry.catcher.get();
        if (existing != null && existing.getParent() != null) return;
        try {
            CatcherView catcher = new CatcherView(root.getContext(), entry);
            catcher.setTag(InspectorUi.OWN_TAG);
            group.addView(catcher, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            entry.catcher = new WeakReference<>(catcher);
        } catch (Throwable failure) {
            AdHookLog.w("[VisualInspector] attach catcher failed: " + failure.getMessage());
        }
    }

    private static void detach(Entry entry) {
        CatcherView catcher = entry.catcher == null ? null : entry.catcher.get();
        entry.catcher = null;
        if (catcher == null) return;
        try {
            ViewParent parent = catcher.getParent();
            if (parent instanceof ViewGroup group) group.removeView(catcher);
        } catch (Throwable ignored) {
        }
    }

    /** 注入到宿主弹窗/浮层里的透明命中层：点按直接生成规则并高亮。 */
    private static final class CatcherView extends View {
        private final InspectorTapGesture gesture = new InspectorTapGesture();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect highlight = new Rect();
        private boolean highlightVisible;
        private final float slopPx;

        CatcherView(android.content.Context context, Entry entry) {
            super(context);
            fill.setColor(Color.parseColor("#33FF0000"));
            fill.setStyle(Paint.Style.FILL);
            stroke.setColor(Color.RED);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(InspectorUi.dp(context, 2.5f));
            ViewConfiguration configuration = ViewConfiguration.get(context);
            slopPx = configuration.getScaledTouchSlop();
        }

        void clearHighlight() {
            if (!highlightVisible) return;
            highlightVisible = false;
            highlight.setEmpty();
            invalidate();
        }

        void setHighlight(View target) {
            if (target == null) {
                clearHighlight();
                return;
            }
            int[] targetLocation = new int[2];
            target.getLocationOnScreen(targetLocation);
            int[] selfLocation = new int[2];
            getLocationOnScreen(selfLocation);
            int left = targetLocation[0] - selfLocation[0];
            int top = targetLocation[1] - selfLocation[1];
            highlight.set(left, top, left + target.getWidth(), top + target.getHeight());
            highlightVisible = true;
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    gesture.down(event.getEventTime(), event.getDownTime(), event.getRawX(), event.getRawY(),
                            event.getPointerId(0), slopPx, InspectorTapGesture.DEFAULT_MAX_TAP_MS);
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    gesture.move(event.getEventTime(), event.getRawX(), event.getRawY());
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                    gesture.cancel();
                    return true;
                }
                case MotionEvent.ACTION_UP -> {
                    InspectorTapGesture.Result result = gesture.up(event.getEventTime(),
                            event.getRawX(), event.getRawY());
                    if (!result.isTap) return true;
                    performPick((int) result.x, (int) result.y);
                    return true;
                }
                default -> {
                    return true;
                }
            }
        }

        private void performPick(int rawX, int rawY) {
            PickListener pickListener = listener;
            if (pickListener == null) return;
            ViewParent parent = getParent();
            if (!(parent instanceof View root)) return;
            try {
                InspectorHitTester.Result result = InspectorHitTester.hit(root, rawX, rawY,
                        view -> view == this || (view.getTag() == InspectorUi.OWN_TAG),
                        InspectorHitTester.defaultNames());
                if (result.best == null) {
                    clearHighlight();
                    return;
                }
                setHighlight(result.best);
                pickListener.onWindowPick(root, result, rawX, rawY);
            } catch (Throwable failure) {
                AdHookLog.w("[VisualInspector] dialog pick failed: " + failure.getMessage());
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!highlightVisible || highlight.isEmpty()) return;
            canvas.drawRect(highlight, fill);
            canvas.drawRect(highlight, stroke);
        }
    }
}
