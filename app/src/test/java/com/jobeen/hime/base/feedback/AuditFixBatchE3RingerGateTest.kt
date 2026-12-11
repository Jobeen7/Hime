// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.feedback

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * E3 批 B-X2（RingerGate 只门控皮肤音，不门控标准音，推导级）：
 * RingerGate KDoc 称“作用于全部按键音”，但全仓仅 skinSoundEffect
 * 一处调用；soundEffect（标准音）不查门。修法：soundEffect 补同一
 * 行门控（与 skinSoundEffect.kt:326 同款），口径与 KDoc 一致。
 * 本测试钉死放行判定（纯函数）：App 开关开 + 响铃模式才发声。
 * 调用点本身无 JVM 可测缝（需 Context/AudioManager，项目无
 * Robolectric）——调用点由代码审查 + CI 编译 + 真机验收覆盖，
 * 真机核实 SoundPool 在静音模式下的实际行为仍待 Lee 真机验收。
 */
class AuditFixBatchE3RingerGateTest {

    @Test
    fun standardSound_allowedOnlyWhenEnabledAndNormal() {
        assertTrue(
            InputFeedbacks.shouldPlayStandardSound(true, AudioManager.RINGER_MODE_NORMAL),
        )
        assertFalse(
            InputFeedbacks.shouldPlayStandardSound(true, AudioManager.RINGER_MODE_SILENT),
        )
        assertFalse(
            InputFeedbacks.shouldPlayStandardSound(true, AudioManager.RINGER_MODE_VIBRATE),
        )
        assertFalse(
            InputFeedbacks.shouldPlayStandardSound(false, AudioManager.RINGER_MODE_NORMAL),
        )
    }
}
