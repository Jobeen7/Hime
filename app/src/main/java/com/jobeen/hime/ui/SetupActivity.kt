package com.jobeen.hime.ui

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.jobeen.hime.ui.screen.GlassPageRoot
import com.jobeen.hime.ui.theme.prism.GlassStyle
import com.jobeen.hime.ui.theme.prism.GlassSurface
import com.jobeen.hime.ui.theme.prism.PrismCorner
import com.jobeen.hime.ui.theme.prism.PrismHairline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.ui.theme.ExpressiveShapes

class SetupActivity : ImeActivity() {
    override val useEdgeToEdge = false

    // for-result 页不挂底栏：点底栏退出会让主页收到 CANCELED 自关。
    override val showDock = false

    private var isImeEnabled by mutableStateOf(false)
    private var isImeDefault by mutableStateOf(false)

    override fun onCreateBeforeContent(savedInstanceState: Bundle?) {
        checkImeStatus()
    }

    @Composable
    override fun Content() {
        // 液态玻璃：向导页与设置页同一套玻璃根（极光背景 + 背板录制）。
        GlassPageRoot {
        SetupScreen(
            isImeEnabled = isImeEnabled,
            isImeDefault = isImeDefault,
            onOpenImeSettings = { openImeSettings() },
            onShowImePicker = { showImePicker() },
            onFinish = {
                if (isImeEnabled && isImeDefault) {
                    setResult(RESULT_OK)
                    finish()
                } else {
                    // U-S5：未配置时按钮文案是“进入设置”，旧行为却返回
                    // RESULT_OK、直接送回主页——主 Activity 误以为向导
                    // 已完成。未配置时真正去系统输入法设置（与文案一致），
                    // 留在向导里；配好后按钮变“开始使用”，点按才返回 OK。
                    openImeSettings()
                }
            },
        )
        }
    }

    override fun onResumeExtra() {
        checkImeStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            checkImeStatus()
        }
    }

    private fun checkImeStatus() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val ourComponent = ComponentName(this, ImeInputMethodService::class.java)

        isImeEnabled = imm.enabledInputMethodList.any {
            it.packageName == ourComponent.packageName && it.serviceName == ourComponent.className
        }

        val currentId =
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val ourId = ourComponent.flattenToShortString()
        isImeDefault = currentId == ourId
    }

    private fun openImeSettings() {
        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    }

    private fun showImePicker() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showInputMethodPicker()
    }
}

@Composable
private fun SetupScreen(
    isImeEnabled: Boolean,
    isImeDefault: Boolean,
    onOpenImeSettings: () -> Unit,
    onShowImePicker: () -> Unit,
    onFinish: () -> Unit,
) {
    val isConfigured = isImeEnabled && isImeDefault

    Surface(
        modifier = Modifier.fillMaxSize(),
        // 透明：极光从下面透上来，玻璃卡才有东西可折射。
        color = Color.Transparent,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.ime_setup_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(36.dp))

            SetupStatusCard(
                title = stringResource(R.string.enable_ime),
                description = stringResource(R.string.enable_ime_desc),
                isComplete = isImeEnabled,
                completeText = stringResource(R.string.enabled),
                incompleteText = stringResource(R.string.not_enabled),
                actionText = stringResource(R.string.go_to_settings),
                onAction = onOpenImeSettings,
            )

            Spacer(Modifier.height(12.dp))

            SetupStatusCard(
                title = stringResource(R.string.set_default_ime),
                description = stringResource(R.string.set_default_ime_desc),
                isComplete = isImeDefault,
                completeText = stringResource(R.string.is_default),
                incompleteText = stringResource(R.string.not_default),
                actionText = stringResource(R.string.select_ime),
                onAction = onShowImePicker,
            )

            Spacer(Modifier.height(32.dp))

            val buttonScale by animateFloatAsState(
                targetValue = if (isConfigured) 1f else 0.98f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                label = "buttonScale",
            )

            Button(
                onClick = onFinish,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .scale(buttonScale),
                shape = ExpressiveShapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = if (isConfigured) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = if (isConfigured) 4.dp else 0.dp,
                ),
            ) {
                Text(
                    text = if (isConfigured) stringResource(R.string.start_using)
                    else stringResource(R.string.enter_settings),
                    fontWeight = FontWeight.Bold,
                )
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}

/** 相对亮度：判断当前是深色还是浅色，用于选玻璃档位。 */
private fun Color.luminanceH(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@Composable
private fun SetupStatusCard(
    title: String,
    description: String,
    isComplete: Boolean,
    completeText: String,
    incompleteText: String,
    actionText: String,
    onAction: () -> Unit,
) {
    val successColor = MaterialTheme.colorScheme.primary
    val successContainer = MaterialTheme.colorScheme.primaryContainer

    val iconColor by animateColorAsState(
        targetValue = if (isComplete) successColor else MaterialTheme.colorScheme.error,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "iconColor",
    )

    // 液态玻璃：完成态用强调色玻璃（绿），未完成用常规玻璃，
    // 与设置页卡片同一档，向导页和设置页观感统一。
    val cardDark = MaterialTheme.colorScheme.background.luminanceH() < 0.35f
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = PrismCorner.listGroup,
        style = if (isComplete) {
            GlassStyle.tinted(successContainer, cardDark).copy(
                tint = successContainer.copy(alpha = if (cardDark) 0.55f else 0.72f),
            )
        } else {
            GlassStyle.regular(cardDark)
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isComplete) Icons.Default.CheckCircle
                    else Icons.Default.Warning,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (isComplete) completeText else incompleteText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = iconColor,
                        fontWeight = if (isComplete) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // PrismHairline 自带 separator 色（现行 prism 无 color 参数，
            // LM 的 color 重载在 HimeControls、未入树，不照抄该参数）。
            PrismHairline()

            Spacer(Modifier.height(10.dp))

            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!isComplete) {
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onAction,
                    modifier = Modifier.fillMaxWidth(),
                    shape = ExpressiveShapes.small,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 2.dp,
                    ),
                ) {
                    Text(
                        actionText,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}
