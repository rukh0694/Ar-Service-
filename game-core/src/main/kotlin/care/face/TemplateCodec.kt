package care.face

import java.nio.ByteBuffer

/** Binary form of the template bank (before encryption). Contains only embeddings, never images. */
object TemplateCodec {
    private const val MAGIC = 0x43415246 // "CARF"
    private const val VERSION = 1

    class Decoded(val matchCode: String, val createdMs: Long, val templates: Map<Int, List<FloatArray>>, val quality: Map<Int, Int>)

    fun encode(matchCode: String, createdMs: Long, templates: Map<Int, List<FloatArray>>, quality: Map<Int, Int>): ByteArray {
        val code = matchCode.toByteArray(Charsets.UTF_8)
        var size = 4 + 4 + 8 + 4 + code.size + 4
        for ((_, l) in templates) size += 4 + 4 + 4 + 4 + l.sumOf { it.size * 4 }
        val b = ByteBuffer.allocate(size)
        b.putInt(MAGIC).putInt(VERSION).putLong(createdMs).putInt(code.size).put(code).putInt(templates.size)
        for ((id, l) in templates) {
            val dim = l.firstOrNull()?.size ?: 0
            b.putInt(id).putInt(quality[id] ?: 0).putInt(l.size).putInt(dim)
            for (v in l) for (f in v) b.putFloat(f)
        }
        return b.array()
    }

    /** Returns null for anything malformed (never throws). */
    fun decode(bytes: ByteArray): Decoded? = try {
        val b = ByteBuffer.wrap(bytes)
        if (b.int != MAGIC || b.int != VERSION) null else {
            val created = b.long
            val n = b.int
            if (n < 0 || n > 64) null else {
                val code = ByteArray(n).also { b.get(it) }.toString(Charsets.UTF_8)
                val count = b.int
                val out = HashMap<Int, List<FloatArray>>(); val q = HashMap<Int, Int>()
                var ok = count in 0..64
                if (ok) for (i in 0 until count) {
                    val id = b.int; val quality = b.int; val m = b.int; val dim = b.int
                    if (m !in 0..64 || dim !in 0..1024) { ok = false; break }
                    out[id] = List(m) { FloatArray(dim) { b.float } }; q[id] = quality
                }
                if (ok) Decoded(code, created, out, q) else null
            }
        }
    } catch (_: Exception) { null }
}
