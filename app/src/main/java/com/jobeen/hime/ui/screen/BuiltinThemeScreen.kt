// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.jobeen.hime.R
import com.jobeen.hime.data.App
import com.jobeen.hime.data.ThemeStore
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.ThemeArchive
import com.jobeen.hime.data.theme.CompactTheme
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.engine.rime.core.IRimeJob
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.data.keyboard.theme.KeyboardThemePresets
import com.jobeen.hime.data.keyboard.theme.MonetPalette
import com.jobeen.hime.data.keyboard.theme.ThemeCode
import com.jobeen.hime.data.keyboard.theme.ThemeImport
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.compat.ExternalSkinPackConverter
import com.jobeen.hime.skin.compat.CompactPaletteThemeJson
import com.jobeen.hime.skin.compat.CustomThemeArchiveConverter
import com.jobeen.hime.skin.compat.ColorSchemeYamlConverter
import com.jobeen.hime.skin.compat.TypedThemeArchiveConverter
import com.jobeen.hime.skin.compat.ThemeBundleArchiveConverter
import com.jobeen.hime.skin.compat.PresetKeyboardsYamlConverter
import com.jobeen.hime.skin.compat.SkinArchiveSniffer
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.image.SceneryBackgrounds
import com.jobeen.hime.skin.image.SkinImageStoreLogic
import com.jobeen.hime.skin.image.BackgroundStudioStore
import com.jobeen.hime.skin.image.UserBackgroundStore
import com.jobeen.hime.skin.image.UserBackgroundStoreLogic
import com.jobeen.hime.skin.library.MiniPreviewKey
import com.jobeen.hime.skin.library.SkinColorMode
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.library.SkinMiniPreview
import com.jobeen.hime.skin.library.builtinPreviewRows
import com.jobeen.hime.skin.library.genericPreviewRows
import com.jobeen.hime.skin.library.layoutPreviewRows
import com.jobeen.hime.skin.library.miniPreviewPalette
import com.jobeen.hime.skin.library.previewLayoutForName
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.SkinBundleInstaller
import com.jobeen.hime.skin.pack.ThemePack
import com.jobeen.hime.skin.pack.ThemePackFamily
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.skin.pack.UserThemePack
import com.jobeen.hime.skin.pack.familyIdFor
import com.jobeen.hime.skin.pack.toKeyboardTheme
import com.jobeen.hime.skin.random.RandomThemeGenerator
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismMoreButton
import com.jobeen.hime.ui.theme.prism.PrismMoreDots
import com.jobeen.hime.ui.theme.prism.PrismSectionHeader
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.topBarMenuOffset
import com.jobeen.hime.ui.theme.LocalMonetCardColor
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 对话框标题／正文对的保存器（G3-P2-1）：Pair 本身可进 Bundle，
 * 仍显式展平成字符串表保存（与 ToolbarScreen 的 toolbarIconMapSaver
 * 同式），不依赖自动保存器对 Pair 的处理。
 */
private val dialogTextSaver: Saver<Pair<String, String>?, List<String>> = Saver(
    save = { pair -> pair?.let { listOf(it.first, it.second) } },
    restore = { flat -> flat?.takeIf { it.size == 2 }?.let { it[0] to it[1] } },
)

/**
 * 皮肤库页对话框内容态的持有者（G3-P2-1）：待导入的旧主题与待分享
 * 的主题（KeyboardTheme，非 Bundle 类型）活在 ViewModel 里，旋转
 * 不丢；可见态（showLegacyOverwriteDialog／showQrDialog）本身已是
 * rememberSaveable，内容恢复后对话框才能真正恢复。
 */
internal class BuiltinThemeDialogViewModel : ViewModel() {
    val pendingLegacyImportState = mutableStateOf<KeyboardTheme?>(null)
    val qrThemeState = mutableStateOf<KeyboardTheme?>(null)
}

/**
 * 内置皮肤选择页——取回原代码（正式版 v1.1.20 皮肤库页 `SkinLibraryScreen`
 * 内置主题卡那段，`54211a5e^`；自定义皮肤随 11-16 删除令与库页一起删，
 * 本页只取内置主题卡选中态＋卡片切换＋旧主题扫码导入，不取皮肤卡、
 * 快照、扫码建皮肤、多选等自定义皮肤部分）。
 * 顶栏 ⋮ 菜单 6 项（2026-11-18 Jobeen 定扫码导入／分享／导出／重置
 * 内置；2026-12-10 L1 加导入归档 ZIP／导出归档 ZIP，与二维码分享
 * 并存，不替换二维码；颜色模式三项已移出菜单，改页面顶部三段式选择器）。分享与导出走 ThemeCode 二维码
 * 链路（简意 shareTheme／QR 对话框原样，见下）；重置内置的确认框取原
 * 库页，动作等效于默认卡的切默认双槽（原 applier.revertToDefault 已随
 * 皮肤库删除；B3：重置时先停用导入皮肤，见 resetToDefault；颜色模式
 * 不动，与确认框文案一致）。
 *
 * 原口径（库页注释）：暗夜＋素白合并为一张“默认”卡（浅素白／深暗夜
 * 双槽）；落日已删，不再出卡；卡片只选主题家族，深浅一律由颜色模式
 * 三项决定（跟随系统／浅色／深色），点卡不再翻跟随开关。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuiltinThemeScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    // 内置主题卡选中态（原库页 305-315：偏好在本地镜像，点卡/扫码导入
    // 旧主题时同步更新；深浅不由卡片决定，一律走颜色模式三项）。
    var colorMode by remember { mutableStateOf(SkinLibraryPrefs.getColorMode(context)) }
    // 顶栏 ⋮ 菜单展开态（原库页 :296）。
    var showTopMenu by remember { mutableStateOf(false) }
    var librarySection by rememberSaveable { mutableStateOf<String?>(null) }
    // 风景主题卡内 ⋮ 菜单：锚点由卡片上报，菜单本体挂页根 overlay。
    var sceneryMenuOpen by remember { mutableStateOf(false) }
    var sceneryMenuAt by remember { mutableStateOf(DpOffset.Zero) }
    var sceneryMenuTop by remember { mutableStateOf(0.dp) }
    var sceneryExportAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    // 扫码来源选择框展开态（简意 showScanSourceDialog）。
    var showScanSourceDialog by rememberSaveable { mutableStateOf(false) }
    var themeId by remember {
        mutableStateOf(KeyboardManager.Keyboard.getThemeId(context))
    }
    var themeLightId by remember {
        mutableStateOf(KeyboardManager.Keyboard.getLightThemeId(context))
    }
    var themeDarkId by remember {
        mutableStateOf(KeyboardManager.Keyboard.getDarkThemeId(context))
    }
    // G3-P2-1：对话框内容态——dialogText 经 Saver 进 rememberSaveable；
    // pendingLegacyImport／qrTheme（KeyboardTheme，非 Bundle 类型）进
    // ViewModel；可见态（下方 rememberSaveable）恢复后内容也恢复。
    // （旧注释自认的缺口本处已补。）
    val activity = context as? ComponentActivity
    val dialogVm = remember(activity) {
        activity?.let { ViewModelProvider(it)[BuiltinThemeDialogViewModel::class.java] }
            ?: BuiltinThemeDialogViewModel()
    }
    var dialogText by rememberSaveable(stateSaver = dialogTextSaver) {
        mutableStateOf<Pair<String, String>?>(null)
    }
    var pendingLegacyImport by dialogVm.pendingLegacyImportState
    var showLegacyOverwriteDialog by rememberSaveable { mutableStateOf(false) }
    // 分享／导出用主题码与对话框态（简意 :149-151 同名 state）。
    var qrCodeText by rememberSaveable { mutableStateOf<String?>(null) }
    var showQrDialog by rememberSaveable { mutableStateOf(false) }
    // 重置内置确认框态（原库页 showResetConfirm）。
    var showResetConfirm by rememberSaveable { mutableStateOf(false) }
    // F09b 内置主题包：启动步已加载一次；本页再确认一次（进程内缓存，
    // 重复调用不重复解析），失败套数如实展示，不静默跳过。
    var packFamilies by remember { mutableStateOf(ThemePackStore.families()) }
    var packFailures by remember { mutableStateOf(ThemePackStore.failures()) }
    // M-I14：旧槽自定义主题列表态（删后刷新）；用户包列表由 packFamilies 派生。
    var customThemes by remember { mutableStateOf(KeyboardThemePresets.customThemes) }
    var pendingDeleteUserPack by remember { mutableStateOf<ThemePack?>(null) }
    var pendingDeleteCorruptPack by remember { mutableStateOf<ThemePackStore.PackFailure?>(null) }
    var pendingDeleteCustomTheme by remember { mutableStateOf<KeyboardTheme?>(null) }
    // 整套皮肤包批量管理态：批量删除多选对话框＋二次确认。
    var showBatchDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var batchDeleteSelected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    // m-02：主题包加载态——异步加载完成前两组不直接隐藏
    // （旧口径无加载标志，空列表时整组消失，用户以为页坏了）。
    var packsLoading by remember {
        mutableStateOf(!ThemePackStore.isLoaded())
    }
    // M-A7/M-I9：协程作用域须在本地函数（删除入口）
    // 声明之前，局部函数体只认声明点之前的 val。
    val scope = rememberCoroutineScope()
    var activePackFamily by remember { mutableStateOf(SkinLibraryPrefs.getActivePackFamily(context)) }
    // B3：当前激活的导入皮肤（null = 未激活；停用入口与各切内置口共用此态）。
    var activeSkin by remember { mutableStateOf(MergeWiring.activeSkin()) }
    // G07 风景背景：素材缺失的背景 id（运行时逐张核对资产，缺失卡片置灰）。
    var sceneryMissing by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 二维码对话框的主题（空＝当前生效主题，风景导出时置为被导出的主题）。
    var qrTheme by dialogVm.qrThemeState
    var showThemeEditor by rememberSaveable { mutableStateOf(false) }
    var showIconEditor by rememberSaveable { mutableStateOf(false) }
    val iconEditorVm = remember(context) {
        (context as? ComponentActivity)?.let {
            ViewModelProvider(it)[IconThemeEditorViewModel::class.java]
        } ?: IconThemeEditorViewModel()
    }
    var showBackgroundStudio by rememberSaveable { mutableStateOf(false) }
    var showGlassTheme by rememberSaveable { mutableStateOf(false) }
    // 布局感知预览行：初值通用示意行；解析出当前布局后换真实行键结构。
    var previewRows by remember { mutableStateOf(genericPreviewRows()) }
    LaunchedEffect(Unit) {
        val report = withContext(Dispatchers.IO) { ThemePackStore.load(context) }
        packFamilies = report.families
        packFailures = report.failures
        packsLoading = false
        // G07：风景背景资产逐张核对（6 张齐全由单测另行核对；运行时缺失
        // 如实置灰，不写空主题）。
        sceneryMissing = withContext(Dispatchers.IO) {
            KeyboardThemePresets.SceneryThemes.mapNotNull { theme ->
                val background =
                    SceneryBackgrounds.byId(theme.id.removePrefix("scenery_")) ?: return@mapNotNull null
                val exists = runCatching {
                    context.assets.open(background.assetPath).use { it.read() != -1 }
                }.getOrDefault(false)
                if (exists) null else background.id
            }.toSet()
        }
        // 布局感知预览：自创布局优先（取其真实行键结构），否则按当前方案
        // layout 名取内置布局真实行；引擎取不到／名未知时留通用示意行。
        previewRows = withContext(Dispatchers.IO) {
            val customId = KeyboardManager.Keyboard.getActiveCustomLayoutId(context)
            if (customId.isNotBlank()) {
                val keyDefs = runCatching {
                    CustomLayoutStore.load(context, customId)?.let { CustomLayoutStore.keyDefs(it) }
                }.getOrNull()
                val rows = keyDefs?.let { layoutPreviewRows(it) }
                if (rows != null) return@withContext rows
            }
            val layoutName = runCatching {
                (EngineFactory.current() as? IRimeJob)?.awaitJob<String?>(null) {
                    val currentId = selectedSchemaId()
                    selectedSchemata().firstOrNull { it.id == currentId }?.layout
                }
            }.getOrNull()
            layoutName?.let { previewLayoutForName(it) }?.let { builtinPreviewRows(it) }
                ?: genericPreviewRows()
        }
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val scanPromptText = stringResource(R.string.skin_lib_scan_prompt)
    val legacyQrInvalidTitleText = stringResource(R.string.skin_lib_legacy_qr_invalid_title)
    val legacyQrInvalidBodyText = stringResource(R.string.skin_lib_legacy_qr_invalid_body)
    // m-01：二维码生成失败提示（回调里调 stringResource 会被 lint 拦，组合期取全）。
    val qrFailedText = stringResource(R.string.keyboard_theme_qr_failed)
    val legacyImportedTitleText = stringResource(R.string.skin_lib_legacy_imported_title)
    val legacyImportedFormat = stringResource(R.string.skin_lib_legacy_imported)
    val cameraPermissionNeededText = stringResource(R.string.skin_lib_camera_permission_needed)
    val builtinThemeDefaultText = stringResource(R.string.builtin_theme_default)
    // B3 停用入口文案（回调里调 stringResource 会被 lint 拦，组合期取全）。
    val importedActiveFormat = stringResource(R.string.skin_lib_imported_active)
    val deactivateImportedText = stringResource(R.string.skin_lib_deactivate_imported)
    val importedDeactivatedText = stringResource(R.string.skin_lib_imported_deactivated)
    val deactivateFailedText = stringResource(R.string.skin_lib_deactivate_failed)
    // M-I14：自定义主题删除成功提示。
    val customThemeDeletedText = stringResource(R.string.custom_theme_deleted)
    val resetDoneText = stringResource(R.string.skin_lib_reset_done)
    // C5 新增主题：创建成功／失败提示进 strings.xml（组合期取全）。
    val addThemeDoneText = stringResource(R.string.theme_add_new_done)
    val addThemeFailedText = stringResource(R.string.theme_add_new_failed)
    // E 组随机生成：成功（带评分）／失败提示，组合期取全。
    val randomDoneFormat = stringResource(R.string.skin_random_done)
    val randomFailedText = stringResource(R.string.skin_random_failed)
    // M-A4：包家族激活时编辑器只能改内置槽位主题，拦截提示进 strings.xml。
    val packNotEditableText = stringResource(R.string.theme_editor_pack_not_editable)
    val skinNotEditableText = stringResource(R.string.theme_editor_skin_not_editable)
    // 切换成功反馈改 Toast（删全屏对勾 Dialog）：格式串在组合期取全。
    val skinSwitchedFormat = stringResource(R.string.skin_lib_switched)
    // 分享流文案在组合期取全（回调里调 stringResource／context.getString
    // 会被 lint 拦，见原库页 :248-254 的做法）：分享文本格式串、复制
    // 成功 toast、分享面板标题（原库页 shareSkin 用 skin_lib_share_skin）。
    val shareTextFormat = stringResource(R.string.keyboard_theme_share_text)
    val themeCodeCopiedText = stringResource(R.string.keyboard_theme_copied)
    val shareChooserTitleText = stringResource(R.string.skin_lib_share_skin)
    // G3-N-P3-1：分享时二维码生成失败的提示（组合期取全）。
    val keyboardThemeShareFailedText = stringResource(R.string.keyboard_theme_share_failed)
    // L1 归档导入／导出文案（组合期取全）。
    val archiveInvalidTitleText = stringResource(R.string.skin_lib_archive_invalid_title)
    val archiveInvalidBodyText = stringResource(R.string.skin_lib_archive_invalid_body)
    val archiveImportedTitleText = stringResource(R.string.skin_lib_archive_imported_title)
    val archiveImportedFormat = stringResource(R.string.skin_lib_archive_imported)
    val archiveBackgroundMissingText =
        stringResource(R.string.skin_lib_archive_background_missing)
    val paletteAudioMissingFormat = stringResource(R.string.skin_palette_audio_missing)
    val paletteBackgroundMissingText = stringResource(R.string.skin_palette_background_missing)
    // 归档导入满槽选槽时，丢图提示随选槽成功弹窗一起给（不静默）。
    var pendingArchiveBackgroundMissing by rememberSaveable { mutableStateOf(false) }
    val bundleImportedFormat = stringResource(R.string.skin_bundle_imported)
    val bundleExportFailedText = stringResource(R.string.skin_bundle_export_failed)
    val bundleNoFamilyText = stringResource(R.string.skin_bundle_no_family)
    val batchImportLimitFormat = stringResource(R.string.skin_batch_import_limit)
    val batchImportSummaryFormat = stringResource(R.string.skin_batch_import_summary)
    val batchDeleteEmptyText = stringResource(R.string.skin_batch_delete_empty)
    val batchDeleteResultFormat = stringResource(R.string.skin_batch_delete_result)
    val batchDeleteTitleText = stringResource(R.string.skin_batch_delete)
    // 安全：满槽选槽确认前不落盘随包背景，取消不留已恢复资产。
    var pendingArchiveBackground by remember {
        mutableStateOf<ThemeArchive.BackgroundAsset?>(null)
    }

    // 内置主题卡选中态派生（原库页 615-622）：生效主题 id 与键盘侧
    // KeyboardColors.themeFor 同口径（颜色模式唯一决定深浅）。
    val systemDark = isSystemInDarkTheme()
    // 当前颜色模式下的实际深浅（与 effectiveBuiltinThemeId 同口径）：
    // 包家族取变体与分享／导出取当前主题共用。
    val effectiveDark = when (colorMode) {
        SkinColorMode.DARK -> true
        SkinColorMode.LIGHT -> false
        SkinColorMode.SYSTEM -> systemDark
    }
    val effectiveThemeId = KeyboardColors.effectiveBuiltinThemeId(
        colorMode, themeId, themeLightId, themeDarkId, systemDark,
    )
    // 当前生效主题（分享／导出对象，与卡片选中态同一口径；byId 有
    // DEFAULT 兜底，恒非空——原库页“无生效皮肤”分支在此页无触发条件）。
    // F09b：生效包家族时取包主题（按深浅取家族内对应变体）。
    fun currentTheme(): KeyboardTheme {
        val family = activePackFamily
        if (family != null) {
            ThemePackStore.themeForFamily(context, family, effectiveDark)?.let { return it }
        }
        return KeyboardTheme.byId(effectiveThemeId)
    }
    // B3 互斥：导入皮肤与内置主题包／风景／内置卡二选一。切内置侧之前
    // 先停用导入皮肤（清激活态＋属于该皮肤的当前布局）；停用失败
    // （写盘失败）时返回 false，调用方中止切换、不留双生效，并 toast
    // 提示重试。无激活皮肤时直接返回 true。
    fun deactivateImportedSkin(): Boolean {
        if (!MergeWiring.deactivateSkin(context)) {
            toast(deactivateFailedText)
            return false
        }
        activeSkin = null
        return true
    }
    // F09b：包家族切换与清除（切内置卡／重置时清包，不留双生效）。
    // B3：切包之前先停用导入皮肤，不留皮肤＋包双生效。
    fun activatePackFamily(family: ThemePackFamily) {
        if (!deactivateImportedSkin()) return
        SkinLibraryPrefs.setActivePackFamily(context, family.familyId)
        activePackFamily = family.familyId
        // m-11：包家族激活口进诊断日志（只记家族 id 元数据）。
        DiagLog.i("library", "pack_family_apply", mapOf("id" to family.familyId))
        // 主题切换节点：包家族（含存量 user:bundle）恒 legacy 渲染；
        // 存量旧转换包原始 YAML 未保留，须重新导入原包才进 CSKIN。
        DiagLog.i(
            "CskinRoute", "theme_switch",
            mapOf(
                "keyboard_renderer" to "legacy",
                "panel_renderer" to "legacy",
                "family" to family.familyId,
            ),
        )
        toast(String.format(skinSwitchedFormat, family.displayName))
    }
    fun clearPackFamily() {
        SkinLibraryPrefs.setActivePackFamily(context, null)
        activePackFamily = null
    }
    // G07 风景背景激活（莫奈式单主题激活口：主题 id 经 setThemeId 直
    // 接激活，风景 id 在 KeyboardThemePresets.ALL 内，byId 可解析，
    // 无须走包家族口；生效包家族须先清，不留双生效。浅色／深色模式
    // 下生效 id 只读浅／深槽位，故按当前颜色模式把风景 id 同步写进
    // 对应槽位（KeyboardManager.Keyboard.resolveSingleThemeActivation，
    // 与 activateDefaultTheme / resetToDefault 的三槽写法对齐）；
    // 跟随系统模式下单槽本身即生效，不多写）。
    // B3：同样先停用导入皮肤。
    fun activateSceneryTheme(theme: KeyboardTheme) {
        if (!deactivateImportedSkin()) return
        clearPackFamily()
        // 风景双槽同写：只写当前模式槽时切深色/跟随系统到夜间
        // 主题变 monet、背景消失。选了背景皮肤即两档都用它。
        KeyboardManager.Keyboard.setThemeId(context, theme.id)
        KeyboardManager.Keyboard.setLightThemeId(context, theme.id)
        KeyboardManager.Keyboard.setDarkThemeId(context, theme.id)
        themeId = theme.id
        themeLightId = theme.id
        themeDarkId = theme.id
        // m-11：风景激活口进诊断日志（只记主题 id 元数据）。
        DiagLog.i("library", "scenery_apply", mapOf("id" to theme.id))
        toast(String.format(skinSwitchedFormat, theme.displayName()))
    }
    // 切默认双槽：先停用导入皮肤（B3），再清生效包家族（不留双生效），
    // 最后把深色／浅色两个槽位都设为默认主题。
    fun activateDefaultTheme() {
        if (!deactivateImportedSkin()) return
        clearPackFamily()
        KeyboardManager.Keyboard.setThemeId(
            context, KeyboardTheme.DARK_DEFAULT_ID,
        )
        KeyboardManager.Keyboard.setLightThemeId(
            context, KeyboardTheme.LIGHT_DEFAULT_ID,
        )
        KeyboardManager.Keyboard.setDarkThemeId(
            context, KeyboardTheme.DARK_DEFAULT_ID,
        )
        themeId = KeyboardTheme.DARK_DEFAULT_ID
        themeLightId = KeyboardTheme.LIGHT_DEFAULT_ID
        themeDarkId = KeyboardTheme.DARK_DEFAULT_ID
        // m-11：默认主题激活口进诊断日志。
        DiagLog.i("library", "default_theme_apply")
        toast(String.format(skinSwitchedFormat, builtinThemeDefaultText))
    }
    // 切莫奈主题：先停用导入皮肤（B3），再清生效包家族（不留双生效）。
    // 只置主题 id，深浅由颜色模式三项决定；
    // 跟随系统下莫奈调色板自身按系统深浅分支。
    fun activateMonetTheme(monetTheme: KeyboardTheme) {
        if (!deactivateImportedSkin()) return
        clearPackFamily()
        // M-A3：莫奈激活同风景口径——当前模式把莫奈 id 同步写进
        // 对应槽位（KeyboardManager.Keyboard.resolveSingleThemeActivation，
        // 与 activateDefaultTheme / resetToDefault 的三槽写法对齐）；
        // 跟随系统模式下单槽本身即生效，不多写。
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            colorMode, monetTheme.id, themeLightId, themeDarkId,
        )
        KeyboardManager.Keyboard.setThemeId(context, activation.themeId)
        if (activation.lightThemeId != themeLightId) {
            KeyboardManager.Keyboard.setLightThemeId(context, activation.lightThemeId)
        }
        if (activation.darkThemeId != themeDarkId) {
            KeyboardManager.Keyboard.setDarkThemeId(context, activation.darkThemeId)
        }
        themeId = activation.themeId
        themeLightId = activation.lightThemeId
        themeDarkId = activation.darkThemeId
        // m-11：莫奈激活口进诊断日志（只记主题 id 元数据）。
        DiagLog.i("library", "monet_apply", mapOf("id" to monetTheme.id))
        toast(String.format(skinSwitchedFormat, monetTheme.displayName()))
    }
    // E 组随机生成主题：按当前生效深浅生成打分最高的候选，经
    // 「新增主题」同一用户包漏斗落盘后激活其家族；生成在 IO 线程
    // （打分最多 100 候选 + 写盘），失败只提示不留半成品。
    fun generateRandomTheme() {
        val dark = effectiveDark
        scope.launch {
            val generated = withContext(Dispatchers.IO) {
                val result = RandomThemeGenerator.generateBest(preferDark = dark)
                val pack = UserThemePack.create(
                    App.skinLibraryDir, result.scheme, result.isDark,
                )
                if (pack == null) null else pack to result
            }
            if (generated == null) {
                toast(randomFailedText)
                return@launch
            }
            val (pack, result) = generated
            ThemePackStore.addUserPack(pack)
            packFamilies = ThemePackStore.families()
            val family = packFamilies.firstOrNull {
                it.light?.skinId == pack.skinId || it.dark?.skinId == pack.skinId
            }
            if (family == null) {
                toast(randomFailedText)
                return@launch
            }
            activatePackFamily(family)
            DiagLog.i(
                "library", "random_theme_apply",
                mapOf(
                    "score" to result.scoreTotal.toString(),
                    "attempts" to result.attempts.toString(),
                    "scheme" to result.schemeName,
                ),
            )
            toast(String.format(randomDoneFormat, result.scoreTotal))
        }
    }
    // 重置内置：先停用导入皮肤（B3），再清生效包家族、把深色／浅色
    // 两个槽位都设为默认主题；颜色模式不动。
    fun resetToDefault() {
        if (!deactivateImportedSkin()) return
        clearPackFamily()
        val previousThemeId = effectiveThemeId
        KeyboardManager.Keyboard.setThemeId(
            context, KeyboardTheme.DARK_DEFAULT_ID,
        )
        KeyboardManager.Keyboard.setLightThemeId(
            context, KeyboardTheme.LIGHT_DEFAULT_ID,
        )
        KeyboardManager.Keyboard.setDarkThemeId(
            context, KeyboardTheme.DARK_DEFAULT_ID,
        )
        themeId = KeyboardTheme.DARK_DEFAULT_ID
        themeLightId = KeyboardTheme.LIGHT_DEFAULT_ID
        themeDarkId = KeyboardTheme.DARK_DEFAULT_ID
        DiagLog.i(
            "library", "builtin_reset",
            mapOf("previousThemeId" to previousThemeId),
        )
        toast(resetDoneText)
    }
    // M-I14：删除一用户包（C5 新建 / C4 随机追加）：生效中的先清包家族
    // 切回内置，再删文件 + 登记 + 内存缓存。
    fun deleteUserPack(pack: ThemePack) {
        if (activePackFamily == familyIdFor(pack.name)) clearPackFamily()
        scope.launch {
            withContext(Dispatchers.IO) {
                UserThemePack.delete(App.skinLibraryDir, pack.skinId)
            }
            ThemePackStore.removeUserPack(pack.skinId)
            packFamilies = ThemePackStore.families()
            toast(customThemeDeletedText)
        }
    }
    // M-I3：删除一损坏的用户包：文件 + 登记 + 缓存失败项。损坏的包
    // 不在清单里，不会是生效包——但若它损坏前正生效（家族 id 仍指向
    // 它），先清包家族切回内置。
    fun deleteCorruptUserPack(failure: ThemePackStore.PackFailure) {
        if (failure.displayName != null && activePackFamily == familyIdFor(failure.displayName)) {
            clearPackFamily()
        }
        scope.launch {
            withContext(Dispatchers.IO) {
                UserThemePack.delete(App.skinLibraryDir, failure.skinId)
            }
            ThemePackStore.removePackFailure(failure.skinId)
            packFailures = ThemePackStore.failures()
            toast(customThemeDeletedText)
        }
    }
    // M-I14：删除一旧槽自定义主题：生效中的先切回内置默认（同步清槽位，
    // ThemeStore.delete 头注口径），再删槽位并刷新列表。
    fun deleteCustomTheme(theme: KeyboardTheme) {
        val wasActive = theme.id == themeId ||
            theme.id == themeLightId ||
            theme.id == themeDarkId
        if (wasActive) activateDefaultTheme()
        ThemeStore.delete(theme.id)
        customThemes = KeyboardThemePresets.customThemes
        if (!wasActive) toast(customThemeDeletedText)
    }
    // 主题码二维码位图（简意 :~285 的派生逻辑；remember 无条件调用、
    // 以 qrCodeText 为键，空码时为 null——简意把 remember 写在
    // takeIf?.let 里，条件变化会动 slot 表，改成键控写法）。
    val qrBitmap = remember(qrCodeText) {
        // G3-N-P3-1：与 IconThemeEditorScreen.kt:414 同款防护——超长码
        // 调 toBitmap 抛 WriterException，组合期直接调会崩；失败即 null，
        // 对话框外层 showQrDialog && qrBitmap != null 守卫拦住，不展示。
        ThemeCode.toBitmapOrNull(qrCodeText?.takeIf { it.isNotEmpty() })
    }

    // ---- 二维码导入旧主题（原库页 511-582：旧主题短码 IMEKBTHEME:
    // 走共享旧主题导入 ThemeImport；v3 皮肤码分流不恢复） ----
    val qrScanOptions = remember {
        ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt(scanPromptText)
            setOrientationLocked(false)
            setBeepEnabled(false)
        }
    }
    // 扫码文本的导入处理（相机扫码与相册解码共用；原 qrScanLauncher
    // 回调本体，原样抽出）：空＝用户取消不提示；前缀不对或解码失败＝
    // 无效码对话框；否则按 ThemeImport 结果走应用或满槽选槽。
    fun handleScannedQrText(contents: String?) {
        if (contents.isNullOrBlank()) return
        if (!contents.trim().startsWith(ThemeCode.PREFIX)) {
            dialogText = legacyQrInvalidTitleText to legacyQrInvalidBodyText
            return
        }
        val importedTheme = ThemeCode.decode(contents.trim())
        if (importedTheme == null) {
            dialogText = legacyQrInvalidTitleText to legacyQrInvalidBodyText
            return
        }
        when (ThemeImport.import(importedTheme)) {
            is ThemeImport.Outcome.Applied -> {
                // B3：扫码导入主题也是内置侧激活，先停用导入皮肤并清生效包家族，
                // 停用失败时中止应用、不留双生效（落盘已完成，同 id 再次扫码可原位替换）。
                if (!deactivateImportedSkin()) return
                clearPackFamily()
                val activation = ThemeImport.apply(context, importedTheme)
                themeId = activation.themeId
                themeLightId = activation.lightThemeId
                themeDarkId = activation.darkThemeId
                // M-I14：旧槽自定义主题列表态随导入刷新。
                customThemes = KeyboardThemePresets.customThemes
                dialogText = legacyImportedTitleText to
                    String.format(legacyImportedFormat, importedTheme.displayName())
            }
            is ThemeImport.Outcome.NeedsOverwriteSlot -> {
                pendingLegacyImport = importedTheme
                showLegacyOverwriteDialog = true
            }
        }
    }
    val qrScanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        handleScannedQrText(result.contents)
    }
    // 相册扫码（简意 galleryLauncher 原样：GetContent 选图→解码图中
    // 二维码→与相机扫码同一导入处理；uri 空＝取消不提示，图中无码＝
    // 无效码对话框）。解码在后台线程做采样解码（P2-12：全分辨率 12MP
    // 照片约 48MB 位图 + 48MB 像素数组，绝不在主线程整图解码）。
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val contents = withContext(Dispatchers.Default) { decodeQrFromImage(context, uri) }
            if (contents.isNullOrBlank()) {
                dialogText = legacyQrInvalidTitleText to legacyQrInvalidBodyText
                return@launch
            }
            handleScannedQrText(contents)
        }
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            qrScanLauncher.launch(qrScanOptions)
        } else {
            toast(cameraPermissionNeededText)
        }
    }
    fun launchQrScan() {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, Manifest.permission.CAMERA,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) {
            qrScanLauncher.launch(qrScanOptions)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // ---- 当前主题的 ThemeCode 二维码分享（简意 :196-223 原样） ----
    // 简意的 qrCodeText 由导出选择器先置位，本页在点按时现算——故码作参数
    // 传，不读尚未重组的 qrCodeText state（否则读到旧值）。
    fun shareCodeText(code: String, theme: KeyboardTheme): String {
        return String.format(shareTextFormat, theme.displayName(), code)
    }

    fun shareTheme(code: String, theme: KeyboardTheme) {
        // G3-N-P3-1：与上同款防护——生成失败 toast 提示后返回，不抛进点击流程。
        val bitmap = ThemeCode.toBitmapOrNull(code)
        if (bitmap == null) {
            toast(keyboardThemeShareFailedText)
            return
        }
        // 安全：每次分享唯一文件名，旧接收方的 URI 授权读不到后续分享。
        val sharedDir = File(context.cacheDir, "shared").apply { mkdirs() }
        sharedDir.listFiles { f -> f.name.startsWith("theme_qr") }?.forEach { it.delete() }
        val file = File(sharedDir, "theme_qr-${UUID.randomUUID()}.png")
        FileOutputStream(file).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, it)
        }
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file,
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, shareCodeText(code, theme))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, shareChooserTitleText),
        )
        showQrDialog = false
    }

    fun copyThemeCode() {
        val clipboard =
            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("keyboard_theme", qrCodeText.orEmpty()))
        toast(themeCodeCopiedText)
    }

    // ---- L1 归档 ZIP 导出／导入（皮肤页 ⋮ 菜单“导出归档 ZIP”／
    // “导入归档 ZIP”项；与二维码分享并存，不替换二维码） ----
    //
    // 导出嵌背景的分辨口径：主题自带背景图 id 分两类——内置资产
    // （APK 包内 skin/ 下，如风景 scenery/*.png）对端同版本应用
    // 已有，只嵌 id 不嵌字节（风景照片单张可达 2.2 MiB，嵌字节会
    // 冲破归档上限）；皮肤库文件（用户背景图等）读字节嵌进归档。
    // 用户全局背景覆盖（prefs 的 user_background_asset）是设备级
    // 设置、不是主题的一部分，不导出。
    fun resolveArchiveBackground(theme: KeyboardTheme): ThemeArchive.BackgroundAsset? {
        val assetId = CompactTheme.from(theme).colors.backgroundImageAsset ?: return null
        if (!SkinImageStoreLogic.isSafeAssetId(assetId)) return null
        val builtin = runCatching {
            context.assets.open("skin/$assetId").use { true }
        }.getOrNull()
        if (builtin != null) return null
        val file = File(App.skinLibraryDir, "assets/$assetId")
        if (!file.isFile) return null
        // 安全：先查长度再读，不把超限背景整份读进内存才拒绝。
        if (file.length() > ThemeArchive.MAX_ENTRY_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.size > ThemeArchive.MAX_ENTRY_BYTES) return null
        return ThemeArchive.BackgroundAsset(assetId, bytes)
    }

    // 导入恢复随包背景图：与导出同口径（皮肤库相对路径资产），
    // 校验与落盘在 ThemeArchive.restoreBackgroundAsset；只写皮肤
    // 库文件，不动 prefs 覆盖。恢复失败不拦主题导入，但调用方
    // 须在成功提示里明示丢图，不静默当作纯色主题导入。
    fun restoreArchiveBackground(asset: ThemeArchive.BackgroundAsset): Boolean =
        ThemeArchive.restoreBackgroundAsset(App.skinLibraryDir, asset)

    // 导出归档 ZIP：写 cacheDir/shared/ 下的归档文件后走既有
    // FileProvider 分享（与 shareTheme 同款路径；失败 toast 同款文案）。
    fun shareArchive(theme: KeyboardTheme) {
        // 安全：背景读取与 zip 写盘走 IO 线程；每次分享唯一文件名，
        // 旧接收方的 URI 授权读不到后续导出。
        scope.launch {
        val file = withContext(Dispatchers.IO) {
            runCatching {
                val sharedDir = File(context.cacheDir, "shared").apply { mkdirs() }
                val base = ThemeArchive.archiveFileName(theme).removeSuffix(".zip")
                sharedDir.listFiles { f -> f.name.startsWith(base) }?.forEach { it.delete() }
                ThemeArchive.writeArchiveZip(
                    File(sharedDir, "$base-${UUID.randomUUID()}.zip"),
                    theme,
                    resolveArchiveBackground(theme),
                )
            }.getOrNull()
        }
        if (file == null) {
            toast(keyboardThemeShareFailedText)
            return@launch
        }
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file,
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, shareChooserTitleText),
        )
        }
    }

    // 归档导入应用：背景先恢复（失败只记日志，不拦主题）；主题走
    // ThemeImport 与扫码导入同一判定＋同一应用流程（同 id 原位替换／
    // 槽满选槽；选槽对话框复用 pendingLegacyImport，背景已恢复，
    // 确认覆盖时不再重复恢复）。
    fun applyArchiveImport(archive: ThemeArchive.ArchiveImport) {
        val theme = archive.theme
        val background = archive.backgroundAsset
        var backgroundMissing = archive.backgroundImageMissing
        // 安全：背景资产在导入判定/选槽确认之后才落盘；满槽待确认时
        // 只暂存，用户取消不留已恢复资产。
        when (ThemeImport.import(theme)) {
            is ThemeImport.Outcome.Applied -> {
                if (background != null && !restoreArchiveBackground(background)) {
                    backgroundMissing = true
                    DiagLog.w(
                        "library", "archive_background_restore_failed",
                        mapOf("assetId" to background.assetId),
                    )
                }
                if (!deactivateImportedSkin()) return
                clearPackFamily()
                val activation = ThemeImport.apply(context, theme)
                themeId = activation.themeId
                themeLightId = activation.lightThemeId
                themeDarkId = activation.darkThemeId
                val body = String.format(archiveImportedFormat, theme.displayName()) +
                    if (backgroundMissing) "\n$archiveBackgroundMissingText" else ""
                dialogText = archiveImportedTitleText to body
            }
            is ThemeImport.Outcome.NeedsOverwriteSlot -> {
                pendingArchiveBackgroundMissing = backgroundMissing
                pendingArchiveBackground = background
                pendingLegacyImport = theme
                showLegacyOverwriteDialog = true
            }
        }
    }

    // 有界读导入文件字节（超上限拒收，不整份读进内存才拒绝）。
    suspend fun readImportBytes(uri: Uri, cap: Int): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > cap) return@use null
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            }.getOrNull()
        }

    // 整套皮肤包导入：解析校验在 SkinBundleArchive，落盘回滚在
    // SkinBundleInstaller；成功刷新家族列表（不自动切换生效主题，
    // 与批量导入同口径，用户在列表里点选生效）。
    suspend fun importBundleBytes(bytes: ByteArray): String? {
        val bundle = SkinBundleArchive.import(bytes) ?: run {
            com.jobeen.hime.base.log.DiagLog.w(
                "SkinImport", "bundle_import_rejected",
                mapOf("bytes" to bytes.size),
            )
            return null
        }
        val installed = withContext(Dispatchers.IO) {
            SkinBundleInstaller.install(context, bundle)
        } ?: run {
            com.jobeen.hime.base.log.DiagLog.w(
                "SkinImport", "bundle_install_failed",
                mapOf("bytes" to bytes.size),
            )
            return null
        }
        packFamilies = ThemePackStore.families()
        packFailures = ThemePackStore.failures()
        return installed.themePacks.firstOrNull()?.name ?: bundle.name
    }

    // 旧外部包转换分支：本轮保留代码但已断开导入入口——
    // .cskin/.hskin 一律走 CSKIN 源/快照（importCskinBytes），
    // 失败直接报错，严禁回落到这里生成 user:bundle。真机日志
    // 确认命中新渲染器后下一轮移除本分支。
    suspend fun importExternalPackBytes(bytes: ByteArray): String? {
        // 失败逐环落诊断日志（只记字节数/行列计数等元数据，
        // 不记包内容）：此前任一环 null 都只剩同一弹窗、无日志，
        // 真机失败无从定位断环。
        val converted = withContext(Dispatchers.IO) {
            ExternalSkinPackConverter.convert(bytes)
        } ?: run {
            com.jobeen.hime.base.log.DiagLog.w(
                "SkinImport", "external_pack_convert_rejected",
                mapOf("bytes" to bytes.size),
            )
            return null
        }
        converted.issues.forEach { issue ->
            com.jobeen.hime.base.log.DiagLog.w(
                "ExternalSkinPack", issue,
            )
        }
        val exported = SkinBundleArchive.export(converted.components)
            ?: run {
                com.jobeen.hime.base.log.DiagLog.w(
                    "SkinImport", "external_pack_validate_rejected",
                    mapOf(
                        "bytes" to bytes.size,
                        "rows" to converted.rowCount,
                        "keys" to converted.keyCount,
                        "icons" to converted.iconCount,
                        "issues" to converted.issues.size,
                    ),
                )
                return null
            }
        return importBundleBytes(exported)
    }

    // Raw Jime palette files have no layout or embedded resources. Keep them in
    // the existing user-pack list, preserving validated sound/binding references.
    suspend fun importCompactPaletteBytes(bytes: ByteArray): CompactPaletteThemeJson.Imported? {
        val imported = withContext(Dispatchers.IO) {
            ThemePackStore.load(context)
            CompactPaletteThemeJson.importInto(
                App.skinLibraryDir, bytes, ThemePackStore.packs(),
            )
        } ?: return null
        ThemePackStore.addUserPack(imported.pack)
        packFamilies = ThemePackStore.families()
        packFailures = ThemePackStore.failures()
        DiagLog.i(
            "SkinImport", "palette_theme_imported",
            mapOf(
                "id" to imported.pack.skinId,
                "missingAudio" to imported.missingAudioRefs.size,
                "missingBackground" to imported.missingBackground,
            ),
        )
        return imported
    }

    fun paletteImportWarnings(imported: CompactPaletteThemeJson.Imported): String = buildString {
        if (imported.missingAudioRefs.isNotEmpty()) {
            append("\n")
            append(String.format(paletteAudioMissingFormat, imported.missingAudioRefs.sorted().joinToString(", ")))
        }
        if (imported.missingBackground) append("\n$paletteBackgroundMissingText")
    }

    // Portable palette archives use the same bundle validation and installer as
    // complete skins; diagnostics are shown in both single and batch summaries.
    suspend fun importCustomThemeBytes(bytes: ByteArray): Pair<String, String>? {
        val converted = withContext(Dispatchers.IO) {
            CustomThemeArchiveConverter.convert(bytes)
        } ?: return null
        val bundle = withContext(Dispatchers.IO) {
            SkinBundleArchive.export(converted.components)
        } ?: return null
        val name = importBundleBytes(bundle) ?: return null
        val warnings = converted.issues.map { issue ->
            val message = when (issue.code) {
                CustomThemeArchiveConverter.IssueCode.BACKGROUND_FILES_MISSING -> R.string.skin_compat_background_missing
                CustomThemeArchiveConverter.IssueCode.SOURCE_IMAGE_NOT_RETAINED -> R.string.skin_compat_source_image_omitted
                CustomThemeArchiveConverter.IssueCode.CROP_METADATA_NOT_RETAINED -> R.string.skin_compat_crop_omitted
                CustomThemeArchiveConverter.IssueCode.UNKNOWN_THEME_FIELDS,
                CustomThemeArchiveConverter.IssueCode.UNKNOWN_BACKGROUND_FIELDS -> R.string.skin_compat_fields_omitted
                CustomThemeArchiveConverter.IssueCode.BACKGROUND_SETTING_CLAMPED -> R.string.skin_compat_value_adjusted
                CustomThemeArchiveConverter.IssueCode.UNUSED_ARCHIVE_FILES -> R.string.skin_compat_unused_files
                CustomThemeArchiveConverter.IssueCode.BINDING_NOT_RETAINED -> R.string.skin_compat_binding_omitted
            }
            resources.getString(message, issue.detail)
        }.distinct().joinToString("\n")
        return name to warnings.takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty()
    }

    suspend fun importThemeBundleBytes(bytes: ByteArray): Pair<String, String>? {
        val converted = withContext(Dispatchers.IO) {
            ThemeBundleArchiveConverter.convert(bytes)
        } ?: return null
        val names = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        for (components in converted.components) {
            val bundle = withContext(Dispatchers.IO) { SkinBundleArchive.export(components) }
            val name = bundle?.let { importBundleBytes(it) }
            if (name == null) warnings += resources.getString(R.string.skin_compat_variant_failed, components.name)
            else names += name
        }
        if (names.isEmpty()) return null
        warnings += converted.issues.map { issue ->
            val message = when (issue.code) {
                ThemeBundleArchiveConverter.IssueCode.THEME_WARNING -> R.string.skin_compat_theme_warning
                ThemeBundleArchiveConverter.IssueCode.MISSING_RESOURCE -> R.string.skin_compat_component_missing
                ThemeBundleArchiveConverter.IssueCode.INVALID_RESOURCE -> R.string.skin_compat_component_invalid
                ThemeBundleArchiveConverter.IssueCode.UNSUPPORTED_COMPONENT -> R.string.skin_compat_component_omitted
                ThemeBundleArchiveConverter.IssueCode.UNSUPPORTED_SURFACE -> R.string.skin_compat_surface_omitted
                ThemeBundleArchiveConverter.IssueCode.OMITTED_BINDING -> R.string.skin_compat_binding_omitted
                ThemeBundleArchiveConverter.IssueCode.OMITTED_FIELD -> R.string.skin_compat_fields_omitted
                ThemeBundleArchiveConverter.IssueCode.ICON_OMITTED -> R.string.skin_compat_icon_omitted
                ThemeBundleArchiveConverter.IssueCode.FAMILY_SPLIT -> R.string.skin_compat_family_split
                ThemeBundleArchiveConverter.IssueCode.UNUSED_FILES -> R.string.skin_compat_unused_files
            }
            resources.getString(message, issue.detail)
        }
        return names.joinToString(", ") to warnings.distinct().joinToString("\n")
            .takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty()
    }

    suspend fun importTypedThemeBytes(bytes: ByteArray): Pair<String, String>? {
        val converted = withContext(Dispatchers.IO) {
            TypedThemeArchiveConverter.convert(bytes)
        } ?: return null
        val bundle = withContext(Dispatchers.IO) {
            SkinBundleArchive.export(converted.components)
        } ?: return null
        val name = importBundleBytes(bundle) ?: return null
        val warnings = converted.issues.map { issue ->
            val message = when (issue.code) {
                TypedThemeArchiveConverter.IssueCode.INVALID_COLOR -> R.string.skin_compat_color_fallback
                TypedThemeArchiveConverter.IssueCode.IMAGE_MISSING -> R.string.skin_compat_surface_missing
                TypedThemeArchiveConverter.IssueCode.IMAGE_INVALID -> R.string.skin_compat_surface_invalid
                TypedThemeArchiveConverter.IssueCode.UNSUPPORTED_SURFACE -> R.string.skin_compat_surface_omitted
                TypedThemeArchiveConverter.IssueCode.UNKNOWN_FIELDS -> R.string.skin_compat_fields_omitted
                TypedThemeArchiveConverter.IssueCode.UNUSED_FILES -> R.string.skin_compat_unused_files
                TypedThemeArchiveConverter.IssueCode.PALETTE_NOT_RETAINED -> R.string.skin_compat_variant_failed
            }
            resources.getString(message, issue.detail)
        }.distinct().joinToString("\n")
        return name to warnings.takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty()
    }

    suspend fun importPresetKeyboardsBytes(bytes: ByteArray): Pair<String, String>? {
        val converted = withContext(Dispatchers.IO) {
            PresetKeyboardsYamlConverter.convert(bytes)
        } ?: return null
        val bundle = withContext(Dispatchers.IO) {
            SkinBundleArchive.export(converted.components)
        } ?: return null
        val name = importBundleBytes(bundle) ?: return null
        val warnings = converted.issues.distinct().joinToString("\n")
        return name to warnings.takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty()
    }

    suspend fun importColorSchemeBytes(bytes: ByteArray): Pair<String, String>? {
        val converted = withContext(Dispatchers.IO) {
            ColorSchemeYamlConverter.convert(bytes)
        }
        if (converted.isEmpty()) return null
        val names = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        for (conversion in converted) {
            val bundle = withContext(Dispatchers.IO) {
                SkinBundleArchive.export(conversion.components)
            }
            val name = bundle?.let { importBundleBytes(it) }
            if (name == null) warnings += resources.getString(R.string.skin_compat_variant_failed, conversion.components.name)
            else names += name
            warnings += conversion.issues
        }
        if (names.isEmpty()) return null
        return names.joinToString(", ") to warnings.distinct().joinToString("\n")
            .takeIf { it.isNotEmpty() }?.let { "\n$it" }.orEmpty()
    }
    // 皮肤导入唯一入口（再核查 C 组：此前归档 ZIP／批量／直读三入口
    // 分散，用户须先知道文件形态）：单文件与多文件同一选择器，按
    // 内容嗅探分流——整套包走整套导入、单主题归档走归档导入（单
    // 文件保选槽对话框）、其余走皮肤直读导入并激活；多文件逐项
    // 处理汇总，一项坏不拦其余，上限 50。
    val skinOkText = stringResource(R.string.merged_skin_ok)
    val skinFailText = stringResource(R.string.merged_skin_fail)
    suspend fun importDirectSkinBytes(
        bytes: ByteArray,
        fileName: String,
        requireCskin: Boolean = false,
    ): String? {
        val outcome = withContext(Dispatchers.IO) {
            run {
                val result = MergeWiring.importSkin(context, bytes, fileName)
                if (requireCskin &&
                    result.snapshot?.source != com.jobeen.hime.skin.model.SkinSource.CSKIN
                ) {
                    DiagLog.w(
                        "CskinRoute", "import",
                        mapOf(
                            "source" to "CSKIN",
                            "result" to "failed",
                            "reason" to result.issues.joinToString(",") { it.code }
                                .ifEmpty { "source_not_cskin" },
                            "file" to fileName,
                        ),
                    )
                    return@run null
                }
                val skinId = result.skinId
                // 敏感动作披露不得丢弃：含语音/剪贴板/打开链接/直送
                // 按键等动作的皮肤不自动激活，披露后由用户手动激活。
                val sensitive = result.issues.firstOrNull {
                    it.code == "sensitive_actions_present"
                }
                if (skinId != null && result.snapshot != null && sensitive != null &&
                    !requireCskin
                ) {
                    "$fileName（含敏感动作 ${sensitive.detail}，未自动激活，请确认后在皮肤库手动激活）"
                } else {
                    // CSKIN 无皮肤库手动激活入口：用户经文件选择器
                    // 明确导入即激活，敏感动作只披露不阻断，否则
                    // 快照永不激活、新渲染器永不命中（真包实测含
                    // sensitive_actions_present）。
                    val ok = skinId != null && result.snapshot != null &&
                        MergeWiring.activateSkin(context, skinId)
                    if (!ok && requireCskin) {
                        DiagLog.w(
                            "CskinRoute", "import",
                            mapOf(
                                "source" to "CSKIN",
                                "result" to "failed",
                                "reason" to "activate_failed",
                                "skinId" to (skinId ?: "null"),
                            ),
                        )
                    }
                    when {
                        !ok -> null
                        sensitive != null ->
                            "$fileName（含敏感动作 ${sensitive.detail}，已激活）"
                        else -> fileName
                    }
                }
            }
        }
        if (outcome != null) activeSkin = MergeWiring.activeSkin()
        return outcome
    }
    // CSKIN 导入：标记源类型 CSKIN 并保存原始 YAML 路径（登记表
    // sourceYamlPath），激活后键盘/面板走新渲染器。走不到 CSKIN
    // 直接报错并记原因，不回落旧转换器生成 user:bundle。
    suspend fun importCskinBytes(bytes: ByteArray, fileName: String): String? =
        importDirectSkinBytes(bytes, fileName, requireCskin = true)

    fun isCskinFileName(fileName: String): Boolean =
        fileName.endsWith(".cskin", ignoreCase = true) ||
            fileName.endsWith(".hskin", ignoreCase = true)

    suspend fun importDirectSkin(uri: Uri): String? {
        val bytes = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use {
                    readCappedSkinBytes(it)
                }
            }.getOrNull()
        }
        val fileName = runCatching {
            uri.lastPathSegment?.substringAfterLast('/') ?: "skin"
        }.getOrDefault("skin")
        if (bytes == null || bytes.isEmpty()) return null
        return importDirectSkinBytes(bytes, fileName)
    }

    val skinImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        if (uris.size > SkinBundleInstaller.MAX_BATCH_IMPORTS) {
            toast(
                String.format(
                    batchImportLimitFormat,
                    SkinBundleInstaller.MAX_BATCH_IMPORTS,
                ),
            )
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            if (uris.size == 1) {
                val uri = uris.first()
                val bytes = readImportBytes(uri, SkinBundleArchive.MAX_ARCHIVE_BYTES)
                // S3：中央目录嗅探一次分流，命中只解一遍；UNKNOWN 回落旧链。
                val sniffKind = bytes?.let {
                    withContext(Dispatchers.IO) { SkinArchiveSniffer.sniff(it) }
                } ?: SkinArchiveSniffer.Kind.UNKNOWN
                val singleFileName = uri.lastPathSegment?.substringAfterLast('/')
                    ?.takeIf { it.isNotBlank() } ?: "skin"
                when {
                    // .cskin/.hskin 扩展名或 CSKIN 结构命中：一律 CSKIN
                    // 源/快照路，失败报错，严禁回落旧转换器。
                    bytes != null && (isCskinFileName(singleFileName) ||
                        sniffKind == SkinArchiveSniffer.Kind.CSKIN ||
                        (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN &&
                            withContext(Dispatchers.IO) { ExternalSkinPackConverter.isExternalPack(bytes) })) -> {
                        val name = importCskinBytes(bytes, singleFileName)
                        toast(if (name != null) skinOkText else skinFailText)
                    }
                    bytes != null && (sniffKind == SkinArchiveSniffer.Kind.BUNDLE ||
                        (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN &&
                            withContext(Dispatchers.IO) { SkinBundleArchive.isBundle(bytes) })) -> {
                        val name = importBundleBytes(bytes)
                        if (name == null) {
                            dialogText = archiveInvalidTitleText to archiveInvalidBodyText
                        } else {
                            dialogText = archiveImportedTitleText to
                                String.format(bundleImportedFormat, name)
                        }
                    }
                    bytes != null && (sniffKind == SkinArchiveSniffer.Kind.THEME_BUNDLE || (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN && withContext(Dispatchers.IO) { ThemeBundleArchiveConverter.isCandidate(bytes) })) -> {
                        val imported = importThemeBundleBytes(bytes)
                        dialogText = if (imported == null) archiveInvalidTitleText to archiveInvalidBodyText
                        else archiveImportedTitleText to (String.format(bundleImportedFormat, imported.first) + imported.second)
                    }
                    bytes != null && (sniffKind == SkinArchiveSniffer.Kind.TYPED_THEME || (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN && withContext(Dispatchers.IO) { TypedThemeArchiveConverter.isCandidate(bytes) })) -> {
                        val imported = importTypedThemeBytes(bytes)
                        dialogText = if (imported == null) archiveInvalidTitleText to archiveInvalidBodyText
                        else archiveImportedTitleText to (String.format(bundleImportedFormat, imported.first) + imported.second)
                    }
                    bytes != null && (sniffKind == SkinArchiveSniffer.Kind.CUSTOM_THEME || (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN && withContext(Dispatchers.IO) { CustomThemeArchiveConverter.isCandidate(bytes) })) -> {
                        val imported = importCustomThemeBytes(bytes)
                        dialogText = if (imported == null) archiveInvalidTitleText to archiveInvalidBodyText
                        else archiveImportedTitleText to (String.format(bundleImportedFormat, imported.first) + imported.second)
                    }
                    bytes != null && withContext(Dispatchers.IO) { ColorSchemeYamlConverter.isCandidate(bytes) } -> {
                        val imported = importColorSchemeBytes(bytes)
                        dialogText = if (imported == null) archiveInvalidTitleText to archiveInvalidBodyText
                        else archiveImportedTitleText to (String.format(bundleImportedFormat, imported.first) + imported.second)
                    }
                    bytes != null && withContext(Dispatchers.IO) { PresetKeyboardsYamlConverter.isCandidate(bytes) } -> {
                        val imported = importPresetKeyboardsBytes(bytes)
                        dialogText = if (imported == null) archiveInvalidTitleText to archiveInvalidBodyText
                        else archiveImportedTitleText to (String.format(bundleImportedFormat, imported.first) + imported.second)
                    }
                    bytes != null && bytes.size <= ThemeArchive.MAX_ARCHIVE_BYTES &&
                        ThemeArchive.importWithAssets(bytes) != null -> {
                        applyArchiveImport(ThemeArchive.importWithAssets(bytes)!!)
                    }
                    bytes != null && CompactPaletteThemeJson.isThemeJson(bytes) -> {
                        val imported = importCompactPaletteBytes(bytes)
                        if (imported == null) {
                            dialogText = archiveInvalidTitleText to archiveInvalidBodyText
                        } else {
                            val family = packFamilies.firstOrNull {
                                it.light?.skinId == imported.pack.skinId ||
                                    it.dark?.skinId == imported.pack.skinId
                            }
                            if (family != null) activatePackFamily(family)
                            val applied = family != null && activePackFamily == family.familyId
                            val format = if (applied) archiveImportedFormat else bundleImportedFormat
                            dialogText = archiveImportedTitleText to
                                (String.format(format, imported.pack.name) + paletteImportWarnings(imported))
                        }
                    }
                    else -> {
                        val name = importDirectSkin(uri)
                        toast(if (name != null) skinOkText else skinFailText)
                    }
                }
                return@launch
            }
            val imported = ArrayList<String>()
            val failures = ArrayList<String>()
            for (uri in uris) {
                val fileName = uri.lastPathSegment?.substringAfterLast('/')
                    ?.takeIf { it.isNotBlank() } ?: "?"
                val bytes = readImportBytes(uri, SkinBundleArchive.MAX_ARCHIVE_BYTES)
                val sniffKind = bytes?.let {
                    withContext(Dispatchers.IO) { SkinArchiveSniffer.sniff(it) }
                } ?: SkinArchiveSniffer.Kind.UNKNOWN
                val name = when {
                    bytes == null -> null
                    isCskinFileName(fileName) ||
                        sniffKind == SkinArchiveSniffer.Kind.CSKIN ||
                        (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN &&
                            withContext(Dispatchers.IO) { ExternalSkinPackConverter.isExternalPack(bytes) }) ->
                        importCskinBytes(bytes, fileName)
                    sniffKind == SkinArchiveSniffer.Kind.BUNDLE ||
                        (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN &&
                            withContext(Dispatchers.IO) { SkinBundleArchive.isBundle(bytes) }) ->
                        importBundleBytes(bytes)
                    sniffKind == SkinArchiveSniffer.Kind.THEME_BUNDLE ||
                        (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN &&
                            withContext(Dispatchers.IO) { ThemeBundleArchiveConverter.isCandidate(bytes) }) ->
                        importThemeBundleBytes(bytes)?.let { it.first + it.second }
                    sniffKind == SkinArchiveSniffer.Kind.TYPED_THEME ||
                        (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN &&
                            withContext(Dispatchers.IO) { TypedThemeArchiveConverter.isCandidate(bytes) }) ->
                        importTypedThemeBytes(bytes)?.let { it.first + it.second }
                    sniffKind == SkinArchiveSniffer.Kind.CUSTOM_THEME ||
                        (sniffKind == SkinArchiveSniffer.Kind.UNKNOWN &&
                            withContext(Dispatchers.IO) { CustomThemeArchiveConverter.isCandidate(bytes) }) ->
                        importCustomThemeBytes(bytes)?.let { it.first + it.second }
                    withContext(Dispatchers.IO) { ColorSchemeYamlConverter.isCandidate(bytes) } -> importColorSchemeBytes(bytes)?.let { it.first + it.second }
                    withContext(Dispatchers.IO) { PresetKeyboardsYamlConverter.isCandidate(bytes) } -> importPresetKeyboardsBytes(bytes)?.let { it.first + it.second }
                    CompactPaletteThemeJson.isThemeJson(bytes) -> importCompactPaletteBytes(bytes)?.let {
                        it.pack.name + paletteImportWarnings(it)
                    }
                    else -> {
                        val archive = bytes
                            .takeIf { it.size <= ThemeArchive.MAX_ARCHIVE_BYTES }
                            ?.let { ThemeArchive.importWithAssets(it) }
                        if (archive == null) {
                            importDirectSkin(uri)
                        } else {
                            when (ThemeImport.import(archive.theme)) {
                                is ThemeImport.Outcome.Applied -> {
                                    archive.backgroundAsset?.let { bg ->
                                        withContext(Dispatchers.IO) {
                                            restoreArchiveBackground(bg)
                                        }
                                    }
                                    customThemes = KeyboardThemePresets.customThemes
                                    archive.theme.displayName()
                                }
                                is ThemeImport.Outcome.NeedsOverwriteSlot -> null
                            }
                        }
                    }
                }
                if (name != null) imported.add(name) else failures.add(fileName)
            }
            val lines = buildList {
                add(
                    String.format(
                        batchImportSummaryFormat, imported.size, failures.size,
                    ),
                )
                imported.take(20).forEach { add(it) }
                failures.take(20).forEach { add(it) }
            }
            dialogText = archiveImportedTitleText to lines.joinToString("\n")
        }
    }

    // 导出整套皮肤包：当前生效家族（双模主题＋绑定图标／布局／
    // 字体）打包后走 FileProvider 分享（与单主题归档同路径）。
    fun shareBundle() {
        val family = packFamilies.firstOrNull { it.familyId == activePackFamily }
        if (family == null) {
            toast(bundleNoFamilyText)
            return
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                SkinBundleInstaller.exportFamily(context, family)
            }
            when (result) {
                is SkinBundleInstaller.ExportResult.Failed -> {
                    DiagLog.w(
                        "skin-bundle", "export_failed",
                        mapOf("reason" to result.reason),
                    )
                    toast(bundleExportFailedText)
                }
                is SkinBundleInstaller.ExportResult.Ok -> {
                    val file = withContext(Dispatchers.IO) {
                        runCatching {
                            val sharedDir = File(context.cacheDir, "shared")
                                .apply { mkdirs() }
                            val base = result.fileName.removeSuffix(".zip")
                            sharedDir.listFiles { f -> f.name.startsWith(base) }
                                ?.forEach { it.delete() }
                            File(sharedDir, "$base-${UUID.randomUUID()}.zip")
                                .apply { writeBytes(result.bytes) }
                        }.getOrNull()
                    }
                    if (file == null) {
                        toast(bundleExportFailedText)
                        return@launch
                    }
                    val uri = FileProvider.getUriForFile(
                        context, "${context.packageName}.fileprovider", file,
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        Intent.createChooser(shareIntent, shareChooserTitleText),
                    )
                }
            }
        }
    }

    // 子页打开时不渲染库页脚手架，返回即回库页。
    BackHandler(enabled = showThemeEditor) { showThemeEditor = false }
    if (showThemeEditor) {
        ThemeEditorPage(onBack = { showThemeEditor = false })
        return
    }
    BackHandler(enabled = showIconEditor) {
        iconEditorVm.discardEditing()
        showIconEditor = false
    }
    if (showIconEditor) {
        IconThemeEditorScreen(
            onBack = { iconEditorVm.discardEditing(); showIconEditor = false },
        )
        return
    }
    // 背景摆放与动态子页（自选背景组唯一入口；摆放/轮播/视频/镜像）。
    BackHandler(enabled = showBackgroundStudio) { showBackgroundStudio = false }
    if (showBackgroundStudio) {
        BackgroundStudioScreen(onBack = { showBackgroundStudio = false })
        return
    }
    // 液态玻璃档位唯一设置在主题页；皮肤页只给导航入口，不复制控件。
    BackHandler(enabled = showGlassTheme) { showGlassTheme = false }
    if (showGlassTheme) {
        HimeThemeScreen(onBack = { showGlassTheme = false })
        return
    }

    BackHandler(enabled = showScanSourceDialog) { showScanSourceDialog = false }
    if (showScanSourceDialog) {
        SettingsPageScaffold(
            title = stringResource(R.string.merged_skin_import),
            onBack = { showScanSourceDialog = false },
        ) {
            // 导入方式三项同组明示：文件（.cskin/ZIP 等）／相机扫码／相册扫码。
            SettingsGroup(title = stringResource(R.string.keyboard_theme_scan_source)) {
                NavRow(
                    title = stringResource(R.string.skin_import_from_file),
                    onClick = { showScanSourceDialog = false; skinImportLauncher.launch(arrayOf("*/*")) },
                )
                ScreenComponent.GroupDivider()
                NavRow(
                    title = stringResource(R.string.keyboard_theme_scan_camera),
                    onClick = { showScanSourceDialog = false; launchQrScan() },
                )
                ScreenComponent.GroupDivider()
                NavRow(
                    title = stringResource(R.string.keyboard_theme_scan_gallery),
                    onClick = { showScanSourceDialog = false; galleryLauncher.launch("image/*") },
                )
            }
        }
        return
    }
    BackHandler(enabled = librarySection != null) { librarySection = null }

    SettingsPageScaffold(
        title = stringResource(when (librarySection) {
            "skins" -> R.string.skin_section
            "backgrounds" -> R.string.user_background_section
            "custom" -> R.string.custom_theme_section
            "icons" -> R.string.icon_theme_section
            "rotation" -> R.string.skin_random_section
            else -> R.string.keyboard_theme
        }),
        onBack = { if (librarySection != null) librarySection = null else onBack() },
        actions = {
            // 顶栏 ⋮ 钮。菜单本体挂在页根 overlay 上（PrismGlassMenu 要铺满
            // 整页；Material DropdownMenu 在独立 Popup 窗口里画，采样不到背板）。
            // 6 项固定顺序（2026-11-18 Jobeen 定）：扫码导入／导入归档
            // ZIP（L1）／分享／导出／导出归档 ZIP（L1）／重置内置。
            // LM 只剩 4 项（归档两项被删），.11 独有保留，不随 LM 删。
            PrismMoreButton(
                contentDescription = stringResource(R.string.more),
                onClick = { showTopMenu = true },
            )
        },
        overlay = {
            PrismGlassMenu(
                expanded = showTopMenu,
                onDismiss = { showTopMenu = false },
                offset = topBarMenuOffset(),
                items = listOf(
                    PrismGlassMenuItem(stringResource(R.string.skin_lib_scan_import)) {
                        showScanSourceDialog = true
                    },
                    PrismGlassMenuItem(stringResource(R.string.merged_skin_import)) {
                        skinImportLauncher.launch(arrayOf("*/*"))
                    },
                    PrismGlassMenuItem(stringResource(R.string.share)) {
                        val code = ThemeCode.encode(currentTheme())
                        qrCodeText = code
                        qrTheme = currentTheme()
                        shareTheme(code, currentTheme())
                    },
                    PrismGlassMenuItem(stringResource(R.string.skin_lib_export_skin)) {
                        val code = ThemeCode.encode(currentTheme())
                        // m-01：先同步验算二维码可生成——失败时 toast，不开对话框。
                        if (ThemeCode.toBitmapOrNull(code) == null) {
                            toast(qrFailedText)
                            return@PrismGlassMenuItem
                        }
                        qrCodeText = code
                        qrTheme = currentTheme()
                        showQrDialog = true
                    },
                    PrismGlassMenuItem(stringResource(R.string.skin_lib_export_archive_zip)) {
                        shareArchive(currentTheme())
                    },
                    PrismGlassMenuItem(stringResource(R.string.skin_bundle_export)) {
                        shareBundle()
                    },
                    PrismGlassMenuItem(stringResource(R.string.skin_batch_delete)) {
                        val deletable = packFamilies.flatMap { family ->
                            listOfNotNull(family.light, family.dark)
                        }.filter { it.skinId.startsWith(UserThemePack.ID_PREFIX) }
                        if (deletable.isEmpty()) {
                            toast(batchDeleteEmptyText)
                        } else {
                            batchDeleteSelected = emptySet()
                            showBatchDeleteDialog = true
                        }
                    },
                    PrismGlassMenuItem(
                        label = stringResource(R.string.skin_lib_reset_builtin),
                        danger = true,
                    ) { showResetConfirm = true },
                ),
            )
            // 风景主题卡内 ⋮：只有一项「导出主题」，同样走同窗口玻璃弹层。
            PrismGlassMenu(
                expanded = sceneryMenuOpen,
                onDismiss = { sceneryMenuOpen = false },
                anchor = sceneryMenuAt,
                anchorTopY = sceneryMenuTop,
                items = listOf(
                    PrismGlassMenuItem(stringResource(R.string.scenery_theme_export)) {
                        sceneryExportAction?.invoke()
                    },
                ),
            )
        },
    ) {
        if (librarySection == null) {
            SettingsGroup(title = stringResource(R.string.icon_theme_active)) {
                Text(
                    text = activeSkin?.name ?: currentTheme().displayName(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                if (activeSkin == null) {
                    SkinMiniPreview(
                        palette = miniPreviewPalette(currentTheme().colors),
                        layoutRows = previewRows,
                    )
                } else {
                    NavRow(
                        title = deactivateImportedText,
                        onClick = { if (deactivateImportedSkin()) toast(importedDeactivatedText) },
                    )
                }
                NavRow(
                    title = stringResource(R.string.skin_edit_current_theme),
                    onClick = {
                        when {
                            isThemeEditorBlockedByPack(activePackFamily) -> toast(packNotEditableText)
                            activeSkin != null -> toast(skinNotEditableText)
                            else -> showThemeEditor = true
                        }
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
            GroupCard {
                NavRow(title = stringResource(R.string.skin_section), onClick = { librarySection = "skins" })
                ScreenComponent.GroupDivider()
                NavRow(title = stringResource(R.string.user_background_section), onClick = { librarySection = "backgrounds" })
                ScreenComponent.GroupDivider()
                NavRow(title = stringResource(R.string.icon_theme_section), onClick = { librarySection = "icons" })
                ScreenComponent.GroupDivider()
                NavRow(title = stringResource(R.string.custom_theme_section), onClick = { librarySection = "custom" })
                ScreenComponent.GroupDivider()
                NavRow(title = stringResource(R.string.skin_random_section), onClick = { librarySection = "rotation" })
            }
            Spacer(Modifier.height(16.dp))
            GroupCard {
                NavRow(title = stringResource(R.string.merged_skin_import), onClick = { showScanSourceDialog = true })
                ScreenComponent.GroupDivider()
                NavRow(title = stringResource(R.string.theme_group_glass), onClick = { showGlassTheme = true })
            }
        }
        // 键盘皮肤页排版（2026-12-12 Jobeen 令重排）：按重要性五组——
        // 颜色模式／皮肤／背景／自定义／随机主题（图标主题在本页图标组）。原内置主题与
        // 内置主题包同为选皮肤，合为一组连续卡片；风景背景与自选背景图
        // 同为背景，合为一组；编辑／新增／删除同为自定义，收一组置后。
        // 颜色模式不套分组卡：分段轨道本身就是框，再套 26dp 圆角玻璃卡
        // 会成双层框（外卡被撑成胶囊、内轨四边大留白，2026-12-12 装机）。
        // 组头与轨道直接排，轨道左右缘与下方分组卡对齐。
        if (librarySection == null || librarySection == "skins") {
        Column(modifier = Modifier.fillMaxWidth()) {
        val colorModeTitle = stringResource(R.string.skin_color_mode_section)
        PrismSectionHeader(
            title = colorModeTitle,
            modifier = Modifier.padding(start = 16.dp).rowAnchor(colorModeTitle),
        )
        // 颜色模式（三段式选择器，移出 ⋮ 菜单；浅色／深色／跟随系统，
        // 顺序 LIGHT／DARK／SYSTEM，2026-11-18 定，不用 entries 顺序）。
        val colorModeOptions = listOf(
            SkinColorMode.LIGHT to stringResource(R.string.color_mode_light),
            SkinColorMode.DARK to stringResource(R.string.color_mode_dark),
            SkinColorMode.SYSTEM to stringResource(R.string.keyboard_theme_follow_system),
        )
        // 三段选择器做成 iOS 分段控件：一条 prismColors.fill 轨道，
        // 选中段是强调色 18% 的圆角块（轨道圆角 14、内距 3、
        // 段圆角 11 与轨道同心、段纵距 9、subheadline）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(prismColors.fill)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            for ((mode, label) in colorModeOptions) {
                val selected = mode == colorMode
                val accent = MaterialTheme.colorScheme.primary
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (selected) accent.copy(alpha = 0.18f) else Color.Transparent)
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = {
                                SkinLibraryPrefs.setColorMode(context, mode)
                                colorMode = mode
                                DiagLog.i(
                                    "library", "color_mode_changed",
                                    mapOf("mode" to mode.stored),
                                )
                            },
                        )
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = prismType.subheadline,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) accent else prismColors.secondaryLabel,
                    )
                }
            }
        }
        }
        }
        if (librarySection == "skins") {
        Spacer(Modifier.height(16.dp))
        // 随包主题包 backgroundImage 全为 null：明示无背景，
        // 不暗示选包带背景图。脚手架已给页边距 16，卡外脚注只叠
        // horizontal 4（同剪贴板页脚注口径），叠 16 会双重留白。
        Text(
            text = stringResource(R.string.skin_pack_no_background_note),
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
        GroupCard {
            // B3：已激活导入皮肤时给出停用入口（清激活态＋属于该皮肤的
            // 当前布局）；无激活皮肤时不占位。切包／风景／内置卡／重置
            // 时同样先停用（见各激活口），导入皮肤与内置侧二选一。
            if (activeSkin != null) {
                val skin = activeSkin!!
                NavRow(
                    title = String.format(importedActiveFormat, skin.name),
                    subtitle = deactivateImportedText,
                    onClick = {
                        if (deactivateImportedSkin()) toast(importedDeactivatedText)
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val defaultTheme = KeyboardTheme.byId(
                    when (colorMode) {
                        SkinColorMode.DARK -> KeyboardTheme.DARK_DEFAULT_ID
                        SkinColorMode.LIGHT -> KeyboardTheme.LIGHT_DEFAULT_ID
                        SkinColorMode.SYSTEM -> if (systemDark) {
                            KeyboardTheme.DARK_DEFAULT_ID
                        } else {
                            KeyboardTheme.LIGHT_DEFAULT_ID
                        }
                    },
                )
                BuiltinThemeCard(
                    theme = defaultTheme,
                    label = stringResource(R.string.builtin_theme_default),
                    isActive = activePackFamily == null && effectiveThemeId in setOf(
                        KeyboardTheme.DARK_DEFAULT_ID,
                        KeyboardTheme.LIGHT_DEFAULT_ID,
                    ),
                    enabled = true,
                    onClick = { activateDefaultTheme() },
                    layoutRows = previewRows,
                    modifier = Modifier.weight(1f),
                )
                val monetTheme = KeyboardTheme.byId(MonetPalette.ID)
                BuiltinThemeCard(
                    theme = monetTheme,
                    isActive = activePackFamily == null && effectiveThemeId == MonetPalette.ID,
                    enabled = true,
                    onClick = { activateMonetTheme(monetTheme) },
                    layoutRows = previewRows,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
                if (packsLoading) {
                    Text(
                        text = stringResource(R.string.layout_editor_loading),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else if (packFamilies.isEmpty() && packFailures.isEmpty()) {
                    Text(
                        text = stringResource(R.string.theme_pack_empty),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                if (packFailures.isNotEmpty()) {
                    Text(
                        text = String.format(
                            stringResource(R.string.theme_pack_failed),
                            packFailures.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = String.format(
                            stringResource(R.string.theme_pack_failed_names),
                            packFailures.joinToString(", ") {
                                it.displayName ?: it.assetPath.substringAfterLast('/')
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (row in packFamilies.chunked(2)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            for (family in row) {
                                BuiltinThemeCard(
                                    theme = family.packFor(effectiveDark).toKeyboardTheme(),
                                    label = family.displayName,
                                    subtitle = if (family.hasBothVariants) null
                                    else stringResource(R.string.theme_pack_single_variant),
                                    isActive = activePackFamily == family.familyId,
                                    enabled = true,
                                    onClick = { activatePackFamily(family) },
                                    layoutRows = previewRows,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (row.size == 1) {
                                Box(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
        }
        }
        if (librarySection == "backgrounds") {
        GroupCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (row in KeyboardThemePresets.SceneryThemes.chunked(2)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (theme in row) {
                            val backgroundId = theme.id.removePrefix("scenery_")
                            val missing = backgroundId in sceneryMissing
                            BuiltinThemeCard(
                                theme = theme,
                                label = theme.displayName(),
                                subtitle = if (missing) {
                                    stringResource(R.string.scenery_theme_missing)
                                } else {
                                    null
                                },
                                isActive = activePackFamily == null && effectiveThemeId == theme.id,
                                enabled = !missing,
                                onClick = { activateSceneryTheme(theme) },
                                layoutRows = previewRows,
                                backgroundAsset = SceneryBackgrounds.byId(backgroundId)?.assetPath,
                                onExportClick = {
                                    qrCodeText = ThemeCode.encode(theme)
                                    qrTheme = theme
                                    showQrDialog = true
                                },
                                onMenuAnchor = { at, top ->
                                    sceneryMenuAt = at
                                    sceneryMenuTop = top
                                    sceneryExportAction = {
                                        qrCodeText = ThemeCode.encode(theme)
                                        qrTheme = theme
                                        showQrDialog = true
                                    }
                                    sceneryMenuOpen = true
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (row.size == 1) {
                            Box(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            UserBackgroundRows(onOpenStudio = { showBackgroundStudio = true })
        }
        }
        // M-I14：自定义主题删除列表（用户包 + 旧槽自定义主题）：各行带
        // 删除按钮，点按弹确认；两表都空时只剩编辑／新增两行。
        val userPacks = remember(packFamilies) {
            packFamilies.flatMap { listOfNotNull(it.light, it.dark) }
                .filter { it.skinId.startsWith(UserThemePack.ID_PREFIX) }
                .distinctBy { it.skinId }
        }
        // M-I3：损坏的用户包（失败项带登记名；内置包失败无 displayName）。
        val corruptUserPacks = remember(packFailures) {
            packFailures.filter { it.displayName != null }
        }
        if (librarySection == "custom") {
        GroupCard {
            // 编辑入口：组内行，副标题为当前生效主题名；点行进应用内
            // 主题样式编辑子页（不再各立 Activity）。
            // M-A4：包家族激活时编辑器只能改内置槽位主题（ThemeEditorPage
            // 只读 effectiveBuiltinThemeId），直接进编辑器会把补丁写进
            // 内置主题覆盖层、键盘却毫无变化——入口处拦截并提示。
            NavRow(
                title = stringResource(R.string.skin_edit_current_theme),
                subtitle = currentTheme().displayName(),
                onClick = {
                    if (isThemeEditorBlockedByPack(activePackFamily)) {
                        toast(packNotEditableText)
                    } else if (activeSkin != null) {
                        // 导入皮肤激活时编辑对象（内置主题）不是生效皮肤，
                        // 改了也不会上键盘——与包家族同口径拦截，不静默改错。
                        toast(skinNotEditableText)
                    } else {
                        showThemeEditor = true
                    }
                },
            )
            // C5 新增主题：以当前生效主题配色新建空白主题，落盘后进下方
            // 主题包清单（新建主题即完成，不开编辑器；编辑器页等新设置页）。
            NavRow(
                title = stringResource(R.string.theme_add_new),
                onClick = {
                    // 点按时取当前生效主题配色与深浅（回调在主线程跑）。
                    val baseScheme = currentTheme().colors
                    val dark = effectiveDark
                    scope.launch {
                        val pack = withContext(Dispatchers.IO) {
                            UserThemePack.create(App.skinLibraryDir, baseScheme, dark)
                        }
                        if (pack != null) {
                            ThemePackStore.addUserPack(pack)
                            packFamilies = ThemePackStore.families()
                            toast(addThemeDoneText)
                        } else {
                            toast(addThemeFailedText)
                        }
                    }
                },
            )
            if (userPacks.isNotEmpty() || customThemes.isNotEmpty() || corruptUserPacks.isNotEmpty()) {
                // 每行之间补发丝分隔线（此前 4dp 紧贴无分隔，整列看起来像
                // 一团文字＋右侧一列红色「删除」）。
                val totalRows = userPacks.size + customThemes.size + corruptUserPacks.size
                var rowIndex = 0
                Column {
                    for (pack in userPacks) {
                        CustomThemeDeleteRow(
                            title = pack.name,
                            onDeleteClick = { pendingDeleteUserPack = pack },
                        )
                        rowIndex++
                        if (rowIndex < totalRows) ScreenComponent.GroupDivider()
                    }
                    for (theme in customThemes) {
                        CustomThemeDeleteRow(
                            title = theme.displayName(),
                            onDeleteClick = { pendingDeleteCustomTheme = theme },
                        )
                        rowIndex++
                        if (rowIndex < totalRows) ScreenComponent.GroupDivider()
                    }
                    // M-I3：损坏的用户包灰显一行（名取登记名，副标题“已损坏”），
                    // 可删；不进主题包清单、不谎报为可用主题。
                    for (failure in corruptUserPacks) {
                        CustomThemeDeleteRow(
                            title = failure.displayName ?: failure.skinId,
                            subtitle = stringResource(R.string.custom_theme_corrupt),
                            greyed = true,
                            onDeleteClick = { pendingDeleteCorruptPack = failure },
                        )
                        rowIndex++
                        if (rowIndex < totalRows) ScreenComponent.GroupDivider()
                    }
                }
            }
        }
        }
        // 图标主题组（皮肤页唯一入口；工具栏页旧入口已撤）。
        if (librarySection == "icons") {
        IconThemeSection(onOpenEditor = { showIconEditor = true })
        }
        // E 组：随机生成／随机选／亮暗轮换池／Monet 映射（单入口组）。
        if (librarySection == "rotation") {
        SkinRandomRotationSection(
            families = packFamilies,
            currentFamilyId = activePackFamily,
            effectiveDark = effectiveDark,
            onGenerateRandom = { generateRandomTheme() },
            onActivateFamily = { family -> activatePackFamily(family) },
        )
        }
    }

    // ---- 对话框组（原库页 1158-1172） ----
    // 切换成功反馈已改 Toast，全屏对勾 Dialog 删除。
    dialogText?.let { (title, body) ->
        SettingsDialog(
            onDismissRequest = { dialogText = null },
            title = title,
            body = { Text(body) },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { dialogText = null },
                ),
            ),
        )
    }
    // 主题二维码对话框（简意 :561-595 原样，框体用本页 SettingsDialog：
    // 副标题＋主题名＋二维码图；操作：分享／复制主题码／关闭）。
    if (showQrDialog && qrBitmap != null) {
        SettingsDialog(
            onDismissRequest = { showQrDialog = false },
            title = stringResource(R.string.keyboard_theme_share_title),
            body = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.keyboard_theme_share_subtitle),
                        style = prismType.footnote,
                        color = prismColors.secondaryLabel,
                    )
                    // M-I6：QR 码只含颜色体（CompactTheme），按键音／绑定／
                    // 背景图资产不随码分享——分享前明确标注，不谎报全量。
                    Text(
                        text = stringResource(R.string.theme_qr_colors_only),
                        style = prismType.footnote,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = (qrTheme ?: currentTheme()).displayName(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Image(
                        bitmap = qrBitmap!!.asImageBitmap(),
                        contentDescription = stringResource(R.string.keyboard_theme_share_title),
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    )
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.share),
                    onClick = { qrCodeText?.let { code -> shareTheme(code, qrTheme ?: currentTheme()) } },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.keyboard_theme_copy_code),
                    onClick = { copyThemeCode() },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.close),
                    onClick = { showQrDialog = false },
                ),
            ),
        )
    }
    // 重置内置确认框：标题／说明／确认字；确认后切回内置默认主题
    // （见 resetToDefault），颜色模式不动；DiagLog 记 builtin_reset
    // 事件，键为 previousThemeId。
    if (showResetConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showResetConfirm = false },
            title = stringResource(R.string.skin_lib_reset_builtin_title),
            text = stringResource(R.string.skin_lib_reset_builtin_message),
            confirmText = stringResource(R.string.skin_lib_reset_confirm),
            onConfirm = {
                showResetConfirm = false
                resetToDefault()
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
    // M-I14：自定义主题删除确认（用户包 / 旧槽主题各一）。
    pendingDeleteUserPack?.let { pack ->
        SettingsConfirmDialog(
            onDismissRequest = { pendingDeleteUserPack = null },
            title = stringResource(R.string.icon_theme_delete),
            text = String.format(
                stringResource(R.string.custom_theme_delete_confirm),
                pack.name,
            ),
            confirmText = stringResource(R.string.icon_theme_delete),
            onConfirm = {
                pendingDeleteUserPack = null
                deleteUserPack(pack)
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
    pendingDeleteCustomTheme?.let { theme ->
        SettingsConfirmDialog(
            onDismissRequest = { pendingDeleteCustomTheme = null },
            title = stringResource(R.string.icon_theme_delete),
            text = String.format(
                stringResource(R.string.custom_theme_delete_confirm),
                theme.displayName(),
            ),
            confirmText = stringResource(R.string.icon_theme_delete),
            onConfirm = {
                pendingDeleteCustomTheme = null
                deleteCustomTheme(theme)
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
    // M-I3：损坏的用户包删除确认。
    pendingDeleteCorruptPack?.let { failure ->
        SettingsConfirmDialog(
            onDismissRequest = { pendingDeleteCorruptPack = null },
            title = stringResource(R.string.icon_theme_delete),
            text = String.format(
                stringResource(R.string.custom_theme_delete_confirm),
                failure.displayName ?: failure.skinId,
            ),
            confirmText = stringResource(R.string.icon_theme_delete),
            onConfirm = {
                pendingDeleteCorruptPack = null
                deleteCorruptUserPack(failure)
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
    // 批量删除：用户主题包多选（浅／深标注）＋全选，二次确认后
    // 逐套删除并汇总部分失败（生效家族被删先清家族切回内置）。
    if (showBatchDeleteDialog) {
        val deletable = packFamilies.flatMap { family ->
            listOfNotNull(family.light, family.dark)
        }.filter { it.skinId.startsWith(UserThemePack.ID_PREFIX) }
        SettingsDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            title = stringResource(R.string.skin_batch_delete),
            body = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PrismTextButton(
                        text = stringResource(
                            if (batchDeleteSelected.size == deletable.size) {
                                R.string.skin_batch_clear_selection
                            } else {
                                R.string.skin_batch_select_all
                            },
                        ),
                        onClick = {
                            batchDeleteSelected =
                                if (batchDeleteSelected.size == deletable.size) {
                                    emptySet()
                                } else {
                                    deletable.map { it.skinId }.toSet()
                                }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    for (pack in deletable) {
                        val modeText = stringResource(
                            if (pack.isDark) {
                                R.string.skin_batch_dark
                            } else {
                                R.string.skin_batch_light
                            },
                        )
                        val mark = if (pack.skinId in batchDeleteSelected) {
                            "✓ "
                        } else {
                            ""
                        }
                        PrismTextButton(
                            text = mark + pack.name + "（" + modeText + "）",
                            onClick = {
                                batchDeleteSelected =
                                    if (pack.skinId in batchDeleteSelected) {
                                        batchDeleteSelected - pack.skinId
                                    } else {
                                        batchDeleteSelected + pack.skinId
                                    }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { showBatchDeleteDialog = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.skin_batch_delete_next),
                    enabled = batchDeleteSelected.isNotEmpty(),
                    onClick = {
                        showBatchDeleteDialog = false
                        showBatchDeleteConfirm = true
                    },
                ),
            ),
        )
    }
    if (showBatchDeleteConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = stringResource(R.string.skin_batch_delete_confirm_title),
            text = String.format(
                stringResource(R.string.skin_batch_delete_confirm_message),
                batchDeleteSelected.size,
            ),
            confirmText = stringResource(R.string.icon_theme_delete),
            onConfirm = {
                showBatchDeleteConfirm = false
                val targets = packFamilies.flatMap { family ->
                    listOfNotNull(family.light, family.dark)
                }.filter { it.skinId in batchDeleteSelected }
                if (targets.any { familyIdFor(it.name) == activePackFamily }) {
                    clearPackFamily()
                }
                scope.launch {
                    val (deleted, failed) = withContext(Dispatchers.IO) {
                        SkinBundleInstaller.batchDeleteUserPacks(targets)
                    }
                    packFamilies = ThemePackStore.families()
                    batchDeleteSelected = emptySet()
                    dialogText = batchDeleteTitleText to String.format(
                        batchDeleteResultFormat, deleted.size, failed.size,
                    )
                }
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
    // 库页扫码旧主题满槽时的选槽对话框（原库页 1470-1530）：选一现有
    // 自定义主题槽位覆盖；自定义主题最多 2 个，满槽时此列表非空。
    if (showLegacyOverwriteDialog && pendingLegacyImport != null) {
        val pending = pendingLegacyImport!!
        val legacyImportedTitle = stringResource(R.string.skin_lib_legacy_imported_title)
        val legacyOverwrittenFormat = stringResource(R.string.skin_lib_legacy_overwritten)
        val existing = KeyboardThemePresets.customThemes
        SettingsDialog(
            onDismissRequest = {
                showLegacyOverwriteDialog = false
                pendingLegacyImport = null
                pendingArchiveBackground = null
                pendingArchiveBackgroundMissing = false
            },
            title = stringResource(R.string.skin_lib_custom_theme_full),
            body = {
                if (existing.isEmpty()) {
                    Text(stringResource(R.string.skin_lib_no_theme_to_overwrite))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.skin_lib_choose_theme_to_overwrite))
                        for ((index, theme) in existing.withIndex()) {
                            PrismTextButton(
                                text = theme.displayName(),
                                onClick = {
                                    // B3：选槽覆盖后应用也是内置侧激活，先停用导入皮肤并清生效包家族，
                                    // 停用失败时不覆盖、不应用（对话框保持打开，可重试）。
                                    if (!deactivateImportedSkin()) return@PrismTextButton
                                    clearPackFamily()
                                    showLegacyOverwriteDialog = false
                                    pendingLegacyImport = null
                                    // 安全：选槽确认后才恢复随包背景。
                                    val bg = pendingArchiveBackground
                                    pendingArchiveBackground = null
                                    if (bg != null && !restoreArchiveBackground(bg)) {
                                        pendingArchiveBackgroundMissing = true
                                    }
                                    ThemeStore.overwrite(index, pending)
                                    val activation = ThemeImport.apply(context, pending)
                                    themeId = activation.themeId
                                    themeLightId = activation.lightThemeId
                                    themeDarkId = activation.darkThemeId
                                    // M-I14：旧槽自定义主题列表态随选槽覆盖刷新。
                                    customThemes = KeyboardThemePresets.customThemes
                                    val body = String.format(
                                        legacyOverwrittenFormat,
                                        theme.displayName(), pending.displayName(),
                                    ) + if (pendingArchiveBackgroundMissing) {
                                        "\n$archiveBackgroundMissingText"
                                    } else {
                                        ""
                                    }
                                    pendingArchiveBackgroundMissing = false
                                    dialogText = legacyImportedTitle to body
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = {
                        showLegacyOverwriteDialog = false
                        pendingLegacyImport = null
                        pendingArchiveBackground = null
                        pendingArchiveBackgroundMissing = false
                    },
                ),
            ),
        )
    }
}

@Composable
private fun CustomThemeDeleteRow(
    title: String,
    subtitle: String? = null,
    greyed: Boolean = false,
    onDeleteClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = prismType.callout,
                fontWeight = FontWeight.Bold,
                color = if (greyed) prismColors.secondaryLabel
                else prismColors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = prismType.footnote,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PrismTextButton(
            text = stringResource(R.string.icon_theme_delete),
            onClick = onDeleteClick,
            contentColor = MaterialTheme.colorScheme.error,
        )
    }
}

/**
 * 内置主题卡（原库页 1739-1801，逐字取回）：与皮肤卡同形（主题跟随卡＋
 * 迷你预览＋名称，选中态绿框＋对勾——用户 21:18 纠正，不用蓝框），无 ⋮
 * 菜单、无副标题；点按即切。预览用通用示意行只呈现配色（内置主题不
 * 绑定布局）；与同名皮肤卡的区别仅在于有无 ⋮ 菜单。
 */
@Composable
private fun BuiltinThemeCard(
    theme: KeyboardTheme,
    isActive: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    /** 卡片副标题（风景背景卡写覆盖范围／素材缺失；单变体家族写“仅一侧”）。 */
    subtitle: String? = null,
    /** 布局感知预览行（null = 通用示意行；调用方按当前布局传入真实行键结构）。 */
    layoutRows: List<List<MiniPreviewKey>>? = null,
    /** 风景背景资产路径（非空时在预览右下叠背景缩略图）。 */
    backgroundAsset: String? = null,
    /** 卡片 ⋮ 菜单动作（非空时渲染 ⋮ 按钮；风景卡为“导出主题”）。 */
    onExportClick: (() -> Unit)? = null,
    /**
     * ⋮ 被点按时上报锚点（右缘 x、下沿 y、上沿 y，单位 dp），由页面根的
     * `PrismGlassMenu` 渲染菜单。
     */
    onMenuAnchor: ((DpOffset, Dp) -> Unit)? = null,
) {
    val borderColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val density = LocalDensity.current
    val menuAnchorCoords = remember { mutableStateOf<Pair<DpOffset, Dp>?>(null) }
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(LocalMonetCardColor.current)
            .border(
                width = if (isActive) 2.dp else 1.dp,
                color = borderColor,
                shape = MaterialTheme.shapes.large,
            )
            .selectable(
                selected = isActive,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box {
                SkinMiniPreview(
                    palette = miniPreviewPalette(theme.colors),
                    layoutRows = layoutRows ?: genericPreviewRows(),
                )
                if (isActive) {
                    ScreenComponent.SelectedCheckBadge(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp),
                    )
                }
                if (backgroundAsset != null) {
                    SceneryThumbnail(
                        assetPath = backgroundAsset,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp),
                    )
                }
                if (onExportClick != null) {
                    val menuLabel = stringResource(R.string.more)
                    // ⋮ 2026-12-11：Material `IconButton` → 自绘 48dp 命中区。
                    // 视觉仍是 28dp 圆底。
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(48.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = {
                                    onMenuAnchor?.let { report ->
                                        menuAnchorCoords.value?.let { (at, top) ->
                                            report(at, top)
                                        }
                                    }
                                },
                            )
                            .semantics { contentDescription = menuLabel }
                            .onGloballyPositioned { c ->
                                val pos = c.positionInRoot()
                                menuAnchorCoords.value = with(density) {
                                    DpOffset(
                                        (pos.x + c.size.width).toDp(),
                                        (pos.y + c.size.height).toDp(),
                                    ) to pos.y.toDp()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    prismColors.inset.copy(alpha = 0.9f),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            PrismMoreDots(
                                tint = prismColors.label,
                            )
                        }
                    }
                }
            }
            Text(
                label ?: theme.displayName(),
                fontWeight = FontWeight.Medium,
                style = prismType.subheadline,
                color = prismColors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/**
 * 风景背景缩略图（小图采样解码，长边 ≤256；失败时不画，不崩）。
 * SkinMiniPreview 刻意不画背景图（快照只记引用）；此处叠加的是卡片
 * 角落的小缩略图，非全幅背景解码，不碰“当前皮肤 1 份位图”上限。
 * 位图绝不 recycle：交给 Compose Image 绘制后，帧在途时仍可能被
 * 引用，回收即触发 `Canvas: trying to use a recycled bitmap` 闪退
 * （v0.0.1.2 真机）；与 SkinImageStore 的 S10 结论同口径，缩略图
 * 长边 ≤256，靠 GC 回收。
 */
@Composable
private fun SceneryThumbnail(assetPath: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, assetPath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, bounds) }
                val options = BitmapFactory.Options().apply {
                    inSampleSize = qrDecodeSampleSize(bounds.outWidth, bounds.outHeight, 256)
                }
                context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, options) }
            }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(width = 64.dp, height = 40.dp)
                .clip(MaterialTheme.shapes.small)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant,
                    MaterialTheme.shapes.small,
                ),
        )
    }
}

/**
 * 相册图采样倍率（纯函数）：取最小的 2 的幂，使长边 ≤ maxDimension。
 * 12MP 照片（4032×3024）→ 2 倍采样（2016×1512），位图约 12MB。
 */
/**
 * M-A4 编辑器入口守卫：包家族激活时编辑器不可用——编辑器页
 * （ThemeEditorPage）只读内置槽位主题 id，包主题无编辑对象。
 * 包主题编辑能力待后续立项（须先解决包主题快照基线），本次只拦截，
 * 不静默改错主题。
 */
fun isThemeEditorBlockedByPack(activePackFamily: String?): Boolean =
    activePackFamily != null

internal fun qrDecodeSampleSize(width: Int, height: Int, maxDimension: Int = 2048): Int {
    var sampleSize = 1
    while (maxOf(width, height) / sampleSize > maxDimension) sampleSize *= 2
    return sampleSize
}

/**
 * C3 用户自选背景图组（自包含）：系统图库选图 → 落盘（UserBackgroundStore）
 * → 键盘背景即时换图；清除回落主题图。不碰风景包、不新开设置页。
 * 已有 galleryLauncher 是扫码专用（选图后解图中二维码），不复用。
 */
@Composable
private fun UserBackgroundRows(onOpenStudio: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var overrideAsset by remember { mutableStateOf(UserBackgroundStore.getOverrideAssetId(context)) }
    var saving by remember { mutableStateOf(false) }
    // 回调里调 stringResource 会被 lint 拦，组合期取全。
    val savedText = stringResource(R.string.user_background_saved)
    // F-22：失败 Toast 按原因分流（超限／格式／IO 三档）。
    val saveFailedOverLimitText =
        stringResource(R.string.user_background_save_failed_over_limit)
    val saveFailedFormatText =
        stringResource(R.string.user_background_save_failed_format)
    val saveFailedIoText = stringResource(R.string.user_background_save_failed_io)
    val gifFirstFrameText = stringResource(R.string.user_background_gif_first_frame)
    val clearedText = stringResource(R.string.user_background_cleared)
    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null || saving) return@rememberLauncherForActivityResult
        saving = true
        scope.launch {
            // 只读上限＋1 字节：超限即拒，不把整张大图读进内存
            // （选图 URI 可能是上 GB 的原图，整读会 OOM）。
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val cap = SkinImageStoreLogic.MAX_IMPORT_IMAGE_BYTES.toInt() + 1
                        val buf = ByteArray(cap)
                        var total = 0
                        while (total < cap) {
                            val n = input.read(buf, total, cap - total)
                            if (n <= 0) break
                            total += n
                        }
                        buf.copyOf(total)
                    }
                }.getOrNull()
            }
            // F-22：按原因码分流提示；GIF 成功时追加“仅显示首帧”提示
            //（BitmapFactory 解 GIF 只取首帧，平台行为，未真机验证）。
            val result = bytes?.let {
                withContext(Dispatchers.IO) { UserBackgroundStore.saveWithReason(context, it) }
            }
            saving = false
            when (result) {
                is UserBackgroundStore.SaveResult.Ok -> {
                    // 背景来源互斥：选图片即清视频背景。
                    withContext(Dispatchers.IO) {
                        BackgroundStudioStore.clearVideo(context)
                    }
                    overrideAsset = result.assetId
                    Toast.makeText(context, savedText, Toast.LENGTH_SHORT).show()
                    if (bytes != null &&
                        UserBackgroundStoreLogic.detectExtension(bytes) == "gif"
                    ) {
                        Toast.makeText(context, gifFirstFrameText, Toast.LENGTH_LONG).show()
                    }
                }
                is UserBackgroundStore.SaveResult.Failed -> {
                    val text = when (result.reason) {
                        UserBackgroundStore.SaveFailure.OVER_LIMIT -> saveFailedOverLimitText
                        UserBackgroundStore.SaveFailure.UNSUPPORTED_FORMAT -> saveFailedFormatText
                        UserBackgroundStore.SaveFailure.IO_ERROR -> saveFailedIoText
                    }
                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                }
                null -> {
                    Toast.makeText(context, saveFailedIoText, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    Column {
        overrideAsset?.let { assetId ->
            UserBackgroundThumbnail(assetId)
        }
        NavRow(
            title = stringResource(R.string.user_background_pick),
            subtitle = if (overrideAsset != null) {
                stringResource(R.string.user_background_set)
            } else {
                stringResource(R.string.user_background_unset)
            },
            onClick = { pickLauncher.launch("image/*") },
            enabled = !saving,
        )
        if (overrideAsset != null) {
            NavRow(
                title = stringResource(R.string.user_background_clear),
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { UserBackgroundStore.clear(context) }
                        overrideAsset = null
                        Toast.makeText(context, clearedText, Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
        NavRow(
            title = stringResource(R.string.bg_studio_entry),
            subtitle = stringResource(R.string.bg_studio_entry_sub),
            onClick = onOpenStudio,
        )
    }
}

/** 用户背景缩略图（SceneryThumbnail 同式：bounds 取尺寸＋采样解码，长边 ≤256）。 */
@Composable
private fun UserBackgroundThumbnail(assetId: String) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, assetId) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = UserBackgroundStore.fileFor(context, assetId) ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = qrDecodeSampleSize(bounds.outWidth, bounds.outHeight, 256)
                }
                BitmapFactory.decodeFile(file.absolutePath, options)
            }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 64.dp, height = 40.dp)
                .clip(MaterialTheme.shapes.small)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant,
                    MaterialTheme.shapes.small,
                ),
        )
    }
}

// 从图库图片解码二维码文本（简意 decodeQrFromImage 原样，改采样解码：
// 先读尺寸再按 qrDecodeSampleSize 降采样；调用方须在后台线程调用）。
private fun decodeQrFromImage(context: Context, uri: Uri): String? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    }.getOrNull()
    val width = bounds.outWidth
    val height = bounds.outHeight
    if (width <= 0 || height <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = qrDecodeSampleSize(width, height)
    }
    val bitmap = runCatching {
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull() ?: return null
    try {
        val bitmapWidth = bitmap.width
        val bitmapHeight = bitmap.height
        if (bitmapWidth <= 0 || bitmapHeight <= 0) return null
        val pixels = IntArray(bitmapWidth * bitmapHeight)
        bitmap.getPixels(pixels, 0, bitmapWidth, 0, 0, bitmapWidth, bitmapHeight)
        val binaryBitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bitmapWidth, bitmapHeight, pixels)))
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        )
        return runCatching {
            MultiFormatReader().apply { setHints(hints) }.decode(binaryBitmap).text
        }.getOrNull()
    } finally {
        bitmap.recycle()
    }
}
