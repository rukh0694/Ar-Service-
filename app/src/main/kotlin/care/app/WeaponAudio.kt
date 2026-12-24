package care.app

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.SoundPool
import kotlin.random.Random

/**
 * Milestone L layered weapon/action audio: original synthesized sounds
 * (tools/generate_sounds.py, no samples or commercial audio) through SoundPool.
 * Every weapon has distinct fire, reload, draw and inspect sounds; small pitch
 * variation stops repeated shots sounding identical.
 */
class WeaponAudio(private val ctx: Context, private val prefs: Prefs) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(12)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val ids = HashMap<String, Int>()
    @Volatile private var loaded = 0

    init {
        pool.setOnLoadCompleteListener { _, _, status -> if (status == 0) loaded++ }
        val names = mutableListOf(
            "reload", "empty", "switch", "ads_in", "ads_out", "hit", "elim",
            "grenade", "grenade_throw", "heal", "heal_start"
        )
        for (w in listOf("rifle", "sniper", "pistol", "shotgun")) {
            names += listOf("fire_$w", "reload_$w", "draw_$w", "inspect_$w")
        }
        for (name in names) {
            try {
                val afd: AssetFileDescriptor = ctx.assets.openFd("sounds/$name.wav")
                ids[name] = pool.load(afd, 1)
                afd.close()
            } catch (t: Throwable) {
                Diag.log("audio", "sound $name missing: ${t.message}")
            }
        }
    }

    private fun play(name: String, volume: Float = 1f, varyPitch: Boolean = false) {
        if (!prefs.audio) return
        val id = ids[name] ?: return
        val rate = if (varyPitch) Random.nextFloat() * 0.06f + 0.97f else 1f
        pool.play(id, volume, volume, 1, 0, rate)
    }

    fun fire(weaponId: String) = play("fire_$weaponId", 1f, varyPitch = true)
    fun reload(weaponId: String) = play("reload_$weaponId", 0.9f)
    fun draw(weaponId: String) = play("draw_$weaponId", 0.8f)
    fun inspect(weaponId: String) = play("inspect_$weaponId", 0.8f)
    fun empty() = play("empty", 0.75f, varyPitch = true)
    fun switchWeapon(newWeaponId: String) {
        play("switch", 0.65f)
        draw(newWeaponId)
    }
    fun ads(on: Boolean) = play(if (on) "ads_in" else "ads_out", 0.45f)
    fun hit() = play("hit", 0.65f, varyPitch = true)
    fun elim() = play("elim", 0.85f)
    fun grenadeThrow() = play("grenade_throw", 0.85f)
    fun grenadeBoom() = play("grenade", 1f)
    fun healStart() = play("heal_start", 0.75f)
    fun heal() = play("heal", 0.75f)

    fun release() { pool.release() }
}
