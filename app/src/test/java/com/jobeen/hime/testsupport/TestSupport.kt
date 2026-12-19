// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.testsupport

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * 测试共享支撑（第六遍 w6-g2b C14 收敛）：
 * 各测试文件内重复的 runWithTempDir / tempDir() / FakePrefs /
 * FakeContext 各留一份。语义以收敛前各份的并集为准——
 * FakeEditor.clear() 只在 commit()/apply() 时生效（Android 真实语义，
 * 原先个别文件是调用 clear() 当即清 values 的急切版，无测试依赖它），
 * editCalls 计数沿用 SkinLibraryPrefsTest 的口径。
 *
 * 不收敛的例外（语义不同，保留本地版）：JsPluginSecretsTest 的
 * FakePrefs（实现 PrefsStore 而非 SharedPreferences）、
 * InputFeedbacksClearCacheTest 的 FakePrefs（监听回调语义）、
 * PerformancePrefsFirstRunTest 的 FakeContext（多文件 prefs＋抛错
 * PackageManager）、FabActionsTest 的 FakeContext（裸 Context）。
 */

/** 内存版 SharedPreferences（JUnit-only，无 Robolectric/Mockito）。 */
class FakePrefs : SharedPreferences {
    val values = mutableMapOf<String, Any?>()

    /** edit() 被调用次数（SkinLibraryPrefsTest 的去重断言用）。 */
    var editCalls = 0
        private set

    override fun getAll(): Map<String, *> = values.toMap()
    override fun getString(key: String, defValue: String?): String? =
        values[key] as? String ?: defValue
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        @Suppress("UNCHECKED_CAST") (values[key] as? Set<String> ?: defValues)
    override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long =
        values[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float =
        values[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        values[key] as? Boolean ?: defValue
    override fun contains(key: String): Boolean = key in values
    override fun edit(): SharedPreferences.Editor {
        editCalls++
        return FakeEditor()
    }
    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
    ) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
    ) = Unit

    private inner class FakeEditor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private var cleared = false
        override fun putString(k: String, v: String?) = apply { pending[k] = v }
        override fun putStringSet(k: String, v: Set<String>?) = apply { pending[k] = v }
        override fun putInt(k: String, v: Int) = apply { pending[k] = v }
        override fun putLong(k: String, v: Long) = apply { pending[k] = v }
        override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
        override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
        override fun remove(k: String) = apply { pending[k] = null }
        override fun clear() = apply { cleared = true; pending.clear() }
        override fun commit(): Boolean {
            if (cleared) values.clear()
            for ((k, v) in pending) {
                if (v == null) values.remove(k) else values[k] = v
            }
            return true
        }
        override fun apply() {
            commit()
        }
    }
}

/** 只回指定 prefs 的 Context（getSharedPreferences 不分名，全回同一份）。 */
class FakeContext(private val prefs: SharedPreferences) : ContextWrapper(null) {
    override fun getApplicationContext(): Context = this
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
}

/** 建临时目录、跑 block、删目录（失败也删）。 */
fun runWithTempDir(prefix: String = "hime-test-", block: (File) -> Unit) {
    val root = Files.createTempDirectory(prefix).toFile()
    try {
        block(root)
    } finally {
        root.deleteRecursively()
    }
}

/**
 * [runWithTempDir] 的挂起版（Kotlin 不允许 suspend／非 suspend 同名重载，
 * 调用点会二义，故单独立名；SchemeImportTest 原先也叫这个名字）。
 */
suspend fun runWithTempDirSuspend(prefix: String = "hime-test-", block: suspend (File) -> Unit) {
    val root = Files.createTempDirectory(prefix).toFile()
    try {
        block(root)
    } finally {
        root.deleteRecursively()
    }
}

/** 新建临时目录（进程退出时删；用后删不删由调用方定，沿用旧口径）。 */
fun tempDir(prefix: String = "hime-test"): File =
    Files.createTempDirectory(prefix).toFile().also { it.deleteOnExit() }

/** Symlink-focused security tests skip when the Windows host cannot create the fixture. */
fun createSymlinkOrAssumeOnWindows(link: java.nio.file.Path, target: java.nio.file.Path) {
    try {
        Files.createSymbolicLink(link, target)
    } catch (e: IOException) {
        if (!System.getProperty("os.name").contains("win", ignoreCase = true)) throw e
        org.junit.Assume.assumeTrue("Windows requires Developer Mode or symlink privilege", false)
    } catch (e: UnsupportedOperationException) {
        if (!System.getProperty("os.name").contains("win", ignoreCase = true)) throw e
        org.junit.Assume.assumeTrue("Windows requires Developer Mode or symlink privilege", false)
    } catch (e: SecurityException) {
        if (!System.getProperty("os.name").contains("win", ignoreCase = true)) throw e
        org.junit.Assume.assumeTrue("Windows requires Developer Mode or symlink privilege", false)
    }
}
