package care.core

/**
 * Milestone M: original maximum-detail 3D weapon models, defined as named parts in code and
 * rendered by a real-time OpenGL ES renderer in the app layer. These are genuine 3D
 * geometry (boxes and cylinders with position, size, rotation and material colour),
 * not 2D images, sprites or Canvas drawings. No commercial-game assets are used.
 *
 * Coordinate system (weapon local space, metres-ish): +Z toward the shooter,
 * -Z down the barrel, +Y up, +X right. The renderer places the group in first person.
 */
enum class PartShape { BOX, CYLINDER, SPHERE }

class WeaponPart(
    val name: String,
    val shape: PartShape,
    val x: Float, val y: Float, val z: Float,
    /** BOX: width/height/depth. CYLINDER: radius/radius/length (axis along Z). */
    val sx: Float, val sy: Float, val sz: Float,
    val rotX: Float = 0f, val rotY: Float = 0f, val rotZ: Float = 0f,
    /** ARGB material colour. */
    val color: Int,
    /** Renderer material: 0 polymer, 1 metal, 2 rubber, 3 lens, 4 emissive, 5 glove, 6 sleeve. */
    val material: Int = 0
)

class WeaponModel(
    val weaponId: String,
    val parts: List<WeaponPart>,
    /** Sight height above the receiver centre, for ADS alignment in Milestone F. */
    val sightY: Float,
    val hasOptic: Boolean,
    /** Recoil kick strength (presentation only; tuned per weapon). */
    val recoil: Float,
    /** Muzzle position in weapon-local space, used for flash/tracer effects. */
    val muzzleX: Float = 0f,
    val muzzleY: Float = 0f,
    val muzzleZ: Float = -0.65f,
    val family: String = weaponId
) {
    val partNames: List<String> get() = parts.map { it.name }
}

object WeaponModels {
    private const val BODY = 0xFF2B3440.toInt()
    private const val DARK = 0xFF11161D.toInt()
    private const val METAL = 0xFF5A6673.toInt()
    private const val GRIP = 0xFF24211E.toInt()
    private const val ACCENT = 0xFF9A642E.toInt()
    private const val LENS = 0xFF19B8E6.toInt()
    private const val GLOW_CYAN = 0xFF22E6FF.toInt()
    private const val GLOW_ORANGE = 0xFFFF8A2A.toInt()
    private const val GLOW_VIOLET = 0xFF9B6BFF.toInt()
    private const val GLOVE = 0xFF1E3A3A.toInt()
    private const val SLEEVE = 0xFF17283D.toInt()
    private const val BRASS = 0xFFC9973F.toInt()

    private fun box(name: String, x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float,
                    color: Int = BODY, rotX: Float = 0f, rotZ: Float = 0f, material: Int = 0) =
        WeaponPart(name, PartShape.BOX, x, y, z, sx, sy, sz, rotX = rotX, rotZ = rotZ, color = color, material = material)

    private fun cyl(name: String, x: Float, y: Float, z: Float, r: Float, len: Float,
                    color: Int = METAL, rotX: Float = 0f, rotY: Float = 0f, rotZ: Float = 0f, material: Int = 1) =
        WeaponPart(name, PartShape.CYLINDER, x, y, z, r, r, len, rotX = rotX, rotY = rotY, rotZ = rotZ, color = color, material = material)

    private fun sphere(name: String, x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float,
                       color: Int = DARK, material: Int = 5) =
        WeaponPart(name, PartShape.SPHERE, x, y, z, rx, ry, rz, color = color, material = material)

    private fun railSlots(prefix: String, y: Float, zStart: Float, count: Int, glow: Int): List<WeaponPart> =
        (0 until count).map { i ->
            box("${prefix}_rail_slot_$i", 0f, y, zStart - i * 0.032f, 0.052f, 0.012f, 0.016f,
                if (i % 4 == 0) glow else DARK, material = if (i % 4 == 0) 4 else 1)
        }

    private fun sideVents(prefix: String, x: Float, y: Float, zStart: Float, count: Int): List<WeaponPart> =
        (0 until count).flatMap { i ->
            listOf(
                box("${prefix}_vent_l_$i", -x, y, zStart - i * 0.045f, 0.006f, 0.018f, 0.026f, DARK, material = 1),
                box("${prefix}_vent_r_$i", x, y, zStart - i * 0.045f, 0.006f, 0.018f, 0.026f, DARK, material = 1)
            )
        }

    private fun gripRibs(prefix: String, y: Float, z: Float, count: Int): List<WeaponPart> =
        (0 until count).map { i ->
            box("${prefix}_grip_rib_$i", 0f, y - i * 0.018f, z + i * 0.006f, 0.047f, 0.008f, 0.058f, DARK,
                rotX = 18f, material = 2)
        }

    private fun screws(prefix: String, x: Float, y: Float, z: Float): List<WeaponPart> = listOf(
        cyl("${prefix}_screw_l", -x, y, z, 0.007f, 0.006f, BRASS, rotY = 90f),
        cyl("${prefix}_screw_r", x, y, z, 0.007f, 0.006f, BRASS, rotY = 90f)
    )

    /** Stylised gloved hand and sleeve. Original geometry; no copied character/arm asset. */
    private fun hand(prefix: String, x: Float, y: Float, z: Float, sleeveSide: Float): List<WeaponPart> {
        val parts = mutableListOf<WeaponPart>()
        parts += box("${prefix}_palm", x, y, z, 0.055f, 0.075f, 0.075f, GLOVE, rotX = 14f, rotZ = sleeveSide * 8f, material = 5)
        for (i in 0 until 4) {
            parts += cyl("${prefix}_finger_$i", x - sleeveSide * 0.012f, y + 0.026f - i * 0.018f,
                z - 0.035f, 0.0105f, 0.062f, GLOVE, rotY = 90f, material = 5)
        }
        parts += cyl("${prefix}_thumb", x + sleeveSide * 0.034f, y + 0.018f, z - 0.018f,
            0.011f, 0.07f, GLOVE, rotX = 42f, rotZ = sleeveSide * 24f, material = 5)
        parts += box("${prefix}_cuff", x + sleeveSide * 0.045f, y - 0.055f, z + 0.075f,
            0.075f, 0.075f, 0.09f, DARK, rotX = 18f, rotZ = sleeveSide * 12f, material = 2)
        parts += box("${prefix}_sleeve", x + sleeveSide * 0.105f, y - 0.13f, z + 0.19f,
            0.105f, 0.13f, 0.30f, SLEEVE, rotX = 24f, rotZ = sleeveSide * 18f, material = 6)
        parts += box("${prefix}_sleeve_stripe", x + sleeveSide * 0.105f, y - 0.085f, z + 0.12f,
            0.112f, 0.018f, 0.035f, GLOW_CYAN, rotX = 24f, rotZ = sleeveSide * 18f, material = 4)
        return parts
    }


    // --- Milestone M maximum-detail geometry ---------------------------------
    // Dense original micro-geometry: panel seams, fasteners, rail teeth, barrel
    // rings, grip texture, sight hardware, cables and glove/sleeve detail. These
    // are real 3D parts, not texture-only decoration.
    private fun panelSeams(prefix: String, x: Float, y: Float, zStart: Float, count: Int, glow: Int): List<WeaponPart> =
        (0 until count).flatMap { i ->
            val z = zStart - i * 0.026f
            listOf(
                box("${prefix}_panel_seam_l_$i", -x, y, z, 0.004f, 0.052f, 0.004f, DARK, material = 1),
                box("${prefix}_panel_seam_r_$i", x, y, z, 0.004f, 0.052f, 0.004f, DARK, material = 1),
                box("${prefix}_panel_tick_l_$i", -x, y + 0.032f, z, 0.004f, 0.006f, 0.014f,
                    if (i % 5 == 0) glow else METAL, material = if (i % 5 == 0) 4 else 1),
                box("${prefix}_panel_tick_r_$i", x, y + 0.032f, z, 0.004f, 0.006f, 0.014f,
                    if (i % 5 == 0) glow else METAL, material = if (i % 5 == 0) 4 else 1)
            )
        }

    private fun microBolts(prefix: String, x: Float, y: Float, zStart: Float, count: Int): List<WeaponPart> =
        (0 until count).flatMap { i ->
            val z = zStart - i * 0.041f
            val yy = y + if (i % 2 == 0) 0.018f else -0.018f
            listOf(
                cyl("${prefix}_micro_bolt_l_$i", -x, yy, z, 0.0045f, 0.005f, BRASS, rotY = 90f),
                cyl("${prefix}_micro_bolt_r_$i", x, yy, z, 0.0045f, 0.005f, BRASS, rotY = 90f),
                box("${prefix}_bolt_slot_l_$i", -x - 0.003f, yy, z, 0.002f, 0.002f, 0.007f, DARK, material = 1),
                box("${prefix}_bolt_slot_r_$i", x + 0.003f, yy, z, 0.002f, 0.002f, 0.007f, DARK, material = 1)
            )
        }

    private fun railTeeth(prefix: String, y: Float, zStart: Float, count: Int): List<WeaponPart> =
        (0 until count).map { i ->
            box("${prefix}_rail_tooth_$i", 0f, y, zStart - i * 0.020f, 0.046f, 0.010f, 0.009f,
                if (i % 2 == 0) METAL else DARK, material = 1)
        }

    private fun barrelRings(prefix: String, y: Float, zStart: Float, count: Int, radius: Float, glow: Int): List<WeaponPart> =
        (0 until count).map { i ->
            cyl("${prefix}_barrel_ring_$i", 0f, y, zStart - i * 0.030f, radius, 0.008f,
                if (i % 4 == 0) glow else METAL, material = if (i % 4 == 0) 4 else 1)
        }

    private fun gripTexture(prefix: String, x: Float, y: Float, z: Float, count: Int): List<WeaponPart> =
        (0 until count).flatMap { i ->
            val yy = y - i * 0.014f
            val zz = z + i * 0.004f
            listOf(
                box("${prefix}_grip_texture_l_$i", -x, yy, zz, 0.004f, 0.006f, 0.040f, DARK, rotX = 24f, material = 2),
                box("${prefix}_grip_texture_r_$i", x, yy, zz, 0.004f, 0.006f, 0.040f, DARK, rotX = 24f, material = 2),
                box("${prefix}_grip_diamond_l_$i", -x, yy - 0.006f, zz, 0.004f, 0.009f, 0.009f, GRIP, rotX = 45f, material = 2),
                box("${prefix}_grip_diamond_r_$i", x, yy - 0.006f, zz, 0.004f, 0.009f, 0.009f, GRIP, rotX = 45f, material = 2)
            )
        }

    private fun sightHardware(prefix: String, y: Float, z: Float, glow: Int): List<WeaponPart> = listOf(
        cyl("${prefix}_sight_knob_top", 0f, y + 0.052f, z, 0.014f, 0.018f, METAL, rotX = 90f),
        cyl("${prefix}_sight_knob_left", -0.040f, y + 0.018f, z, 0.012f, 0.016f, METAL, rotY = 90f),
        cyl("${prefix}_sight_knob_right", 0.040f, y + 0.018f, z, 0.012f, 0.016f, METAL, rotY = 90f),
        box("${prefix}_sight_hood_top", 0f, y + 0.043f, z - 0.018f, 0.058f, 0.008f, 0.070f, DARK, material = 1),
        box("${prefix}_sight_hood_left", -0.031f, y, z - 0.018f, 0.007f, 0.078f, 0.070f, DARK, material = 1),
        box("${prefix}_sight_hood_right", 0.031f, y, z - 0.018f, 0.007f, 0.078f, 0.070f, DARK, material = 1),
        box("${prefix}_sight_status_led", 0.034f, y - 0.030f, z + 0.020f, 0.006f, 0.008f, 0.018f, glow, material = 4),
        box("${prefix}_sight_battery_cap", -0.034f, y - 0.028f, z + 0.018f, 0.008f, 0.020f, 0.030f, METAL, material = 1),
        sphere("${prefix}_sight_lens_dome", 0f, y, z - 0.052f, 0.026f, 0.026f, 0.010f, LENS, material = 3)
    ) + (0 until 8).map { i ->
        box("${prefix}_sight_knurl_$i", kotlin.math.cos(i * Math.PI / 4).toFloat() * 0.016f,
            y + 0.052f + kotlin.math.sin(i * Math.PI / 4).toFloat() * 0.016f, z,
            0.004f, 0.004f, 0.020f, DARK, material = 1)
    }

    private fun sideCable(prefix: String, x: Float, y: Float, zStart: Float, count: Int, glow: Int): List<WeaponPart> =
        (0 until count).map { i ->
            val z = zStart - i * 0.032f
            val yy = y + kotlin.math.sin(i * 0.9).toFloat() * 0.006f
            cyl("${prefix}_cable_segment_$i", x, yy, z, 0.004f, 0.034f,
                if (i % 6 == 0) glow else DARK, rotX = kotlin.math.cos(i * 0.9).toFloat() * 10f,
                material = if (i % 6 == 0) 4 else 2)
        }

    private fun gloveDetail(prefix: String, x: Float, y: Float, z: Float, side: Float, glow: Int): List<WeaponPart> {
        val parts = mutableListOf<WeaponPart>()
        for (i in 0 until 4) {
            val fy = y + 0.026f - i * 0.018f
            parts += box("${prefix}_knuckle_pad_$i", x - side * 0.018f, fy, z - 0.045f,
                0.026f, 0.014f, 0.020f, DARK, rotZ = side * 10f, material = 2)
            parts += sphere("${prefix}_knuckle_sphere_$i", x - side * 0.020f, fy, z - 0.052f,
                0.014f, 0.011f, 0.014f, GLOVE, material = 5)
            for (j in 0 until 3) {
                parts += cyl("${prefix}_finger_ring_${i}_$j", x - side * (0.004f + j * 0.016f), fy,
                    z - 0.035f, 0.0115f, 0.006f, if (j == 1) glow else DARK,
                    rotY = 90f, material = if (j == 1) 4 else 2)
            }
        }
        parts += box("${prefix}_palm_pad", x, y - 0.010f, z - 0.010f, 0.052f, 0.058f, 0.052f,
            DARK, rotX = 14f, material = 2)
        for (i in 0 until 6) {
            parts += box("${prefix}_glove_stitch_$i", x + side * 0.030f, y + 0.030f - i * 0.014f,
                z + 0.020f, 0.004f, 0.005f, 0.018f, glow, material = 4)
            parts += box("${prefix}_sleeve_fold_$i", x + side * (0.075f + i * 0.012f),
                y - 0.105f - i * 0.010f, z + 0.145f + i * 0.020f,
                0.092f, 0.010f, 0.020f, DARK, rotX = 24f, rotZ = side * 18f, material = 6)
        }
        parts += box("${prefix}_wrist_display", x + side * 0.058f, y - 0.045f, z + 0.070f,
            0.040f, 0.026f, 0.008f, glow, rotX = 18f, rotZ = side * 12f, material = 4)
        return parts
    }

    private fun maximumDetails(
        prefix: String, sideX: Float, panelY: Float, panelZ: Float,
        railY: Float, railZ: Float, barrelY: Float, barrelZ: Float, barrelRadius: Float,
        gripY: Float, gripZ: Float, sightY: Float, sightZ: Float, glow: Int,
        rightHand: FloatArray, leftHand: FloatArray
    ): List<WeaponPart> =
        panelSeams(prefix, sideX, panelY, panelZ, 16, glow) +
        microBolts(prefix, sideX, panelY, panelZ - 0.010f, 11) +
        railTeeth(prefix, railY, railZ, 18) +
        barrelRings(prefix, barrelY, barrelZ, 11, barrelRadius, glow) +
        gripTexture(prefix, sideX * 0.82f, gripY, gripZ, 9) +
        sightHardware(prefix, sightY, sightZ, glow) +
        sideCable(prefix, sideX + 0.006f, panelY - 0.038f, panelZ + 0.020f, 13, glow) +
        gloveDetail("${prefix}_right", rightHand[0], rightHand[1], rightHand[2], 1f, glow) +
        gloveDetail("${prefix}_left", leftHand[0], leftHand[1], leftHand[2], -1f, glow)

    private fun rifleDetails(): List<WeaponPart> =
        railSlots("rifle", 0.061f, -0.17f, 8, GLOW_CYAN) +
        sideVents("rifle", 0.028f, -0.005f, -0.20f, 5) +
        gripRibs("rifle", -0.055f, 0.088f, 5) +
        screws("rifle", 0.030f, 0.018f, 0.08f) +
        listOf(
            box("rifle_glow_strip_l", -0.030f, 0.026f, -0.24f, 0.005f, 0.010f, 0.30f, GLOW_CYAN, material = 4),
            box("rifle_glow_strip_r", 0.030f, 0.026f, -0.24f, 0.005f, 0.010f, 0.30f, GLOW_CYAN, material = 4),
            box("rifle_ejection_port", 0.030f, 0.018f, -0.015f, 0.006f, 0.026f, 0.075f, DARK, material = 1),
            box("rifle_selector", 0.034f, -0.018f, 0.075f, 0.012f, 0.012f, 0.045f, METAL, material = 1),
            box("rifle_mag_window", 0.024f, -0.105f, -0.065f, 0.006f, 0.075f, 0.018f, GLOW_ORANGE, rotX = 10f, material = 4),
            cyl("rifle_muzzle_ring", 0f, 0.012f, -0.655f, 0.021f, 0.018f, GLOW_CYAN, material = 4),
            box("rifle_holo_frame", 0f, 0.105f, -0.08f, 0.058f, 0.075f, 0.085f, DARK, material = 1),
            box("rifle_holo_glass", 0f, 0.108f, -0.085f, 0.044f, 0.052f, 0.006f, LENS, material = 3),
            box("rifle_holo_dot", 0f, 0.108f, -0.090f, 0.007f, 0.007f, 0.004f, GLOW_ORANGE, material = 4),
            box("rifle_energy_cell", 0.034f, -0.035f, -0.18f, 0.010f, 0.038f, 0.11f, GLOW_CYAN, material = 4),
            cyl("rifle_laser_emitter", 0.038f, 0.018f, -0.46f, 0.010f, 0.035f, GLOW_CYAN, material = 4),
            box("rifle_trigger", 0f, -0.055f, 0.045f, 0.010f, 0.035f, 0.012f, METAL, rotX = 18f, material = 1)
        ) + hand("rifle_right", 0.026f, -0.095f, 0.105f, 1f) +
            hand("rifle_left", -0.026f, -0.082f, -0.30f, -1f) +
            maximumDetails("rifle", 0.030f, 0.002f, 0.12f, 0.058f, -0.16f,
                0.012f, -0.44f, 0.014f, -0.055f, 0.088f, 0.105f, -0.08f, GLOW_CYAN,
                floatArrayOf(0.026f, -0.095f, 0.105f), floatArrayOf(-0.026f, -0.082f, -0.30f))

    private fun sniperDetails(): List<WeaponPart> =
        railSlots("sniper", 0.052f, -0.18f, 7, GLOW_VIOLET) +
        sideVents("sniper", 0.027f, -0.010f, -0.22f, 5) +
        gripRibs("sniper", -0.055f, 0.118f, 5) +
        screws("sniper", 0.030f, 0.015f, 0.10f) +
        listOf(
            box("sniper_glow_strip_l", -0.029f, 0.020f, -0.28f, 0.005f, 0.009f, 0.34f, GLOW_VIOLET, material = 4),
            box("sniper_glow_strip_r", 0.029f, 0.020f, -0.28f, 0.005f, 0.009f, 0.34f, GLOW_VIOLET, material = 4),
            cyl("sniper_scope_ring_front", 0f, 0.085f, -0.165f, 0.037f, 0.018f, GLOW_VIOLET, material = 4),
            cyl("sniper_scope_ring_rear", 0f, 0.085f, 0.125f, 0.034f, 0.018f, METAL),
            cyl("sniper_lens_glow", 0f, 0.085f, -0.223f, 0.024f, 0.004f, LENS, material = 3),
            cyl("sniper_muzzle_ring", 0f, 0.01f, -0.938f, 0.024f, 0.018f, GLOW_VIOLET, material = 4),
            box("sniper_energy_cell", 0.033f, -0.032f, -0.20f, 0.010f, 0.034f, 0.13f, GLOW_VIOLET, material = 4),
            cyl("sniper_laser_emitter", 0.036f, 0.014f, -0.50f, 0.009f, 0.032f, GLOW_VIOLET, material = 4),
            box("sniper_trigger", 0f, -0.055f, 0.065f, 0.010f, 0.035f, 0.012f, METAL, rotX = 18f, material = 1)
        ) + hand("sniper_right", 0.026f, -0.095f, 0.135f, 1f) +
            hand("sniper_left", -0.024f, -0.070f, -0.34f, -1f) +
            maximumDetails("sniper", 0.030f, -0.002f, 0.16f, 0.050f, -0.14f,
                0.010f, -0.48f, 0.016f, -0.055f, 0.118f, 0.085f, -0.02f, GLOW_VIOLET,
                floatArrayOf(0.026f, -0.095f, 0.135f), floatArrayOf(-0.024f, -0.070f, -0.34f))

    private fun pistolDetails(): List<WeaponPart> =
        gripRibs("pistol", -0.055f, 0.035f, 6) +
        screws("pistol", 0.024f, -0.010f, 0.015f) +
        listOf(
            box("pistol_glow_strip_l", -0.024f, 0.010f, -0.07f, 0.005f, 0.008f, 0.17f, GLOW_ORANGE, material = 4),
            box("pistol_glow_strip_r", 0.024f, 0.010f, -0.07f, 0.005f, 0.008f, 0.17f, GLOW_ORANGE, material = 4),
            box("pistol_slide_cut_l", -0.024f, 0.028f, -0.10f, 0.005f, 0.018f, 0.07f, DARK, material = 1),
            box("pistol_slide_cut_r", 0.024f, 0.028f, -0.10f, 0.005f, 0.018f, 0.07f, DARK, material = 1),
            cyl("pistol_muzzle_ring", 0f, 0.022f, -0.205f, 0.016f, 0.014f, GLOW_ORANGE, material = 4),
            box("pistol_red_dot_frame", 0f, 0.075f, 0.015f, 0.042f, 0.045f, 0.055f, DARK, material = 1),
            box("pistol_red_dot_glass", 0f, 0.078f, 0.010f, 0.032f, 0.032f, 0.005f, LENS, material = 3),
            box("pistol_red_dot", 0f, 0.078f, 0.006f, 0.006f, 0.006f, 0.004f, GLOW_ORANGE, material = 4),
            cyl("pistol_laser_emitter", 0f, -0.038f, -0.155f, 0.009f, 0.030f, GLOW_ORANGE, material = 4),
            box("pistol_trigger", 0f, -0.045f, -0.025f, 0.009f, 0.032f, 0.011f, METAL, rotX = 18f, material = 1)
        ) + hand("pistol_right", 0.024f, -0.115f, 0.050f, 1f) +
            hand("pistol_left", -0.030f, -0.125f, 0.035f, -1f) +
            maximumDetails("pistol", 0.024f, 0.004f, 0.055f, 0.048f, -0.02f,
                0.022f, -0.145f, 0.015f, -0.055f, 0.035f, 0.075f, 0.015f, GLOW_ORANGE,
                floatArrayOf(0.024f, -0.115f, 0.050f), floatArrayOf(-0.030f, -0.125f, 0.035f))

    private fun shotgunDetails(): List<WeaponPart> =
        sideVents("shotgun", 0.032f, 0.005f, -0.02f, 3) +
        gripRibs("shotgun", -0.055f, 0.108f, 5) +
        screws("shotgun", 0.032f, 0.012f, 0.08f) +
        listOf(
            box("shotgun_glow_strip_l", -0.032f, 0.025f, -0.10f, 0.005f, 0.009f, 0.24f, GLOW_ORANGE, material = 4),
            box("shotgun_glow_strip_r", 0.032f, 0.025f, -0.10f, 0.005f, 0.009f, 0.24f, GLOW_ORANGE, material = 4),
            box("shotgun_shell_window", 0.031f, -0.020f, 0.02f, 0.006f, 0.030f, 0.055f, BRASS, material = 1),
            cyl("shotgun_muzzle_ring", 0f, 0.018f, -0.773f, 0.025f, 0.018f, GLOW_ORANGE, material = 4),
            box("shotgun_holo_frame", 0f, 0.082f, -0.02f, 0.052f, 0.062f, 0.075f, DARK, material = 1),
            box("shotgun_holo_glass", 0f, 0.085f, -0.025f, 0.038f, 0.042f, 0.006f, LENS, material = 3),
            box("shotgun_holo_dot", 0f, 0.085f, -0.030f, 0.007f, 0.007f, 0.004f, GLOW_ORANGE, material = 4),
            cyl("shotgun_laser_emitter", 0.036f, 0.010f, -0.48f, 0.009f, 0.032f, GLOW_ORANGE, material = 4),
            box("shotgun_trigger", 0f, -0.055f, 0.055f, 0.010f, 0.035f, 0.012f, METAL, rotX = 18f, material = 1)
        ) + hand("shotgun_right", 0.026f, -0.095f, 0.125f, 1f) +
            hand("shotgun_left", -0.026f, -0.045f, -0.34f, -1f) +
            maximumDetails("shotgun", 0.032f, 0.002f, 0.14f, 0.052f, 0.02f,
                0.018f, -0.30f, 0.021f, -0.055f, 0.108f, 0.082f, -0.02f, GLOW_ORANGE,
                floatArrayOf(0.026f, -0.095f, 0.125f), floatArrayOf(-0.026f, -0.045f, -0.34f))

    val rifle = WeaponModel("rifle", listOf(
        box("receiver", 0f, 0f, 0.02f, 0.055f, 0.085f, 0.34f),
        box("handguard", 0f, -0.005f, -0.30f, 0.05f, 0.065f, 0.30f, DARK),
        cyl("barrel", 0f, 0.012f, -0.52f, 0.011f, 0.20f),
        cyl("muzzle", 0f, 0.012f, -0.63f, 0.017f, 0.05f, DARK),
        box("stock", 0f, -0.015f, 0.30f, 0.045f, 0.075f, 0.24f, GRIP, rotX = 4f),
        box("grip", 0f, -0.085f, 0.10f, 0.04f, 0.11f, 0.05f, GRIP, rotX = 18f),
        box("magazine", 0f, -0.095f, -0.06f, 0.042f, 0.15f, 0.065f, METAL, rotX = 10f),
        box("magazine_tip", 0f, -0.165f, -0.085f, 0.042f, 0.05f, 0.06f, DARK, rotX = 22f),
        box("carry_handle", 0f, 0.065f, -0.02f, 0.03f, 0.035f, 0.20f, DARK),
        box("rear_sight", 0f, 0.085f, 0.10f, 0.045f, 0.04f, 0.03f, DARK),
        box("front_sight", 0f, 0.075f, -0.42f, 0.012f, 0.055f, 0.02f, DARK),
        box("charging_handle", 0f, 0.03f, 0.20f, 0.05f, 0.025f, 0.04f, METAL),
        box("trigger_guard", 0f, -0.062f, 0.035f, 0.02f, 0.045f, 0.09f, DARK),
        box("rail", 0f, 0.048f, -0.28f, 0.04f, 0.015f, 0.26f, METAL),
        box("foregrip", 0f, -0.075f, -0.30f, 0.038f, 0.09f, 0.045f, GRIP, rotX = 12f)
    ) + rifleDetails(), sightY = 0.085f, hasOptic = false, recoil = 1.0f, muzzleY = 0.012f, muzzleZ = -0.66f)

    val sniper = WeaponModel("sniper", listOf(
        box("receiver", 0f, 0f, 0.05f, 0.055f, 0.08f, 0.36f),
        box("handguard", 0f, -0.01f, -0.30f, 0.048f, 0.06f, 0.34f, DARK),
        cyl("barrel", 0f, 0.01f, -0.66f, 0.013f, 0.42f),
        cyl("muzzle_brake", 0f, 0.01f, -0.90f, 0.02f, 0.07f, DARK),
        box("stock", 0f, -0.02f, 0.36f, 0.048f, 0.09f, 0.30f, GRIP, rotX = 3f),
        box("cheek_rest", 0f, 0.035f, 0.34f, 0.05f, 0.03f, 0.18f, DARK),
        box("grip", 0f, -0.085f, 0.13f, 0.04f, 0.11f, 0.05f, GRIP, rotX = 18f),
        box("magazine", 0f, -0.08f, -0.04f, 0.042f, 0.11f, 0.07f, METAL, rotX = 6f),
        cyl("scope_tube", 0f, 0.085f, -0.02f, 0.026f, 0.30f, DARK),
        cyl("scope_objective", 0f, 0.085f, -0.19f, 0.034f, 0.05f, DARK),
        cyl("scope_lens", 0f, 0.085f, -0.218f, 0.030f, 0.006f, LENS),
        cyl("scope_eyepiece", 0f, 0.085f, 0.15f, 0.030f, 0.05f, DARK),
        box("scope_mount_front", 0f, 0.045f, -0.10f, 0.03f, 0.04f, 0.03f, METAL),
        box("scope_mount_rear", 0f, 0.045f, 0.06f, 0.03f, 0.04f, 0.03f, METAL),
        cyl("scope_turret", 0f, 0.125f, -0.02f, 0.02f, 0.035f, METAL, rotX = 90f),
        box("bolt_handle", 0.045f, 0.01f, 0.16f, 0.05f, 0.018f, 0.018f, METAL),
        cyl("bolt_knob", 0.075f, 0.01f, 0.16f, 0.016f, 0.03f, DARK),
        box("bipod_left", -0.05f, -0.11f, -0.42f, 0.014f, 0.20f, 0.014f, METAL, rotZ = 14f),
        box("bipod_right", 0.05f, -0.11f, -0.42f, 0.014f, 0.20f, 0.014f, METAL, rotZ = -14f)
    ) + sniperDetails(), sightY = 0.085f, hasOptic = true, recoil = 2.2f, muzzleY = 0.01f, muzzleZ = -0.94f)

    val pistol = WeaponModel("pistol", listOf(
        box("slide", 0f, 0.02f, -0.05f, 0.042f, 0.045f, 0.24f, METAL),
        box("frame", 0f, -0.015f, -0.04f, 0.04f, 0.035f, 0.22f),
        cyl("barrel_tip", 0f, 0.022f, -0.185f, 0.012f, 0.035f, DARK),
        box("grip", 0f, -0.105f, 0.045f, 0.042f, 0.15f, 0.06f, GRIP, rotX = 12f),
        box("magazine_base", 0f, -0.185f, 0.062f, 0.046f, 0.025f, 0.065f, DARK, rotX = 12f),
        box("rear_sight", 0f, 0.052f, 0.055f, 0.04f, 0.022f, 0.025f, DARK),
        box("front_sight", 0f, 0.052f, -0.155f, 0.01f, 0.022f, 0.015f, DARK),
        box("trigger_guard", 0f, -0.052f, -0.045f, 0.018f, 0.04f, 0.08f, DARK),
        box("hammer", 0f, 0.03f, 0.085f, 0.02f, 0.035f, 0.025f, METAL, rotX = -20f),
        box("slide_serrations", 0f, 0.02f, 0.045f, 0.046f, 0.04f, 0.05f, DARK)
    ) + pistolDetails(), sightY = 0.052f, hasOptic = false, recoil = 0.8f, muzzleY = 0.022f, muzzleZ = -0.21f)

    val shotgun = WeaponModel("shotgun", listOf(
        box("receiver", 0f, 0f, 0.04f, 0.058f, 0.085f, 0.32f),
        cyl("barrel", 0f, 0.018f, -0.48f, 0.018f, 0.52f),
        cyl("magazine_tube", 0f, -0.028f, -0.44f, 0.015f, 0.44f, DARK),
        box("pump", 0f, -0.028f, -0.34f, 0.055f, 0.055f, 0.20f, ACCENT),
        box("stock", 0f, -0.02f, 0.33f, 0.05f, 0.09f, 0.28f, ACCENT, rotX = 4f),
        box("grip", 0f, -0.085f, 0.12f, 0.04f, 0.11f, 0.05f, GRIP, rotX = 18f),
        box("bead_sight", 0f, 0.045f, -0.70f, 0.012f, 0.02f, 0.012f, METAL),
        box("trigger_guard", 0f, -0.062f, 0.04f, 0.02f, 0.045f, 0.09f, DARK),
        box("loading_port", 0f, -0.048f, -0.06f, 0.045f, 0.02f, 0.12f, DARK),
        cyl("muzzle", 0f, 0.018f, -0.75f, 0.021f, 0.04f, DARK)
    ) + shotgunDetails(), sightY = 0.045f, hasOptic = false, recoil = 1.9f, muzzleY = 0.018f, muzzleZ = -0.78f)

    val families: List<WeaponModel> = listOf(rifle, sniper, pistol, shotgun)

    /** Milestone R: every one of the 12 blasters gets distinct original geometry. */
    private fun variantParts(id: String): List<WeaponPart> {
        val accent = when (id) {
            "pistol_heavy", "shotgun_auto" -> GLOW_ORANGE
            "marksman", "sniper" -> GLOW_VIOLET
            "lmg" -> 0xFFFFD35C.toInt()
            else -> GLOW_CYAN
        }
        val parts = mutableListOf<WeaponPart>()
        // Nameplate, wear strips and variant rails are visible in first person.
        parts += box("${id}_nameplate_l", -0.034f, 0.018f, -0.02f, 0.004f, 0.026f, 0.13f, accent, material = 4)
        parts += box("${id}_nameplate_r", 0.034f, 0.018f, -0.02f, 0.004f, 0.026f, 0.13f, accent, material = 4)
        for (i in 0 until 7) {
            parts += box("${id}_wear_strip_$i", if (i % 2 == 0) -0.033f else 0.033f,
                -0.018f + (i % 3) * 0.016f, 0.08f - i * 0.045f, 0.003f, 0.005f, 0.028f, BRASS, material = 1)
        }
        when (id) {
            "pistol" -> parts += cyl("${id}_compact_barrel", 0f, 0.022f, -0.215f, 0.013f, 0.035f, DARK)
            "pistol_heavy" -> {
                parts += box("${id}_heavy_slide", 0f, 0.030f, -0.08f, 0.052f, 0.052f, 0.30f, DARK, material = 1)
                parts += cyl("${id}_ported_muzzle", 0f, 0.024f, -0.255f, 0.019f, 0.07f, METAL)
                parts += box("${id}_wide_grip", 0f, -0.115f, 0.052f, 0.054f, 0.16f, 0.07f, GRIP, rotX = 12f, material = 2)
            }
            "smg_rapid" -> {
                parts += cyl("${id}_short_suppressor", 0f, 0.012f, -0.70f, 0.026f, 0.13f, DARK)
                parts += box("${id}_long_magazine", 0f, -0.16f, -0.06f, 0.044f, 0.24f, 0.065f, METAL, rotX = 8f, material = 1)
                parts += box("${id}_folding_stock", 0f, -0.01f, 0.34f, 0.035f, 0.045f, 0.20f, DARK, rotX = -8f)
            }
            "smg_stable" -> {
                parts += box("${id}_stable_handguard", 0f, -0.005f, -0.34f, 0.062f, 0.075f, 0.34f, BODY)
                parts += box("${id}_angled_grip", 0f, -0.085f, -0.34f, 0.042f, 0.10f, 0.05f, GRIP, rotX = 28f, material = 2)
                parts += cyl("${id}_compensator", 0f, 0.012f, -0.69f, 0.022f, 0.09f, METAL)
            }
            "rifle_burst" -> {
                parts += box("${id}_burst_selector", 0.040f, -0.018f, 0.075f, 0.014f, 0.018f, 0.06f, accent, material = 4)
                parts += box("${id}_tri_rail_l", -0.038f, 0.01f, -0.32f, 0.008f, 0.035f, 0.24f, METAL, material = 1)
                parts += box("${id}_tri_rail_r", 0.038f, 0.01f, -0.32f, 0.008f, 0.035f, 0.24f, METAL, material = 1)
            }
            "rifle_heavy" -> {
                parts += box("${id}_heavy_receiver", 0f, 0.004f, -0.02f, 0.068f, 0.10f, 0.42f, DARK, material = 1)
                parts += cyl("${id}_thick_barrel", 0f, 0.012f, -0.58f, 0.018f, 0.30f, METAL)
                parts += box("${id}_brace_stock", 0f, -0.02f, 0.34f, 0.058f, 0.10f, 0.28f, GRIP, material = 2)
            }
            "marksman" -> {
                parts += cyl("${id}_mid_scope", 0f, 0.092f, -0.02f, 0.030f, 0.24f, DARK)
                parts += box("${id}_semi_receiver", 0f, 0f, 0.02f, 0.062f, 0.09f, 0.40f, BODY)
            }
            "shotgun_auto" -> {
                parts += box("${id}_auto_receiver", 0f, 0.004f, 0.02f, 0.070f, 0.10f, 0.38f, DARK, material = 1)
                parts += box("${id}_box_magazine", 0f, -0.13f, -0.04f, 0.052f, 0.18f, 0.085f, METAL, rotX = 6f, material = 1)
                parts += cyl("${id}_breacher_muzzle", 0f, 0.018f, -0.80f, 0.028f, 0.09f, METAL)
            }
            "lmg" -> {
                parts += box("${id}_belt_box", 0.055f, -0.10f, -0.05f, 0.10f, 0.14f, 0.16f, DARK, material = 1)
                parts += box("${id}_carry_handle", 0f, 0.085f, -0.12f, 0.035f, 0.045f, 0.24f, METAL, material = 1)
                parts += cyl("${id}_heavy_barrel", 0f, 0.012f, -0.60f, 0.020f, 0.34f, METAL)
                for (i in 0 until 8) parts += box("${id}_belt_link_$i", 0.045f, -0.035f - i * 0.012f, -0.02f + i * 0.008f, 0.018f, 0.012f, 0.028f, BRASS, material = 1)
            }
        }
        return parts
    }

    /** Visible Gunsmith geometry. IDs come from AttachmentCatalog. */
    fun attachmentParts(ids: Collection<String>, family: String): List<WeaponPart> {
        val parts = mutableListOf<WeaponPart>()
        val muzzleZ = when (family) { "pistol" -> -0.23f; "sniper" -> -0.96f; "shotgun" -> -0.80f; else -> -0.68f }
        val muzzleY = when (family) { "pistol" -> 0.022f; "shotgun" -> 0.018f; else -> 0.012f }
        for (id in ids) when (id) {
            "optic_holo" -> { parts += box("att_holo_frame", 0f, 0.112f, -0.06f, 0.062f, 0.082f, 0.09f, DARK, material = 1); parts += box("att_holo_glass", 0f, 0.115f, -0.068f, 0.046f, 0.056f, 0.005f, LENS, material = 3) }
            "optic_2x" -> { parts += cyl("att_scope2_tube", 0f, 0.105f, -0.04f, 0.026f, 0.18f, DARK); parts += cyl("att_scope2_lens", 0f, 0.105f, -0.135f, 0.022f, 0.005f, LENS, material = 3) }
            "optic_4x" -> { parts += cyl("att_scope4_tube", 0f, 0.108f, -0.04f, 0.030f, 0.24f, DARK); parts += cyl("att_scope4_lens", 0f, 0.108f, -0.165f, 0.026f, 0.005f, LENS, material = 3); parts += cyl("att_scope4_turret", 0f, 0.145f, -0.04f, 0.016f, 0.025f, METAL, rotX = 90f) }
            "optic_6x" -> { parts += cyl("att_scope6_tube", 0f, 0.112f, -0.04f, 0.034f, 0.30f, DARK); parts += cyl("att_scope6_lens", 0f, 0.112f, -0.195f, 0.030f, 0.005f, LENS, material = 3); parts += cyl("att_scope6_turret", 0f, 0.152f, -0.04f, 0.018f, 0.028f, METAL, rotX = 90f) }
            "muzzle_brake" -> parts += cyl("att_muzzle_brake", 0f, muzzleY, muzzleZ - 0.035f, 0.024f, 0.075f, METAL)
            "muzzle_flash" -> parts += cyl("att_flash_guard", 0f, muzzleY, muzzleZ - 0.045f, 0.028f, 0.095f, DARK)
            "muzzle_suppressor" -> parts += cyl("att_suppressor", 0f, muzzleY, muzzleZ - 0.085f, 0.030f, 0.18f, DARK)
            "mag_fast" -> parts += box("att_magazine_fast", 0f, -0.145f, -0.055f, 0.046f, 0.13f, 0.065f, accentFor(family), rotX = 10f, material = 4)
            "mag_ext" -> parts += box("att_magazine_extended", 0f, -0.185f, -0.065f, 0.048f, 0.24f, 0.070f, METAL, rotX = 12f, material = 1)
            "grip_slim" -> parts += box("att_grip_slim", 0f, -0.085f, -0.30f, 0.040f, 0.10f, 0.048f, GRIP, rotX = 32f, material = 2)
            "grip_stable" -> parts += box("att_grip_stable", 0f, -0.095f, -0.30f, 0.046f, 0.13f, 0.052f, GRIP, rotX = 4f, material = 2)
            "stock_light" -> parts += box("att_stock_light", 0f, -0.012f, 0.36f, 0.036f, 0.055f, 0.24f, DARK, rotX = -6f)
            "stock_heavy" -> parts += box("att_stock_heavy", 0f, -0.022f, 0.37f, 0.060f, 0.105f, 0.28f, GRIP, material = 2)
            "laser_cyan" -> { parts += box("att_laser_module", 0.042f, 0.005f, -0.42f, 0.026f, 0.035f, 0.075f, DARK, material = 1); parts += cyl("att_laser_lens", 0.042f, 0.005f, -0.465f, 0.009f, 0.012f, GLOW_CYAN, material = 4) }
            "tactical_light" -> { parts += cyl("att_spot_lamp", -0.042f, 0.005f, -0.44f, 0.020f, 0.075f, DARK); parts += cyl("att_spot_lens", -0.042f, 0.005f, -0.482f, 0.016f, 0.006f, 0xFFFFE9A8.toInt(), material = 4) }
        }
        return parts
    }
    private fun accentFor(family: String) = when (family) { "sniper" -> GLOW_VIOLET; "pistol", "shotgun" -> GLOW_ORANGE; else -> GLOW_CYAN }

    fun get(weaponId: String, attachments: Collection<String> = emptyList()): WeaponModel {
        val def = WeaponCatalog.get(weaponId)
        val base = families.firstOrNull { it.weaponId == def.family } ?: rifle
        return WeaponModel(def.id, base.parts + variantParts(def.id) + attachmentParts(attachments, def.family),
            base.sightY, base.hasOptic || attachments.any { it.startsWith("optic_") },
            base.recoil, base.muzzleX, base.muzzleY, base.muzzleZ, family = def.family)
    }
    val all: List<WeaponModel> get() = WeaponCatalog.defaults.map { get(it.id) }
}
