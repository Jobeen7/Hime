// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G3-N-P2-1 回归：Rime 助手页旋转丢对话。
 * 根因是 phase/holder 只活在 remember 里，Activity 重建即丢且重 capture。
 * 修法是 phase＋holder 进 ViewModel（配置变更存活）；本测试落在 VM 的
 * 加载守门上——二次进入不重 capture、显式重载恰好再 capture 一次、
 * 失败后不自动重试。Compose 接线本身不在 JVM 单测范围，另以源码扫描断言。
 */
class RimeAssistantViewModelTest {

    private fun viewModel() =
        RimeAssistantViewModel(CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun ensureLoaded_secondCallDoesNotRecapture() {
        val vm = viewModel()
        var captures = 0
        val load: suspend () -> RimeAssistantPhase = {
            captures++
            RimeAssistantPhase.Error("boom")
        }
        vm.ensureLoaded(load)
        vm.ensureLoaded(load)
        assertEquals(1, captures)
        assertTrue(vm.phase is RimeAssistantPhase.Error)
    }

    @Test
    fun reload_recapturesExactlyOnce() {
        val vm = viewModel()
        var captures = 0
        val load: suspend () -> RimeAssistantPhase = {
            captures++
            RimeAssistantPhase.Error("boom-$captures")
        }
        vm.ensureLoaded(load)
        vm.reload(load)
        assertEquals(2, captures)
        assertEquals("boom-2", (vm.phase as RimeAssistantPhase.Error).message)
    }

    @Test
    fun ensureLoaded_afterErrorDoesNotRetry() {
        val vm = viewModel()
        var captures = 0
        vm.ensureLoaded {
            captures++
            RimeAssistantPhase.Loading
        }
        vm.ensureLoaded { error("must not run again") }
        assertEquals(1, captures)
    }

    @Test
    fun release_resetsLoadGateSoReentryRecaptures() {
        val vm = viewModel()
        var captures = 0
        val load: suspend () -> RimeAssistantPhase = {
            captures++
            RimeAssistantPhase.Error("boom-$captures")
        }
        vm.ensureLoaded(load)
        assertEquals(1, captures)
        vm.release()
        assertTrue(vm.phase is RimeAssistantPhase.Loading)
        vm.ensureLoaded(load)
        assertEquals(2, captures)
        assertEquals("boom-2", (vm.phase as RimeAssistantPhase.Error).message)
    }

    @Test
    fun screenRetainsHolderInViewModel() {
        val root = resolveProjectRoot()
        val source = File(root, "src/main/java/com/jobeen/hime/ui/screen/RimeAssistantScreen.kt").readText()
        assertTrue("屏须经 ViewModel 持有 phase/holder", source.contains("RimeAssistantViewModel"))
        assertTrue("phase 不得再用 remember", !source.contains("var phase by remember {"))
        assertTrue("重建时不得 close 旧 holder（DisposableEffect(phase) 须删）", !source.contains("DisposableEffect(phase)"))
    }

    private fun resolveProjectRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/values/strings.xml").isFile) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到模块根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
