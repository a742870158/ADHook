package com.adhook.inspector;

import android.app.Activity;
import android.view.View;

import com.adhook.core.ViewCollapser;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * 一次拾取会话的状态：选中节点、候选链、父级回退历史、折叠预览与最近保存的规则。
 *
 * 仅持有弱引用的 Activity；View 引用随会话结束清空，避免影响宿主回收。
 */
final class InspectorSession {

    final String packageName;
    private final WeakReference<Activity> activityRef;
    private final Object previewOwner = new Object();
    private final List<View> candidates = new ArrayList<>();
    private final List<View> selectionHistory = new ArrayList<>();
    private int candidateIndex;
    private View selectedView;
    private View selectionRoot;
    private boolean testCollapsed;
    private String lastSavedRuleId;
    private String lastSavedRuleName;

    InspectorSession(Activity activity, String packageName) {
        this.activityRef = new WeakReference<>(activity);
        this.packageName = packageName;
    }

    Activity activity() {
        Activity activity = activityRef.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return null;
        return activity;
    }

    boolean isAlive() {
        return activity() != null;
    }

    View selectedView() {
        return selectedView;
    }

    View selectionRoot() {
        return selectionRoot;
    }

    List<View> candidates() {
        return candidates;
    }

    /** 新一次命中：root 为命中所在的窗口根（Activity decor / 弹窗 decor）。 */
    void setSelection(View root, View best, List<View> hitCandidates) {
        selectionRoot = root;
        candidates.clear();
        selectionHistory.clear();
        candidateIndex = 0;
        if (hitCandidates != null) {
            for (View candidate : hitCandidates) {
                if (candidate != null && !candidates.contains(candidate)) candidates.add(candidate);
            }
        }
        selectedView = best != null ? best : (candidates.isEmpty() ? null : candidates.get(0));
        if (selectedView != null && !candidates.contains(selectedView)) candidates.add(0, selectedView);
        if (candidates.isEmpty()) selectedView = null;
        // 候选下标从当前选中项开始，保证「切换」下一次跳到链表下一个而不是自身。
        candidateIndex = selectedView == null ? 0 : Math.max(0, candidates.indexOf(selectedView));
        resetPreviewState();
    }

    void clearSelection() {
        releasePreview();
        selectedView = null;
        selectionRoot = null;
        candidates.clear();
        selectionHistory.clear();
        candidateIndex = 0;
        testCollapsed = false;
    }

    /** 父级：沿视图树上移一层。 */
    View selectParent() {
        if (selectedView == null) return null;
        Object parent = selectedView.getParent();
        if (!(parent instanceof View parentView)) return selectedView;
        if (parentView.getId() == android.R.id.content
                || "DecorView".equals(parentView.getClass().getSimpleName())) return selectedView;
        selectionHistory.add(selectedView);
        selectedView = parentView;
        resetPreviewState();
        return selectedView;
    }

    /** 子级：回退到上一次父级操作前的节点（沿用既有交互语义）。 */
    View selectChild() {
        if (selectionHistory.isEmpty() || selectedView == null) return selectedView;
        selectedView = selectionHistory.remove(selectionHistory.size() - 1);
        resetPreviewState();
        return selectedView;
    }

    /** 切换：在候选链里循环。 */
    View cycleCandidate() {
        if (candidates.size() <= 1) return selectedView;
        candidateIndex = (candidateIndex + 1) % candidates.size();
        selectedView = candidates.get(candidateIndex);
        resetPreviewState();
        return selectedView;
    }

    /** 把当前选中对齐到候选链中的位置（父级/子级切换后用于同步计数）。 */
    int syncCandidateIndex() {
        if (selectedView == null) return 0;
        int index = candidates.indexOf(selectedView);
        if (index >= 0) candidateIndex = index;
        return candidateIndex;
    }

    boolean isTestCollapsed() {
        return testCollapsed;
    }

    /** 折叠测试：真实折叠当前节点，返回是否处于折叠态。 */
    boolean toggleCollapsePreview() {
        if (selectedView == null) return false;
        if (!testCollapsed) {
            ViewCollapser.collapse(selectedView, previewOwner);
            testCollapsed = true;
        } else {
            ViewCollapser.restore(selectedView, previewOwner);
            testCollapsed = false;
        }
        return testCollapsed;
    }

    void releasePreview() {
        if (selectedView != null) ViewCollapser.restore(selectedView, previewOwner);
        testCollapsed = false;
    }

    private void resetPreviewState() {
        releasePreview();
    }

    void rememberSavedRule(String id, String name) {
        lastSavedRuleId = id;
        lastSavedRuleName = name;
    }

    String lastSavedRuleId() {
        return lastSavedRuleId;
    }

    String lastSavedRuleName() {
        return lastSavedRuleName;
    }
}
