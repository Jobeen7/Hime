// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable

/** 设备测试宿主：测试先把要渲染的内容放进 [content] 再启动。 */
class AssistantTestHostActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { content() }
    }

    companion object {
        var content: @Composable () -> Unit = {}
    }
}
