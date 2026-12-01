package com.adhook.engine;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.res.Resources;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.adhook.config.model.CustomRule;
import com.adhook.config.model.RuleAnchors;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** parentResId structural anchor: real View hierarchies, no production source-text assertions. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class ParentResIdAnchorTest extends EngineTestSupport {
    private static final int CONTAINER_ID = 0x7f00a001;
    private static final int OTHER_CONTAINER_ID = 0x7f00a002;
    private static final String CONTAINER_ENTRY = "price_container";
    private static final String CONTAINER_FULL_NAME = PACKAGE + ":id/" + CONTAINER_ENTRY;
    private static final String OTHER_ENTRY = "ad_slot";

    @Test public void anchoredTextRuleCollapsesOnlyInsideMatchingAncestor() throws Exception {
        FrameLayout container = container(CONTAINER_ID, CONTAINER_ENTRY);
        root.addView(container);
        TextView label = label(container, "广告");
        app.addCustomRule(anchoredRule("广告", CONTAINER_ENTRY));
        publish();

        assertTrue(CustomRuleEngine.matchAndApply(PACKAGE, label));
        assertEquals(View.GONE, label.getVisibility());
    }

    @Test public void anchoredTextRuleIgnoresNodeUnderUnrelatedContainer() throws Exception {
        FrameLayout container = container(CONTAINER_ID, OTHER_ENTRY);
        root.addView(container);
        TextView label = label(container, "广告");
        app.addCustomRule(anchoredRule("广告", CONTAINER_ENTRY));
        publish();

        assertFalse(CustomRuleEngine.matchAndApply(PACKAGE, label));
        assertEquals(View.VISIBLE, label.getVisibility());
    }

    @Test public void fullyQualifiedAnchorNameAlsoMatches() throws Exception {
        FrameLayout container = container(CONTAINER_ID, CONTAINER_ENTRY);
        root.addView(container);
        TextView label = label(container, "广告");
        app.addCustomRule(anchoredRule("广告", CONTAINER_FULL_NAME));
        publish();

        assertTrue(CustomRuleEngine.matchAndApply(PACKAGE, label));
        assertEquals(View.GONE, label.getVisibility());
    }

    @Test public void matchingNodeItselfIsNeverTreatedAsItsOwnAnchor() throws Exception {
        ResourceTextView self = new ResourceTextView(activity, CONTAINER_ENTRY);
        self.setId(CONTAINER_ID);
        self.setText("广告");
        root.addView(self, new FrameLayout.LayoutParams(200, 44));
        app.addCustomRule(anchoredRule("广告", CONTAINER_ENTRY));
        publish();

        assertFalse("Anchor lookup must exclude the matched node itself",
                CustomRuleEngine.matchAndApply(PACKAGE, self));
        assertEquals(View.VISIBLE, self.getVisibility());
    }

    @Test public void emptyAnchorKeepsLegacyMatchingUnchanged() throws Exception {
        FrameLayout plain = new FrameLayout(activity);
        root.addView(plain);
        TextView label = label(plain, "广告");
        app.addCustomRule(textRule("广告"));
        publish();

        assertTrue(CustomRuleEngine.matchAndApply(PACKAGE, label));
        assertEquals(View.GONE, label.getVisibility());
    }

    @Test public void activityFilterAndAncestorAnchorMustBothPass() throws Exception {
        FrameLayout matching = container(CONTAINER_ID, CONTAINER_ENTRY);
        root.addView(matching);
        TextView label = label(matching, "广告");
        CustomRule rule = anchoredRule("广告", CONTAINER_ENTRY);
        rule.setActivityFilter("Activity");
        app.addCustomRule(rule);
        publish();
        assertTrue(CustomRuleEngine.matchAndApply(PACKAGE, label));
        assertEquals(View.GONE, label.getVisibility());
    }

    @Test public void matchingActivityFilterDoesNotBypassTheAnchor() throws Exception {
        FrameLayout other = container(OTHER_CONTAINER_ID, OTHER_ENTRY);
        root.addView(other);
        TextView label = label(other, "广告");
        CustomRule rule = anchoredRule("广告", CONTAINER_ENTRY);
        rule.setActivityFilter("Activity");
        app.addCustomRule(rule);
        publish();
        assertFalse(CustomRuleEngine.matchAndApply(PACKAGE, label));
        assertEquals(View.VISIBLE, label.getVisibility());
    }

    @Test public void mismatchedActivityFilterRejectsAnOtherwiseMatchingAnchor() throws Exception {
        FrameLayout matching = container(CONTAINER_ID, CONTAINER_ENTRY);
        root.addView(matching);
        TextView label = label(matching, "广告");
        CustomRule rule = anchoredRule("广告", CONTAINER_ENTRY);
        rule.setActivityFilter("com.adhook.test.host.MissingActivity");
        app.addCustomRule(rule);
        publish();
        assertFalse("Activity filter must still gate an anchored rule", CustomRuleEngine.matchAndApply(PACKAGE, label));
        assertEquals(View.VISIBLE, label.getVisibility());
    }

    @Test public void ancestorAnchorScanIsBoundedTo64Levels() throws Exception {
        TextView atBoundary = nestedLabel(63);
        assertTrue("An anchor 64 levels above the node must match", CustomRuleEngine.matchAndApply(PACKAGE, atBoundary));

        app.getCustomRules().clear();
        publish();
        TextView beyondBoundary = nestedLabel(64);
        assertEquals(View.VISIBLE, beyondBoundary.getVisibility());
        assertFalse("An anchor 65 levels above the node must not match",
                CustomRuleEngine.matchAndApply(PACKAGE, beyondBoundary));
        assertEquals(View.VISIBLE, beyondBoundary.getVisibility());
    }

    @Test public void candidateIndexFlagsParentAnchorOnlyWhenAnchoredRulesAreActive() {
        CustomRule plain = textRule("广告");
        CustomRule anchored = plain.copy();
        RuleAnchors.setParentResId(anchored, CONTAINER_ENTRY);
        assertFalse(new RuleCandidateIndex(Collections.emptyList()).needsParentAnchor);
        assertFalse(new RuleCandidateIndex(Collections.singletonList(plain)).needsParentAnchor);
        assertTrue(new RuleCandidateIndex(Collections.singletonList(anchored)).needsParentAnchor);
        assertTrue(new RuleCandidateIndex(Arrays.asList(plain, anchored)).needsParentAnchor);
    }

    @Test public void anchoredRuleStillParticipatesInContentCandidatePrefilter() {
        CustomRule anchored = anchoredRule("广告", CONTAINER_ENTRY);
        RuleCandidateIndex index = new RuleCandidateIndex(Collections.singletonList(anchored));
        List<CustomRule> candidates = index.candidates("android.widget.TextView", null, null, "广告", null);
        assertEquals(Collections.singletonList(anchored), candidates);
    }

    /**
     * Builds {@code depth} unnamed FrameLayout levels under one anchored container and returns the
     * label attached at the innermost level, so the anchored container sits {@code depth + 1} above.
     */
    private TextView nestedLabel(int depth) throws Exception {
        FrameLayout anchor = container(CONTAINER_ID, CONTAINER_ENTRY);
        root.addView(anchor);
        FrameLayout parent = anchor;
        for (int i = 0; i < depth; i++) {
            FrameLayout child = new FrameLayout(activity);
            parent.addView(child);
            parent = child;
        }
        TextView label = label(parent, "广告");
        app.addCustomRule(anchoredRule("广告", CONTAINER_ENTRY));
        publish();
        return label;
    }

    private CustomRule textRule(String text) {
        return new CustomRule(text, CustomRule.TYPE_TEXT, text, CustomRule.ACTION_COLLAPSE);
    }

    private CustomRule anchoredRule(String text, String parentResId) {
        CustomRule rule = textRule(text);
        RuleAnchors.setParentResId(rule, parentResId);
        return rule;
    }

    private FrameLayout container(int id, String entryName) {
        FrameLayout frame = new ResourceFrameLayout(activity, entryName);
        frame.setId(id);
        return frame;
    }

    private TextView label(FrameLayout parent, String value) {
        TextView text = new TextView(activity);
        text.setText(value);
        parent.addView(text, new FrameLayout.LayoutParams(200, 44));
        return text;
    }

    private static Resources fakeResources(Context context, String entryName) {
        return new Resources(context.getAssets(), context.getResources().getDisplayMetrics(),
                context.getResources().getConfiguration()) {
            @Override public String getResourceEntryName(int id) { return entryName; }
            @Override public String getResourceName(int id) { return PACKAGE + ":id/" + entryName; }
        };
    }

    private static final class ResourceFrameLayout extends FrameLayout {
        private Resources resources;
        ResourceFrameLayout(Context context, String entryName) {
            super(context);
            resources = fakeResources(context, entryName);
        }
        @Override public Resources getResources() { return resources != null ? resources : super.getResources(); }
    }

    private static final class ResourceTextView extends TextView {
        private Resources resources;
        ResourceTextView(Context context, String entryName) {
            super(context);
            resources = fakeResources(context, entryName);
        }
        @Override public Resources getResources() { return resources != null ? resources : super.getResources(); }
    }
}
