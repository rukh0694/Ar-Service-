package care.app

import android.content.Context
import care.core.WeaponCatalog
import java.util.UUID

/** Local settings only. Nothing leaves the device. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("care_prefs", Context.MODE_PRIVATE)

    var playerName: String
        get() = sp.getString("name", null) ?: ("Player" + (100..999).random()).also { sp.edit().putString("name", it).apply() }
        set(v) = sp.edit().putString("name", v.trim().take(16).ifEmpty { "Player" }).apply()

    /** Random per-install id so a dropped player can re-attach to its slot. Not a hardware identifier. */
    val token: String
        get() = sp.getString("token", null) ?: UUID.randomUUID().toString().replace("-", "").also { sp.edit().putString("token", it).apply() }

    var weapon: String
        get() = sp.getString("weapon", WeaponCatalog.DEFAULT_PRIMARY) ?: WeaponCatalog.DEFAULT_PRIMARY
        set(v) = sp.edit().putString("weapon", v).apply()
    var weaponSkin: String
        get() = sp.getString("weapon_skin", "standard") ?: "standard"
        set(v) = sp.edit().putString("weapon_skin", v).apply()
    var graphics: String
        get() = sp.getString("graphics", "") ?: ""
        set(v) = sp.edit().putString("graphics", v).apply()
    var graphicsKApplied: Boolean
        get() = sp.getBoolean("graphics_k_applied", false)
        set(v) = sp.edit().putBoolean("graphics_k_applied", v).apply()
    var graphicsMApplied: Boolean
        get() = sp.getBoolean("graphics_m_applied", false)
        set(v) = sp.edit().putBoolean("graphics_m_applied", v).apply()
    var hudScale: Float
        get() = sp.getFloat("hud", 1.0f)
        set(v) = sp.edit().putFloat("hud", v).apply()

    /** Milestone N: per-button HUD editor placement. Null = original default position/size/opacity. */
    fun hudPlacement(key: String): HudPlacement? = HudPlacement.decode(sp.getString("hudctl_$key", null))
    fun saveHudPlacement(key: String, placement: HudPlacement) {
        sp.edit().putString("hudctl_$key", placement.encode()).apply()
    }
    fun resetHudLayout() {
        val e = sp.edit()
        for (spec in HudLayout.specs) e.remove("hudctl_${spec.key}")
        e.apply()
    }
    var vibration: Boolean
        get() = sp.getBoolean("vib", true)
        set(v) = sp.edit().putBoolean("vib", v).apply()
    var audio: Boolean
        get() = sp.getBoolean("audio", true)
        set(v) = sp.edit().putBoolean("audio", v).apply()
    var largeText: Boolean
        get() = sp.getBoolean("largetext", false)
        set(v) = sp.edit().putBoolean("largetext", v).apply()
    var showDiag: Boolean
        get() = sp.getBoolean("diag", false)
        set(v) = sp.edit().putBoolean("diag", v).apply()
    var safetyAccepted: Boolean
        get() = sp.getBoolean("safety", false)
        set(v) = sp.edit().putBoolean("safety", v).apply()
    var lastCode: String
        get() = sp.getString("lastcode", "") ?: ""
        set(v) = sp.edit().putString("lastcode", v).apply()
    var lastIp: String
        get() = sp.getString("lastip", "") ?: ""
        set(v) = sp.edit().putString("lastip", v).apply()
    var xp: Int get() = sp.getInt("xp",0); set(v)=sp.edit().putInt("xp",v).apply()
    var coins: Int get() = sp.getInt("coins",120); set(v)=sp.edit().putInt("coins",v).apply()
    var gearChoice: String get() = sp.getString("gear","grenade")?:"grenade"; set(v)=sp.edit().putString("gear",v).apply()
    fun attachment(slot:String):String = sp.getString("att_$slot", when(slot){"Optic"->"optic_holo";"Muzzle"->"muzzle_brake";"Magazine"->"mag_fast";"Grip"->"grip_slim";"Stock"->"stock_light";else->"laser_cyan"})?:"optic_holo"
    fun setAttachment(slot:String,id:String)=sp.edit().putString("att_$slot",id).apply()
    var markerCm: Int
        get() = sp.getInt("markercm", 30)
        set(v) = sp.edit().putInt("markercm", v).apply()

    /** Newest first; capped at 20 entries. Only the minimum needed for a results history. */
    fun history(): List<String> = (sp.getString("history", "") ?: "").split('\n').filter { it.isNotBlank() }
    fun addHistory(line: String) {
        val l = (listOf(line.replace('\n', ' ')) + history()).take(20)
        sp.edit().putString("history", l.joinToString("\n")).apply()
    }
    fun clearHistory() = sp.edit().remove("history").apply()
}
