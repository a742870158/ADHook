package com.adhook.ui

import com.adhook.ui.data.MarketEntryUi
import com.adhook.ui.data.marketListedEntries
import org.junit.Assert.assertEquals
import org.junit.Test

/** 市场列表策略：有更新的排在最前，已安装且没有更新的插件不进入列表。 */
class MarketListPolicyTest {
    @Test fun updatesComeFirstAndUpToDateInstalledEntriesAreHidden() {
        val listed = marketListedEntries(
            listOf(
                entry("plugin.installed.latest", versionCode = 3, installedVersionCode = 3),
                entry("plugin.not.installed", versionCode = 1, installedVersionCode = null),
                entry("plugin.update.b", versionCode = 5, installedVersionCode = 2),
                entry("plugin.update.a", versionCode = 4, installedVersionCode = 1)
            )
        )

        assertEquals(
            listOf("plugin.update.a", "plugin.update.b", "plugin.not.installed"),
            listed.map { it.id }
        )
    }

    @Test fun installedEntriesThatCannotUpdateAreHiddenToo() {
        // 不兼容的已安装插件既不算更新也不可安装，应和市场里的最新版本一样被隐藏。
        val listed = marketListedEntries(
            listOf(
                entry("plugin.incompatible", versionCode = 9, installedVersionCode = 1, compatible = false),
                entry("plugin.available", versionCode = 1, installedVersionCode = null)
            )
        )

        assertEquals(listOf("plugin.available"), listed.map { it.id })
    }

    private fun entry(
        id: String,
        versionCode: Int,
        installedVersionCode: Int?,
        compatible: Boolean = true
    ): MarketEntryUi = MarketEntryUi(
        id = id,
        name = id,
        summary = "",
        author = "",
        targets = emptyList(),
        version = "1.0.$versionCode",
        versionCode = versionCode,
        zipUrl = "https://example.com/$id.zip",
        sha256 = "",
        size = 0L,
        publisherKeyId = "",
        publisherFingerprint = "",
        changelog = "",
        sourceId = 1L,
        sourceName = "Test Market",
        installedVersionCode = installedVersionCode,
        updateAvailable = compatible && installedVersionCode != null && versionCode > installedVersionCode,
        compatible = compatible,
        installedVersion = installedVersionCode?.let { "1.0.$it" }
    )
}
