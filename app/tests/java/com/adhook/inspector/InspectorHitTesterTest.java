package com.adhook.inspector;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.view.Gravity;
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

import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@link InspectorHitTester} 的 Robolectric 单测：使用真实 Activity + 真实 View 树。 */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class InspectorHitTesterTest {

    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout root;
    private int screenWidth;
    private int screenHeight;

    @Before
    public void setUp() {
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        screenWidth = metrics.widthPixels;
        screenHeight = metrics.heightPixels;
        root = new FrameLayout(activity);
        activity.setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    @After
    public void tearDown() {
        controller.pause().stop().destroy();
    }

    @Test
    public void smallTextControlWinsOverFullScreenFeaturelessOverlay() {
        View overlay = add(new View(activity), screenWidth, screenHeight, 0, 0);
        TextView label = add(new TextView(activity), 100, 40, 20, 30);
        label.setText("福利与活动");

        // 从内容根开始遍历：android.R.id.content 只作通道，不进入候选。
        View content = activity.findViewById(android.R.id.content);
        InspectorHitTester.Result result = hitAt(content, 40, 45, null, null);

        assertSame(label, result.best);
        assertNotSame(overlay, result.best);
        assertSame(label, result.candidates.get(0));
        assertTrue(result.candidates.contains(root));
        for (View candidate : result.candidates) {
            assertTrue(candidate.getId() != android.R.id.content);
            assertFalse("DecorView".equals(candidate.getClass().getSimpleName()));
        }
    }

    @Test
    public void ignoredSubtreeIsNeverHit() {
        FrameLayout ignoredGroup = add(new FrameLayout(activity), 200, 120, 0, 0);
        TextView ignoredLabel = new TextView(activity);
        ignoredLabel.setText("被忽略的广告");
        FrameLayout.LayoutParams labelParams = new FrameLayout.LayoutParams(150, 60);
        labelParams.gravity = Gravity.TOP | Gravity.START;
        labelParams.leftMargin = 10;
        labelParams.topMargin = 10;
        ignoredGroup.addView(ignoredLabel, labelParams);

        View plain = add(new View(activity), 60, 30, 0, 0);
        Predicate<View> ignore = view -> view == ignoredGroup;

        InspectorHitTester.Result result = hitAt(20, 20, ignore, null);

        assertSame(plain, result.best);
        assertFalse(result.candidates.contains(ignoredGroup));
        assertFalse(result.candidates.contains(ignoredLabel));
    }

    @Test
    public void candidatesContainAncestorChainAndOtherBranches() {
        FrameLayout card = add(new FrameLayout(activity), 160, 90, 10, 10);
        TextView label = new TextView(activity);
        label.setText("立即领取");
        FrameLayout.LayoutParams labelParams = new FrameLayout.LayoutParams(100, 30);
        labelParams.gravity = Gravity.TOP | Gravity.START;
        labelParams.leftMargin = 20;
        labelParams.topMargin = 20;
        card.addView(label, labelParams);

        View otherBranch = add(new View(activity), 50, 50, 0, 0);

        InspectorHitTester.Result result = hitAt(40, 40, null, null);
        List<View> candidates = result.candidates;

        assertSame(label, result.best);
        // 祖先链自 best 向上，其余命中分支按面积升序追加在末尾。
        assertEquals(4, candidates.size());
        assertSame(label, candidates.get(0));
        assertSame(card, candidates.get(1));
        assertSame(root, candidates.get(2));
        assertSame(otherBranch, candidates.get(3));
    }

    @Test
    public void nearFullScreenLayerWithResourceIdIsPenalizedBelowSmallControl() {
        View overlay = new View(activity);
        overlay.setId(4242);
        add(overlay, screenWidth, screenHeight, 0, 0);
        View smallControl = add(new View(activity), 60, 24, 10, 10);

        // 注入资源名，使全屏层具备 ID 特征：无惩罚时它会因 +300000 反超小控件。
        InspectorHitTester.ResourceNames names = view -> view == overlay ? "ad_overlay" : "";
        InspectorHitTester.Result result = hitAt(20, 20, null, names);

        assertSame(smallControl, result.best);
    }

    @Test
    public void nearFullScreenLayerWithTextIsStillPenalized() {
        TextView fullScreenText = new TextView(activity);
        fullScreenText.setText("广告");
        add(fullScreenText, screenWidth, screenHeight, 0, 0);
        View smallControl = add(new View(activity), 60, 24, 10, 10);

        InspectorHitTester.Result result = hitAt(20, 20, null, null);

        assertSame(smallControl, result.best);
    }

    @Test
    public void nearestAncestorResourceEntrySkipsSelfAndWalksUp() {
        FrameLayout outer = add(new FrameLayout(activity), 300, 400, 0, 0);
        outer.setId(101);
        FrameLayout card = new FrameLayout(activity);
        card.setId(102);
        outer.addView(card, new FrameLayout.LayoutParams(160, 100));
        TextView label = new TextView(activity);
        label.setId(103);
        card.addView(label, new FrameLayout.LayoutParams(120, 40));

        InspectorHitTester.ResourceNames names = view -> {
            if (view == card) {
                return "card_container";
            }
            if (view == outer) {
                return "outer_container";
            }
            if (view == label) {
                return "label_self";
            }
            return "";
        };

        // 自身不算：label 自身返回 label_self，但最近祖先必须是 card_container。
        assertEquals("card_container", InspectorHitTester.nearestAncestorResourceEntry(label, names));
        assertEquals("outer_container", InspectorHitTester.nearestAncestorResourceEntry(card, names));
        assertEquals("", InspectorHitTester.nearestAncestorResourceEntry(outer, names));
    }

    @Test
    public void nearestAncestorResourceEntryReturnsEmptyWithoutAncestor() {
        View detached = new View(activity);
        assertEquals("", InspectorHitTester.nearestAncestorResourceEntry(detached, view -> "never"));
        assertEquals("", InspectorHitTester.nearestAncestorResourceEntry(null, view -> "never"));
    }

    @Test
    public void bestTextTruncatesLongTextToMaxLength() {
        TextView view = new TextView(activity);
        view.setText("1234567890123456789012345678901234567890");

        String text = InspectorHitTester.bestText(view);

        assertEquals(30, text.length());
        assertEquals("123456789012345678901234567890", text);
    }

    @Test
    public void bestTextPrefersTextViewTextAndFallsBackToContentDescription() {
        TextView textView = new TextView(activity);
        textView.setText("按钮文字");
        textView.setContentDescription("控件描述");
        assertEquals("按钮文字", InspectorHitTester.bestText(textView));

        TextView blankText = new TextView(activity);
        blankText.setText("   ");
        blankText.setContentDescription("关闭广告");
        assertEquals("关闭广告", InspectorHitTester.bestText(blankText));

        View plain = new View(activity);
        assertEquals("", InspectorHitTester.bestText(plain));
        plain.setContentDescription("广告位");
        assertEquals("广告位", InspectorHitTester.bestText(plain));
        assertEquals("", InspectorHitTester.bestText(null));
    }

    @Test
    public void defaultNamesReturnsEmptyForMissingOrUnknownIds() {
        View view = new View(activity);
        assertEquals("", InspectorHitTester.defaultNames().entryName(view));
        // 不存在的资源 id 会抛异常，默认实现必须吞掉并返回空串。
        view.setId(0x7F999999);
        assertEquals("", InspectorHitTester.defaultNames().entryName(view));
        assertEquals("", InspectorHitTester.defaultNames().entryName(null));
    }

    @Test
    public void invisibleAndTransparentNodesAreSkipped() {
        TextView invisible = new TextView(activity);
        invisible.setText("不可见广告");
        invisible.setVisibility(View.INVISIBLE);
        add(invisible, 100, 40, 10, 10);

        TextView transparent = new TextView(activity);
        transparent.setText("透明广告");
        transparent.setAlpha(0.005f);
        add(transparent, 100, 40, 10, 10);

        View visible = add(new View(activity), 60, 30, 0, 0);
        InspectorHitTester.Result result = hitAt(20, 20, null, null);

        assertSame(visible, result.best);
        assertFalse(result.candidates.contains(invisible));
        assertFalse(result.candidates.contains(transparent));
    }

    @Test
    public void hitReturnsNullBestWhenPointMissesRoot() {
        InspectorHitTester.Result outside = hitAt(root, screenWidth + 10, screenHeight + 10, null, null);
        assertNull(outside.best);
        assertTrue(outside.candidates.isEmpty());

        InspectorHitTester.Result nullRoot = hitAt(null, 0, 0, null, null);
        assertNull(nullRoot.best);
        assertTrue(nullRoot.candidates.isEmpty());
    }

    private <T extends View> T add(T child, int width, int height, int leftMargin, int topMargin) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height);
        params.gravity = Gravity.TOP | Gravity.START;
        params.leftMargin = leftMargin;
        params.topMargin = topMargin;
        root.addView(child, params);
        return child;
    }

    private InspectorHitTester.Result hitAt(int x, int y,
                                           Predicate<View> ignore, InspectorHitTester.ResourceNames names) {
        return hitAt(root, x, y, ignore, names);
    }

    private InspectorHitTester.Result hitAt(View hitRoot, int x, int y,
                                           Predicate<View> ignore, InspectorHitTester.ResourceNames names) {
        layoutContent();
        return InspectorHitTester.hit(hitRoot, x, y, ignore, names);
    }

    /** 手动 measure/layout 内容根：Robolectric 不跑窗口遍历帧，坐标才能反映真实布局。 */
    private void layoutContent() {
        View content = activity.findViewById(android.R.id.content);
        content.measure(View.MeasureSpec.makeMeasureSpec(screenWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(screenHeight, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, screenWidth, screenHeight);
    }
}
