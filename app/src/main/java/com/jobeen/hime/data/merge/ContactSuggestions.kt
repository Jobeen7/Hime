/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.jobeen.hime.data.merge

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.jobeen.hime.skin.diag.DiagLog
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 联系人联想宿主一侧（C07；不做联系人插件本体，插件系统已剔除）。
 *
 * 隐私约定（与参照的权限模型同口径）：
 * - 只在开关启用、并且用户给了通讯录权限时才读；权限只在打开开关时申请。
 * - 读到的名字和号码只放在内存里：不写文件，所以不进备份、不同步；
 *   候选上屏只走文本上屏（TYPE_CONTACT），不学习、不进联想、不进打字统计；
 *   密码框与声明不做个性化学习的输入框里不给。
 * - 关掉开关或收回权限：内存里的表立刻丢掉。
 * - 读音源是 Hime 自带的字卡单字拼音表（assets/candidate-card/char-pinyin.tsv，
 *   经 [CandidateCardTable] 懒加载）；表里没有读音的字，含它的名字不建键。
 *
 * 进程说明：输入法服务与设置页同主进程，内存索引两边共用；设置页
 * 开关切换时直接调 [sync]/[clear] 立即生效，键盘侧另有
 * [refreshIfStale] 节流复检（权限在系统设置里被收回时下次复检即清表）。
 */
object ContactSuggestions {
    private const val TAG = "ContactSuggestions"
    private const val MAX_CONTACTS = 5000
    /** 号码行总上限与单人上限：展示只用 MAX_PHONES 个，留排序余量即可。 */
    private const val MAX_PHONE_ROWS = 20_000
    private const val MAX_PHONES_PER_CONTACT = 8
    private const val MAX_NAME_CHARS = 200
    private const val MAX_NUMBER_CHARS = 64
    /** 索引最长存活：观察者漏事件时靠 sync 定期重读，已删联系人不常驻。 */
    private const val INDEX_TTL_MS = 10 * 60 * 1000L
    /** 号码行总上限与单人上限：展示只用 MAX_PHONES 个，留排序余量即可。 */
    private const val MAX_PHONE_ROWS = 20_000
    private const val MAX_PHONES_PER_CONTACT = 8
    private const val MAX_NAME_CHARS = 200
    private const val MAX_NUMBER_CHARS = 64
    /** 索引最长存活：观察者漏事件时靠 sync 定期重读，已删联系人不常驻。 */
    private const val INDEX_TTL_MS = 10 * 60 * 1000L
    private const val RELOAD_DELAY_MS = 2_000L
    private const val REFRESH_MIN_INTERVAL_MS = 2_000L

    @Volatile private var index: ContactIndex? = null
    @Volatile private var showNames = true
    @Volatile private var showPhones = true
    /** 每次清空或重读加一：在途的后台读取发现代际变了就丢掉结果。 */
    private val generation = AtomicInteger()
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "contacts-index").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val RELOAD_TOKEN = Any()
    private var observer: ContentObserver? = null
    private var observedApp: Context? = null
    @Volatile private var lastRefreshMs = 0L
    @Volatile private var loadedAtMs = 0L
    @Volatile private var loadedAtMs = 0L
    @Volatile private var pinyinTable: CandidateCardTable? = null
    @Volatile private var pinyinTableLoaded = false

    val isActive: Boolean get() = index != null
    val loadedCount: Int get() = index?.size ?: 0

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /**
     * 按开关、权限开始或停止。键盘冷启、拨开关、权限变化时调用；主线程调用。
     * 只读偏好和权限，真正读通讯录在后台。
     */
    fun sync(context: Context) {
        val app = context.applicationContext
        if (!ContactsPrefs.isEnabled(app) || !hasPermission(app)) {
            clear()
            return
        }
        ensureObserver(app)
        val gen = generation.get()
        worker.execute {
            showNames = ContactsPrefs.showNames(app)
            showPhones = ContactsPrefs.showPhones(app)
            val stale = System.currentTimeMillis() - loadedAtMs > INDEX_TTL_MS
            if ((index == null || stale) && generation.get() == gen) load(app, gen)
        }
    }

    /**
     * 节流复检（键盘候选路径调用）：距上次复检不足 2 秒直接返回，
     * 避免每批候选都查一次权限与偏好；复检走 [sync]——开关被关或
     * 权限在系统设置里被收回时清表（已读入的表也要复检，不能只在
     * 未读入时才查，否则收回权限后内存表一直留着）。
     */
    fun refreshIfStale(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastRefreshMs < REFRESH_MIN_INTERVAL_MS) return
        lastRefreshMs = now
        sync(context)
    }

    /** 丢掉内存里的通讯录，不再监听变化。 */
    fun clear() {
        generation.incrementAndGet()
        index = null
        val app = observedApp
        val current = observer
        if (app != null && current != null) runCatching { app.contentResolver.unregisterContentObserver(current) }
        observer = null
        observedApp = null
    }

    /** 当前编码对得上的人名、号码。按键线程调用，只查内存。 */
    fun itemsFor(code: String, rawInput: String): List<ContactItem> {
        val table = index ?: return emptyList()
        val names = showNames
        val phones = showPhones
        if (!names && !phones) return emptyList()
        val letters = ContactIndex.lettersOf(code)
        val digits = ContactIndex.digitsOf(rawInput) ?: ContactIndex.digitsOf(code)
        if (letters == null && digits == null) return emptyList()
        val hits = table.lookup(letters, digits)
        if (hits.isEmpty()) return emptyList()
        return ContactCandidates.items(hits, names, phones)
    }

    /** 这段字是联系人的名字或号码时不记、不学、不发（剪贴板历史与自训学习用）。 */
    fun isContactText(text: CharSequence?): Boolean {
        val table = index ?: return false
        return text != null && table.containsText(text.toString())
    }

    private fun ensureObserver(app: Context) {
        if (observer != null) return
        val created = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                // 通讯录改了：过一会儿重读一次（批量导入时只读最后一次）。
                main.removeCallbacksAndMessages(RELOAD_TOKEN)
                main.postAtTime({
                    if (observer === this && ContactsPrefs.isEnabled(app) && hasPermission(app)) {
                        val gen = generation.incrementAndGet()
                        worker.execute { if (generation.get() == gen) load(app, gen) }
                    }
                }, RELOAD_TOKEN, android.os.SystemClock.uptimeMillis() + RELOAD_DELAY_MS)
            }
        }
        runCatching {
            app.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, created)
            observer = created
            observedApp = app
        }.onFailure { DiagLog.w(TAG, "contacts_observer_failed", mapOf("error" to it.javaClass.simpleName)) }
    }

    private fun readingsTable(app: Context): CandidateCardTable? {
        if (pinyinTableLoaded) return pinyinTable
        pinyinTable = CandidateCardTable.fromAssets(app, "candidate-card/char-pinyin.tsv")
        pinyinTableLoaded = true
        return pinyinTable
    }

    private fun load(app: Context, gen: Int) {
        try {
            val table = readingsTable(app)
            val contacts = read(app)
            val built = ContactIndex.build(contacts) { cp ->
                val ch = String(Character.toChars(cp))
                table?.lookup(ch)
            }
            if (generation.get() == gen) { index = built; loadedAtMs = System.currentTimeMillis() }
            // 只记条数，不记名字。
            DiagLog.i(TAG, "contacts_loaded", mapOf("count" to built.size))
        } catch (error: SecurityException) {
            if (generation.get() == gen) index = null
        } catch (error: Exception) {
            DiagLog.w(TAG, "contacts_load_failed", mapOf("error" to error.javaClass.simpleName))
        }
    }

    private fun read(app: Context): List<ContactIndex.RawContact> {
        val resolver = app.contentResolver
        val names = LinkedHashMap<Long, String>()
        resolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext() && names.size < MAX_CONTACTS) {
                val name = c.getString(1)?.takeIf { it.isNotBlank() && it.length <= MAX_NAME_CHARS } ?: continue
                names[c.getLong(0)] = name
            }
        }
        // 号码：手机排前面，其次是设为默认的号码。
        val phones = HashMap<Long, MutableList<Pair<Int, String>>>()
        resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
            ),
            null, null, null,
        )?.use { c ->
            var rows = 0
            while (c.moveToNext() && rows < MAX_PHONE_ROWS) {
                rows++
                val id = c.getLong(0)
                if (id !in names) continue
                if ((phones[id]?.size ?: 0) >= MAX_PHONES_PER_CONTACT) continue
                val number = c.getString(1)?.takeIf { it.isNotBlank() && it.length <= MAX_NUMBER_CHARS } ?: continue
                val rank = when {
                    c.getInt(2) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> 0
                    c.getInt(3) != 0 -> 1
                    else -> 2
                }
                phones.getOrPut(id) { ArrayList(1) } += rank to number
            }
        }
        return names.map { (id, name) ->
            ContactIndex.RawContact(name, phones[id].orEmpty().sortedBy { it.first }.map { it.second })
        }
    }
}
