package com.jobeen.hime.data.keyboard.theme

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.theme.CompactTheme
import com.jobeen.hime.skin.diag.DiagLog
import com.journeyapps.barcodescanner.BarcodeEncoder
import java.util.EnumMap

/**
 * 主题短码（IMEKBTHEME: 前缀 + CompactTheme JSON），由主题设置页
 * 既有实现原样抽出为共享对象（定稿八.7：沿用现行二维码格式，
 * 不扩展、不改动）；皮肤库的「配色短码」导出复用同一入口。
 */
object ThemeCode {

    const val PREFIX = "IMEKBTHEME:"

    private val json = JsonUtil.lenient

    fun encode(theme: KeyboardTheme): String =
        PREFIX + json.encodeToString(CompactTheme.from(theme))

    /** 解码失败原因（调用方按需展示；[decode] 沿用旧签名返回 null）。 */
    sealed interface DecodeResult {
        data class Ok(val theme: KeyboardTheme) : DecodeResult
        data class Failed(val reason: String) : DecodeResult
    }

    fun decode(raw: String): KeyboardTheme? =
        (decodeResult(raw) as? DecodeResult.Ok)?.theme

    /**
     * FMT-m31：旧格式回落不再吞错——新格式 JSON 解码失败、旧格式 id
     * 查无主题时各记一条诊断（DiagLog，调用方按需展示 reason）；
     * 两路皆败返回 Failed(reason)，不再只剩 null。
     */
    fun decodeResult(raw: String): DecodeResult {
        val content = raw.trim()
        if (!content.startsWith(PREFIX)) return DecodeResult.Failed("missing_prefix")
        val body = content.removePrefix(PREFIX)
        runCatching {
            return DecodeResult.Ok(json.decodeFromString<CompactTheme>(body).toKeyboardTheme())
        }.onFailure { e ->
            DiagLog.w("theme-code", "theme_code_new_format_failed", mapOf("error" to (e.message ?: e.javaClass.simpleName)))
        }
        // 兼容旧版「IMEKBTHEME:主题id」格式
        val legacy = KeyboardTheme.byId(body).takeIf { it.id == body }
        if (legacy != null) return DecodeResult.Ok(legacy)
        DiagLog.w("theme-code", "theme_code_legacy_id_unknown", mapOf("id" to body.take(64)))
        return DecodeResult.Failed("unknown_legacy_id")
    }

    fun toBitmap(text: String): Bitmap {
        val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java).apply {
            this[EncodeHintType.CHARACTER_SET] = "UTF-8"
            this[EncodeHintType.MARGIN] = 1
        }
        return BarcodeEncoder().encodeBitmap(text, BarcodeFormat.QR_CODE, 512, 512, hints)
    }

    /**
     * 生成失败返回 null，不抛（与 IconThemeEditorScreen.kt:414 同款防护：
     * 内容超 QR 容量时 BarcodeEncoder 抛 WriterException，组合期直接调
     * toBitmap 会崩；调用方按 null 走无效分支）。
     */
    fun toBitmapOrNull(text: String?): Bitmap? =
        runCatching { text?.let { toBitmap(it) } }.getOrNull()
}
