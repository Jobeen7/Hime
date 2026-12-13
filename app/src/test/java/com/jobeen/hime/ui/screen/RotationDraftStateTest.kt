// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G3-P2-1 回归：多编辑页旋转丢草稿。
 * 根因是用户输入态只活在 remember 里，Activity 重建（旋转）即丢；
 * 修法是不可进 Bundle 的草稿进 ViewModel（N-P2-1 的 RimeAssistantViewModel
 * 路子），其余 String/Boolean/Int 字段态改 rememberSaveable。
 * Compose 接线本身不在 JVM 单测范围，以源码扫描断言（与
 * RimeAssistantViewModelTest.screenRetainsHolderInViewModel 同款）。
 */
class RotationDraftStateTest {

    @Test
    fun layoutEditDraftLivesInViewModel() {
        val source = screenSource("LayoutEditScreen.kt")
        assertTrue("草稿须进 ViewModel", source.contains("LayoutEditViewModel"))
        assertFalse("draft 不得再用 remember", source.contains("var draft by remember {"))
        assertTrue("nameText 须 rememberSaveable", source.contains("var nameText by rememberSaveable"))
        assertTrue("heightText 须 rememberSaveable", source.contains("var heightText by rememberSaveable"))
    }

    @Test
    fun phraseEditStateSurvivesRotation() {
        val source = screenSource("PhraseSettingsScreen.kt")
        assertTrue("编辑中短语须进 ViewModel", source.contains("PhraseSettingsViewModel"))
        assertFalse("editing 不得再用 remember", source.contains("var editing by remember {"))
        assertTrue("creating 须 rememberSaveable", source.contains("var creating by rememberSaveable"))
        assertTrue("短语内容草稿须 rememberSaveable", source.contains("var text by rememberSaveable"))
        assertTrue("短语标签草稿须 rememberSaveable", source.contains("var label by rememberSaveable"))
        assertTrue("短语输入码草稿须 rememberSaveable", source.contains("var shortcut by rememberSaveable"))
        assertTrue("短语分类草稿须 rememberSaveable", source.contains("var category by rememberSaveable"))
        assertTrue("短语标签串草稿须 rememberSaveable", source.contains("var tags by rememberSaveable"))
    }

    @Test
    fun userDictWebDavFieldsSurviveRotation() {
        val source = screenSource("UserDictScreen.kt")
        assertTrue("showDictDialog 须 rememberSaveable", source.contains("var showDictDialog by rememberSaveable"))
        assertTrue("serverText 须 rememberSaveable", source.contains("var serverText by rememberSaveable"))
        assertTrue("usernameText 须 rememberSaveable", source.contains("var usernameText by rememberSaveable"))
        // 例外：WebDAV 口令不进 saved instance state（安全），只用
        // remember，旋转后从已保存配置重读。
        assertFalse("passwordText 不得 rememberSaveable", source.contains("var passwordText by rememberSaveable"))
        assertTrue("passwordText 须 remember", source.contains("var passwordText by remember {"))
        assertTrue("syncPathText 须 rememberSaveable", source.contains("var syncPathText by rememberSaveable"))
    }

    @Test
    fun schemaDownloadFormSurvivesRotation() {
        val source = screenSource("SchemaSettingsScreen.kt")
        assertTrue("downloadFormOpen 须 rememberSaveable", source.contains("var downloadFormOpen by rememberSaveable"))
        assertTrue("downloadFormName 须 rememberSaveable", source.contains("var downloadFormName by rememberSaveable"))
        assertTrue("downloadFormUrl 须 rememberSaveable", source.contains("var downloadFormUrl by rememberSaveable"))
    }

    @Test
    fun iconThemeEditorDraftLivesInViewModel() {
        val source = screenSource("IconThemeEditorScreen.kt")
        assertTrue("主题列表与编辑草稿须进 ViewModel", source.contains("IconThemeEditorViewModel"))
        assertFalse("editing 不得再用 remember", source.contains("var editing by remember {"))
        assertTrue("pasteCode 须 rememberSaveable", source.contains("var pasteCode by rememberSaveable"))
        assertTrue("activeName 须 rememberSaveable", source.contains("var activeName by rememberSaveable"))
        assertTrue("originalName 须 rememberSaveable", source.contains("var originalName by rememberSaveable"))
    }

    @Test
    fun builtinThemeEditorVisibilityAndDialogContentSurviveRotation() {
        val source = screenSource("BuiltinThemeScreen.kt")
        // 图标主题编辑入口挪工具栏设置页，showIconEditor 随之在该页。
        val toolbar = screenSource("ToolbarScreen.kt")
        assertTrue("showIconEditor 须 rememberSaveable", toolbar.contains("var showIconEditor by rememberSaveable"))
        assertTrue("showThemeEditor 须 rememberSaveable", source.contains("var showThemeEditor by rememberSaveable"))
        assertTrue("对话框内容态须进 ViewModel", source.contains("BuiltinThemeDialogViewModel"))
        assertFalse("qrTheme 不得再用 remember", source.contains("var qrTheme by remember {"))
        assertFalse(
            "pendingLegacyImport 不得再用 remember",
            source.contains("var pendingLegacyImport by remember {"),
        )
    }

    @Test
    fun toolbarCustomFormFieldsSurviveRotation() {
        val source = screenSource("ToolbarScreen.kt")
        assertTrue("display 须 rememberSaveable", source.contains("var display by rememberSaveable"))
        assertTrue("imageFile 须 rememberSaveable", source.contains("var imageFile by rememberSaveable"))
        assertTrue("backgroundArgb 须 rememberSaveable", source.contains("var backgroundArgb by rememberSaveable"))
        assertTrue("errorText 须 rememberSaveable", source.contains("var errorText by rememberSaveable"))
        assertTrue(
            "bindings 须经 Saver 进 rememberSaveable",
            source.contains("var bindings by rememberSaveable"),
        )
        assertTrue("bindings 须有扁平化 Saver", source.contains("toolbarBindingsSaver"))
    }

    // ---- 第七遍 G3-P3-1：键编辑对话框旋转仍丢草稿（红） ----
    @Test
    fun layoutEditKeyDialogSurvivesRotation() {
        val source = screenSource("LayoutEditScreen.kt")
        assertFalse("editingKey 不得再用 remember", source.contains("var editingKey by remember {"))
        assertTrue("editingKey 须 rememberSaveable", source.contains("var editingKey by rememberSaveable"))
        assertTrue("对话框 label 须带 key 的 rememberSaveable", source.contains("var label by rememberSaveable(key.stableId)"))
        assertTrue("对话框 widthText 须带 key 的 rememberSaveable", source.contains("var widthText by rememberSaveable(key.stableId)"))
        assertTrue("对话框 picking 须带 key 的 rememberSaveable", source.contains("var picking by rememberSaveable(key.stableId)"))
        assertTrue("对话框动作编辑态须进 ViewModel", source.contains("dialogActionsFor"))
        assertFalse("对话框 tap 不得再用 remember", source.contains("var tap by remember {"))
        assertTrue("动作选择器字段须带 key 的 rememberSaveable", source.contains("rememberSaveable(dialogKey)"))
    }

    @Test
    fun themeEditorPickerAndExportSurviveRotation() {
        val source = screenSource("ThemeEditorScreen.kt")
        assertFalse("pickerTarget 不得再用 remember", source.contains("var pickerTarget by remember {"))
        assertTrue("pickerTarget 须 rememberSaveable", source.contains("var pickerTarget by rememberSaveable"))
        assertFalse("exportContent 不得再用 remember", source.contains("var exportContent by remember {"))
        assertTrue("exportContent 须 rememberSaveable", source.contains("var exportContent by rememberSaveable"))
    }

    // ---- 第七遍 G3-P3-2：图标主题编辑退出重进回到未保存草稿（红） ----
    @Test
    fun iconThemeEditorDiscardsDraftOnExit() {
        val toolbar = screenSource("ToolbarScreen.kt")
        assertTrue("退出图标主题编辑页时须清 editing", toolbar.contains("discardEditing()"))
    }

    private fun screenSource(name: String): String {
        val root = resolveProjectRoot()
        val file = File(root, "src/main/java/com/jobeen/hime/ui/screen/$name")
        assertTrue("找不到 $name（root=$root）", file.isFile)
        return file.readText()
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
