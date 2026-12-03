package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JsHostPolicyTest {
    @Test
    fun constants_match_source_hosts() {
        assertEquals(JsRuntimeHost.MIN_TIMEOUT_MS, JsHostPolicy.JS_MIN_TIMEOUT_MS)
        assertEquals(JsRuntimeHost.MAX_TIMEOUT_MS, JsHostPolicy.JS_MAX_TIMEOUT_MS)
        assertEquals(100, JsHostPolicy.JS_MIN_TIMEOUT_MS)
        assertEquals(5000, JsHostPolicy.JS_MAX_TIMEOUT_MS)
        assertEquals(50L, JsHostPolicy.EVENT_BUDGET_MS)
        assertEquals(500L, JsHostPolicy.BACKGROUND_BUDGET_MS)
    }

    @Test
    fun budget_ordering_is_documented() {
        // 事件预算比 JsRuntimeHost 下限更紧，这是合并前必须拍板的差异，不是错误
        assertTrue(JsHostPolicy.EVENT_BUDGET_MS < JsHostPolicy.JS_MIN_TIMEOUT_MS)
        assertTrue(JsHostPolicy.BACKGROUND_BUDGET_MS < JsHostPolicy.JS_MAX_TIMEOUT_MS)
        assertTrue(JsHostPolicy.EVENT_BUDGET_MS < JsHostPolicy.BACKGROUND_BUDGET_MS)
    }

    @Test
    fun profiles_keep_distinct_owners() {
        val toolbar = JsHostPolicy.profile(JsHostPolicy.HostKind.JS_TOOLBAR)
        val voice = JsHostPolicy.profile(JsHostPolicy.HostKind.CLOUD_VOICE)
        assertTrue(toolbar.domainRule.isNotBlank())
        assertTrue(voice.domainRule.isNotBlank())
        assertTrue(toolbar.rhinoOwner != voice.rhinoOwner)
        // D6：工具栏侧已有生产调用者（旧断言“无生产调用”随旧文档过期）
        assertTrue(voice.liveCaller.contains("CloudVoiceSession"))
        assertTrue(toolbar.liveCaller.contains("PanelActionListener"))
        assertEquals(JsHostPolicy.JS_MIN_TIMEOUT_MS.toLong(), toolbar.timeoutMinMs)
    }

    @Test
    fun checklist_covers_all_decisions() {
        assertTrue(JsHostPolicy.CHECKLIST.size >= 4)
        assertTrue(JsHostPolicy.CHECKLIST.any { it.contains("50ms") && it.contains("500ms") })
        assertTrue(JsHostPolicy.CHECKLIST.any { it.contains("Rhino") })
        assertTrue(JsHostPolicy.CHECKLIST.any { it.contains("调用链") })
        assertTrue(JsHostPolicy.CHECKLIST.any { it.contains("精确匹配") })
    }

    @Test
    fun stage_budgets_delegate_to_stage_policy() {
        assertEquals(
            JsStagePolicy.executionMs(JsStagePolicy.Stage.AUDIO),
            JsHostPolicy.stageBudget(JsStagePolicy.Stage.AUDIO).executionMs,
        )
        assertEquals(
            JsStagePolicy.waitMs(JsStagePolicy.Stage.CALL),
            JsHostPolicy.stageBudget(JsStagePolicy.Stage.CALL).waitMs,
        )
    }
}
