package care.visual

import java.security.MessageDigest
import java.util.Base64
import kotlin.math.roundToInt

/**
 * Milestone S self-enrollment profile.
 *
 * A player registers only their own body on their own phone. The shareable package contains
 * quantized numeric appearance descriptors only: no photo, no video, no face points/geometry,
 * no name and no persistent account identifier. It is bound to one match code, carries explicit
 * consent, creation/expiry times and a SHA-256 checksum, and is kept memory-only by CARE.
 *
 * Transport is deliberately separate from this package. Milestone S distributes it through the
 * existing local Wi-Fi host connection. The same signed-by-checksum package format can later be
 * carried by an authenticated CARE internet relay without changing matching; no third-party
 * public relay is used because appearance descriptors must not be sent to random services.
 */
class SelfProfile(
    val playerId: Int,
    val matchCode: String,
    val consent: Boolean,
    val createdMs: Long,
    val expiresMs: Long,
    val views: List<Pair<RegistrationView, AppearanceDescriptor>>,
    val checksum: String
) {
    val viewCount: Int get() = views.size
    fun isUsable(nowMs: Long, expectedMatchCode: String): Boolean =
        consent && playerId >= 0 && matchCode.equals(expectedMatchCode, true) &&
            views.size >= SelfEnrollment.MIN_VIEWS && expiresMs > nowMs && createdMs <= nowMs + 300_000L
}

object SelfEnrollment {
    const val FORMAT_VERSION = 1
    const val MIN_VIEWS = 3
    const val RECOMMENDED_VIEWS = 5
    const val DEFAULT_TTL_MS = 6L * 60L * 60L * 1000L
    private const val PREFIX = "CARESELF"

    fun create(
        playerId: Int,
        matchCode: String,
        consent: Boolean,
        views: List<Pair<RegistrationView, AppearanceDescriptor>>,
        nowMs: Long,
        ttlMs: Long = DEFAULT_TTL_MS
    ): String? {
        if (!consent || playerId < 0 || matchCode.isBlank()) return null
        val clean = views.distinctBy { it.first }
            .filter { it.second.features.size == AppearanceDescriptor.SIZE && it.second.features.any { v -> v > 0f } }
            .sortedBy { it.first.ordinal }
        if (clean.size < MIN_VIEWS) return null
        val expires = nowMs + ttlMs.coerceIn(60_000L, DEFAULT_TTL_MS)
        val payload = buildString {
            append(PREFIX).append('.').append(FORMAT_VERSION)
            append('.').append(playerId)
            append('.').append(matchCode.uppercase())
            append('.').append(if (consent) 1 else 0)
            append('.').append(nowMs)
            append('.').append(expires)
            append('.').append(clean.size)
            for ((view, descriptor) in clean) {
                append('.').append(view.ordinal).append(':').append(encodeDescriptor(descriptor))
            }
        }
        return payload + "." + checksum(payload)
    }

    fun decode(encoded: String): SelfProfile? {
        return try {
            if (encoded.length !in 100..12000) return null
            val lastDot = encoded.lastIndexOf('.')
            if (lastDot <= 0) return null
            val payload = encoded.substring(0, lastDot)
            val sum = encoded.substring(lastDot + 1)
            if (sum.length != 64 || !constantTimeEquals(sum, checksum(payload))) return null
            val p = payload.split('.')
            if (p.size < 8 || p[0] != PREFIX || p[1].toInt() != FORMAT_VERSION) return null
            val playerId = p[2].toInt()
            val matchCode = p[3]
            val consent = p[4] == "1"
            val created = p[5].toLong()
            val expires = p[6].toLong()
            val count = p[7].toInt()
            if (playerId < 0 || matchCode.isBlank() || count !in MIN_VIEWS..RegistrationView.values().size) return null
            if (p.size != 8 + count || expires <= created || expires - created > DEFAULT_TTL_MS + 300_000L) return null
            val views = ArrayList<Pair<RegistrationView, AppearanceDescriptor>>()
            val seen = HashSet<Int>()
            for (i in 0 until count) {
                val item = p[8 + i]
                val colon = item.indexOf(':')
                if (colon <= 0) return null
                val ordinal = item.substring(0, colon).toInt()
                if (ordinal !in RegistrationView.values().indices || !seen.add(ordinal)) return null
                val descriptor = decodeDescriptor(item.substring(colon + 1)) ?: return null
                views.add(RegistrationView.values()[ordinal] to descriptor)
            }
            SelfProfile(playerId, matchCode, consent, created, expires, views, sum)
        } catch (_: Exception) {
            null
        }
    }

    fun checksum(payload: String): String =
        MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }

    /**
     * 8-bit quantization relative to each descriptor's maximum. Cosine matching is scale
     * invariant, and tests verify the quantized profile still matches the original appearance
     * while similar-player ambiguity remains UNKNOWN through the normal matcher.
     */
    private fun encodeDescriptor(d: AppearanceDescriptor): String {
        val max = d.features.maxOrNull() ?: 0f
        if (max <= 0f) return ""
        val bytes = ByteArray(4 + d.features.size)
        val bits = java.lang.Float.floatToIntBits(max)
        bytes[0] = (bits ushr 24).toByte(); bytes[1] = (bits ushr 16).toByte()
        bytes[2] = (bits ushr 8).toByte(); bytes[3] = bits.toByte()
        for (i in d.features.indices) {
            bytes[4 + i] = ((d.features[i].coerceAtLeast(0f) / max) * 255f).roundToInt().coerceIn(0, 255).toByte()
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun decodeDescriptor(s: String): AppearanceDescriptor? {
        val bytes = try { Base64.getUrlDecoder().decode(s) } catch (_: Exception) { return null }
        if (bytes.size != 4 + AppearanceDescriptor.SIZE) return null
        val bits = ((bytes[0].toInt() and 0xFF) shl 24) or ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
        val max = java.lang.Float.intBitsToFloat(bits)
        if (!max.isFinite() || max <= 0f || max > 10f) return null
        val f = FloatArray(AppearanceDescriptor.SIZE)
        for (i in f.indices) f[i] = (bytes[4 + i].toInt() and 0xFF) / 255f * max
        if (f.none { it > 0f }) return null
        return AppearanceDescriptor(f)
    }
}
