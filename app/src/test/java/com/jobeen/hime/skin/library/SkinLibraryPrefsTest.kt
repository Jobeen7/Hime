// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.library

import android.content.SharedPreferences
import com.jobeen.hime.testsupport.FakeContext
import com.jobeen.hime.testsupport.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * SkinLibraryPrefs 单测（S14 setter 去重）：内存版 SharedPreferences
 *（JUnit-only，无 Robolectric，与 JobCGroup1PrefsTest 同款 Fake），
 *edit() 调用计数即写盘次数。
 */
class SkinLibraryPrefsTest {

    @Test fun setActivePackFamilyDedupsIdenticalValue() {
        val prefs = FakePrefs()
        val ctx = FakeContext(prefs)
        assertNull(SkinLibraryPrefs.getActivePackFamily(ctx))
        SkinLibraryPrefs.setActivePackFamily(ctx, "fam-a")
        assertEquals("fam-a", SkinLibraryPrefs.getActivePackFamily(ctx))
        assertEquals(1, prefs.editCalls)
        // 同值再设：不写盘。
        SkinLibraryPrefs.setActivePackFamily(ctx, "fam-a")
        assertEquals(1, prefs.editCalls)
        // 换值写一次；清掉写一次；再清不写。
        SkinLibraryPrefs.setActivePackFamily(ctx, "fam-b")
        assertEquals("fam-b", SkinLibraryPrefs.getActivePackFamily(ctx))
        assertEquals(2, prefs.editCalls)
        SkinLibraryPrefs.setActivePackFamily(ctx, null)
        assertNull(SkinLibraryPrefs.getActivePackFamily(ctx))
        assertEquals(3, prefs.editCalls)
        SkinLibraryPrefs.setActivePackFamily(ctx, null)
        SkinLibraryPrefs.setActivePackFamily(ctx, "")
        SkinLibraryPrefs.setActivePackFamily(ctx, "   ")
        assertEquals(3, prefs.editCalls)
    }
}
