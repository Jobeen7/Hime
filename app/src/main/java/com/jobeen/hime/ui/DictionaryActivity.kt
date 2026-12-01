// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.jobeen.hime.engine.rime.daemon.RimeDaemon
import com.jobeen.hime.engine.rime.daemon.RimeSession
import com.jobeen.hime.ui.settings.DictionarySettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * 词库管理入口（C11）：只承载 [DictionarySettingsScreen]，不自带业务逻辑。
 *
 * 打开时建一个 Rime 会话取用户词典名（与 `UserDictActivity` 同模式）注入登记列表；
 * 取不到（引擎启动超时等）时只显示内置与导入词库，不锁死页面。
 */
class DictionaryActivity : ImeActivity() {

    private var session: RimeSession? = null
    private var loadJob: Job? = null
    private var userDictNames by mutableStateOf<List<String>>(emptyList())

    @Composable
    override fun Content() {
        DictionarySettingsScreen(
            onBack = { finish() },
            userDictNames = userDictNames,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadUserDictNames()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!isChangingConfigurations) {
            loadJob?.cancel()
            val name = SESSION_NAME
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                runCatching { RimeDaemon.destroySession(name) }
            }
        }
        session = null
    }

    private fun loadUserDictNames() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                val s = RimeDaemon.createSession(SESSION_NAME)
                session = s
                val ready = withTimeoutOrNull(30_000L) {
                    s.runOnReady { }
                    true
                }
                if (ready != true) return@launch
                val names = s.runOnReady { getUserDictList() }
                withContext(Dispatchers.Main) { userDictNames = names }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 取不到用户词典名不锁死：只显示内置与导入词库。
                Timber.w(e, "Failed to load user dict list for dict manage")
            }
        }
    }

    companion object {
        private const val SESSION_NAME = "dictmanage"
    }
}
