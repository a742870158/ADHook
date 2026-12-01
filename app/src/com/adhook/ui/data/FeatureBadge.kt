package com.adhook.ui.data

/** Pure presentation policy: absence is unknown, never a fabricated zero or proof of effectiveness. */
data class FeatureBadge(val text: String, val error: Boolean = false, val active: Boolean = false)

fun featureBadge(
    enabled: Boolean,
    count: Int?,
    registration: String?,
    implemented: Boolean = true
): FeatureBadge? = when {
    !implemented -> FeatureBadge("暂未适配")
    !enabled -> null
    registration == "FAILED" -> FeatureBadge(
        if (count != null && count > 0) "挂载异常 · 已拦截 $count" else "挂载异常",
        error = true
    )
    registration == "DISABLED" -> FeatureBadge("待重启应用")
    count != null && count > 0 -> FeatureBadge("已拦截 $count", active = true)
    else -> FeatureBadge("暂未触发")
}
