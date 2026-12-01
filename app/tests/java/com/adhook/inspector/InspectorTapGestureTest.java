package com.adhook.inspector;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** {@link InspectorTapGesture} 的纯 JVM 单测（无 Robolectric）。 */
public class InspectorTapGestureTest {

    private static final float SLOP = 8f;
    private static final long MAX_MS = 700L;
    private static final long DOWN_TIME = 1_000L;

    private InspectorTapGesture gesture;

    @Before
    public void setUp() {
        gesture = new InspectorTapGesture();
    }

    @Test
    public void defaultMaxTapDurationIsSevenHundredMs() {
        assertEquals(700L, InspectorTapGesture.DEFAULT_MAX_TAP_MS);
    }

    @Test
    public void tapWithinSlopAndDurationIsReportedAsTap() {
        gesture.down(DOWN_TIME, DOWN_TIME, 100f, 200f, 0, SLOP, MAX_MS);
        assertTrue(gesture.isTracking());
        // 位移 4/3 均未超过 slop，仍为点按候选。
        assertTrue(gesture.move(DOWN_TIME + 50L, 104f, 203f));
        InspectorTapGesture.Result result = gesture.up(DOWN_TIME + 300L, 103f, 205f);
        assertTrue(result.isTap);
        assertFalse(gesture.isTracking());
    }

    @Test
    public void upReportsUpCoordinates() {
        gesture.down(DOWN_TIME, DOWN_TIME, 10f, 20f, 0, SLOP, MAX_MS);
        InspectorTapGesture.Result result = gesture.up(DOWN_TIME + 100L, 12.5f, 18.25f);
        assertTrue(result.isTap);
        assertEquals(12.5f, result.x, 0f);
        assertEquals(18.25f, result.y, 0f);
    }

    @Test
    public void moveBeyondSlopIsNoLongerCandidate() {
        gesture.down(DOWN_TIME, DOWN_TIME, 100f, 100f, 0, SLOP, MAX_MS);
        // 位移恰好等于 slop 仍算点按候选。
        assertTrue(gesture.move(DOWN_TIME + 10L, 108f, 100f));
        // 超过 slop 后永久失格，即使坐标又回到范围内也不再是候选。
        assertFalse(gesture.move(DOWN_TIME + 20L, 109f, 100f));
        assertFalse(gesture.move(DOWN_TIME + 30L, 100f, 100f));
        assertFalse(gesture.up(DOWN_TIME + 40L, 100f, 100f).isTap);
    }

    @Test
    public void upBeyondSlopIsNotTap() {
        gesture.down(DOWN_TIME, DOWN_TIME, 100f, 100f, 0, SLOP, MAX_MS);
        assertFalse(gesture.up(DOWN_TIME + 100L, 100f, 120f).isTap);
    }

    @Test
    public void durationAtLimitIsStillTap() {
        gesture.down(DOWN_TIME, DOWN_TIME, 0f, 0f, 0, SLOP, MAX_MS);
        assertTrue(gesture.move(DOWN_TIME + MAX_MS, 0f, 0f));
        assertTrue(gesture.up(DOWN_TIME + MAX_MS, 0f, 0f).isTap);
    }

    @Test
    public void durationOverLimitIsNotTap() {
        gesture.down(DOWN_TIME, DOWN_TIME, 0f, 0f, 0, SLOP, MAX_MS);
        assertFalse(gesture.move(DOWN_TIME + MAX_MS + 1L, 0f, 0f));
        assertFalse(gesture.up(DOWN_TIME + MAX_MS + 2L, 0f, 0f).isTap);
    }

    @Test
    public void negativeDurationIsNotTap() {
        // 手势起始时间晚于事件时间（异常时钟）时不算点按。
        gesture.down(DOWN_TIME, DOWN_TIME + 500L, 0f, 0f, 0, SLOP, MAX_MS);
        assertFalse(gesture.up(DOWN_TIME + 400L, 0f, 0f).isTap);
    }

    @Test
    public void cancelClearsTracking() {
        gesture.down(DOWN_TIME, DOWN_TIME, 10f, 10f, 0, SLOP, MAX_MS);
        assertTrue(gesture.isTracking());
        gesture.cancel();
        assertFalse(gesture.isTracking());
        assertFalse(gesture.move(DOWN_TIME + 10L, 10f, 10f));
        assertFalse(gesture.up(DOWN_TIME + 20L, 10f, 10f).isTap);
    }

    @Test
    public void moveBeforeDownReturnsFalse() {
        assertFalse(gesture.move(DOWN_TIME, 0f, 0f));
        assertFalse(gesture.isTracking());
    }

    @Test
    public void upBeforeDownIsNotTap() {
        InspectorTapGesture.Result result = gesture.up(DOWN_TIME + 10L, 5f, 6f);
        assertFalse(result.isTap);
        assertEquals(5f, result.x, 0f);
        assertEquals(6f, result.y, 0f);
        assertFalse(gesture.isTracking());
    }

    @Test
    public void stateIsCleanAfterUpSoNextGestureStartsFresh() {
        gesture.down(DOWN_TIME, DOWN_TIME, 10f, 10f, 0, SLOP, MAX_MS);
        assertTrue(gesture.up(DOWN_TIME + 100L, 10f, 10f).isTap);
        assertFalse(gesture.move(DOWN_TIME + 120L, 10f, 10f));
        gesture.down(DOWN_TIME + 200L, DOWN_TIME + 200L, 30f, 30f, 1, SLOP, MAX_MS);
        assertTrue(gesture.move(DOWN_TIME + 220L, 31f, 30f));
        assertTrue(gesture.up(DOWN_TIME + 250L, 31f, 30f).isTap);
    }

    @Test
    public void newDownRestartsPendingGesture() {
        gesture.down(DOWN_TIME, DOWN_TIME, 10f, 10f, 0, SLOP, MAX_MS);
        assertFalse(gesture.move(DOWN_TIME + 10L, 10f, 100f));
        // 换指/重按以新的按下事件为准重新开始，不被上一次失格状态污染。
        gesture.down(DOWN_TIME + 100L, DOWN_TIME + 100L, 50f, 50f, 1, SLOP, MAX_MS);
        assertTrue(gesture.move(DOWN_TIME + 110L, 50f, 50f));
        assertTrue(gesture.up(DOWN_TIME + 150L, 50f, 50f).isTap);
    }

    @Test
    public void zeroSlopOnlyAllowsExactPosition() {
        gesture.down(DOWN_TIME, DOWN_TIME, 10f, 10f, 0, 0f, MAX_MS);
        assertFalse(gesture.move(DOWN_TIME + 1L, 10.5f, 10f));

        InspectorTapGesture exact = new InspectorTapGesture();
        exact.down(DOWN_TIME, DOWN_TIME, 10f, 10f, 0, 0f, MAX_MS);
        assertTrue(exact.up(DOWN_TIME + 1L, 10f, 10f).isTap);
    }

    @Test
    public void negativeSlopIsTreatedAsZero() {
        gesture.down(DOWN_TIME, DOWN_TIME, 10f, 10f, 0, -5f, MAX_MS);
        assertFalse(gesture.move(DOWN_TIME + 1L, 11f, 10f));

        InspectorTapGesture exact = new InspectorTapGesture();
        exact.down(DOWN_TIME, DOWN_TIME, 10f, 10f, 0, -5f, MAX_MS);
        assertTrue(exact.up(DOWN_TIME + 1L, 10f, 10f).isTap);
    }

    @Test
    public void negativeMaxDurationAllowsNoTap() {
        gesture.down(DOWN_TIME, DOWN_TIME, 0f, 0f, 0, SLOP, -1L);
        assertFalse(gesture.move(DOWN_TIME, 0f, 0f));
        assertFalse(gesture.up(DOWN_TIME, 0f, 0f).isTap);
    }
}
