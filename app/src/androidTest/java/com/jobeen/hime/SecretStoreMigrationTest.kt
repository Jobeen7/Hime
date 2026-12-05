// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.base.speech.cloud.KeystoreCrypto
import com.jobeen.hime.base.speech.cloud.KeystoreSecretStore
import com.jobeen.hime.base.speech.cloud.SharedPrefsStore
import com.jobeen.hime.data.ai.AiRepository
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.database.AppDatabase
import com.jobeen.hime.engine.rime.data.userdict.UserDictPrefs
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * G2-D5 合并的迁移仪器测试（需真机/模拟器，Keystore 只在真机／模拟器上可用）：
 * 旧条目（旧云端信封、旧单别名密文）首次访问仍可读出，且读后已迁到
 * 新信封／新命名空间别名，再读一次仍是原值。
 */
@RunWith(AndroidJUnit4::class)
class SecretStoreMigrationTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** 与旧版 KeystoreSecretStore 同写法造一条旧信封密文（同别名同密钥）。 */
    private fun encryptRaw(alias: String, plain: String): Pair<ByteArray, ByteArray> {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.getKey(alias, null) == null) {
            val generator =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generator.generateKey()
        }
        val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .getKey(alias, null)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return cipher.iv to cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun cloudSecret_legacyEnvelope_readableAndMigratedOnce() {
        val prefs = SharedPrefsStore(context, "secret_store_migration_test")
        val alias = "cloudvoice_p1_api_key"
        val (iv, ciphertext) = encryptRaw(alias, "sk-cloud-123")
        val legacy = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        prefs.putString("secret_$alias", legacy)
        val store = KeystoreSecretStore(prefs)
        try {
            // 旧条目仍可读出
            assertEquals("sk-cloud-123", store.get("p1", "api_key"))
            // 读后已迁到新信封
            val stored = prefs.getString("secret_$alias", null)
            assertNotNull(stored)
            assertTrue("stored should be new envelope, was: $stored", stored!!.startsWith("enc:v1:"))
            // 再读一次仍是原值（不二次迁移、不丢值）
            assertEquals("sk-cloud-123", store.get("p1", "api_key"))
        } finally {
            prefs.remove("secret_$alias")
        }
    }

    @Test
    fun aiToken_legacyAliasCiphertext_readableAndMigratedToNamespaceAlias() {
        val dbName = "secret_store_migration_ai_test"
        context.deleteDatabase(dbName)
        val roomDb = AppDatabase.createWithName(context, dbName)
        try {
            val legacyCipher = KeystoreCrypto.encrypt(KeystoreCrypto.LEGACY_ALIAS, "sk-legacy-token")
            assertNotNull(legacyCipher)
            runBlocking {
                roomDb.aiProviderDao().insert(
                    AIProvider(
                        id = "prov-legacy",
                        name = "Legacy",
                        baseURL = "https://example.com",
                        apiPath = "v1",
                        apiToken = legacyCipher!!,
                    )
                )
            }
            val repository = AiRepository(roomDb)
            // 旧别名密文仍可读出
            val providers = runBlocking { repository.getProviders() }
            assertEquals(
                "sk-legacy-token",
                providers.single { it.id == "prov-legacy" }.apiToken,
            )
            // 读后已加密回写到命名空间别名
            val stored = runBlocking { roomDb.aiProviderDao().getById("prov-legacy") }
                ?.apiToken.orEmpty()
            assertTrue("stored token should be encrypted, was: $stored", stored.startsWith("enc:v1:"))
            assertEquals("sk-legacy-token", KeystoreCrypto.decrypt(KeystoreCrypto.AI_ALIAS, stored))
            assertNull(KeystoreCrypto.decrypt(KeystoreCrypto.LEGACY_ALIAS, stored))
            // 再读一次仍是明文（不二次加密）
            assertEquals(
                "sk-legacy-token",
                runBlocking { repository.getProviderById("prov-legacy") }?.apiToken,
            )
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun webdavPassword_legacyAliasCiphertext_readableAndMigrated() {
        val prefs = context.getSharedPreferences("user_dict_sync", Context.MODE_PRIVATE)
        val legacyCipher = KeystoreCrypto.encrypt(KeystoreCrypto.LEGACY_ALIAS, "dav-secret")
        assertNotNull(legacyCipher)
        prefs.edit().putString("webdav_password", legacyCipher).commit()
        try {
            // 旧别名密文仍可读出
            assertEquals("dav-secret", UserDictPrefs.password)
            UserDictPrefs.migrateLegacyPasswordIfNeeded()
            assertEquals("dav-secret", UserDictPrefs.password)
            // 已迁到命名空间别名
            val stored = prefs.getString("webdav_password", "").orEmpty()
            assertEquals("dav-secret", KeystoreCrypto.decrypt(KeystoreCrypto.WEBDAV_ALIAS, stored))
            assertNull(KeystoreCrypto.decrypt(KeystoreCrypto.LEGACY_ALIAS, stored))
        } finally {
            prefs.edit().remove("webdav_password").commit()
        }
    }
}
