// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.image.SceneryBackgrounds
import com.jobeen.hime.skin.image.SkinImageStoreLogic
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
import com.jobeen.hime.skin.pack.IconThemePack
import com.jobeen.hime.skin.pack.RandomTheme
import com.jobeen.hime.skin.pack.ThemePack
import com.jobeen.hime.skin.pack.ThemePackFamily
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.skin.pack.UserThemePack
import com.jobeen.hime.skin.pack.familyIdFor
import com.jobeen.hime.skin.pack.generateRandomThemePack
import com.jobeen.hime.skin.pack.scoreThemePack
import com.jobeen.hime.skin.pack.toKeyboardTheme
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import com.jobeen.hime.ui.theme.prism.topBarMenuOffset
import com.jobeen.hime.ui.theme.LauncherIcon
import com.jobeen.hime.ui.theme.rememberLauncherIconPainter
import com.jobeen.hime.ui.theme.LocalMonetCardColor
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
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
    // 内置主题卡选中态（原库页 305-315：偏好在本地镜像，点卡/扫码导入
    // 旧主题时同步更新；深浅不由卡片决定，一律走颜色模式三项）。
    var colorMode by remember { mutableStateOf(SkinLibraryPrefs.getColorMode(context)) }
    // 顶栏 ⋮ 菜单展开态（原库页 :296）。
    var showTopMenu by remember { mutableStateOf(false) }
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
    // 第七遍 G3-P3-2：图标主题编辑页与库页共用同一个 Activity 级
    // IconThemeEditorViewModel；退出编辑页时清未保存草稿。
    val iconEditorVm = remember(activity) {
        activity?.let { ViewModelProvider(it)[IconThemeEditorViewModel::class.java] }
            ?: IconThemeEditorViewModel()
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
    // M-I9：随机前单槽备份（落盘；无备份时恢复行置灰）。
    var randomBackup by remember { mutableStateOf(ThemeStore.loadRandomBackup(App.themesDir)) }
    var pendingDeleteCorruptPack by remember { mutableStateOf<ThemePackStore.PackFailure?>(null) }
    var pendingDeleteCustomTheme by remember { mutableStateOf<KeyboardTheme?>(null) }
    // m-02：主题包／图标主题加载态——异步加载完成前两组不直接隐藏
    // （旧口径无加载标志，空列表时整组消失，用户以为页坏了）。
    var packsLoading by remember {
        mutableStateOf(!ThemePackStore.isLoaded() || !ThemePackStore.isIconLoaded())
    }
    // M-A7/M-I9：协程作用域须在本地函数（activateRandomTheme／删除入口）
    // 声明之前，局部函数体只认声明点之前的 val。
    val scope = rememberCoroutineScope()
    var activePackFamily by remember { mutableStateOf(SkinLibraryPrefs.getActivePackFamily(context)) }
    // B3：当前激活的导入皮肤（null = 未激活；停用入口与各切内置口共用此态）。
    var activeSkin by remember { mutableStateOf(MergeWiring.activeSkin()) }
    var iconThemes by remember { mutableStateOf<List<IconThemePack>>(emptyList()) }
    var iconFailures by remember { mutableStateOf(ThemePackStore.iconFailures()) }
    var activeIconTheme by remember { mutableStateOf(SkinLibraryPrefs.getActiveIconTheme(context)) }
    // G07 风景背景：素材缺失的背景 id（运行时逐张核对资产，缺失卡片置灰）。
    var sceneryMissing by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 二维码对话框的主题（空＝当前生效主题，风景导出时置为被导出的主题）。
    var qrTheme by dialogVm.qrThemeState
    // 应用内子页：图标主题编辑与主题样式编辑收进皮肤库页内，不再各立 Activity。
    var showIconEditor by rememberSaveable { mutableStateOf(false) }
    var showThemeEditor by rememberSaveable { mutableStateOf(false) }
    // 布局感知预览行：初值通用示意行；解析出当前布局后换真实行键结构。
    var previewRows by remember { mutableStateOf(genericPreviewRows()) }
    LaunchedEffect(Unit) {
        val report = withContext(Dispatchers.IO) { ThemePackStore.load(context) }
        packFamilies = report.families
        packFailures = report.failures
        val icons = withContext(Dispatchers.IO) { ThemePackStore.loadIconThemes(context) }
        iconThemes = icons.iconThemes
        iconFailures = icons.failures
        // m-02：两路加载完成，加载态收起（失败也收起——失败数如实展示，不留加载中）。
        packsLoading = false
        // P1-2 升级对齐：旧版点行只写了包 id，未建编辑器侧主题；若
        // 编辑器侧活动名与已选包名不一致，该选择从未真正应用，清掉
        // 皮肤页的包 id，避免行上挂着未生效的选中态。
        val selectedPack =
            icons.iconThemes.firstOrNull { it.iconThemeId == activeIconTheme }
        if (activeIconTheme != null &&
            selectedPack?.name != IconThemeStore.getActiveName(context)
        ) {
            SkinLibraryPrefs.setActiveIconTheme(context, null)
            activeIconTheme = null
        }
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
    // M-A7：随机主题落盘失败提示（追加路径写盘失败时用）。
    val randomApplyFailedText = stringResource(R.string.random_theme_apply_failed)
    // M-I9：随机主题恢复成功提示。
    val randomRestoredText = stringResource(R.string.random_theme_restored)
    // M-I14：自定义主题删除成功提示。
    val customThemeDeletedText = stringResource(R.string.custom_theme_deleted)
    // G3-N-P2-2：图标主题应用失败提示进 strings.xml（组合期取全）。
    val iconThemeApplyFailedText = stringResource(R.string.icon_theme_apply_failed)
    val resetDoneText = stringResource(R.string.skin_lib_reset_done)
    // C5 新增主题：创建成功／失败提示进 strings.xml（组合期取全）。
    val addThemeDoneText = stringResource(R.string.theme_add_new_done)
    val addThemeFailedText = stringResource(R.string.theme_add_new_failed)
    // M-A4：包家族激活时编辑器只能改内置槽位主题，拦截提示进 strings.xml。
    val packNotEditableText = stringResource(R.string.theme_editor_pack_not_editable)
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
    // 归档导入满槽选槽时，丢图提示随选槽成功弹窗一起给（不静默）。
    var pendingArchiveBackgroundMissing by rememberSaveable { mutableStateOf(false) }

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
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            colorMode, theme.id, themeLightId, themeDarkId,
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
        // m-11：风景激活口进诊断日志（只记主题 id 元数据）。
        DiagLog.i("library", "scenery_apply", mapOf("id" to theme.id))
        toast(String.format(skinSwitchedFormat, theme.displayName()))
    }
    // C4 随机主题激活（M-A7 收敛后）：生成包经 UserThemePack.savePack
    // 落盘（追加路径，不再进 ThemeStore 固定槽；每次生成追加一新包，
    // id 由内容派生）+ addUserPack 进清单，再按包家族激活。
    // B3：同样先停用导入皮肤并清生效包家族，不留双生效。
    // M-I9：应用前备份当前配色到单槽（落盘 random-backup.json；
    // 下次随机覆盖，不进历史栈）。
    fun activateRandomTheme(pack: ThemePack) {
        val backup = ThemeStore.RandomBackup(
            theme = com.jobeen.hime.data.theme.ReadableTheme.from(currentTheme()),
            skinId = MergeWiring.activeSkin()?.id,
            packFamilyId = activePackFamily,
        )
        if (!deactivateImportedSkin()) return
        clearPackFamily()
        scope.launch {
            val backedUp = withContext(Dispatchers.IO) {
                ThemeStore.saveRandomBackup(App.themesDir, backup)
            }
            if (backedUp) {
                randomBackup = backup
            } else {
                // 备份落盘失败不拦应用；本次随机无撤销，诊断日志留痕。
                DiagLog.w("theme-pack", "random_backup_failed", mapOf("pack" to pack.skinId))
            }
            val saved = withContext(Dispatchers.IO) {
                UserThemePack.savePack(App.skinLibraryDir, pack)
            }
            if (!saved) {
                // m-11：随机激活失败口进诊断日志（只记包 id 与原因元数据）。
                DiagLog.w(
                    "library", "random_apply_failed",
                    mapOf("id" to pack.skinId, "reason" to "save_failed"),
                )
                toast(randomApplyFailedText)
                return@launch
            }
            ThemePackStore.addUserPack(pack)
            packFamilies = ThemePackStore.families()
            val family = packFamilies.firstOrNull {
                it.familyId == familyIdFor(pack.name)
            }
            if (family != null) {
                // m-11：随机激活口进诊断日志（只记包 id 元数据）。
                DiagLog.i("library", "random_apply", mapOf("id" to pack.skinId))
                activatePackFamily(family)
            } else {
                DiagLog.w(
                    "library", "random_apply_failed",
                    mapOf("id" to pack.skinId, "reason" to "family_missing"),
                )
                toast(randomApplyFailedText)
            }
        }
    }
    // M-I9：恢复上一次随机前的配色（单槽备份，不进历史栈；备份保留，
    // 可重复恢复；下次随机覆盖本槽）。恢复顺序：皮肤 → 包家族 →
    // 主题 id；形态已删时回落到备份配色本身（先导入旧槽再设 id）。
    fun restoreRandomBackup() {
        val backup = randomBackup ?: return
        scope.launch {
            val skinId = backup.skinId
            if (skinId != null) {
                val ok = withContext(Dispatchers.IO) {
                    MergeWiring.activateSkin(context, skinId)
                }
                if (ok) {
                    activeSkin = MergeWiring.activeSkin()
                    activePackFamily = null
                    packFamilies = ThemePackStore.families()
                    toast(randomRestoredText)
                    return@launch
                }
            }
            val familyId = backup.packFamilyId
            if (familyId != null) {
                val family = ThemePackStore.families().firstOrNull { it.familyId == familyId }
                if (family != null) {
                    activatePackFamily(family)
                    toast(randomRestoredText)
                    return@launch
                }
            }
            val theme = backup.theme.toKeyboardTheme()
            withContext(Dispatchers.IO) {
                if (KeyboardTheme.byId(theme.id).colors != theme.colors) {
                    ThemeStore.import(theme)
                }
            }
            ThemeImport.apply(context, theme)
            themeId = theme.id
            activePackFamily = null
            toast(randomRestoredText)
        }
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
        val file = File(File(context.cacheDir, "shared").apply { mkdirs() }, "theme_qr.png")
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
            context.assets.open("skin/$assetId").use { it.readBytes() }
        }.getOrNull()
        if (builtin != null) return null
        val file = File(App.skinLibraryDir, "assets/$assetId")
        if (!file.isFile) return null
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
        val file = runCatching {
            ThemeArchive.writeArchiveZip(
                File(
                    File(context.cacheDir, "shared").apply { mkdirs() },
                    ThemeArchive.archiveFileName(theme),
                ),
                theme,
                resolveArchiveBackground(theme),
            )
        }.getOrNull()
        if (file == null) {
            toast(keyboardThemeShareFailedText)
            return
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

    // 归档导入应用：背景先恢复（失败只记日志，不拦主题）；主题走
    // ThemeImport 与扫码导入同一判定＋同一应用流程（同 id 原位替换／
    // 槽满选槽；选槽对话框复用 pendingLegacyImport，背景已恢复，
    // 确认覆盖时不再重复恢复）。
    fun applyArchiveImport(archive: ThemeArchive.ArchiveImport) {
        val theme = archive.theme
        val background = archive.backgroundAsset
        var backgroundMissing = archive.backgroundImageMissing
        if (background != null && !restoreArchiveBackground(background)) {
            backgroundMissing = true
            DiagLog.w(
                "library", "archive_background_restore_failed",
                mapOf("assetId" to background.assetId),
            )
        }
        when (ThemeImport.import(theme)) {
            is ThemeImport.Outcome.Applied -> {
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
                pendingLegacyImport = theme
                showLegacyOverwriteDialog = true
            }
        }
    }

    // 归档文件选择：GetContent 取 zip，有界读（超整包上限拒收），
    // 校验失败弹无效对话框；成功走 applyArchiveImport。
    val archiveImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > ThemeArchive.MAX_ARCHIVE_BYTES) return@use null
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                }.getOrNull()
            }
            val archive = bytes?.let { ThemeArchive.importWithAssets(it) }
            if (archive == null) {
                dialogText = archiveInvalidTitleText to archiveInvalidBodyText
                return@launch
            }
            applyArchiveImport(archive)
        }
    }

    // P1-2：皮肤页选图标主题必须走 C25 应用入口。旧代码只写
    // SkinLibraryPrefs 的包 id，没有任何渲染消费这份 id（工具栏只读
    // IconThemeManager.activeTheme），故点了也无效。改为按包名建成
    // 编辑器侧主题并经 applyTheme 应用：保存文件＋记活动名＋刷新缓存；
    // 包无桌面 slug，桌面图标不动。包图标是内联 SVG，编辑器校验不接受
    // SVG 值，故应用的主题暂不带图标覆盖（工具栏仍显示默认图标）；
    // 工具栏图标真正随包变，需先接 SVG 渲染（后续项）。
    fun applyPackIconTheme(pack: IconThemePack) {
        scope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    IconThemeManager.applyTheme(
                        context,
                        HimeIconTheme(
                            name = pack.name,
                            author = pack.author,
                            version = pack.version,
                        ),
                    )
                }
            }.isSuccess
            if (ok) {
                SkinLibraryPrefs.setActiveIconTheme(context, pack.iconThemeId)
                activeIconTheme = pack.iconThemeId
            } else {
                DiagLog.e("icon-theme", "pack_apply_failed", mapOf("id" to pack.iconThemeId))
                toast(iconThemeApplyFailedText)
            }
        }
    }

    // 应用内子页（图标主题编辑／主题样式编辑收进皮肤库页内）：
    // 子页打开时不渲染库页脚手架，返回即回库页。
    BackHandler(enabled = showIconEditor || showThemeEditor) {
        if (showIconEditor) {
            iconEditorVm.discardEditing()
            showIconEditor = false
        }
        if (showThemeEditor) showThemeEditor = false
    }
    if (showIconEditor) {
        IconThemeEditorScreen(onBack = { iconEditorVm.discardEditing(); showIconEditor = false })
        return
    }
    if (showThemeEditor) {
        ThemeEditorPage(onBack = { showThemeEditor = false })
        return
    }

    SettingsPageScaffold(
        title = stringResource(R.string.keyboard_theme),
        onBack = onBack,
        actions = {
            // 顶栏 ⋮ 钮。菜单本体挂在页根 overlay 上（PrismGlassMenu 要铺满
            // 整页；Material DropdownMenu 在独立 Popup 窗口里画，采样不到背板）。
            // 6 项固定顺序（2026-11-18 Jobeen 定）：扫码导入／导入归档
            // ZIP（L1）／分享／导出／导出归档 ZIP（L1）／重置内置。
            // LM 只剩 4 项（归档两项被删），.11 独有保留，不随 LM 删。
            PrismIconButton(
                icon = Icons.Filled.MoreHoriz,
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
                    PrismGlassMenuItem(stringResource(R.string.skin_lib_import_archive_zip)) {
                        archiveImportLauncher.launch("application/zip")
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
        // 颜色模式（三段式选择器，移出 ⋮ 菜单；浅色／深色／跟随系统，
        // 顺序 LIGHT／DARK／SYSTEM，2026-11-18 定，不用 entries 顺序）。
        val colorModeOptions = listOf(
            SkinColorMode.LIGHT to stringResource(R.string.color_mode_light),
            SkinColorMode.DARK to stringResource(R.string.color_mode_dark),
            SkinColorMode.SYSTEM to stringResource(R.string.keyboard_theme_follow_system),
        )
        // 三段选择器做成 iOS 分段控件：一条 prismColors.fill 轨道，
        // 选中段是强调色 18% 的圆角块（LM 数值：轨道圆角 12、内距 3、
        // 段圆角 9、段纵距 9、subheadline）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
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
                        .clip(RoundedCornerShape(9.dp))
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
        // 内置主题（原库页 853-935：主题设置页脱钩后，库页为内置主题
        // 唯一切换入口）：暗夜＋素白合并为一张“默认”卡（浅素白／深暗夜
        // 双槽）；落日已删，不再出卡；卡片只选主题家族，深浅一律由颜色
        // 模式三项决定，点卡不再翻跟随开关。选中态与皮肤卡一致（绿框＋
        // 对勾）。v3 自定义皮肤已删，无生效皮肤、无多选、无忙态，故
        // revert/ busy/ multiSelect/ skinActive 四个守卫一并去掉。
        SettingsGroup(title = stringResource(R.string.skin_builtin_section)) {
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
                    } else {
                        showThemeEditor = true
                    }
                },
            )
            // C5 新增主题：以当前生效主题配色新建空白主题，落盘后进下方
            // 主题包清单（新建主题即完成，不开编辑器；编辑器页等新设置页）。
            NavRow(
                title = stringResource(R.string.theme_add_new),
                subtitle = stringResource(R.string.theme_add_new_subtitle),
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
        }
        // F09b 内置主题包：与内置卡同形（迷你预览＋
        // 名称，选中态绿框＋对勾）；点卡即切该家族，深浅由颜色模式决定
        // （双变体家族跟随切换，单变体家族保持原样，不伪造变体，卡片
        // 副标题标“仅一侧”）。损坏的包不进列表，失败数如实展示
        // （见诊断日志），不静默跳过。
        // m-02：加载中显示加载行、加载完空列表显示“暂无主题包”，
        // 不再整组消失（涉及其液态玻璃在改范围的布局结论，待 Lee
        // 新设置页落地后复核）。
        if (packsLoading || packFamilies.isNotEmpty() || packFailures.isNotEmpty()) {
            SettingsGroup(title = stringResource(R.string.theme_pack_section)) {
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
        // M-I14：自定义主题组（用户包 + 旧槽自定义主题）：各行带删除按钮，
        // 点按弹确认；两表都空时不展示本组。UI 类发现，须待 Lee 新设置页
        // 落地后复核（分组位置与行样式以新设置页为准）。
        val userPacks = remember(packFamilies) {
            packFamilies.flatMap { listOfNotNull(it.light, it.dark) }
                .filter { it.skinId.startsWith(UserThemePack.ID_PREFIX) }
                .distinctBy { it.skinId }
        }
        // M-I3：损坏的用户包（失败项带登记名；内置包失败无 displayName）。
        val corruptUserPacks = remember(packFailures) {
            packFailures.filter { it.displayName != null }
        }
        if (userPacks.isNotEmpty() || customThemes.isNotEmpty() || corruptUserPacks.isNotEmpty()) {
            SettingsGroup(title = stringResource(R.string.custom_theme_section)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (pack in userPacks) {
                        CustomThemeDeleteRow(
                            title = pack.name,
                            onDeleteClick = { pendingDeleteUserPack = pack },
                        )
                    }
                    for (theme in customThemes) {
                        CustomThemeDeleteRow(
                            title = theme.displayName(),
                            onDeleteClick = { pendingDeleteCustomTheme = theme },
                        )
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
                    }
                }
            }
        }
        // G07 风景背景（F10b，6 张）：主题包分组之后、图标主题分组之
        // 前；与主题包卡同形（迷你预览＋名称，选中态绿框＋对勾），
        // 点卡即激活（莫奈式单主题激活口）；每卡副标题写清覆盖范围
        // （风景背景是整键盘窗口底图，适用于全部键盘页面——Hime
        // 没有按主题分的页数数据，不编页数）；背景资产缺失时卡片
        // 置灰并写“素材缺失”，不写空主题；卡片右上 ⋮ 菜单给“导出主题”
        // （长按唯一入口已取消）；有背景图的卡在预览右下叠背景缩略图。
        SettingsGroup(title = stringResource(R.string.scenery_theme_section)) {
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
                                    stringResource(R.string.scenery_theme_pages)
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
        }
        // C3 用户自选背景图：风景背景组之后、图标主题组之前；自包含
        // Section（选图＋落盘＋清除），不新开设置页。
        UserBackgroundSection()
        // F09b 图标主题：点行即选即应用（P1-2：按包名建成
        // 编辑器侧主题，经 IconThemeManager.applyTheme 走 C25 应用入口，
        // 不再只写包 id）；选中态圆底对勾；损坏的套数如实展示。首行
        // “系统默认”是不选入口（P3-7：清活动主题，桌面图标回默认）。
        // 编辑收进本页子页（组末“编辑图标主题”行）。
        // m-02：加载中显示加载行（空列表时“系统默认”行仍是有效入口，
        // 组不消失；涉及其液态玻璃在改范围的布局结论，待 Lee 新设置页落地后复核）。
        if (packsLoading || iconThemes.isNotEmpty() || iconFailures.isNotEmpty()) {
            SettingsGroup(title = stringResource(R.string.icon_theme_section)) {
                if (packsLoading) {
                    Text(
                        text = stringResource(R.string.layout_editor_loading),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                if (iconFailures.isNotEmpty()) {
                    Text(
                        text = String.format(
                            stringResource(R.string.icon_theme_failed),
                            iconFailures.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = String.format(
                            stringResource(R.string.icon_theme_failed_names),
                            iconFailures.joinToString(", ") { it.assetPath.substringAfterLast('/') },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // P3-7：不选入口。leading 用默认桌面图标（真实图）。
                IconThemeRow(
                    title = stringResource(R.string.icon_theme_system_default),
                    subtitle = stringResource(R.string.icon_theme_default_icon),
                    isActive = activeIconTheme == null,
                    onClick = {
                        IconThemeManager.clearActive(context)
                        SkinLibraryPrefs.setActiveIconTheme(context, null)
                        activeIconTheme = null
                    },
                    leading = {
                        Image(
                            painter = rememberLauncherIconPainter(LauncherIcon.DEFAULT_SLUG),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                        )
                    },
                )
                for (iconTheme in iconThemes) {
                    IconThemeRow(
                        title = iconTheme.name,
                        subtitle = String.format(
                            stringResource(R.string.icon_theme_count_no_preview),
                            iconTheme.iconCount,
                        ),
                        isActive = activeIconTheme == iconTheme.iconThemeId,
                        onClick = { applyPackIconTheme(iconTheme) },
                        leading = {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = iconTheme.name.firstOrNull()?.toString().orEmpty(),
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        },
                    )
                }
                NavRow(
                    title = stringResource(R.string.icon_theme_edit),
                    onClick = { showIconEditor = true },
                )
            }
        }
        // C4 随机主题区（自包含 @Composable + 一行调用）。
        // M-A7：随机主题已是包家族（追加路径），激活态按家族 id 判。
        RandomThemeSection(
            effectiveDark = effectiveDark,
            isRandomActive = activePackFamily == familyIdFor(RandomTheme.RANDOM_THEME_NAME),
            hasRandomBackup = randomBackup != null,
            onApplyRandomTheme = { pack -> activateRandomTheme(pack) },
            onRestoreRandomBackup = { restoreRandomBackup() },
        )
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
    // 扫码来源选择（简意 :525-549 原样：相机／相册两项＋取消；
    // 相机走现有 launchQrScan()，相册走图库选图＋解码）。
    if (showScanSourceDialog) {
        SettingsDialog(
            onDismissRequest = { showScanSourceDialog = false },
            title = stringResource(R.string.keyboard_theme_scan_source),
            body = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PrismTextButton(
                        text = stringResource(R.string.keyboard_theme_scan_camera),
                        onClick = {
                            showScanSourceDialog = false
                            launchQrScan()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PrismTextButton(
                        text = stringResource(R.string.keyboard_theme_scan_gallery),
                        onClick = {
                            showScanSourceDialog = false
                            galleryLauncher.launch("image/*")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { showScanSourceDialog = false },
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
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // M-I6：QR 码只含颜色体（CompactTheme），按键音／绑定／
                    // 背景图资产不随码分享——分享前明确标注，不谎报全量。
                    Text(
                        text = stringResource(R.string.theme_qr_colors_only),
                        fontSize = 13.sp,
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
                        pendingArchiveBackgroundMissing = false
                    },
                ),
            ),
        )
    }
}

/**
 * C4 随机主题区（自包含；主题页只调一行）：
 * 点“随机生成”产一整套随机配色并出四项评分；点卡片或“应用主题”
 * 走调用方给的 onApplyRandomTheme 落槽+激活。未生成时只显示说明，
 * 不画空卡；评分是纯函数现算，不存盘。
 */
@Composable
private fun RandomThemeSection(
    isRandomActive: Boolean,
    hasRandomBackup: Boolean,
    onApplyRandomTheme: (ThemePack) -> Unit,
    onRestoreRandomBackup: () -> Unit,
    effectiveDark: Boolean,
) {
    var generated by remember { mutableStateOf<ThemePack?>(null) }
    var score by remember { mutableStateOf<RandomTheme.ThemeScore?>(null) }
    fun regenerate() {
        // F-19：随机主题默认取当前生效深浅，不再随机深浅——随机出的深色
        // 主题在浅色模式下不生效（反之亦然），用户会以为随机坏了。
        // “随机深浅”开关未立项：如将来要，先在设置页立 UI 入口再接线，
        // 不在此处悄悄加开关（见开工单去重三项检查）。
        val pack = generateRandomThemePack(isDark = effectiveDark)
        generated = pack
        score = scoreThemePack(pack)
    }
    SettingsGroup(title = stringResource(R.string.random_theme_section)) {
        val pack = generated
        val currentScore = score
        if (pack == null || currentScore == null) {
            Text(
                text = stringResource(R.string.random_theme_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            PrismWideButton(
                text = stringResource(R.string.random_theme_generate),
                onClick = { regenerate() },
            )
            return@SettingsGroup
        }
        val theme = pack.toKeyboardTheme()
        BuiltinThemeCard(
            theme = theme,
            label = pack.name,
            isActive = isRandomActive,
            enabled = true,
            onClick = { onApplyRandomTheme(pack) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = String.format(
                stringResource(R.string.random_theme_scores),
                currentScore.contrast,
                currentScore.hue,
                currentScore.saturation,
                currentScore.lightness,
                currentScore.overall,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // M-I10：分数不设门槛（应用按钮不因分数拦截），此处只标注含义：
        // 总分满分 100，四项加权（对比度×4、色相×2、饱和度×2、明度×2）。
        Text(
            text = stringResource(R.string.random_theme_scores_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrismWideButton(
                text = stringResource(R.string.random_theme_regenerate),
                onClick = { regenerate() },
                primary = false,
                modifier = Modifier.weight(1f),
            )
            PrismWideButton(
                text = stringResource(R.string.random_theme_apply),
                onClick = { onApplyRandomTheme(pack) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        // M-I9：恢复上一次随机前的配色；无备份时置灰。
        PrismWideButton(
            text = stringResource(R.string.random_theme_restore),
            onClick = { onRestoreRandomBackup() },
            enabled = hasRandomBackup,
            primary = false,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * M-I14 自定义主题删除行：标题 + 末尾“删除”按钮（点按只置待删态，
 * 确认对话框在父级弹）。
 */
@Composable
private fun CustomThemeDeleteRow(
    title: String,
    subtitle: String? = null,
    greyed: Boolean = false,
    onDeleteClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (greyed) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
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
 * 图标主题行：NavRow 同形（纵向 14dp、标题 16sp 加粗、副标题 13sp、
 * 行尾选中对勾），leading 为 32dp 图块（调用方给内容：包行是首字块，
 * “系统默认”行是默认桌面图标真图）。行高与其它带副标题行一致。
 * 首字块不是图标预览：图标包里的图是内联 SVG 字符串，应用内没有
 * SVG 渲染器（IconThemePack 只带键名与资产路径，svgFor 无生产调用），
 * 本页拿不到可画的预览图；副标题如实写“无预览图”，不拿默认图标
 * 或首字块冒充主题预览。真预览图需先接 SVG 渲染再读 thumbnail_svg。
 */
@Composable
private fun IconThemeRow(
    title: String,
    subtitle: String,
    isActive: Boolean,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            leading()
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isActive) {
            Spacer(Modifier.width(12.dp))
            ScreenComponent.SelectedCheckBadge()
        }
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
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.MoreHoriz,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            Text(
                label ?: theme.displayName(),
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun UserBackgroundSection() {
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
    SettingsGroup(title = stringResource(R.string.user_background_section)) {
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
