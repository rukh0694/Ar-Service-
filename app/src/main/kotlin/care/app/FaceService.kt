package care.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import care.core.MatchView
import care.face.FacePolicy
import care.face.TemplateBank
import care.face.BodyBank
import care.face.BodyDescriptor
import care.face.BodyViewKind
import care.face.TemplateCodec
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Face templates (embeddings only) encrypted at rest with an AES-256-GCM key that lives in the Android Keystore
 * (non-exportable). If the Keystore is unavailable nothing is written to disk (memory-only): never plaintext.
 */
class SecureTemplateStore(ctx: Context) {
    private val file = File(ctx.filesDir, "face_templates.enc")
    private val alias = "care_face_templates_v1"
    @Volatile var lastError: String? = null
        private set

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }

    fun save(plain: ByteArray): Boolean = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val data = c.iv + c.doFinal(plain)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(file)) { tmp.delete(); throw IllegalStateException("rename failed") }
        lastError = null; true
    } catch (t: Throwable) { lastError = t.message ?: t.javaClass.simpleName; Diag.log("face", "secure save failed (memory-only): $lastError"); false }
    finally { java.util.Arrays.fill(plain, 0) }

    fun load(): ByteArray? = try {
        if (!file.exists()) null else {
            val raw = file.readBytes()
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
            c.doFinal(raw, 12, raw.size - 12)
        }
    } catch (t: Throwable) { lastError = t.message; null }

    fun exists() = file.exists()

    /** Removes the file AND the Keystore key, so leftover ciphertext (backups, forensics) cannot be decrypted. */
    fun deleteAll() {
        try { file.delete() } catch (_: Throwable) {}
        try { File(file.parentFile, file.name + ".tmp").delete() } catch (_: Throwable) {}
        try { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias) } catch (_: Throwable) {}
    }
}

/** Owns the template bank, the shared face engine and every deletion path (consent withdrawal, leave, match end, stale purge). */
class FaceService(private val ctx: Context) {
    val bank = TemplateBank()
    /** Body-view Re-ID enrollments (Milestone D). Memory-only; deleted on consent withdrawal/leave/match end. */
    val bodyBank = BodyBank()
    val store = SecureTemplateStore(ctx)
    @Volatile var matchCode = ""
    private var createdMs = 0L
    private var engine: FaceEngine? = null
    private var engineUsers = 0

    @Synchronized fun acquireEngine(): FaceEngine {
        val e = engine ?: FaceEngine(ctx).also { engine = it }
        engineUsers++
        return e
    }

    @Synchronized fun releaseEngine() {
        if (engineUsers > 0) engineUsers--
        if (engineUsers == 0) { engine?.release(); engine = null }
    }

    /** Players who consented are the only ones allowed in the bank; everyone else's templates are deleted right away. */
    fun syncConsent(v: MatchView?) {
        val ids = v?.players?.filter { it.faceConsent && it.connected }?.map { it.id }?.toSet() ?: emptySet()
        val removed = bank.syncConsent(ids)
        bodyBank.syncConsent(ids)
        if (removed.isNotEmpty()) { Diag.log("face", "consent withdrawn/removed for $removed: templates deleted"); persist() }
    }

    fun enroll(playerId: Int, templates: List<FloatArray>, quality: Int): Boolean {
        val ok = bank.put(playerId, templates, quality)
        if (ok) { if (createdMs == 0L) createdMs = System.currentTimeMillis(); persist() }
        return ok
    }

    fun delete(playerId: Int) { bank.delete(playerId); bodyBank.delete(playerId); persist() }

    fun enrollBody(playerId: Int, kind: BodyViewKind, descriptor: BodyDescriptor): Boolean {
        if (!bank.isConsented(playerId)) return false // consent is mandatory for body views too
        bodyBank.put(playerId, kind, descriptor)
        return true
    }

    @Synchronized fun persist() {
        if (bank.isEmpty()) { store.deleteAll(); createdMs = 0L; return }
        val q = HashMap<Int, Int>(); for (id in bank.enrolledIds()) q[id] = bank.qualityOf(id) ?: 0
        store.save(TemplateCodec.encode(matchCode, createdMs, bank.snapshot(), q))
    }

    /** Deletes every template everywhere (memory, encrypted file, Keystore key). */
    @Synchronized fun purge(reason: String) {
        val had = !bank.isEmpty() || store.exists()
        bank.clear(); bodyBank.clear(); store.deleteAll(); createdMs = 0L
        if (had) Diag.log("face", "all face templates deleted ($reason)")
    }

    /** At app start: remove anything older than the retention limit or unreadable. A recent file is kept only for re-joining the same match. */
    fun purgeStale() {
        if (!store.exists()) return
        val d = store.load()?.let { TemplateCodec.decode(it) }
        if (d == null || System.currentTimeMillis() - d.createdMs > FacePolicy.MAX_AGE_MS) purge("stale at startup")
    }

    /** Re-joining a running match after an app restart: restore templates only if they belong to this match code. */
    fun restoreFor(code: String) {
        matchCode = code
        val d = store.load()?.let { TemplateCodec.decode(it) } ?: return
        if (d.matchCode != code || System.currentTimeMillis() - d.createdMs > FacePolicy.MAX_AGE_MS) { purge("different match"); return }
        bank.syncConsent(d.templates.keys)
        for ((id, t) in d.templates) bank.put(id, t, d.quality[id] ?: 0)
        createdMs = d.createdMs
        Diag.log("face", "restored ${d.templates.size} enrollment(s) for match $code")
    }
}
