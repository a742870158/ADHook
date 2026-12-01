package com.adhook.inspector;

import android.content.res.Resources;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 拾取器命中测试与目标打分算法（只依赖 android.view.View 树，可在 Robolectric 中单测）。
 *
 * <p>从给定根 View 深度优先收集包含点击点的可见节点，按「面积越小越精准、带文本/资源 ID/
 * 具象控件加权、近全屏蒙层重罚」的规则选出最佳目标，并构造向上回溯的候选层级链。</p>
 */
final class InspectorHitTester {

    /** 文本特征最大长度，超长文案截断，避免整段长文被当作规则目标。 */
    static final int MAX_TEXT_LENGTH = 30;
    /** 向上回溯资源名的最大祖先层数。 */
    static final int MAX_ANCESTOR_DEPTH = 64;

    private InspectorHitTester() {
    }

    /** 资源名解析入口；生产默认走 Resources，测试可注入固定映射。 */
    interface ResourceNames {
        String entryName(View view);
    }

    /** 默认资源名解析：无 id 或取不到 entry 名（含异常）一律返回空串。 */
    static ResourceNames defaultNames() {
        return view -> {
            if (view == null) {
                return "";
            }
            int id = view.getId();
            if (id == View.NO_ID || id <= 0) {
                return "";
            }
            try {
                Resources resources = view.getResources();
                if (resources == null) {
                    return "";
                }
                return resources.getResourceEntryName(id);
            } catch (Throwable ignored) {
                return "";
            }
        };
    }

    /** 命中结果：best 为最高分目标（无命中时为 null），candidates 为候选层级链。 */
    static final class Result {
        final View best;
        final List<View> candidates;

        Result(View best, List<View> candidates) {
            this.best = best;
            this.candidates = candidates;
        }
    }

    /**
     * 命中测试。
     *
     * @param root     视图树根（通常是 DecorView）
     * @param screenX  点击点屏幕 X
     * @param screenY  点击点屏幕 Y
     * @param ignore   需要整棵子树跳过的节点（如拾取器浮层自身），可为 null
     * @param names    资源名解析器，为 null 时使用 {@link #defaultNames()}
     */
    static Result hit(View root, int screenX, int screenY,
                      Predicate<View> ignore, ResourceNames names) {
        if (root == null) {
            return new Result(null, new ArrayList<>());
        }
        ResourceNames resolver = names != null ? names : defaultNames();
        List<View> hits = new ArrayList<>();
        collectHitViews(root, screenX, screenY, ignore, hits);
        if (hits.isEmpty()) {
            return new Result(null, new ArrayList<>());
        }

        DisplayMetrics metrics = root.getResources().getDisplayMetrics();
        int screenWidth = metrics.widthPixels;
        int screenHeight = metrics.heightPixels;
        long screenArea = Math.max(1L, (long) screenWidth * screenHeight);

        View best = null;
        long bestScore = Long.MIN_VALUE;
        for (View view : hits) {
            long score = computeTargetScore(view, screenArea, screenWidth, screenHeight, resolver);
            // 严格大于才替换，保证并列时取先出现（DFS 逆序，即层级更靠后的兄弟优先）。
            if (score > bestScore) {
                bestScore = score;
                best = view;
            }
        }
        if (best == null) {
            best = hits.get(0);
        }
        return new Result(best, buildCandidates(best, hits));
    }

    /** 提取用于打分/规则命名的文本：TextView 文本优先，contentDescription 兜底，超长截断。 */
    static String bestText(View view) {
        if (view == null) {
            return "";
        }
        String text = "";
        if (view instanceof TextView textView) {
            CharSequence value = textView.getText();
            if (value != null) {
                text = value.toString().trim();
            }
        }
        if (text.isEmpty()) {
            CharSequence description = view.getContentDescription();
            if (description != null) {
                text = description.toString().trim();
            }
        }
        if (text.isEmpty()) {
            return "";
        }
        return text.length() > MAX_TEXT_LENGTH ? text.substring(0, MAX_TEXT_LENGTH) : text;
    }

    /** 最近的有效资源名祖先（自身不算），最多回溯 {@link #MAX_ANCESTOR_DEPTH} 层；无则返回空串。 */
    static String nearestAncestorResourceEntry(View view, ResourceNames names) {
        if (view == null) {
            return "";
        }
        ResourceNames resolver = names != null ? names : defaultNames();
        Object parent = view.getParent();
        int depth = 0;
        while (parent instanceof View ancestor && depth < MAX_ANCESTOR_DEPTH) {
            String entry = resolver.entryName(ancestor);
            if (entry != null && !entry.isEmpty()) {
                return entry;
            }
            parent = ancestor.getParent();
            depth++;
        }
        return "";
    }

    private static void collectHitViews(View root, int screenX, int screenY,
                                        Predicate<View> ignore, List<View> outHits) {
        if (root == null) {
            return;
        }
        if (ignore != null && ignore.test(root)) {
            return;
        }
        if (root.getVisibility() != View.VISIBLE || root.getWidth() <= 0 || root.getHeight() <= 0) {
            return;
        }
        if (root.getAlpha() < 0.01f) {
            return;
        }

        int[] location = new int[2];
        root.getLocationOnScreen(location);
        int left = location[0];
        int top = location[1];
        if (screenX < left || screenX >= left + root.getWidth()
                || screenY < top || screenY >= top + root.getHeight()) {
            return;
        }

        // DFS 逆序子节点：后添加（绘制更靠上）的兄弟先访问，保持与原实现一致的命中顺序。
        if (root instanceof ViewGroup group) {
            int count = group.getChildCount();
            for (int i = count - 1; i >= 0; i--) {
                collectHitViews(group.getChildAt(i), screenX, screenY, ignore, outHits);
            }
        }

        // 系统 DecorView 与 android.R.id.content 容器只作为遍历通道，不进入候选。
        if (!isSystemContainer(root)) {
            outHits.add(root);
        }
    }

    private static long computeTargetScore(View view, long screenArea,
                                           int screenWidth, int screenHeight, ResourceNames names) {
        long area = (long) view.getWidth() * view.getHeight();
        // 基础分：面积越小越精准（0 ~ screenArea）。
        long score = Math.max(0L, screenArea - area);

        String text = bestText(view);
        boolean hasText = !text.isEmpty();
        String entry = names.entryName(view);
        boolean hasId = entry != null && !entry.isEmpty();
        boolean nearlyFullScreen = screenWidth > 0 && screenHeight > 0
                && view.getWidth() >= screenWidth * 0.9f
                && view.getHeight() >= screenHeight * 0.65f;

        // 1. 严厉惩罚全屏且无具体特征的占位/蒙层，防止点击被顶层全屏 View 劫持。
        if (nearlyFullScreen) {
            if (!hasText && !hasId) {
                return -100_000_000L;
            }
            score -= 5_000_000L;
        }

        // 2. 文本特征大幅加分（如用户点击的「福利与活动」），TextView 再加权。
        if (hasText) {
            score += 2_000_000L;
            if (view instanceof TextView) {
                score += 500_000L;
            }
        }

        // 3. 明确资源 ID 加分。
        if (hasId) {
            score += 300_000L;
        }

        // 4. 具象可交互控件加分。
        if (view instanceof ImageView || view instanceof Button) {
            score += 400_000L;
        }
        return score;
    }

    private static List<View> buildCandidates(View best, List<View> hits) {
        List<View> candidates = new ArrayList<>();
        // 先放入 best 自身及其祖先链，直到 content/DecorView 容器前。
        View current = best;
        while (current != null && !isSystemContainer(current)) {
            if (!candidates.contains(current)) {
                candidates.add(current);
            }
            Object parent = current.getParent();
            if (parent instanceof View parentView) {
                current = parentView;
            } else {
                break;
            }
        }
        // 再追加命中该坐标的其它分支，按面积升序，便于「切换」按钮从小往大循环。
        hits.sort((first, second) -> Long.compare(areaOf(first), areaOf(second)));
        for (View view : hits) {
            if (!candidates.contains(view)) {
                candidates.add(view);
            }
        }
        return candidates;
    }

    private static long areaOf(View view) {
        return (long) view.getWidth() * view.getHeight();
    }

    private static boolean isSystemContainer(View view) {
        return view.getId() == android.R.id.content || "DecorView".equals(view.getClass().getSimpleName());
    }
}
