package care.core

import java.util.Locale

/**
 * Compact, versioned, text-based wire message:  TYPE|key=value|key=value
 * Values are percent-escaped so '|', '=', '%', CR and LF never appear raw.
 * Plain text (not JSON) keeps the codec dependency-free and unit-testable on a normal JVM.
 */
class Message(val type: String, val fields: Map<String, String> = emptyMap()) {

    fun str(key: String, default: String = ""): String = fields[key] ?: default
    fun int(key: String, default: Int = 0): Int = fields[key]?.toIntOrNull() ?: default
    fun long(key: String, default: Long = 0L): Long = fields[key]?.toLongOrNull() ?: default
    fun dbl(key: String, default: Double = 0.0): Double = fields[key]?.toDoubleOrNull() ?: default
    fun bool(key: String, default: Boolean = false): Boolean = fields[key]?.let { it == "1" } ?: default
    fun has(key: String): Boolean = fields.containsKey(key)

    fun encode(): String {
        val sb = StringBuilder(64)
        sb.append(escape(type))
        for ((k, v) in fields) {
            sb.append('|').append(escape(k)).append('=').append(escape(v))
        }
        return sb.toString()
    }

    override fun toString(): String = encode()

    companion object {
        fun of(type: String, vararg pairs: Pair<String, Any>): Message {
            val m = LinkedHashMap<String, String>(pairs.size * 2)
            for ((k, v) in pairs) m[k] = render(v)
            return Message(type, m)
        }

        private fun render(v: Any): String = when (v) {
            is Boolean -> if (v) "1" else "0"
            is Double -> fmt(v, 3)
            is Float -> fmt(v.toDouble(), 3)
            else -> v.toString()
        }

        fun fmt(d: Double, decimals: Int): String = String.format(Locale.US, "%.${decimals}f", d)

        /** Returns null for malformed or oversized input; never throws. */
        fun decode(line: String): Message? {
            if (line.isEmpty() || line.length > Proto.MAX_LINE) return null
            val parts = line.split('|')
            val type = unescape(parts[0]) ?: return null
            if (type.isEmpty()) return null
            val map = LinkedHashMap<String, String>()
            for (i in 1 until parts.size) {
                val p = parts[i]
                val eq = p.indexOf('=')
                if (eq <= 0) return null
                val k = unescape(p.substring(0, eq)) ?: return null
                val v = unescape(p.substring(eq + 1)) ?: return null
                map[k] = v
            }
            return Message(type, map)
        }

        fun escape(s: String): String {
            var needs = false
            for (c in s) if (c == '%' || c == '|' || c == '=' || c == '\n' || c == '\r') { needs = true; break }
            if (!needs) return s
            val sb = StringBuilder(s.length + 8)
            for (c in s) {
                when (c) {
                    '%' -> sb.append("%25")
                    '|' -> sb.append("%7C")
                    '=' -> sb.append("%3D")
                    '\n' -> sb.append("%0A")
                    '\r' -> sb.append("%0D")
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        fun unescape(s: String): String? {
            if (s.indexOf('%') < 0) return s
            val sb = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '%') {
                    if (i + 3 > s.length) return null
                    val code = s.substring(i + 1, i + 3)
                    when (code.uppercase()) {
                        "25" -> sb.append('%')
                        "7C" -> sb.append('|')
                        "3D" -> sb.append('=')
                        "0A" -> sb.append('\n')
                        "0D" -> sb.append('\r')
                        else -> return null
                    }
                    i += 3
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
    }
}

/** Protocol constants. Bump VERSION whenever a message layout changes incompatibly. */
object Proto {
    const val VERSION = 4
    const val MAX_LINE = 16384
    const val TCP_PORT = 47821
    const val DISCOVERY_PORT = 47822
    const val ALL = -1

    // client -> host
    const val JOIN = "JOIN"
    const val LOBBY = "LOBBY"
    const val PING = "PING"
    const val FIRE = "FIRE"
    const val RELOAD = "RELOAD"
    const val SWITCH = "SWITCH"
    const val GRENADE = "GRENADE"
    const val GEAR = "GEAR"
    const val MEDICAL = "MEDICAL"
    const val SPRINT = "SPRINT"
    const val LEAVE = "LEAVE"
    const val PROFILE = "PROFILE"
    const val PROFILE_DELETE = "PROFILEDEL"

    // host -> client
    const val WELCOME = "WELCOME"
    const val REJECT = "REJECT"
    const val PONG = "PONG"
    const val SNAP = "SNAP"
    const val ACK = "ACK"
    const val HIT = "HIT"
    const val ELIM = "ELIM"
    const val SPAWN = "SPAWN"
    const val START = "START"
    const val END = "END"
    const val INFO = "INFO"
    const val BOOM = "BOOM"
    const val GEAR_FX = "GEARFX"
    const val HEAL = "HEAL"
    const val PROFILE_SYNC = "PROFILESYN"
}
