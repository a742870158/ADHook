package com.adhook.inspector;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.adhook.core.ViewCollapser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** 拾取会话状态：选中链、父级回退、候选循环、折叠预览与最近保存规则。 */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class InspectorSessionTest {

    private ActivityController<Activity> controller;
    private Activity activity;
    private FrameLayout root;
    private boolean visibilityHookInstalled;

    @Before
    public void setUp() {
        visibilityHookInstalled = ReflectionHelpers.getStaticField(ViewCollapser.class, "visibilityHookInstalled");
        ReflectionHelpers.setStaticField(ViewCollapser.class, "visibilityHookInstalled", true);
        controller = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = controller.get();
        root = new FrameLayout(activity);
        activity.setContentView(root);
    }

    @After
    public void tearDown() {
        ReflectionHelpers.setStaticField(ViewCollapser.class, "visibilityHookInstalled", visibilityHookInstalled);
        controller.pause().stop().destroy();
    }

    private InspectorSession session() {
        return new InspectorSession(activity, activity.getPackageName());
    }

    private FrameLayout row() {
        FrameLayout row = new FrameLayout(activity);
        row.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
        root.addView(row, new FrameLayout.LayoutParams(200, 100));
        return row;
    }

    @Test
    public void selectionKeepsBestFirstAndCandidateOrder() {
        InspectorSession session = session();
        FrameLayout card = row();
        View text = new View(activity);
        card.addView(text, new FrameLayout.LayoutParams(80, 40));

        List<View> candidates = new ArrayList<>();
        candidates.add(card);
        candidates.add(text);
        session.setSelection(root, text, candidates);

        assertSame(text, session.selectedView());
        assertSame(root, session.selectionRoot());
        assertEquals(2, session.candidates().size());
        assertSame(card, session.candidates().get(0));
        assertSame(text, session.candidates().get(1));
        assertNotNull(session.activity());
    }

    @Test
    public void parentMoveAndChildRollbackFollowHistory() {
        InspectorSession session = session();
        FrameLayout card = row();
        View text = new View(activity);
        card.addView(text, new FrameLayout.LayoutParams(80, 40));
        session.setSelection(root, text, new ArrayList<>(List.of(text)));

        assertSame(card, session.selectParent());
        assertSame(text, session.selectChild());
        // 没有历史时「选子级」保持当前节点，不会跳到无关子节点。
        assertSame(text, session.selectChild());
    }

    @Test
    public void cycleCandidateWrapsAndSyncsIndex() {
        InspectorSession session = session();
        FrameLayout card = row();
        View text = new View(activity);
        card.addView(text, new FrameLayout.LayoutParams(80, 40));
        session.setSelection(root, text, new ArrayList<>(List.of(card, text)));

        assertSame(card, session.cycleCandidate());
        assertEquals(0, session.syncCandidateIndex());
        assertSame(text, session.cycleCandidate());
        assertEquals(1, session.syncCandidateIndex());
    }

    @Test
    public void collapsePreviewCollapsesAndReleasesLease() {
        InspectorSession session = session();
        FrameLayout card = row();
        card.setMinimumHeight(23);
        session.setSelection(root, card, new ArrayList<>(List.of(card)));

        assertTrue(session.toggleCollapsePreview());
        assertEquals(View.GONE, card.getVisibility());
        assertEquals(0, card.getLayoutParams().height);
        assertEquals(0, card.getMinimumHeight());

        Object otherOwner = new Object();
        ViewCollapser.preventExpansion(card, otherOwner);
        session.clearSelection();
        // 只释放会话自己的 lease，其它 owner 的压制保持不变。
        assertEquals(View.GONE, card.getVisibility());

        ViewCollapser.restore(card, otherOwner);
        assertEquals(View.VISIBLE, card.getVisibility());
        assertEquals(100, card.getLayoutParams().height);
        assertEquals(23, card.getMinimumHeight());
    }

    @Test
    public void rememberSavedRuleAndClearSelection() {
        InspectorSession session = session();
        FrameLayout card = row();
        session.setSelection(root, card, new ArrayList<>(List.of(card)));
        session.rememberSavedRule("rule-1", "折叠卡片");
        assertEquals("rule-1", session.lastSavedRuleId());
        assertEquals("折叠卡片", session.lastSavedRuleName());

        session.clearSelection();
        assertNull(session.selectedView());
        assertNull(session.selectionRoot());
        assertTrue(session.candidates().isEmpty());
    }
}
