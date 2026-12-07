// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable

/**
 * 设备测试宿主：测试先把要渲染的内容放进 [content] 再启动。
 *
 * 放在 debug 源集（不在 androidTest 里）：startActivitySync 不许
 * 启动异进程 Activity，测试 APK 里的 Activity 恒在测试进程
 * （.debug.test），只有跟随应用进 debug APK 才能在应用进程里跑。
 */
class AssistantTestHostActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { content() }
    }

    companion object {
        var content: @Composable () -> Unit = {}
    }
}
