package care.core

enum class MatchMode { FFA, SQUAD }
enum class Phase { LOBBY, RUNNING, ENDED }

/** How players are recognised by each other's cameras. VISUAL is marker-free body/appearance matching; MARKER is retained temporarily for comparison. */
enum class IdMode { MARKER, VISUAL }

/** Tracking / detection confidence. Thresholds live in TrackingConfig and are UNMEASURED defaults. */
enum class Confidence(val level: Int, val label: String) {
    LOST(0, "Lost"), LOW(1, "Low"), MEDIUM(2, "Medium"), HIGH(3, "High");

    companion object {
        fun fromLevel(l: Int): Confidence = values().firstOrNull { it.level == l } ?: LOST
    }
}

data class MatchSettings(
    val mode: MatchMode = MatchMode.SQUAD,
    val durationSec: Int = 600,
    val scoreLimit: Int = 25,
    /** 0 = no respawn (match can end when only one team / player is left). */
    val respawnSec: Int = 10,
    val friendlyFire: Boolean = false,
    /** Physical marker side length in centimetres; used for distance estimation. */
    val markerSizeCm: Int = 30,
    val maxPlayers: Int = 24,
    val teamCount: Int = 2,
    val idMode: IdMode = IdMode.MARKER,
    /** Visual mode only: hits beyond this (estimated) distance are rejected. Body-height distance is rough, so this is a cap, not a measurement. */
    val visualMaxRangeM: Int = 12,
    /** Armory Rules: true = Even Footing (attachments do not change AIM zoom). */
    val evenFooting: Boolean = false,
    /** Milestone S primary Visual ID flow: every live player self-enrolls and shares their numeric profile. False is manual-registration fallback. */
    val selfEnrollRequired: Boolean = true
) {
    fun toFields(): Array<Pair<String, Any>> = arrayOf(
        "mode" to mode.name, "dur" to durationSec, "limit" to scoreLimit, "resp" to respawnSec,
        "ff" to friendlyFire, "msz" to markerSizeCm, "max" to maxPlayers, "teams" to teamCount,
        "idm" to idMode.name, "vrng" to visualMaxRangeM, "even" to evenFooting, "self" to selfEnrollRequired
    )

    companion object {
        fun from(m: Message): MatchSettings {
            val d = MatchSettings()
            return MatchSettings(
                mode = runCatching { MatchMode.valueOf(m.str("mode", d.mode.name)) }.getOrDefault(d.mode),
                durationSec = m.int("dur", d.durationSec).coerceIn(30, 7200),
                scoreLimit = m.int("limit", d.scoreLimit).coerceIn(1, 999),
                respawnSec = m.int("resp", d.respawnSec).coerceIn(0, 120),
                friendlyFire = m.bool("ff", d.friendlyFire),
                markerSizeCm = m.int("msz", d.markerSizeCm).coerceIn(3, 200),
                maxPlayers = m.int("max", d.maxPlayers).coerceIn(2, 24),
                teamCount = m.int("teams", d.teamCount).coerceIn(2, 4),
                idMode = runCatching { IdMode.valueOf(m.str("idm", d.idMode.name)) }.getOrDefault(d.idMode),
                visualMaxRangeM = m.int("vrng", d.visualMaxRangeM).coerceIn(3, 60),
                evenFooting = m.bool("even", d.evenFooting),
                selfEnrollRequired = m.bool("self", d.selfEnrollRequired)
            )
        }
    }
}

object PlayerRules {
    const val MAX_HP = 100
    const val START_SHIELD = 0               // data-driven; shield absorbs damage first
    const val RESPAWN_INVULN_MS = 3000L
    const val ASSIST_WINDOW_MS = 8000L
    const val SWITCH_COOLDOWN_MS = 700L
    const val FIRE_TOLERANCE_MS = 60L
    const val MAX_EVENT_AGE_MS = 2500L
    const val HOST_TIMEOUT_MS = 8000L
    val TEAM_NAMES = arrayOf("Free", "Blue", "Red", "Green", "Yellow")
    // Milestone G combat rules (Ajmal confirmed starting counts; other values are
    // documented defaults open to his adjustment after phone testing)
    const val START_GRENADES = 2
    const val START_FLASH = 1
    const val START_SMOKE = 1
    const val FLASH_WHITEOUT_MS = 2200L
    const val SMOKE_CLOUD_MS = 6000L
    const val START_MEDICAL = 3
    const val GRENADE_DAMAGE = 70
    const val GRENADE_MAX_RANGE_M = 25.0
    const val GRENADE_FUSE_MS = 1200L
    const val GRENADE_COOLDOWN_MS = 3000L
    const val MEDICAL_HEAL = 50
    const val MEDICAL_CHANNEL_MS = 3000L
    const val STAMINA_MAX = 100.0
    const val STAMINA_DRAIN_PER_SEC = 20.0
    const val STAMINA_REGEN_PER_SEC = 12.0
    // Milestone H multiplayer hardening
    const val MAX_EVENTS_PER_SEC = 30
    const val RECONNECT_GRACE_MS = 60_000L
}

class PlayerState(val id: Int, val token: String) {
    var name = "Player"
    var team = 0
    var ready = false
    /** Visual mode: this player explicitly agreed to visual registration by the other phones. Withdrawable at any time. */
    var visualConsent = false
    /** Milestone S: host has accepted and distributed this player's self-enrollment profile. */
    var selfEnrolled = false
    var selfProfileViews = 0
    var selfProfileChecksum = ""
    var connected = true
    var primary = WeaponCatalog.DEFAULT_PRIMARY
    var hp = PlayerRules.MAX_HP
    var shield = PlayerRules.START_SHIELD
    val ammo = IntArray(2)
    var activeSlot = 0
    var reloadUntil = 0L
    var reloadSlot = 0
    var nextFireAt = 0L
    var alive = true
    var respawnAt = 0L
    var invulnUntil = 0L
    var kills = 0
    var deaths = 0
    var assists = 0
    var lastSeq = 0L
    var clockOffsetMin = Long.MAX_VALUE
    var lastRxMs = 0L
    val damagers = HashMap<Int, Long>()
    var grenades = PlayerRules.START_GRENADES
    var flashbangs = PlayerRules.START_FLASH
    var smokes = PlayerRules.START_SMOKE
    var medical = PlayerRules.START_MEDICAL
    var grenadeReadyAt = 0L
    var healUntil = 0L
    var sprinting = false
    var stamina = PlayerRules.STAMINA_MAX
    var rejectedEvents = 0
    var reconnects = 0
    var eventWindowStart = 0L
    var eventWindowCount = 0
    var disconnectedAt = 0L

    /** Weapon id in slot 0 (primary) or 1 (sidearm). */
    fun weaponId(slot: Int): String = if (slot == 0) primary else WeaponCatalog.SIDEARM_ID
}

/** Message the host wants delivered: to a player id or Proto.ALL. */
class Outbound(val to: Int, val msg: Message)
