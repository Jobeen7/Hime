package com.jobeen.hime.base.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** D07：资产选包确定性 + 缓存文件名防穿越。 */
class UpdateApkNamingTest {

    @Test
    fun select_prefersReleaseApkRegardlessOfOrder() {
        assertEquals(
            "app-full-release.apk",
            UpdateApkNaming.selectApkAsset(
                listOf("mapping.txt", "app-full-release.apk", "other.apk"),
            ),
        )
        assertEquals(
            "app-full-release.apk",
            UpdateApkNaming.selectApkAsset(
                listOf("other.apk", "app-full-release.apk"),
            ),
        )
    }

    @Test
    fun select_fallsBackToFirstApk() {
        assertEquals(
            "some.apk",
            UpdateApkNaming.selectApkAsset(listOf("notes.txt", "some.apk")),
        )
    }

    @Test
    fun select_returnsNullWithoutApk() {
        assertNull(UpdateApkNaming.selectApkAsset(listOf("mapping.txt", "notes.txt")))
        assertNull(UpdateApkNaming.selectApkAsset(emptyList()))
    }
}

