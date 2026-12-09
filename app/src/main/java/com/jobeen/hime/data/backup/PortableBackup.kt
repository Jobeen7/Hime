package com.jobeen.hime.data.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject

/**
 * §3.2-15 便携 JSON 备份口径：明文 JSON、schema 1、32 MiB 上限、
 * 个人数据显式 opt-in。与现有加密 zip 备份（[BackupManager]）
 * 并存，不替换、不动现有备份格式。
 *
 * 数据来源：复用 [BackupManager.collectPayloadForPortable] 同一采集
 * 路径（prefs＋Room 五表＋AI 七表＋统计＋主题＋用户词库），本文件
 * 只做投影（剔个人段）与编解码，不另造一套采集逻辑。
 *
 * 个人数据边界（默认不进包）：用户键入／聊天／学得的内容——剪贴板
 * 行与分组、自定义短语、候选偏好与排序、用户自写提示词模板、AI
 * 对话与消息、用户词库。配置类（prefs、AI 服务商／模型／系统提示词／
 * 指令、输入统计计数、主题）默认进包；系统提示词按“助手配置”算，
 * 与用户自写提示词模板分开。边界如需改，只改 [PERSONAL_SECTIONS]。
 *
 * 格式见 docs/portable-backup-schema.md。本文件无界面入口：导出／
 * 导入的界面接线待后续项（不碰设置页），还原落盘（apply）亦不在
 * 本项内——[decode] 只做校验与解析。
 */
object PortableBackup {

    /** 便携包格式标识（与 zip 口径的 "hime-backup" 区分）。 */
    const val FORMAT = "hime-portable-backup"

    /** 便携 schema 版本：只认 1，未来版拒绝（读不懂的新字段不可静默丢）。 */
    const val SCHEMA_VERSION = 1

    /** 便携包上限 32 MiB：明文 JSON，未加密，超限即拒绝出包，不静默截断。 */
    const val MAX_BYTES = 32 * 1024 * 1024

    class PortableBackupException(message: String) : Exception(message)

    /** 导出选项：个人数据默认不含，调用方须显式 opt-in。 */
    data class PortableOptions(val includePersonalData: Boolean = false)

    /**
     * 个人数据段键：与 [BackupManager] 载荷键一致。
     * "userdb" 取自 [BackupListF14.USERDB_SECTION]，避免手写字符串漂移。
     */
    val PERSONAL_SECTIONS: Set<String> = setOf(
        "clipboard",
        "clipboard_groups",
        "phrases",
        "candidatePrefers",
        "candidateSortings",
        "ai_user_prompts",
        "ai_conversations",
        "ai_messages",
        BackupListF14.USERDB_SECTION,
    )

    /** 校验通过的便携文档：信封 JSON＋个人数据标志＋段名（已排序）。 */
    data class PortableDocument(
        val json: JsonObject,
        val personalIncluded: Boolean,
        val sectionNames: List<String>,
    )

    /**
     * 纯函数：把采集载荷投影为便携信封。
     * 默认剔除全部个人段；zip 口径的 "manifest" 不进信封（其计数按
     * 全量载荷算，投影后会失真，便携文档不另造计数清单）。
     */
    fun project(root: JsonObject, options: PortableOptions = PortableOptions()): JsonObject {
        val sections = buildJsonObject {
            for ((key, value) in root) {
                if (key == "manifest") continue
                if (!options.includePersonalData && key in PERSONAL_SECTIONS) continue
                put(key, value)
            }
        }
        return buildJsonObject {
            put("format", FORMAT)
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("personalDataIncluded", options.includePersonalData)
            put("sections", sections)
        }
    }

    /** 超限即抛 [PortableBackupException]；正好等于上限通过。 */
    internal fun checkSize(bytes: ByteArray) {
        if (bytes.size > MAX_BYTES) {
            throw PortableBackupException(
                "portable backup exceeds ${MAX_BYTES / 1024 / 1024} MiB limit (${bytes.size} bytes)",
            )
        }
    }

    /** 序列化＋尺寸门：超限抛，不产残包。 */
    fun encode(document: JsonObject): ByteArray {
        val bytes = Json.encodeToString(JsonObject.serializer(), document)
            .toByteArray(Charsets.UTF_8)
        checkSize(bytes)
        return bytes
    }

    /**
     * 严格校验后解析：尺寸门 → JSON 形状 → format／schemaVersion／
     * personalDataIncluded／sections 齐全 → 个人段与标志一致
     * （标志 false 时段里出现个人段即拒）。任一不符即抛，不做宽容解析。
     */
    fun decode(bytes: ByteArray): PortableDocument {
        checkSize(bytes)
        val root = try {
            Json.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject
        } catch (e: Exception) {
            throw PortableBackupException("invalid portable backup JSON: ${e.message}")
        }
        val format = root["format"] as? JsonPrimitive
        if (format?.contentOrNull != FORMAT) {
            throw PortableBackupException("not a portable backup (format mismatch)")
        }
        val schemaVersion = root["schemaVersion"] as? JsonPrimitive
        // 字符串 "1" 的 intOrNull 同样是 1，必须先排除字符串，否则 "1" 会被当成数字 1 接受。
        if (schemaVersion == null || schemaVersion.isString || schemaVersion.intOrNull != SCHEMA_VERSION) {
            throw PortableBackupException("unsupported portable backup schema: ${schemaVersion?.contentOrNull}")
        }
        val personalIncluded = root["personalDataIncluded"] as? JsonPrimitive
        val personalFlag = personalIncluded?.booleanOrNull
            ?: throw PortableBackupException("missing personalDataIncluded flag")
        val sections = try {
            root["sections"]?.jsonObject
        } catch (e: Exception) {
            throw PortableBackupException("sections is not an object")
        } ?: throw PortableBackupException("missing sections")
        if (!personalFlag) {
            val leaked = sections.keys.intersect(PERSONAL_SECTIONS)
            if (leaked.isNotEmpty()) {
                throw PortableBackupException(
                    "personal sections present without opt-in: ${leaked.sorted().joinToString()}",
                )
            }
        }
        return PortableDocument(root, personalFlag, sections.keys.sorted())
    }

    /**
     * 导出便携包字节：采集（复用 BackupManager 同一路）→ 投影 → 编码。
     * 需 Android 环境（appContext／Room），JVM 单测不覆盖，走 CI staging。
     */
    suspend fun export(options: PortableOptions = PortableOptions()): ByteArray {
        val collected: JSONObject = BackupManager.collectPayloadForPortable()
        val root = Json.parseToJsonElement(collected.toString()).jsonObject
        return encode(project(root, options))
    }
}
