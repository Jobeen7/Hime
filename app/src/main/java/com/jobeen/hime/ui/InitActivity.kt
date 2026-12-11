package com.jobeen.hime.ui

import android.content.Intent
import android.os.SystemClock
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobeen.hime.ImeApplication
import com.jobeen.hime.R

class InitActivity : ImeActivity() {
    // for-result 页不挂底栏：点底栏退出会让主页收到 CANCELED 自关。
    override val showDock = false

    @Composable
    override fun Content() {
        val app = ImeApplication.getInstance()

        val initState by app.state.collectAsStateWithLifecycle()

        // 应-O8／B1：初始化失败/超时态。AppStartup 关键步失败
        // 时 ImeApplication 置 AppState.Failed，本页直接进失败
        // 分支（文案＋真正的重试动作）；Failed 未到之前唯一可观
        // 测的失败信号仍是超时：Finished 在时限内未到达即进超时态，
        // 不再永久转圈。超时只改本页显示，绝不取消后台初始化：
        // 超时后后台若完成，Finished 分支仍会 finish 本页；超时
        // 本身不杀部署、不动引擎状态。
        // B1 分档提示：60 秒未完成先显示“仍在初始化”，只提示
        // 不改时限（30 分钟总时限不变，合法部署仍可走满上限）；
        // 到 30 分钟仍未完成才进超时态。
        // U-M6：超时计时必须跨重建——旧代码用 remember，旋转即重计
        // 30 分钟；改记本轮超时的起始 elapsedRealtime
        //（rememberSaveable），重建后只等剩余时间；重试重设计时起点。
        var timedOut by rememberSaveable { mutableStateOf(false) }
        var stillWaiting by rememberSaveable { mutableStateOf(false) }
        var timeoutAttempt by rememberSaveable { mutableIntStateOf(0) }
        var timeoutStartMs by rememberSaveable {
            mutableLongStateOf(SystemClock.elapsedRealtime())
        }
        LaunchedEffect(timeoutAttempt) {
            val remaining = INIT_TIMEOUT_MS -
                (SystemClock.elapsedRealtime() - timeoutStartMs)
            if (remaining > 0) delay(remaining)
            if (app.state.value != ImeApplication.AppState.Finished) {
                timedOut = true
            }
        }
        // B1：60 秒分档提示（与超时计时同一起点，旋转后按剩余时间补算）。
        LaunchedEffect(timeoutAttempt) {
            val remaining = stillWaitingDelayMs(
                SystemClock.elapsedRealtime() - timeoutStartMs,
            )
            if (remaining > 0) delay(remaining)
            if (app.state.value != ImeApplication.AppState.Finished) {
                stillWaiting = true
            }
        }

        // U-M6：LaunchedEffect 不可条件调用——重组时序会决定副作用
        // 是否进入／退出；改无条件调用、内部分支。
        LaunchedEffect(initState) {
            if (initState == ImeApplication.AppState.Finished) {
                setResult(RESULT_OK)
                finish()
            }
        }

            val (titleRes, descRes) = when (initState) {
                ImeApplication.AppState.ResourcePreparing -> R.string.initializing to R.string.initializing_desc
                ImeApplication.AppState.EngineStarting -> R.string.starting_engine to R.string.starting_engine_desc
                else -> R.string.initializing to R.string.initializing_desc
            }

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (initState == ImeApplication.AppState.Failed) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.init_failed_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                            )

                            Spacer(Modifier.height(8.dp))

                            Text(
                                text = stringResource(R.string.init_failed_message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                textAlign = TextAlign.Center,
                            )

                            Spacer(Modifier.height(24.dp))

                            // 真正的重试：进程重建才会重走 AppStartup
                            // 全程；进程内重跑初始化不安全（步骤失败
                            // 被吞、引擎切换不可重入），故不原地重跑。
                            Button(
                                onClick = { restartApp() },
                            ) {
                                Text(stringResource(R.string.schema_switch_retry))
                            }

                            Spacer(Modifier.height(8.dp))

                            // 去设置页：见 openSettingsFromFailed。
                            TextButton(
                                onClick = { openSettingsFromFailed() },
                            ) {
                                Text(stringResource(R.string.action_settings))
                            }

                            Spacer(Modifier.height(8.dp))

                            TextButton(
                                onClick = {
                                    setResult(RESULT_CANCELED)
                                    finish()
                                },
                            ) {
                                Text(stringResource(R.string.schema_banner_close))
                            }
                        }
                    } else if (timedOut && initState != ImeApplication.AppState.Finished) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.init_timeout_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                            )

                            Spacer(Modifier.height(8.dp))

                            Text(
                                text = stringResource(R.string.init_timeout_message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                textAlign = TextAlign.Center,
                            )

                            Spacer(Modifier.height(24.dp))

                            // 重试 = 重新计时再等一轮：进程内重跑初始化
                            // 不安全（AppStartup 步骤失败被吞、引擎切换
                            // 不可重入），故不重启引擎；若后台仍在跑，
                            // 本轮内完成仍会走 Finished 分支正常退出。
                            Button(
                                onClick = {
                                    timedOut = false
                                    stillWaiting = false
                                    timeoutStartMs = SystemClock.elapsedRealtime()
                                    timeoutAttempt++
                                },
                            ) {
                                Text(stringResource(R.string.schema_switch_retry))
                            }

                            Spacer(Modifier.height(8.dp))

                            // 退出 = 关本页回主页面（RESULT_CANCELED）：
                            // 不杀后台初始化、不重启应用；要全新重跑
                            // 初始化需退出应用后重新打开（进程重建时
                            // AppStartup 自然重走全程）。
                            TextButton(
                                onClick = {
                                    setResult(RESULT_CANCELED)
                                    finish()
                                },
                            ) {
                                Text(stringResource(R.string.schema_banner_close))
                            }
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            LoadingIndicator(
                                modifier = Modifier.size(72.dp),
                                color = MaterialTheme.colorScheme.primary,
                            )

                            Spacer(Modifier.height(24.dp))

                            Text(
                                text = stringResource(titleRes),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                            )

                            Spacer(Modifier.height(8.dp))

                            Text(
                                text = stringResource(descRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                textAlign = TextAlign.Center,
                            )

                            // B1：60 秒分档提示——仍在等，只是不再悄无声息。
                            if (stillWaiting) {
                                Spacer(Modifier.height(8.dp))

                                Text(
                                    text = stringResource(R.string.init_still_waiting),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
    }

    /**
     * 真正的重试：拉起启动页后杀掉本进程，进程重建时 AppStartup
     * 自然重走全程（资源解压＋引擎启动）。
     */
    private fun restartApp() {
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (launch != null) startActivity(launch)
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /**
     * 去设置页：新起一个 MainActivity 实例并带上标记，令其跳过
     * 初始化门（否则新实例又会拉起 InitActivity 成环）；本页留
     * 在栈下，返回键可回到失败页再重试。
     */
    private fun openSettingsFromFailed() {
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                putExtra(EXTRA_FROM_INIT_FAILED, true)
            },
        )
    }

    companion object {
        /**
         * 初始化超时：取部署超时口径的上限，不发明更短的时限。
         * SchemePackageImport.deployTimeoutMs 为 180 秒基线＋每
         * 8MiB 加 30 秒、上限 1800 秒；初始化 = 资源解压＋引擎
         * 首次部署，单部署本身就可合法地走到该上限，故本页时限
         * 直接取上限 1800 秒，绝不短于任何一次合法部署。
         */
        private const val INIT_TIMEOUT_MS = 1_800_000L

        /** B1：60 秒分档提示点（只提示，不改总时限）。 */
        private const val STILL_WAITING_MS = 60_000L

        /**
         * B1：失败页“打开设置”带的标记——MainActivity 见到它时
         * 跳过初始化门，否则新实例又会拉起 InitActivity 成环。
         */
        const val EXTRA_FROM_INIT_FAILED = "from_init_failed"

        /**
         * 距 60 秒提示点还剩多久（纯函数，可单测）；已过提示点返回 0。
         * @param elapsedMs 自本轮超时计时起点起已过毫秒数
         */
        internal fun stillWaitingDelayMs(elapsedMs: Long): Long =
            (STILL_WAITING_MS - elapsedMs).coerceAtLeast(0L)
    }
}

@Composable
private fun LoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color,
) {
    val transition = rememberInfiniteTransition(label = "loading")

    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200),
            repeatMode = RepeatMode.Restart,
        ),
        label = "rotation",
    )

    val headAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 290f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200),
            repeatMode = RepeatMode.Restart,
        ),
        label = "headAngle",
    )

    val tailAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 290f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200),
            repeatMode = RepeatMode.Restart,
        ),
        label = "tailAngle",
    )

    Canvas(modifier = modifier) {
        val strokeWidth = 5.dp.toPx()
        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
        val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)

        drawArc(
            color = color.copy(alpha = 0.15f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )

        drawArc(
            color = color,
            startAngle = rotation + tailAngle,
            sweepAngle = headAngle,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
    }
}
