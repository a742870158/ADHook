package com.adhook.ui

import com.adhook.ui.data.*
import org.junit.Assert.*
import org.junit.Test

class FeatureBadgeTest {
    @Test fun zeroOrAbsentHitsCollapseToPendingAndPositiveHitsAreActive() {
        assertEquals("暂未触发", featureBadge(true, null, null)?.text)
        assertEquals("暂未触发", featureBadge(true, null, "OK")?.text)
        assertEquals("暂未触发", featureBadge(true, 0, "OK")?.text)
        val active = featureBadge(true, 12, "OK")
        assertNotNull(active)
        assertEquals("已拦截 12", active!!.text)
        assertTrue(active.active)
        assertFalse(active.error)
    }

    @Test fun failuresAreVisibleEvenWhenAnEarlierActionHasHits() {
        val badge = featureBadge(true, 12, "FAILED")
        assertNotNull(badge)
        assertTrue(badge!!.error)
        assertFalse(badge.active)
        assertEquals("挂载异常 · 已拦截 12", badge.text)
        assertEquals("挂载异常", featureBadge(true, null, "FAILED")?.text)
        assertEquals("挂载异常", featureBadge(true, 0, "FAILED")?.text)
    }

    @Test fun disabledPreferenceHidesBadgeAndStaleRuntimeRequiresRestart() {
        assertNull(featureBadge(false, 12, "OK"))
        assertNull(featureBadge(false, null, "FAILED"))
        val restart = featureBadge(true, 12, "DISABLED")
        assertNotNull(restart)
        assertEquals("待重启应用", restart!!.text)
        assertFalse(restart.active)
        assertFalse(restart.error)
    }

    @Test fun anUnimplementedPlaceholderIsNotAnActionableSwitchOrAnOldFalsePositive() {
        assertEquals("暂未适配", featureBadge(true, 100, "OK", false)?.text)
        assertEquals("暂未适配", featureBadge(false, null, null, false)?.text)
    }
}
