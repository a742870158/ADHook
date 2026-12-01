package com.adhook.inspector;

import android.app.Activity;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.widget.Toast;

import com.adhook.config.ConfigClient;
import com.adhook.config.model.CustomRule;
import com.adhook.core.AdHookLog;
import com.adhook.core.ViewCollapser;
import com.adhook.engine.CustomRuleEngine;
import com.adhook.runtime.HookBridge;
import com.adhook.runtime.HookCallback;
import com.adhook.runtime.HookHelpers;

import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 宿主内可视化元素拾取器 (VisualInspector)。
 *
 * 架构（2026-12 重构）：
 * 1. 触摸不再由全屏遮罩窗口获取，而是 hook {@link Activity#dispatchTouchEvent}：
 *    DOWN/MOVE 放行给宿主（页面可正常滚动），只在「干净点按」的 UP 上消费并做命中测试，
 *    同时向宿主补发 ACTION_CANCEL，避免按压态残留。
 * 2. 高亮改由不可触摸的绘制层窗口完成；控制面板是独立小窗口，只有按钮区域可触摸。
 * 3. 弹窗/浮层（独立 window，不经 Activity 触摸链）由 {@link InspectorTargets} 注入透明命中层。
 * 4. 规则保存/规则管理使用系统 Dialog，因此能在 Activity、Dialog、PopupWindow 之上正常显示。
 *
 * 拾取器只生成折叠规则；不执行任何点击。
 */
public final class VisualInspector {

    private static final String TAG = "[VisualInspector]";
    private static final long SCHEDULE_DEDUPE_MS = 300L;
    private static final int MAX_ANCESTOR_SCAN = 64;

    private static final ExecutorService SAVE_EXECUTOR = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "adhook-inspector-save");
        thread.setDaemon(true);
        return thread;
    });

    /** Kept for HookDispatcher install-retry test; means "framework hooks installed in this process". */
    private static volatile boolean sInstalled = false;
    private static boolean sLifecycleHooksInstalled;
    private static boolean sTouchHookInstalled;
    private static boolean sKeyHookInstalled;

    private static WeakReference<Activity> sCurrentActivityRef;
    private static WeakReference<Activity> sLastScheduledActivityRef;
    private static long sLastScheduleAt;
    private static boolean sFabDockedLeft;
    private static float sFabYFraction = 0.5f;
    private static View sFab;
    private static InspectorPanel sPanel;
    private static InspectorDrawLayer sDrawLayer;
    private static InspectorSession sSession;
    private static InspectorSaveDialog sSaveDialog;
    private static InspectorRulesPanel sRulesPanel;
    private static final InspectorTapGesture sTapGesture = new InspectorTapGesture();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static float sTouchSlopPx = 24f;
    private static boolean sConsumingBackKey;

    private VisualInspector() {
    }

    private static final InspectorTargets.PickListener PICK_LISTENER =
            (root, result, rawX, rawY) -> onWindowPicked(root, result);

    /**
     * 在宿主进程中挂载拾取器生命周期、触摸与弹窗跟踪 hook。
     */
    public static void install(final ClassLoader classLoader, final String packageName) {
        if (sInstalled || classLoader == null || packageName == null) {
            return;
        }
        // 分组注册：单组失败只重试该组，避免 HookDispatcher 重试整包时把已成功的事件 hook 重复挂载。
        if (!sLifecycleHooksInstalled) {
            try {
                HookCallback resumeHook = new HookCallback() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof Activity activity)) return;
                        if (activity.isFinishing()) return;
                        ConfigClient.init(activity.getApplicationContext());
                        scheduleAttachFab(activity, packageName, false);
                    }
                };
                HookCallback focusHook = new HookCallback() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof Activity activity)) return;
                        if (param.args.length == 0 || !(param.args[0] instanceof Boolean hasFocus) || !hasFocus) return;
                        if (activity.isFinishing()) return;
                        ConfigClient.init(activity.getApplicationContext());
                        scheduleAttachFab(activity, packageName, true);
                    }
                };
                HookCallback attachedHook = new HookCallback() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof Activity activity)) return;
                        if (activity.isFinishing()) return;
                        ConfigClient.init(activity.getApplicationContext());
                        scheduleAttachFab(activity, packageName, true);
                    }
                };
                HookCallback destroyHook = new HookCallback() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof Activity activity)) return;
                        Activity current = currentActivity();
                        if (current == null || current == activity) {
                            Activity next = sLastScheduledActivityRef != null ? sLastScheduledActivityRef.get() : null;
                            dismissAll(activity);
                            if (next != null && next != activity && !next.isFinishing()) {
                                next.getWindow().getDecorView().post(() -> checkAndAttachFab(next, packageName));
                            }
                        }
                    }
                };
                HookHelpers.findAndHookMethod(Activity.class, "onPostResume", resumeHook);
                HookHelpers.findAndHookMethod(Activity.class, "onWindowFocusChanged", boolean.class, focusHook);
                HookHelpers.findAndHookMethod(Activity.class, "onAttachedToWindow", attachedHook);
                HookHelpers.findAndHookMethod(Activity.class, "onDestroy", destroyHook);
                sLifecycleHooksInstalled = true;
            } catch (Throwable failure) {
                AdHookLog.w(TAG + " lifecycle hooks incomplete: " + failure);
            }
        }
        if (!sTouchHookInstalled) {
            try {
                HookHelpers.findAndHookMethod(Activity.class, "dispatchTouchEvent", MotionEvent.class,
                        new HookCallback() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                handleActivityTouch(param);
                            }
                        });
                sTouchHookInstalled = true;
            } catch (Throwable failure) {
                AdHookLog.w(TAG + " touch hook unavailable: " + failure);
            }
        }
        if (!sKeyHookInstalled) {
            try {
                HookHelpers.findAndHookMethod(Activity.class, "dispatchKeyEvent", KeyEvent.class,
                        new HookCallback() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                handleActivityKey(param);
                            }
                        });
                sKeyHookInstalled = true;
            } catch (Throwable failure) {
                AdHookLog.w(TAG + " key hook unavailable: " + failure);
            }
        }
        InspectorTargets.install();
        sInstalled = sLifecycleHooksInstalled && sTouchHookInstalled && sKeyHookInstalled;
        if (sInstalled) AdHookLog.i(TAG + " installed for " + packageName);
    }

    // ---------------------------------------------------------------------
    // 悬浮球挂载
    // ---------------------------------------------------------------------

    public static void scheduleAttachFab(final Activity activity, final String packageName) {
        scheduleAttachFab(activity, packageName, false);
    }

    public static void scheduleAttachFab(final Activity activity, final String packageName, boolean forceCheck) {
        if (activity == null || activity.isFinishing()) return;
        long now = System.currentTimeMillis();
        Activity currentAttached = currentActivity();
        boolean hasValidFab = (sFab != null && currentAttached == activity);

        if (!forceCheck && hasValidFab) {
            Activity lastScheduled = sLastScheduledActivityRef != null ? sLastScheduledActivityRef.get() : null;
            if (lastScheduled == activity && now - sLastScheduleAt < SCHEDULE_DEDUPE_MS) return;
        }
        sLastScheduledActivityRef = new WeakReference<>(activity);
        sLastScheduleAt = now;

        if (!isInspectorEnabledCached(packageName)) {
            dismissAll(activity);
            return;
        }

        View decor = activity.getWindow() != null ? activity.getWindow().peekDecorView() : null;
        if (decor == null || !decor.isAttachedToWindow() || decor.getWindowToken() == null) {
            if (decor != null) {
                decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override
                    public void onViewAttachedToWindow(View view) {
                        view.removeOnAttachStateChangeListener(this);
                        view.post(() -> checkAndAttachFab(activity, packageName));
                        view.postDelayed(() -> checkAndAttachFab(activity, packageName), 80);
                    }

                    @Override
                    public void onViewDetachedFromWindow(View view) {
                    }
                });
                decor.post(() -> checkAndAttachFab(activity, packageName));
                decor.postDelayed(() -> checkAndAttachFab(activity, packageName), 60);
                decor.postDelayed(() -> checkAndAttachFab(activity, packageName), 180);
                decor.postDelayed(() -> checkAndAttachFab(activity, packageName), 450);
            }
            return;
        }
        checkAndAttachFab(activity, packageName);
    }

    private static synchronized void checkAndAttachFab(Activity activity, String packageName) {
        if (activity == null || activity.isFinishing()) return;
        if (!isInspectorEnabledCached(packageName)) {
            dismissAll(activity);
            return;
        }
        Activity current = currentActivity();
        if (current != activity) {
            stopInspectMode();
            removeFab(current);
        }
        if (sFab != null && currentActivity() == activity) return;

        View decor = activity.getWindow() != null ? activity.getWindow().peekDecorView() : null;
        if (decor == null || decor.getWindowToken() == null) {
            if (decor != null) decor.postDelayed(() -> checkAndAttachFab(activity, packageName), 100);
            return;
        }
        attachFab(activity, packageName);
    }

    private static void attachFab(final Activity activity, final String packageName) {
        try {
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            int fabSize = InspectorUi.dp(activity, InspectorFab.SIZE_DP);
            int edgeMargin = InspectorUi.dp(activity, 12);
            int safeTop = InspectorUi.dp(activity, 56);
            int safeBottom = InspectorUi.dp(activity, 72);
            int maxTop = Math.max(safeTop, metrics.heightPixels - fabSize - safeBottom);
            int initialY = Math.max(safeTop, Math.min(maxTop,
                    (int) (metrics.heightPixels * sFabYFraction) - fabSize / 2));
            int initialX = sFabDockedLeft ? edgeMargin
                    : Math.max(edgeMargin, metrics.widthPixels - fabSize - edgeMargin);

            final WindowManager wm = activity.getWindowManager();
            final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = initialX;
            lp.y = initialY;

            final InspectorFab fab = new InspectorFab(activity);
            fab.setOnTap(() -> {
                Activity target = currentActivity();
                toggleInspectMode(target != null ? target : activity, packageName);
            });
            fab.setOnTouchListener(new FabTouchListener(activity, wm, lp, fab, packageName));
            wm.addView(fab, lp);
            sFab = fab;
            sCurrentActivityRef = new WeakReference<>(activity);
            AdHookLog.i(TAG + " FAB attached on " + activity.getClass().getSimpleName());
        } catch (Throwable failure) {
            AdHookLog.w(TAG + " attachFab failed: " + failure.getMessage());
        }
    }

    private static void removeFab(Activity host) {
        View fab = sFab;
        sFab = null;
        if (fab == null) return;
        Activity activity = host != null ? host : (sCurrentActivityRef != null ? sCurrentActivityRef.get() : null);
        try {
            if (activity != null) activity.getWindowManager().removeView(fab);
        } catch (Throwable ignored) {
        }
        try {
            ViewParent parent = fab.getParent();
            if (parent instanceof ViewGroup group) group.removeView(fab);
        } catch (Throwable ignored) {
        }
        if (host == null || (sCurrentActivityRef != null && sCurrentActivityRef.get() == host)) {
            sCurrentActivityRef = null;
        }
    }

    /** FAB 拖拽 + 点击判定（与旧实现保持一致的手感与吸附策略）。 */
    private static final class FabTouchListener implements View.OnTouchListener {
        private final Activity activity;
        private final WindowManager windowManager;
        private final WindowManager.LayoutParams params;
        private final View fab;
        private final String packageName;
        private final int touchSlop;
        private float downRawX;
        private float downRawY;
        private float lastRawX;
        private float lastRawY;
        private boolean dragging;

        FabTouchListener(Activity activity, WindowManager windowManager,
                         WindowManager.LayoutParams params, View fab, String packageName) {
            this.activity = activity;
            this.windowManager = windowManager;
            this.params = params;
            this.fab = fab;
            this.packageName = packageName;
            this.touchSlop = InspectorUi.dp(activity, 12);
        }

        @Override
        public boolean onTouch(View view, MotionEvent event) {
            if (!isInspectorEnabledCached(packageName)) {
                dismissAll(activity);
                return false;
            }
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            int fabSize = view.getWidth() > 0 ? view.getWidth() : InspectorUi.dp(activity, InspectorFab.SIZE_DP);
            int edgeMargin = InspectorUi.dp(activity, 12);
            int safeTop = InspectorUi.dp(activity, 48);
            int safeBottom = InspectorUi.dp(activity, 64);
            int maxX = Math.max(edgeMargin, metrics.widthPixels - fabSize - edgeMargin);
            int maxY = Math.max(safeTop, metrics.heightPixels - fabSize - safeBottom);

            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    lastRawX = downRawX;
                    lastRawY = downRawY;
                    dragging = false;
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    float totalDx = event.getRawX() - downRawX;
                    float totalDy = event.getRawY() - downRawY;
                    if (!dragging && Math.hypot(totalDx, totalDy) > touchSlop) dragging = true;
                    if (dragging) {
                        params.x = Math.max(edgeMargin, Math.min(maxX,
                                params.x + Math.round(event.getRawX() - lastRawX)));
                        params.y = Math.max(safeTop, Math.min(maxY,
                                params.y + Math.round(event.getRawY() - lastRawY)));
                        try {
                            windowManager.updateViewLayout(view, params);
                        } catch (Throwable ignored) {
                        }
                    }
                    lastRawX = event.getRawX();
                    lastRawY = event.getRawY();
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        boolean dockLeft = (params.x + fabSize / 2) < (metrics.widthPixels / 2);
                        sFabDockedLeft = dockLeft;
                        params.x = dockLeft ? edgeMargin : maxX;
                        if (metrics.heightPixels > 0) {
                            sFabYFraction = Math.max(0.08f, Math.min(0.92f,
                                    (params.y + fabSize / 2f) / metrics.heightPixels));
                        }
                        try {
                            windowManager.updateViewLayout(view, params);
                        } catch (Throwable ignored) {
                        }
                    } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        view.performClick();
                    }
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // 拾取模式
    // ---------------------------------------------------------------------

    public static synchronized void toggleInspectMode(Activity activity, String packageName) {
        if (sSession != null) {
            stopInspectMode();
        } else {
            startInspectMode(activity, packageName);
        }
    }

    public static synchronized void startInspectMode(Activity activity, String packageName) {
        if (activity == null || activity.isFinishing()) return;
        if (!isInspectorEnabledCached(packageName)) {
            dismissAll(activity);
            return;
        }
        if (sSession != null) {
            if (sSession.activity() == activity) return;
            stopInspectMode();
        }
        sSession = new InspectorSession(activity, packageName);
        sTouchSlopPx = ViewConfiguration.get(activity).getScaledTouchSlop();
        if (sDrawLayer == null) {
            InspectorDrawLayer layer = new InspectorDrawLayer(activity);
            sDrawLayer = layer.attach() ? layer : null;
        }
        if (sPanel == null) {
            sPanel = new InspectorPanel(activity, PANEL_ACTIONS);
        }
        sPanel.attach();
        InspectorTargets.enable(PICK_LISTENER);
        if (sFab instanceof InspectorFab fab) fab.setInspectMode(true);
        updatePanelInfo();
        AdHookLog.i(TAG + " inspect mode started");
    }

    private static final InspectorPanel.Actions PANEL_ACTIONS = new InspectorPanel.Actions() {
        @Override
        public void onSelectParent() {
            InspectorSession session = sSession;
            if (session == null) return;
            session.selectParent();
            renderSelectionHighlight();
            updatePanelInfo();
        }

        @Override
        public void onSelectChild() {
            InspectorSession session = sSession;
            if (session == null) return;
            session.selectChild();
            renderSelectionHighlight();
            updatePanelInfo();
        }

        @Override
        public void onCycleCandidate() {
            InspectorSession session = sSession;
            if (session == null) return;
            session.cycleCandidate();
            renderSelectionHighlight();
            updatePanelInfo();
        }

        @Override
        public void onToggleCollapseTest() {
            InspectorSession session = sSession;
            if (session == null || session.selectedView() == null) return;
            boolean collapsed = session.toggleCollapsePreview();
            if (sPanel != null) sPanel.setCollapseState(collapsed);
        }

        @Override
        public void onSaveRule() {
            InspectorSession session = sSession;
            Activity activity = session == null ? null : session.activity();
            if (activity == null) return;
            if (session.selectedView() == null) {
                toast(activity, "⚠️ 请先点击选中屏幕上的 View");
                return;
            }
            openSaveDialog(activity, session.selectionRoot(), buildDraft(activity, session));
        }

        @Override
        public void onOpenRules() {
            InspectorSession session = sSession;
            Activity activity = session == null ? null : session.activity();
            if (activity == null) return;
            hidePanelForDialog();
            InspectorRulesPanel panel = InspectorRulesPanel.show(activity, session.packageName,
                    session.lastSavedRuleId(), () -> {
                        sRulesPanel = null;
                        restorePanelAfterDialog();
                    });
            sRulesPanel = panel.isShowing() ? panel : null;
        }

        @Override
        public void onExit() {
            stopInspectMode();
        }
    };

    /** 公开 API：结束拾取（保留给旧调用点/测试）。 */
    public static synchronized void dismissOverlay(Activity activity) {
        stopInspectMode();
    }

    private static synchronized void stopInspectMode() {
        InspectorSession session = sSession;
        sSession = null;
        if (session != null) session.releasePreview();
        dismissOwnDialogs();
        InspectorTargets.disable();
        InspectorTargets.clearHighlights();
        if (sPanel != null) {
            sPanel.detach();
            sPanel = null;
        }
        if (sDrawLayer != null) {
            sDrawLayer.detach();
            sDrawLayer = null;
        }
        sConsumingBackKey = false;
        if (sFab instanceof InspectorFab fab) fab.setInspectMode(false);
    }

    public static synchronized void dismissAll(Activity activity) {
        stopInspectMode();
        Activity host = activity;
        if (host == null) host = currentActivity();
        removeFab(host);
        sLastScheduledActivityRef = null;
    }

    // ---------------------------------------------------------------------
    // Activity 触摸 / 返回键
    // ---------------------------------------------------------------------

    private static void handleActivityTouch(HookCallback.MethodHookParam param) {
        InspectorSession session = sSession;
        if (session == null) return;
        Activity activity = session.activity();
        if (activity == null || param.thisObject != activity) return;
        if (!isInspectorEnabledCached(session.packageName)) {
            dismissAll(activity);
            return;
        }
        if (!(param.args != null && param.args.length > 0 && param.args[0] instanceof MotionEvent event)) return;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                if (event.getPointerCount() > 1) {
                    sTapGesture.cancel();
                    return;
                }
                sTapGesture.down(event.getEventTime(), event.getDownTime(),
                        event.getRawX(), event.getRawY(), event.getPointerId(0),
                        sTouchSlopPx, InspectorTapGesture.DEFAULT_MAX_TAP_MS);
            }
            case MotionEvent.ACTION_MOVE -> {
                if (!sTapGesture.isTracking()) return;
                sTapGesture.move(event.getEventTime(), event.getRawX(), event.getRawY());
            }
            case MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> sTapGesture.cancel();
            case MotionEvent.ACTION_UP -> {
                InspectorTapGesture.Result result = sTapGesture.up(event.getEventTime(),
                        event.getRawX(), event.getRawY());
                if (!result.isTap) return;
                if (!pickFromActivity(activity, (int) result.x, (int) result.y)) return;
                // 宿主已经收到 DOWN/MOVE，这里补发 CANCEL 清理其按压/长按状态，再消费 UP。
                dispatchSyntheticCancel(param, activity, event);
                param.setResult(true);
            }
            default -> {
            }
        }
    }

    private static void dispatchSyntheticCancel(HookCallback.MethodHookParam param, Activity activity, MotionEvent up) {
        MotionEvent cancel = null;
        try {
            cancel = MotionEvent.obtain(up.getDownTime(), up.getEventTime(), MotionEvent.ACTION_CANCEL,
                    up.getX(), up.getY(), 0);
            HookBridge.invokeOriginalMethod(param.method, activity, new Object[]{cancel});
        } catch (Throwable failure) {
            AdHookLog.w(TAG + " synthetic cancel failed: " + failure.getMessage());
        } finally {
            if (cancel != null) {
                try {
                    cancel.recycle();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void handleActivityKey(HookCallback.MethodHookParam param) {
        // 先处理「本次 Back 正在被拾取器消费」的后续事件：退出拾取后 session 已清空，
        // 仍必须把对应的 ACTION_UP 也吃掉，避免宿主只收到 UP 而误触发返回。
        if (sConsumingBackKey) {
            if (param.args != null && param.args.length > 0 && param.args[0] instanceof KeyEvent event
                    && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP) sConsumingBackKey = false;
                param.setResult(true);
            }
            return;
        }
        InspectorSession session = sSession;
        if (session == null) return;
        Activity activity = session.activity();
        if (activity == null || param.thisObject != activity) return;
        if (!(param.args != null && param.args.length > 0 && param.args[0] instanceof KeyEvent event)) return;
        if (event.getKeyCode() != KeyEvent.KEYCODE_BACK) return;
        if (sSaveDialog != null || sRulesPanel != null) return; // 自身弹窗持有焦点时交给弹窗

        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            sConsumingBackKey = true;
            stopInspectMode();
            param.setResult(true);
        }
    }

    private static boolean pickFromActivity(Activity activity, int rawX, int rawY) {
        InspectorSession session = sSession;
        if (session == null) return false;
        View decor = activity.getWindow() != null ? activity.getWindow().peekDecorView() : null;
        if (decor == null) return false;
        InspectorHitTester.Result result = InspectorHitTester.hit(decor, rawX, rawY,
                view -> view.getTag() == InspectorUi.OWN_TAG,
                InspectorHitTester.defaultNames());
        if (result.best == null) {
            session.clearSelection();
            clearHighlights();
            updatePanelInfo();
            return false;
        }
        session.setSelection(decor, result.best, result.candidates);
        renderSelectionHighlight();
        updatePanelInfo();
        return true;
    }

    /** 弹窗/浮层命中层回调：直接进入保存弹窗，避免再依赖 Activity 层的父子按钮。 */
    private static void onWindowPicked(View root, InspectorHitTester.Result result) {
        InspectorSession session = sSession;
        Activity activity = session == null ? null : session.activity();
        if (activity == null || result == null || result.best == null) return;
        session.setSelection(root, result.best, result.candidates);
        renderSelectionHighlight();
        updatePanelInfo();
        openSaveDialog(activity, root, buildDraft(activity, session));
    }

    // ---------------------------------------------------------------------
    // 高亮 / 面板信息
    // ---------------------------------------------------------------------

    private static void renderSelectionHighlight() {
        InspectorSession session = sSession;
        Activity activity = session == null ? null : session.activity();
        View selected = session == null ? null : session.selectedView();
        if (activity == null || selected == null) {
            clearHighlights();
            return;
        }
        View root = session.selectionRoot();
        View activityRoot = activity.getWindow() != null ? activity.getWindow().peekDecorView() : null;
        if (root == null || root == activityRoot) {
            InspectorTargets.clearHighlights();
            if (sDrawLayer != null) sDrawLayer.setHighlight(selected);
        } else {
            if (sDrawLayer != null) sDrawLayer.clearHighlight();
            InspectorTargets.renderHighlight(root, selected);
        }
    }

    private static void clearHighlights() {
        if (sDrawLayer != null) sDrawLayer.clearHighlight();
        InspectorTargets.clearHighlights();
    }

    private static void updatePanelInfo() {
        InspectorPanel panel = sPanel;
        InspectorSession session = sSession;
        if (panel == null) return;
        View selected = session == null ? null : session.selectedView();
        if (selected == null) {
            panel.updateInfo("点一下屏幕上的广告 View 即可选中");
            panel.setCollapseState(false);
            return;
        }
        String entry = InspectorHitTester.defaultNames().entryName(selected);
        String text = InspectorHitTester.bestText(selected);
        int index = session.syncCandidateIndex();
        int total = session.candidates().size();
        String indexInfo = total > 1 ? " [" + (index + 1) + "/" + total + "]" : "";
        String textHint = text.isEmpty() ? "" : "  \"" + text + "\"";
        panel.updateInfo(selected.getClass().getSimpleName() + "  "
                + (entry.isEmpty() ? "(无ID)" : "@" + entry) + textHint + indexInfo
                + "\n尺寸: " + selected.getWidth() + "x" + selected.getHeight() + "px");
        panel.setCollapseState(session.isTestCollapsed());
    }

    // ---------------------------------------------------------------------
    // 保存规则
    // ---------------------------------------------------------------------

    private static InspectorRuleDraft buildDraft(Activity activity, InspectorSession session) {
        View selected = session.selectedView();
        String className = selected.getClass().getName();
        InspectorHitTester.ResourceNames names = InspectorHitTester.defaultNames();
        String resEntry = names.entryName(selected);
        // 选中容器（父级/整行卡片）时自身没有文本，回退到子孙节点的文案，保持旧拾取体验。
        String text = extractBestText(selected);
        int depthToSelected = 0;
        if (!text.isEmpty()) {
            View textSource = findTextSourceView(selected, text);
            if (textSource != null && textSource != selected) {
                depthToSelected = calculateDepthToParent(textSource, selected);
            }
        }
        boolean insideList = ViewCollapser.isInsideListItem(selected);
        String suggestedAnchor = findSuggestedContainerEntry(selected, names);
        return InspectorRuleDraft.create(className, resEntry, text, depthToSelected, insideList,
                suggestedAnchor, activity.getClass().getName());
    }

    /** 自身文本优先；容器节点回退到子孙文本（限长，避免整段正文变规则目标）。 */
    private static String extractBestText(View root) {
        String direct = InspectorHitTester.bestText(root);
        if (!direct.isEmpty()) return direct;
        return findDescendantText(root, 0);
    }

    private static String findDescendantText(View root, int depth) {
        if (root == null || depth > 32) return "";
        if (root instanceof android.widget.TextView textView) {
            CharSequence value = textView.getText();
            if (value != null && !value.toString().trim().isEmpty()) {
                return truncateText(value.toString().trim());
            }
        }
        CharSequence description = root.getContentDescription();
        if (description != null && !description.toString().trim().isEmpty()) {
            return truncateText(description.toString().trim());
        }
        if (root instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                String found = findDescendantText(group.getChildAt(index), depth + 1);
                if (!found.isEmpty()) return found;
            }
        }
        return "";
    }

    private static String truncateText(String text) {
        return text.length() > InspectorHitTester.MAX_TEXT_LENGTH
                ? text.substring(0, InspectorHitTester.MAX_TEXT_LENGTH) : text;
    }

    private static void openSaveDialog(Activity activity, View root, InspectorRuleDraft draft) {
        if (activity == null || sSession == null) return;
        hidePanelForDialog();
        boolean closable = InspectorTargets.dismissibleForRoot(root);
        String label = InspectorTargets.labelForRoot(root);
        InspectorSaveDialog dialog = InspectorSaveDialog.show(activity, draft, closable, label,
                new InspectorSaveDialog.Listener() {
                    @Override
                    public void onSave(InspectorRuleDraft savedDraft, boolean openDetailAfterSave,
                                       boolean closeTargetWindow) {
                        sSaveDialog = null;
                        restorePanelAfterDialog();
                        saveRule(activity, savedDraft, openDetailAfterSave, closeTargetWindow, root);
                    }

                    @Override
                    public void onCancel() {
                        sSaveDialog = null;
                        restorePanelAfterDialog();
                        InspectorSession session = sSession;
                        if (session != null && session.activity() != null) {
                            session.clearSelection();
                            clearHighlights();
                            updatePanelInfo();
                        }
                    }
                });
        sSaveDialog = dialog;
        if (!dialog.isShowing()) sSaveDialog = null; // show 同步失败时 listener 已回调，别留悬空引用
    }

    private static void saveRule(Activity activity, InspectorRuleDraft draft,
                                 boolean openDetailAfterSave, boolean closeTargetWindow, View root) {
        InspectorSession session = sSession;
        if (session == null || session.activity() == null || draft == null || !draft.valid()) return;
        final CustomRule rule = draft.toRule();
        final String packageName = session.packageName;
        SAVE_EXECUTOR.execute(() -> {
            boolean saved = false;
            try {
                if (isInspectorEnabledCached(packageName)) {
                    saved = ConfigClient.saveCustomRule(packageName, rule);
                }
            } catch (Throwable failure) {
                AdHookLog.w(TAG + " save rule failed: " + failure.getMessage());
            }
            final boolean success = saved;
            MAIN.post(() -> {
                Activity live = activity.isFinishing() ? null : activity;
                if (live == null || sSession != session) return;
                if (!success) {
                    toast(live, "规则保存失败，请确认配置访问授权后重试");
                    openSaveDialog(live, root, draft); // 允许用户调整后重试，不静默丢弃
                    return;
                }
                session.rememberSavedRule(rule.getId(), rule.getName());
                if (session.isTestCollapsed()) session.releasePreview();
                View target = session.selectedView();
                if (target != null && isInspectorEnabledCached(packageName)) {
                    try {
                        CustomRuleEngine.matchAndApply(packageName, target);
                    } catch (Throwable failure) {
                        AdHookLog.w(TAG + " apply saved rule failed: " + failure.getMessage());
                    }
                }
                if (closeTargetWindow && root != null && root != activityRoot(activity)) {
                    InspectorTargets.requestClose(root);
                }
                if (openDetailAfterSave) {
                    stopInspectMode();
                    switchToADHookDetail(live, packageName);
                } else {
                    session.clearSelection();
                    clearHighlights();
                    updatePanelInfo();
                    toast(live, "已保存规则，可继续在当前页拾取");
                }
            });
        });
    }

    private static View activityRoot(Activity activity) {
        return activity.getWindow() == null ? null : activity.getWindow().peekDecorView();
    }

    private static void switchToADHookDetail(Activity activity, String packageName) {
        try {
            Intent intent = new Intent();
            intent.setComponent(new android.content.ComponentName("com.adhook", "com.adhook.ui.AppDetailActivity"));
            intent.putExtra("package_name", packageName);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            activity.startActivity(intent);
        } catch (Throwable failure) {
            AdHookLog.w(TAG + " switchToADHookDetail failed: " + failure.getMessage());
        }
    }

    private static void hidePanelForDialog() {
        if (sPanel != null && sPanel.isAttached()) sPanel.detach();
    }

    private static void restorePanelAfterDialog() {
        InspectorSession session = sSession;
        Activity activity = session == null ? null : session.activity();
        if (activity == null || sPanel == null) return;
        sPanel.attach();
    }

    private static void dismissOwnDialogs() {
        InspectorSaveDialog saveDialog = sSaveDialog;
        sSaveDialog = null;
        if (saveDialog != null) saveDialog.dismiss();
        InspectorRulesPanel rulesPanel = sRulesPanel;
        sRulesPanel = null;
        if (rulesPanel != null) rulesPanel.dismiss();
    }

    // ---------------------------------------------------------------------
    // 配置变化 / 工具方法
    // ---------------------------------------------------------------------

    public static void onHookConfigChanged(String packageName) {
        if (!sInstalled || packageName == null) return;
        MAIN.post(() -> {
            Activity activity = sLastScheduledActivityRef != null ? sLastScheduledActivityRef.get() : null;
            if (activity == null) activity = currentActivity();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            if (!isInspectorEnabledCached(packageName)) dismissAll(activity);
            else if (sFab == null && activity.hasWindowFocus()) scheduleAttachFab(activity, packageName, true);
        });
    }

    private static boolean isInspectorEnabledCached(String packageName) {
        if (packageName == null) return false;
        if (!ConfigClient.isHookEnabledCached(packageName)) return false;
        com.adhook.config.model.AppConfig config = ConfigClient.getAppConfigCached(packageName);
        return config != null && config.isInspectorEnabled();
    }

    private static Activity currentActivity() {
        return sCurrentActivityRef != null ? sCurrentActivityRef.get() : null;
    }

    private static String findSuggestedContainerEntry(View selected, InspectorHitTester.ResourceNames names) {
        Object parent = selected.getParent();
        int depth = 0;
        while (parent instanceof View ancestor && depth < MAX_ANCESTOR_SCAN) {
            if (ancestor instanceof ViewGroup) {
                String entry = names.entryName(ancestor);
                if (entry != null && !entry.isEmpty()) return entry;
            }
            parent = ancestor.getParent();
            depth++;
        }
        return "";
    }

    private static View findTextSourceView(View root, String text) {
        if (root == null || text == null || text.trim().isEmpty()) return null;
        if (root instanceof android.widget.TextView textView) {
            CharSequence value = textView.getText();
            if (value != null && value.toString().trim().equals(text.trim())) return textView;
        }
        CharSequence description = root.getContentDescription();
        if (description != null && description.toString().trim().equals(text.trim())) return root;
        if (root instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                View found = findTextSourceView(group.getChildAt(index), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int calculateDepthToParent(View child, View parent) {
        if (child == null || parent == null || child == parent) return 0;
        int depth = 0;
        View current = child;
        while (current != null && current != parent) {
            Object up = current.getParent();
            if (!(up instanceof View parentView)) return 0;
            depth++;
            current = parentView;
        }
        return current == parent ? depth : 0;
    }

    private static void toast(Activity activity, String message) {
        try {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    /** 测试/诊断用：当前面板信息文本；无面板时返回空串。 */
    static String panelInfoForTest() {
        return sPanel == null ? "" : sPanel.infoTextForTest();
    }

    /** 测试/诊断用：当前绘制层。 */
    static InspectorDrawLayer drawLayerForTest() {
        return sDrawLayer;
    }

    /** 测试/诊断用：当前会话。 */
    static InspectorSession sessionForTest() {
        return sSession;
    }

    /** 测试/诊断用：当前控制面板。 */
    static InspectorPanel panelForTest() {
        return sPanel;
    }

    /** 测试/诊断用：当前悬浮球。 */
    static View fabForTest() {
        return sFab;
    }
}
