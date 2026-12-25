package care.core

import kotlin.math.*
import kotlin.random.Random

/** Milestone Q Solo Mode: original CARE skybot-wave logic (no copied names/assets). */
enum class SoloDifficulty(val label: String, val hpMul: Double, val dmgMul: Double, val countBonus: Int, val rewardMul: Double) {
    EASY("Easy", 0.75, 0.65, 0, 0.8),
    NORMAL("Normal", 1.0, 1.0, 1, 1.0),
    HARD("Hard", 1.35, 1.35, 2, 1.45)
}
enum class SkybotKind(val label: String, val hp: Int, val damage: Int, val speed: Double, val score: Int, val radiusDeg: Double, val attackMs: Long) {
    SCOUT("Scout", 45, 6, 1.15, 100, 3.4, 2600),
    WEAVER("Weaver", 70, 8, 0.95, 150, 3.8, 2400),
    STRIKER("Striker", 95, 13, 0.8, 220, 4.2, 2100),
    BULWARK("Bulwark", 220, 16, 0.45, 350, 5.6, 3000),
    BOSS("Aegis Prime", 850, 24, 0.38, 1500, 8.5, 1800)
}
enum class SoloPowerup(val label: String) { PATCH("Patch +40 HP"), SHIELD("Shield +50"), RAPID("Rapid fire 12s"), OVERCHARGE("Double damage 12s") }
enum class SoloPhase { COUNTDOWN, RUNNING, WAVE_CLEAR, GAME_OVER, VICTORY }

class Skybot(val id: Int, val kind: SkybotKind, var heading: Double, var elevation: Double, var distM: Double, maxHpIn: Int) {
    val maxHp = maxHpIn
    var hp = maxHpIn
    var ageMs = 0L
    var nextAttackAt = 0L
    var flashUntil = 0L
    val alive get() = hp > 0
    val boss get() = kind == SkybotKind.BOSS
}

data class SoloHit(val skybot: Skybot, val damage: Int, val killed: Boolean, val powerup: SoloPowerup?)
data class SoloEvent(val kind: String, val text: String, val atMs: Long)

class SoloEngine(
    val difficulty: SoloDifficulty = SoloDifficulty.NORMAL,
    private val random: Random = Random.Default,
    val totalWaves: Int = 10
) {
    var phase = SoloPhase.COUNTDOWN; private set
    var wave = 0; private set
    var hp = 500; private set
    var shield = 0; private set
    var score = 0; private set
    var kills = 0; private set
    var shots = 0; private set
    var hits = 0; private set
    var startedAt = 0L; private set
    var endedAt = 0L; private set
    var rapidUntil = 0L; private set
    var overchargeUntil = 0L; private set
    val skybots = ArrayList<Skybot>()
    val events = ArrayList<SoloEvent>()
    private var nextId = 1
    private var spawnQueue = ArrayList<SkybotKind>()
    private var nextSpawnAt = 0L
    private var phaseUntil = 0L
    private var baseHeading = 0.0
    private var lastTick = 0L
    var personBlock = false

    fun start(now: Long, heading: Double) {
        startedAt = now; lastTick = now; baseHeading = heading
        phase = SoloPhase.COUNTDOWN; phaseUntil = now + 3000
        events += SoloEvent("info", "Get ready — turn to aim", now)
    }
    fun elapsedMs(now: Long) = if (endedAt > 0) endedAt - startedAt else max(0, now - startedAt)
    fun accuracy() = if (shots == 0) 0 else hits * 100 / shots
    fun rewards(): Pair<Int, Int> {
        val xp = ((score / 10 + kills * 25 + wave * 40) * difficulty.rewardMul).roundToInt()
        val coins = ((kills * 6 + wave * 12 + if (phase == SoloPhase.VICTORY) 80 else 0) * difficulty.rewardMul).roundToInt()
        return xp to coins
    }
    fun waveComposition(w: Int): List<SkybotKind> {
        if (w % 5 == 0) return listOf(SkybotKind.BOSS) + List(2 + w / 5) { if (it % 2 == 0) SkybotKind.SCOUT else SkybotKind.WEAVER }
        val n = 4 + w + difficulty.countBonus
        return List(n) { i -> when {
            w >= 3 && i % 7 == 6 -> SkybotKind.BULWARK
            w >= 2 && i % 4 == 3 -> SkybotKind.STRIKER
            i % 3 == 2 -> SkybotKind.WEAVER
            else -> SkybotKind.SCOUT
        } }
    }
    private fun beginWave(now: Long) {
        wave++
        spawnQueue = ArrayList(waveComposition(wave))
        nextSpawnAt = now
        phase = SoloPhase.RUNNING
        events += SoloEvent("wave", if (wave % 5 == 0) "BOSS WAVE $wave" else "WAVE $wave", now)
    }
    private fun spawn(now: Long, heading: Double) {
        val kind = spawnQueue.removeAt(0)
        val hpMul = difficulty.hpMul * (1.0 + (wave - 1) * 0.09)
        val d = Skybot(nextId++, kind,
            Orientation.normDeg(heading + random.nextDouble(-65.0, 65.0)),
            random.nextDouble(-4.0, 24.0),
            if (kind == SkybotKind.BOSS) 14.0 else random.nextDouble(9.0, 16.0),
            max(1, (kind.hp * hpMul).roundToInt()))
        d.nextAttackAt = now + kind.attackMs + random.nextLong(0, 900)
        skybots += d
    }
    /** Advance simulation. Returns player damage taken this tick. */
    fun tick(now: Long, heading: Double): Int {
        if (phase == SoloPhase.GAME_OVER || phase == SoloPhase.VICTORY) return 0
        val dt = (now - lastTick).coerceIn(0, 100) / 1000.0
        lastTick = now
        if (personBlock) return 0
        when (phase) {
            SoloPhase.COUNTDOWN -> if (now >= phaseUntil) beginWave(now)
            SoloPhase.WAVE_CLEAR -> if (now >= phaseUntil) {
                if (wave >= totalWaves) { phase = SoloPhase.VICTORY; endedAt = now; events += SoloEvent("end", "VICTORY", now) }
                else beginWave(now)
            }
            SoloPhase.RUNNING -> {
                val maxAlive = if (wave % 5 == 0) 4 else 6
                if (spawnQueue.isNotEmpty() && skybots.count { it.alive } < maxAlive && now >= nextSpawnAt) {
                    spawn(now, heading); nextSpawnAt = now + 1100
                }
                var damage = 0
                for (d in skybots) {
                    if (!d.alive) continue
                    d.ageMs += (dt * 1000).toLong()
                    val weave = if (d.kind == SkybotKind.WEAVER) sin(d.ageMs / 420.0) * 7.0 else sin(d.ageMs / 900.0 + d.id) * 2.0
                    d.heading = Orientation.normDeg(d.heading + weave * dt)
                    d.elevation = (d.elevation + sin(d.ageMs / 650.0 + d.id * 2) * 3.0 * dt).coerceIn(-8.0, 32.0)
                    val minDist = if (d.boss) 7.0 else 4.5
                    if (d.distM > minDist) d.distM -= d.kind.speed * dt * (1.0 + wave * 0.04)
                    if (now >= d.nextAttackAt) {
                        d.nextAttackAt = now + d.kind.attackMs
                        val raw = max(1, (d.kind.damage * difficulty.dmgMul * (1.0 + wave * 0.05)).roundToInt())
                        val absorbed = min(shield, raw); shield -= absorbed
                        val dealt = raw - absorbed; hp -= dealt; damage += dealt
                        events += SoloEvent("damage", "${d.kind.label} hit you -$dealt", now)
                    }
                }
                skybots.removeAll { !it.alive }
                if (hp <= 0) { hp = 0; phase = SoloPhase.GAME_OVER; endedAt = now; events += SoloEvent("end", "GAME OVER", now) }
                else if (spawnQueue.isEmpty() && skybots.isEmpty()) {
                    phase = SoloPhase.WAVE_CLEAR; phaseUntil = now + 2600
                    score += 250 * wave
                    events += SoloEvent("clear", "Wave $wave clear +${250 * wave}", now)
                }
                return damage
            }
            else -> {}
        }
        return 0
    }
    fun angularError(d: Skybot, heading: Double, elevation: Double): Double {
        var dh = abs(Orientation.normDeg(d.heading - heading + 180) - 180)
        val de = d.elevation - elevation
        return sqrt(dh * dh + de * de)
    }
    fun targetAt(heading: Double, elevation: Double, scopeZoom: Float = 1f): Skybot? =
        skybots.filter { it.alive }.minByOrNull { angularError(it, heading, elevation) }
            ?.takeIf { angularError(it, heading, elevation) <= it.kind.radiusDeg / max(1f, scopeZoom).toDouble() + 1.2 }
    fun shoot(now: Long, heading: Double, elevation: Double, weapon: WeaponDef, scopeZoom: Float = 1f): SoloHit? {
        if (phase != SoloPhase.RUNNING || personBlock) return null
        shots++
        val d = targetAt(heading, elevation, scopeZoom) ?: return null
        hits++
        var dmg = weapon.damageAt(min(d.distM, weapon.maxRange))
        if (dmg <= 0) dmg = max(1, weapon.damage / 4)
        if (now < overchargeUntil) dmg *= 2
        d.hp -= dmg; d.flashUntil = now + 180
        val killed = !d.alive
        var power: SoloPowerup? = null
        if (killed) {
            kills++; score += d.kind.score + wave * 10
            power = when {
                d.boss -> SoloPowerup.values()[random.nextInt(SoloPowerup.values().size)]
                random.nextDouble() < 0.16 -> SoloPowerup.values()[random.nextInt(SoloPowerup.values().size)]
                else -> null
            }
            if (power != null) applyPowerup(now, power)
            events += SoloEvent("kill", "${d.kind.label} down +${d.kind.score + wave * 10}", now)
        }
        return SoloHit(d, dmg, killed, power)
    }
    fun applyPowerup(now: Long, p: SoloPowerup) {
        when (p) {
            SoloPowerup.PATCH -> hp = min(500, hp + 40)
            SoloPowerup.SHIELD -> shield = min(150, shield + 50)
            SoloPowerup.RAPID -> rapidUntil = now + 12000
            SoloPowerup.OVERCHARGE -> overchargeUntil = now + 12000
        }
        events += SoloEvent("power", p.label, now)
    }
    /** Grenade: splash damage around aim point. Flash: stuns skybots. Smoke: pauses attacks. */
    fun gear(now: Long, kind: String, heading: Double, elevation: Double): Int {
        if (phase != SoloPhase.RUNNING || personBlock) return 0
        var affected = 0
        when (kind) {
            "grenade" -> for (d in skybots.filter { it.alive && angularError(it, heading, elevation) <= 16.0 }) {
                d.hp -= 90; d.flashUntil = now + 250; affected++
                if (!d.alive) { kills++; score += d.kind.score }
            }
            "flash" -> for (d in skybots.filter { it.alive }) { d.nextAttackAt = max(d.nextAttackAt, now + 3500); affected++ }
            "smoke" -> for (d in skybots.filter { it.alive }) { d.nextAttackAt = max(d.nextAttackAt, now + 5000); d.distM += 1.5; affected++ }
        }
        skybots.removeAll { !it.alive }
        return affected
    }
    fun heal(amount: Int = 50) { hp = min(500, hp + amount) }
    fun remainingToSpawn() = spawnQueue.size
}
