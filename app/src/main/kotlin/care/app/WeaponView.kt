package care.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.SystemClock
import android.util.Log
import care.core.PartShape
import care.core.WeaponModel
import care.core.WeaponAnimations
import care.core.WeaponModels
import care.core.WeaponPart
import care.core.AttachmentEffects
import care.core.WeaponAnimations as AnimCatalog
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Milestone M: genuine maximum-detail 3D first-person weapon, rendered in real time with
 * OpenGL ES 2.0 on a transparent surface above the camera preview. Geometry comes from
 * the original part models in care.core.WeaponModels (bevelled boxes, smooth cylinders
 * and spheres) with original 4K PBR-style texture maps; no 2D image, sprite or Canvas
 * drawing is used for the weapon itself.
 *
 * Animation is tied to real weapon state set by GameScreen: articulated slide/bolt/pump/
 * charging-handle/magazine/hands, per-weapon recoil springs, phased reloads, draw/holster,
 * ADS, sprint, grenade/medical lowering and damage flinch.
 * Recoil moves only the virtual weapon, never the camera preview.
 */
class WeaponView(ctx: Context, profile: Profile = Profile.MAXIMUM, skinId: String = "standard", attachments: Collection<String> = emptyList()) : GLSurfaceView(ctx) {
    val renderer = WeaponRenderer(ctx.applicationContext, profile.effectsLevel, skinId, attachments)

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(MsaaConfigChooser(profile.msaaSamples))
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        isClickable = false
        isFocusable = false
    }

    fun setWeapon(id: String) { renderer.weaponId = id }
    fun setAttachments(ids: Collection<String>) { renderer.attachmentIds = ids.toSet() }
    fun setAmmoState(ammo: Int, magazine: Int) { renderer.ammo = ammo; renderer.magazine = magazine }
    fun setTurnVelocity(degPerSec: Float) { renderer.turnVelocity = degPerSec }
    fun onFired() {
        renderer.firedAt = SystemClock.elapsedRealtime()
        renderer.shotCount++
    }
    fun onDryFire() { renderer.dryFireAt = SystemClock.elapsedRealtime() }
    fun onGrenade() { renderer.grenadeAt = SystemClock.elapsedRealtime() }
    fun onMedical() { renderer.medicalAt = SystemClock.elapsedRealtime() }
    fun onDamage() { renderer.damageAt = SystemClock.elapsedRealtime() }
    fun onInspect() { renderer.inspectAt = SystemClock.elapsedRealtime() }
    fun setReloading(untilMs: Long, durationMs: Long) {
        renderer.reloadUntilWall = untilMs
        renderer.reloadDurationMs = durationMs
    }
    fun setAds(on: Boolean) { renderer.adsTarget = if (on) 1f else 0f }
    fun setSprinting(on: Boolean) { renderer.sprintTarget = if (on) 1f else 0f }
}

/** Chooses an RGBA8888 + depth config with MSAA when the GPU offers it; falls back cleanly. */
private class MsaaConfigChooser(private val samples: Int) : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        fun pick(attribs: IntArray): EGLConfig? {
            val count = IntArray(1)
            if (!egl.eglChooseConfig(display, attribs, null, 0, count) || count[0] <= 0) return null
            val configs = arrayOfNulls<EGLConfig>(count[0])
            if (!egl.eglChooseConfig(display, attribs, configs, count[0], count) || count[0] <= 0) return null
            return configs[0]
        }
        val base = intArrayOf(
            EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16,
            EGL10.EGL_RENDERABLE_TYPE, 4, EGL10.EGL_NONE
        )
        if (samples > 0) {
            val msaa = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16,
                EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, samples,
                EGL10.EGL_RENDERABLE_TYPE, 4, EGL10.EGL_NONE
            )
            pick(msaa)?.let { return it }
        }
        return pick(base) ?: throw IllegalStateException("No suitable EGL config")
    }
}

class WeaponRenderer(private val ctx: Context, private val effectsLevel: Int = 4, private val skinId: String = "standard", attachments: Collection<String> = emptyList()) : GLSurfaceView.Renderer {
    @Volatile var weaponId: String = "rifle"
    @Volatile var firedAt: Long = 0L
    @Volatile var shotCount: Int = 0
    @Volatile var dryFireAt: Long = 0L
    @Volatile var grenadeAt: Long = 0L
    @Volatile var medicalAt: Long = 0L
    @Volatile var damageAt: Long = 0L
    @Volatile var inspectAt: Long = 0L
    @Volatile var reloadUntilWall: Long = 0L
    @Volatile var reloadDurationMs: Long = 2000L
    @Volatile var adsTarget: Float = 0f
    @Volatile var sprintTarget: Float = 0f
    @Volatile var attachmentIds: Set<String> = attachments.toSet()
    @Volatile var ammo: Int = 30
    @Volatile var magazine: Int = 30
    @Volatile var turnVelocity: Float = 0f
    private var renderedAttachmentKey: String = ""
    private var lagX = 0f; private var lagY = 0f; private var lagVelX = 0f; private var lagVelY = 0f

    private var program = 0
    private var aPos = 0; private var aNormal = 0; private var aColor = 0
    private var aLocal = 0; private var aMaterial = 0; private var aUv = 0
    private var uMvp = 0; private var uModel = 0; private var uTime = 0; private var uMuzzle = 0
    private var uHeat = 0; private var uTextures = 0
    private var weaponAlbedoTex = 0; private var weaponNormalTex = 0
    private var materialAlbedoTex = 0; private var materialNormalTex = 0
    private var environmentTex = 0; private var effectsTex = 0; private var fallbackTex = 0
    private var textureWeaponId: String? = null
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private val tmp = FloatArray(16)

    private class PartMesh(val part: WeaponPart, val buffer: FloatBuffer, val count: Int)
    private var currentModel: WeaponModel? = null
    private var partMeshes: List<PartMesh> = emptyList()
    private val partModel = FloatArray(16)
    private val offsetM = FloatArray(16)
    private var lastFrameAt = 0L
    private var adsVelocity = 0f
    private var heat = 0f
    private val effectBuffer: FloatBuffer = ByteBuffer.allocateDirect(131072 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var switchAt = 0L
    private var ads = 0f
    private var sprint = 0f

    private val vertexShader = """
        attribute vec3 aPos;
        attribute vec3 aNormal;
        attribute vec4 aColor;
        attribute vec3 aLocal;
        attribute float aMaterial;
        attribute vec2 aUv;
        uniform mat4 uMvp;
        uniform mat4 uModel;
        varying vec4 vColor;
        varying vec3 vNormal;
        varying vec3 vObjNormal;
        varying vec3 vLocal;
        varying vec3 vWeapon;
        varying vec3 vWorld;
        varying float vMaterial;
        varying vec2 vUv;
        void main() {
            vec4 world = uModel * vec4(aPos, 1.0);
            gl_Position = uMvp * vec4(aPos, 1.0);
            vNormal = normalize(mat3(uModel) * aNormal);
            vObjNormal = normalize(aNormal);
            vColor = aColor;
            vLocal = aLocal;
            vWeapon = aPos;
            vWorld = world.xyz;
            vMaterial = aMaterial;
            vUv = aUv;
        }
    """.trimIndent()

    private val fragmentShader = """
        precision highp float;
        varying vec4 vColor;
        varying vec3 vNormal;
        varying vec3 vObjNormal;
        varying vec3 vLocal;
        varying vec3 vWeapon;
        varying vec3 vWorld;
        varying float vMaterial;
        varying vec2 vUv;
        uniform float uTime;
        uniform float uMuzzle;
        uniform float uHeat;
        uniform float uTextures;
        uniform sampler2D uWeaponAlbedo;
        uniform sampler2D uWeaponNormal;
        uniform sampler2D uMaterialAlbedo;
        uniform sampler2D uMaterialNormal;
        uniform sampler2D uEnvironment;
        uniform sampler2D uEffects;

        float hash(vec3 p) {
            return fract(sin(dot(p, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
        }

        vec4 triplanarWeapon(sampler2D tex) {
            vec3 w = pow(abs(normalize(vObjNormal)), vec3(4.0));
            w /= max(w.x + w.y + w.z, 0.0001);
            vec2 sideUv = vec2(vWeapon.z * 1.18 + 0.5, vWeapon.y * 2.35 + 0.5);
            vec2 topUv = vec2(vWeapon.x * 3.2 + 0.5, vWeapon.z * 1.18 + 0.5);
            vec2 frontUv = vec2(vWeapon.x * 3.2 + 0.5, vWeapon.y * 2.35 + 0.5);
            return texture2D(tex, sideUv) * w.x +
                   texture2D(tex, topUv) * w.y +
                   texture2D(tex, frontUv) * w.z;
        }

        vec2 materialOffset() {
            // Atlas quadrants in image rows; OpenGL V is flipped for Android bitmaps.
            if (vMaterial < 0.5) return vec2(0.0, 0.0);       // polymer
            if (vMaterial < 1.5) return vec2(0.5, 0.0);       // metal
            if (vMaterial < 2.5) return vec2(0.0, 0.5);       // rubber
            return vec2(0.5, 0.5);                            // glove / sleeve fabric
        }

        vec4 triplanarMaterial(sampler2D tex) {
            vec3 w = pow(abs(normalize(vObjNormal)), vec3(4.0));
            w /= max(w.x + w.y + w.z, 0.0001);
            vec2 off = materialOffset();
            vec2 sideUv = off + fract(vec2(vLocal.z * 10.0, vLocal.y * 10.0)) * 0.5;
            vec2 topUv = off + fract(vec2(vLocal.x * 10.0, vLocal.z * 10.0)) * 0.5;
            vec2 frontUv = off + fract(vec2(vLocal.x * 10.0, vLocal.y * 10.0)) * 0.5;
            return texture2D(tex, sideUv) * w.x +
                   texture2D(tex, topUv) * w.y +
                   texture2D(tex, frontUv) * w.z;
        }

        vec3 aces(vec3 x) {
            return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
        }

        float ggx(vec3 n, vec3 h, float rough) {
            float a = max(rough * rough, 0.003);
            float a2 = a * a;
            float ndh = max(dot(n, h), 0.0);
            float d = ndh * ndh * (a2 - 1.0) + 1.0;
            return a2 / max(3.14159265 * d * d, 0.0001);
        }

        void main() {
            if (vMaterial > 9.5) {
                vec4 fx = texture2D(uEffects, vUv);
                vec3 c = fx.rgb * vColor.rgb * 1.65;
                gl_FragColor = vec4(aces(c), fx.a * vColor.a);
                return;
            }

            vec3 base = vColor.rgb;
            float rough = 0.62;
            float metal = 0.18;
            float emissive = 0.0;
            float ao = 1.0;

            if (vMaterial < 0.5) {
                float weave = sin(vLocal.x * 620.0) * sin(vLocal.y * 620.0) * sin(vLocal.z * 180.0);
                base *= 0.88 + 0.16 * weave;
                rough = 0.48; metal = 0.28;
            } else if (vMaterial < 1.5) {
                float brush = sin(vLocal.z * 900.0 + vLocal.x * 180.0) * 0.5 + 0.5;
                base *= 0.82 + 0.30 * brush;
                rough = 0.28; metal = 0.82;
            } else if (vMaterial < 2.5) {
                float ribs = sin(vLocal.y * 520.0) * 0.5 + 0.5;
                base *= 0.72 + 0.34 * ribs;
                rough = 0.92; metal = 0.02;
            } else if (vMaterial < 3.5) {
                float radial = clamp(length(vLocal.xy) * 22.0, 0.0, 1.0);
                base = mix(vec3(0.05, 0.75, 1.0), vec3(0.25, 0.10, 0.75), radial);
                emissive = 0.85; rough = 0.08; metal = 0.35;
            } else if (vMaterial < 4.5) {
                emissive = 1.75 + 0.42 * sin(uTime * 5.0 + vLocal.z * 18.0);
                rough = 0.22; metal = 0.10;
            } else if (vMaterial < 5.5) {
                float weave = hash(floor(vLocal * 260.0));
                base *= 0.78 + 0.34 * weave;
                rough = 0.88; metal = 0.0;
            } else {
                float fabric = sin(vLocal.x * 360.0) * sin(vLocal.z * 260.0);
                base *= 0.86 + 0.18 * fabric;
                rough = 0.95; metal = 0.0;
            }

            vec3 n = normalize(vNormal);
            if (uTextures > 0.5) {
                vec4 wAlb = triplanarWeapon(uWeaponAlbedo);
                vec4 wNorm = triplanarWeapon(uWeaponNormal);
                vec4 mAlb = triplanarMaterial(uMaterialAlbedo);
                vec4 mNorm = triplanarMaterial(uMaterialNormal);

                float weaponStrength = 0.82;
                if (vMaterial > 2.5 && vMaterial < 4.5) weaponStrength = 0.18;
                if (vMaterial > 4.5) weaponStrength = 0.42;
                vec3 texturedBase = wAlb.rgb * (0.42 + base * 1.55);
                base = mix(base, texturedBase, weaponStrength);
                base *= mix(vec3(1.0), mAlb.rgb * 1.28, 0.58);
                rough = mix(rough, clamp(wAlb.a * 0.72 + mAlb.a * 0.42, 0.04, 1.0), 0.72);
                metal = mix(metal, clamp(wNorm.b * 0.72 + mNorm.b * 0.42, 0.0, 1.0), 0.72);
                ao = clamp(wNorm.a * mNorm.a * 1.22, 0.18, 1.0);

                vec2 perturb = (wNorm.rg * 2.0 - 1.0) * 0.72 + (mNorm.rg * 2.0 - 1.0) * 0.48;
                vec3 tangent = normalize(cross(vec3(0.0, 1.0, 0.0), n) + vec3(0.001, 0.0, 0.0));
                vec3 bitangent = normalize(cross(n, tangent));
                n = normalize(n + (tangent * perturb.x + bitangent * perturb.y) * 0.42);
            }

            vec3 viewDir = normalize(vec3(0.0, 0.05, 1.0) - vWorld * 0.18);
            vec3 keyDir = normalize(vec3(-0.45, 0.85, 0.65));
            vec3 fillDir = normalize(vec3(0.75, 0.15, 0.45));
            vec3 rimDir = normalize(vec3(0.25, 0.35, -0.90));
            float key = max(dot(n, keyDir), 0.0);
            float fill = max(dot(n, fillDir), 0.0);
            float rimLight = max(dot(n, rimDir), 0.0);
            float hemi = 0.5 + 0.5 * n.y;

            vec3 halfDir = normalize(keyDir + viewDir);
            float ndv = max(dot(n, viewDir), 0.0);
            float fresnel = 0.04 + 0.96 * pow(1.0 - ndv, 5.0);
            float spec = ggx(n, halfDir, rough) * key * mix(0.10, 1.0, metal) * 0.16;
            float fillSpec = pow(max(dot(n, normalize(fillDir + viewDir)), 0.0), mix(90.0, 10.0, rough)) *
                mix(0.08, 0.55, metal);

            vec3 envColor = vec3(0.10, 0.16, 0.24);
            if (uTextures > 0.5) {
                vec3 refl = reflect(-viewDir, n);
                vec2 envUv = vec2(atan(refl.z, refl.x) / 6.2831853 + 0.5,
                                  asin(clamp(refl.y, -1.0, 1.0)) / 3.14159265 + 0.5);
                envColor = texture2D(uEnvironment, envUv).rgb;
            }
            vec3 envReflection = envColor * fresnel * mix(0.18, 1.25, metal) * (1.0 - rough * 0.72);
            vec3 rim = vec3(0.10, 0.55, 0.85) * pow(1.0 - ndv, 3.0) * (0.20 + 0.55 * metal);

            vec3 lit = base * ao * (0.16 + 0.30 * hemi + 0.86 * key + 0.30 * fill + 0.22 * rimLight);
            lit += vec3(1.0, 0.96, 0.88) * spec;
            lit += vec3(0.65, 0.82, 1.0) * fillSpec;
            lit += envReflection;
            lit += rim;
            lit += base * emissive;
            lit += vec3(1.0, 0.52, 0.16) * uMuzzle * (0.25 + 0.75 * key);
            float barrelHeat = uHeat * (1.0 - smoothstep(-0.92, -0.34, vWeapon.z)) * step(0.5, vMaterial) * step(vMaterial, 1.5);
            lit += vec3(1.0, 0.24, 0.04) * barrelHeat * 0.55;

            lit = aces(lit * 1.18);
            float luma = dot(lit, vec3(0.2126, 0.7152, 0.0722));
            lit = mix(vec3(luma), lit, 1.12);
            float alpha = vColor.a;
            if (vMaterial > 2.5 && vMaterial < 3.5) alpha = 0.94;
            gl_FragColor = vec4(clamp(lit, 0.0, 1.0), alpha);
        }
    """.trimIndent()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        program = buildProgram()
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aNormal = GLES20.glGetAttribLocation(program, "aNormal")
        aColor = GLES20.glGetAttribLocation(program, "aColor")
        aLocal = GLES20.glGetAttribLocation(program, "aLocal")
        aMaterial = GLES20.glGetAttribLocation(program, "aMaterial")
        aUv = GLES20.glGetAttribLocation(program, "aUv")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
        uTime = GLES20.glGetUniformLocation(program, "uTime")
        uMuzzle = GLES20.glGetUniformLocation(program, "uMuzzle")
        uHeat = GLES20.glGetUniformLocation(program, "uHeat")
        uTextures = GLES20.glGetUniformLocation(program, "uTextures")
        GLES20.glUseProgram(program)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uWeaponAlbedo"), 0)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uWeaponNormal"), 1)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uMaterialAlbedo"), 2)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uMaterialNormal"), 3)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uEnvironment"), 4)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uEffects"), 5)
        fallbackTex = createFallbackTexture()
        materialAlbedoTex = loadTexture("graphics/material_albedo_rough.webp", extraSample = 2)
        materialNormalTex = loadTexture("graphics/material_normal_metal_ao.webp", extraSample = 2)
        environmentTex = loadTexture("graphics/environment.webp", extraSample = 2)
        effectsTex = loadTexture("graphics/effects.webp", extraSample = 2)
        weaponAlbedoTex = 0; weaponNormalTex = 0; textureWeaponId = null
        currentModel = null // force mesh rebuild after context recreation
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val aspect = if (height == 0) 1f else width.toFloat() / height
        Matrix.perspectiveM(proj, 0, 49f, aspect, 0.03f, 12f)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val wanted = WeaponModels.get(weaponId, attachmentIds)
        val anim = WeaponAnimations.get(wanted.weaponId)
        val attachmentKey = attachmentIds.sorted().joinToString(",")
        if (currentModel?.weaponId != wanted.weaponId || renderedAttachmentKey != attachmentKey) {
            val switched = currentModel?.weaponId != wanted.weaponId
            currentModel = wanted
            renderedAttachmentKey = attachmentKey
            loadWeaponTextures(wanted.family)
            buildMesh(wanted)
            if (switched) { switchAt = SystemClock.elapsedRealtime(); heat = 0f }
        }
        if (partMeshes.isEmpty() || program == 0) return

        val now = SystemClock.elapsedRealtime()
        val t = now / 1000.0
        val dt = if (lastFrameAt == 0L) 0.016f else ((now - lastFrameAt) / 1000f).coerceIn(0.001f, 0.05f)
        lastFrameAt = now

        // ADS spring with a small overshoot, tuned per weapon.
        val fx = AttachmentEffects.combined(attachmentIds)
        val adsStiffness = 26000f / anim.adsMs * fx.adsSpeed
        val adsDamping = 2f * kotlin.math.sqrt(adsStiffness) * 0.82f
        adsVelocity += ((adsTarget - ads) * adsStiffness - adsVelocity * adsDamping) * dt
        ads = (ads + adsVelocity * dt).coerceIn(-0.04f, 1.05f)
        sprint += (sprintTarget - sprint) * (1f - exp(-dt * 9f))

        val sinceFire = now - firedAt
        if (sinceFire in 0..40) heat = minOf(1f, heat + 0.16f)
        heat *= exp(-dt * 0.55f)

        // Per-weapon recoil spring: instant kick, muzzle climb, lateral walk, roll, recovery.
        val recoilT = if (sinceFire >= 0) sinceFire.toFloat() / anim.recoveryMs else 99f
        val recoilPulse = if (recoilT < 1.6f) {
            val rise = 1f - exp(-recoilT * 18f)
            val decay = exp(-recoilT * 3.4f)
            rise * decay
        } else 0f
        val lateralPattern = floatArrayOf(0.35f, -0.55f, 0.8f, -0.25f, 0.55f, -0.85f, 0.2f, -0.4f)
        val lateral = lateralPattern[abs(shotCount) % lateralPattern.size] * anim.lateralDeg * recoilPulse * fx.recoilMul
        val climb = anim.muzzleRiseDeg * recoilPulse * fx.recoilMul * (1f + heat * 0.35f)

        val reloadLeft = reloadUntilWall - System.currentTimeMillis()
        val reloadProgress = if (reloadLeft > 0 && reloadDurationMs > 0)
            (1f - reloadLeft.toFloat() / reloadDurationMs).coerceIn(0f, 1f) else -1f
        val reloadAmt = if (reloadProgress >= 0f) sin(reloadProgress * Math.PI).toFloat() else 0f

        val sinceSwitch = now - switchAt
        val drawProgress = (sinceSwitch.toFloat() / (anim.drawMs * fx.drawMul)).coerceIn(0f, 1f)
        val drawEase = 1f - (1f - drawProgress) * (1f - drawProgress) * (1f - drawProgress)
        val drawOvershoot = sin(drawProgress * Math.PI).toFloat() * (1f - drawProgress)

        val grenadeAmt = pulse(now - grenadeAt, 680)
        val medicalAmt = pulse(now - medicalAt, 950)
        val damageAmt = pulse(now - damageAt, 260)
        val inspectAmt = pulse(now - inspectAt, 1600)
        val utilityAmt = maxOf(grenadeAmt, medicalAmt)

        val breathing = sin(t * 1.55).toFloat()
        val scopeSway = ads * anim.scopeSwayAmp * fx.swayMul
        val swayX = ((sin(t * 1.25) * 0.0045 + sin(t * 2.7) * 0.0015) * anim.swayAmp * fx.swayMul).toFloat() * (1f - ads * 0.82f) +
            (sin(t * 0.9) * 0.0035 * scopeSway).toFloat()
        val swayY = ((breathing * 0.004 + cos(t * 1.9) * 0.002) * anim.swayAmp * fx.swayMul).toFloat() * (1f - ads * 0.75f) +
            (cos(t * 0.72) * 0.0028 * scopeSway).toFloat()
        // Turn lag: weapon trails phone rotation on a damped spring, less in ADS.
        val lagTargetX = (-turnVelocity * 0.00045f * anim.turnLag * (1f - ads * 0.65f)).coerceIn(-0.055f, 0.055f)
        lagVelX += ((lagTargetX - lagX) * 90f - lagVelX * 13f) * dt; lagX += lagVelX * dt
        lagVelY += ((0f - lagY) * 80f - lagVelY * 12f) * dt; lagY += lagVelY * dt
        val lowAmmo = AnimCatalog.isLowAmmo(ammo, magazine, wanted.weaponId)
        val empty = ammo <= 0
        val lowPulse = if (lowAmmo) (0.5f + 0.5f * sin(t * 7.0)).toFloat() else 0f
        val sprintBobX = sin(t * 8.4).toFloat() * 0.018f * sprint
        val sprintBobY = abs(cos(t * 8.4)).toFloat() * 0.022f * sprint

        val hipX = 0.295f; val hipY = -0.295f
        val adsX = 0f; val adsY = -0.085f - wanted.sightY * 0.62f
        val x = hipX + (adsX - hipX) * ads + swayX + lagX + sprintBobX +
            0.035f * reloadAmt + 0.10f * (1f - drawEase) + 0.05f * utilityAmt - 0.10f * inspectAmt
        val y = hipY + (adsY - hipY) * ads + swayY + lagY + sprintBobY - 0.012f * lowPulse - if (empty) 0.018f else 0f -
            0.085f * sprint - 0.105f * reloadAmt - 0.30f * (1f - drawEase) -
            0.16f * utilityAmt - 0.025f * damageAmt + 0.012f * recoilPulse + 0.035f * inspectAmt
        val z = -0.72f + anim.kickBack * fx.recoilMul * recoilPulse + 0.14f * ads +
            0.05f * (1f - drawEase) + 0.04f * utilityAmt
        val rotY = -7f * (1f - ads) + lagX * 90f + 20f * sprint + lateral + 10f * reloadAmt +
            18f * (1f - drawEase) + 12f * utilityAmt - 34f * inspectAmt
        val rotX = 3f * (1f - ads) - climb - 20f * reloadAmt - 18f * (1f - drawEase) -
            12f * sprint - 16f * utilityAmt + 5f * damageAmt - 2.5f * drawOvershoot - 8f * inspectAmt
        val rotZ = anim.rollDeg * fx.recoilMul * recoilPulse + 2.2f * lowPulse + if (empty) 3.5f else 0f + 13f * reloadAmt + 8f * sprint +
            10f * (1f - drawEase) + 7f * utilityAmt - 4f * damageAmt + 18f * inspectAmt

        Matrix.setIdentityM(view, 0)
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, y, z)
        Matrix.rotateM(model, 0, rotY, 0f, 1f, 0f)
        Matrix.rotateM(model, 0, rotX, 1f, 0f, 0f)
        Matrix.rotateM(model, 0, rotZ, 0f, 0f, 1f)

        GLES20.glUseProgram(program)
        GLES20.glUniform1f(uTime, t.toFloat())
        val muzzleGlow = ((if (sinceFire in 0..90) (1f - sinceFire / 90f) * 0.9f else 0f) * fx.flashMul) + heat * 0.22f
        GLES20.glUniform1f(uMuzzle, muzzleGlow)
        GLES20.glUniform1f(uHeat, heat)
        bindTextures()
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aNormal)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glEnableVertexAttribArray(aLocal)
        GLES20.glEnableVertexAttribArray(aMaterial)
        GLES20.glEnableVertexAttribArray(aUv)

        val stride = 16 * 4
        for (mesh in partMeshes) {
            val off = partOffset(mesh.part, wanted.family, now, reloadProgress)
            Matrix.setIdentityM(offsetM, 0)
            Matrix.translateM(offsetM, 0, off[0], off[1], off[2])
            if (off[3] != 0f) Matrix.rotateM(offsetM, 0, off[3], 1f, 0f, 0f)
            if (off[4] != 0f) Matrix.rotateM(offsetM, 0, off[4], 0f, 1f, 0f)
            if (off[5] != 0f) Matrix.rotateM(offsetM, 0, off[5], 0f, 0f, 1f)
            Matrix.multiplyMM(partModel, 0, model, 0, offsetM, 0)
            Matrix.multiplyMM(tmp, 0, view, 0, partModel, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, partModel, 0)
            val buf = mesh.buffer
            buf.position(0); GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(3); GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(6); GLES20.glVertexAttribPointer(aColor, 4, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(10); GLES20.glVertexAttribPointer(aLocal, 3, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(13); GLES20.glVertexAttribPointer(aMaterial, 1, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(14); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, stride, buf)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.count)
        }

        if (effectsLevel > 0) {
            Matrix.multiplyMM(tmp, 0, view, 0, model, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0)
            drawEffects(wanted, now, reloadProgress, sprint, reloadAmt)
        }
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aNormal)
        GLES20.glDisableVertexAttribArray(aColor)
        GLES20.glDisableVertexAttribArray(aLocal)
        GLES20.glDisableVertexAttribArray(aMaterial)
        GLES20.glDisableVertexAttribArray(aUv)
    }


    private fun textureSampleSize(): Int = when {
        effectsLevel >= 4 -> 1   // 2048 px WebP source -> 2048 px on GPU (Milestone P)
        effectsLevel == 3 -> 2   // -> 1024 px
        effectsLevel == 2 -> 4   // -> 512 px
        effectsLevel == 1 -> 8   // -> 256 px
        else -> 0
    }

    private fun createFallbackTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        val pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        pixel.put(byteArrayOf(255.toByte(), 255.toByte(), 255.toByte(), 255.toByte())).position(0)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixel)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        return ids[0]
    }

    private fun loadTexture(assetPath: String, extraSample: Int = 1): Int {
        val sample = textureSampleSize() * extraSample
        if (sample == 0) return 0
        var bitmap: Bitmap? = null
        return try {
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            bitmap = ctx.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, options) }
                ?: return 0
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            val extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: ""
            if (extensions.contains("GL_EXT_texture_filter_anisotropic")) {
                // 0x84FE = GL_TEXTURE_MAX_ANISOTROPY_EXT
                GLES20.glTexParameterf(GLES20.GL_TEXTURE_2D, 0x84FE, if (effectsLevel >= 4) 16f else 8f)
            }
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            Diag.log("graphics", "loaded $assetPath at ${bitmap.width}x${bitmap.height}")
            ids[0]
        } catch (t: Throwable) {
            Log.w("CARE/graphics", "texture unavailable: $assetPath", t)
            Diag.log("graphics", "texture unavailable: $assetPath (${t.message})")
            0
        } finally {
            bitmap?.recycle()
        }
    }

    private fun deleteTexture(id: Int) {
        if (id != 0) GLES20.glDeleteTextures(1, intArrayOf(id), 0)
    }

    private fun loadWeaponTextures(weaponId: String) {
        if (textureWeaponId == weaponId) return
        deleteTexture(weaponAlbedoTex); deleteTexture(weaponNormalTex)
        val skinSuffix = when (skinId) { "carbon" -> "_carbon"; "desert" -> "_desert"; "arctic" -> "_arctic"; "neon" -> "_neon"; "gilded" -> "_gilded"; else -> "" }
        weaponAlbedoTex = loadTexture("graphics/${weaponId}_albedo_rough${skinSuffix}.webp")
        if (weaponAlbedoTex == 0 && skinSuffix.isNotEmpty()) {
            weaponAlbedoTex = loadTexture("graphics/${weaponId}_albedo_rough.webp")
        }
        weaponNormalTex = loadTexture("graphics/${weaponId}_normal_metal_ao.webp")
        textureWeaponId = weaponId
    }

    private fun bindTexture(unit: Int, id: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (id != 0) id else fallbackTex)
    }

    private fun bindTextures() {
        val ready = weaponAlbedoTex != 0 && weaponNormalTex != 0 &&
            materialAlbedoTex != 0 && materialNormalTex != 0 && environmentTex != 0
        GLES20.glUniform1f(uTextures, if (ready) 1f else 0f)
        bindTexture(0, weaponAlbedoTex)
        bindTexture(1, weaponNormalTex)
        bindTexture(2, materialAlbedoTex)
        bindTexture(3, materialNormalTex)
        bindTexture(4, environmentTex)
        bindTexture(5, effectsTex)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun pulse(ageMs: Long, durationMs: Long): Float =
        if (ageMs in 0..durationMs) sin(ageMs.toFloat() / durationMs * Math.PI).toFloat() else 0f

    /**
     * Articulated part offsets: dx, dy, dz, rotX, rotY, rotZ.
     * This is what makes the slide/bolt/pump/magazine/hands actually move.
     */
    private fun partOffset(part: WeaponPart, weaponId: String, now: Long, reloadProgress: Float): FloatArray {
        val off = FloatArray(6)
        val name = part.name
        val anim = WeaponAnimations.get(weaponId)
        val sinceFire = now - firedAt
        val actionT = if (sinceFire >= 0) sinceFire.toFloat() / anim.actionMs else 99f
        val actionPulse = if (actionT < 1f) sin(actionT * Math.PI).toFloat() else 0f
        val dryPulse = pulse(now - dryFireAt, 180)
        val reloading = reloadProgress >= 0f

        when {
            name.contains("trigger") -> off[3] = 16f * maxOf(actionPulse, dryPulse)
            name == "hammer" -> off[3] = -22f * maxOf(actionPulse, dryPulse)
            weaponId == "pistol" && (name.contains("slide") || name.contains("red_dot")) -> {
                val lockBack = if (reloading) WeaponAnimations.phase(reloadProgress, 0.02f, 0.86f) else 0f
                off[2] = 0.058f * maxOf(actionPulse, lockBack)
            }
            weaponId == "rifle" && name == "charging_handle" -> {
                val reloadPull = if (reloading) WeaponAnimations.phase(reloadProgress, 0.74f, 0.94f) else 0f
                off[2] = 0.045f * maxOf(actionPulse, reloadPull)
            }
            weaponId == "sniper" && (name == "bolt_handle" || name == "bolt_knob") -> {
                val cycle = maxOf(actionPulse, if (reloading) WeaponAnimations.phase(reloadProgress, 0.70f, 0.96f) else 0f)
                off[0] = 0.018f * cycle
                off[1] = 0.020f * cycle
                off[2] = 0.075f * cycle
                off[5] = -28f * cycle
            }
            weaponId == "shotgun" && name == "pump" -> {
                val delayed = if (sinceFire in 140..660) sin((sinceFire - 140) / 520f * Math.PI).toFloat() else 0f
                val rack = if (reloading) WeaponAnimations.phase(reloadProgress, 0.82f, 0.98f) else 0f
                off[2] = 0.085f * maxOf(delayed, rack)
            }
            name.contains("magazine") || name.contains("mag_window") -> {
                if (reloading && weaponId != "shotgun") {
                    val drop = WeaponAnimations.phase(reloadProgress, 0.10f, 0.40f)
                    val insert = WeaponAnimations.phase(reloadProgress, 0.46f, 0.74f)
                    off[1] = -0.24f * drop - 0.16f * insert
                    off[2] = 0.035f * drop
                    off[3] = 18f * drop
                }
            }
        }

        val isLeftHand = name.startsWith("${weaponId}_left_")
        val isRightHand = name.startsWith("${weaponId}_right_")
        if (isLeftHand && reloading) {
            when (weaponId) {
                "shotgun" -> {
                    val load = WeaponAnimations.phase(reloadProgress, 0.12f, 0.82f)
                    off[0] += 0.035f * load; off[1] += -0.055f * load; off[2] += 0.16f * load
                    off[3] += -18f * load
                }
                else -> {
                    val magWork = WeaponAnimations.phase(reloadProgress, 0.08f, 0.78f)
                    off[0] += 0.020f * magWork; off[1] += -0.085f * magWork; off[2] += 0.20f * magWork
                    off[3] += -14f * magWork
                }
            }
        }
        if (isLeftHand && weaponId == "shotgun" && sinceFire in 140..660) {
            off[2] += 0.085f * sin((sinceFire - 140) / 520f * Math.PI).toFloat()
        }
        if (isRightHand) {
            off[1] += -0.004f * actionPulse
            off[5] += 2.5f * actionPulse
        }
        return off
    }

    // --- mesh building -------------------------------------------------------

    private fun animationKey(part: WeaponPart, weaponId: String): String {
        val name = part.name
        return when {
            name.startsWith("${weaponId}_left_") -> "${weaponId}_left_group"
            name.startsWith("${weaponId}_right_") -> "${weaponId}_right_group"
            weaponId == "pistol" && (name.contains("slide") || name.contains("red_dot")) -> "slide_group"
            weaponId == "rifle" && name == "charging_handle" -> "charging_handle"
            weaponId == "sniper" && (name == "bolt_handle" || name == "bolt_knob") -> "bolt_handle"
            weaponId == "shotgun" && name == "pump" -> "pump"
            name.contains("magazine") || name.contains("mag_window") -> "magazine"
            name.contains("trigger") -> "trigger"
            name == "hammer" -> "hammer"
            else -> "static"
        }
    }

    private fun buildMesh(modelDef: WeaponModel) {
        // Milestone M has 317-341 parts per weapon. Merge parts that share the same
        // animation offset and material into one draw call; geometry/detail is unchanged,
        // but the phone does far fewer OpenGL draw calls.
        val groups = LinkedHashMap<String, MutableList<WeaponPart>>()
        for (part in modelDef.parts) {
            val key = animationKey(part, modelDef.family) + "|" + part.material
            groups.getOrPut(key) { mutableListOf() }.add(part)
        }
        partMeshes = groups.map { (key, parts) ->
            val verts = ArrayList<Float>(8192)
            for (part in parts) {
                when (part.shape) {
                    PartShape.BOX -> if (effectsLevel >= 3) addBevelledBox(verts, part) else addBox(verts, part)
                    PartShape.CYLINDER -> addCylinder(verts, part)
                    PartShape.SPHERE -> addSphere(verts, part)
                }
            }
            val arr = verts.toFloatArray()
            val buffer = ByteBuffer.allocateDirect(arr.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(arr); position(0) }
            val groupName = key.substringBefore('|')
            val dummy = WeaponPart(groupName, PartShape.BOX, 0f, 0f, 0f, 0.001f, 0.001f, 0.001f,
                color = 0xFFFFFFFF.toInt(), material = parts.first().material)
            PartMesh(dummy, buffer, arr.size / 16)
        }
        Diag.log("graphics", "${modelDef.weaponId}: ${modelDef.parts.size} parts merged into ${partMeshes.size} draw groups")
    }

    private fun colorOf(argb: Int): FloatArray = floatArrayOf(
        ((argb shr 16) and 0xFF) / 255f,
        ((argb shr 8) and 0xFF) / 255f,
        (argb and 0xFF) / 255f,
        ((argb ushr 24) and 0xFF) / 255f
    )

    private fun transform(part: WeaponPart, lx: Float, ly: Float, lz: Float): FloatArray {
        var x = lx; var y = ly; var z = lz
        val rx = Math.toRadians(part.rotX.toDouble())
        val ry = Math.toRadians(part.rotY.toDouble())
        val rz = Math.toRadians(part.rotZ.toDouble())
        // rotate X, then Y, then Z
        var y1 = (y * cos(rx) - z * sin(rx)).toFloat()
        var z1 = (y * sin(rx) + z * cos(rx)).toFloat()
        y = y1; z = z1
        var x1 = (x * cos(ry) + z * sin(ry)).toFloat()
        z1 = (-x * sin(ry) + z * cos(ry)).toFloat()
        x = x1; z = z1
        x1 = (x * cos(rz) - y * sin(rz)).toFloat()
        y1 = (x * sin(rz) + y * cos(rz)).toFloat()
        x = x1; y = y1
        return floatArrayOf(x + part.x, y + part.y, z + part.z)
    }

    private fun normalOf(part: WeaponPart, nx: Float, ny: Float, nz: Float): FloatArray {
        val p = transform(WeaponPart("", PartShape.BOX, 0f, 0f, 0f, 0f, 0f, 0f,
            part.rotX, part.rotY, part.rotZ, 0), nx, ny, nz)
        val len = kotlin.math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]).coerceAtLeast(0.0001f)
        return floatArrayOf(p[0] / len, p[1] / len, p[2] / len)
    }

    private fun emit(verts: ArrayList<Float>, part: WeaponPart,
                     lx: Float, ly: Float, lz: Float, nx: Float, ny: Float, nz: Float,
                     u: Float? = null, v: Float? = null) {
        val p = transform(part, lx, ly, lz)
        val n = normalOf(part, nx, ny, nz)
        val c = colorOf(part.color)
        verts.add(p[0]); verts.add(p[1]); verts.add(p[2])
        verts.add(n[0]); verts.add(n[1]); verts.add(n[2])
        verts.add(c[0]); verts.add(c[1]); verts.add(c[2]); verts.add(c[3])
        verts.add(lx); verts.add(ly); verts.add(lz)
        verts.add(part.material.toFloat())
        val uu = u ?: when {
            abs(nx) >= abs(ny) && abs(nx) >= abs(nz) -> lz * 8f + 0.5f
            abs(ny) >= abs(nz) -> lx * 8f + 0.5f
            else -> lx * 8f + 0.5f
        }
        val vv = v ?: when {
            abs(nx) >= abs(ny) && abs(nx) >= abs(nz) -> ly * 8f + 0.5f
            abs(ny) >= abs(nz) -> lz * 8f + 0.5f
            else -> ly * 8f + 0.5f
        }
        verts.add(uu); verts.add(vv)
    }

    private fun quad(verts: ArrayList<Float>, part: WeaponPart,
                     a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray,
                     n: FloatArray) {
        emit(verts, part, a[0], a[1], a[2], n[0], n[1], n[2])
        emit(verts, part, b[0], b[1], b[2], n[0], n[1], n[2])
        emit(verts, part, c[0], c[1], c[2], n[0], n[1], n[2])
        emit(verts, part, a[0], a[1], a[2], n[0], n[1], n[2])
        emit(verts, part, c[0], c[1], c[2], n[0], n[1], n[2])
        emit(verts, part, d[0], d[1], d[2], n[0], n[1], n[2])
    }

    private fun addBox(verts: ArrayList<Float>, part: WeaponPart) {
        val x = part.sx / 2; val y = part.sy / 2; val z = part.sz / 2
        val v = arrayOf(
            floatArrayOf(-x, -y, -z), floatArrayOf(x, -y, -z), floatArrayOf(x, y, -z), floatArrayOf(-x, y, -z),
            floatArrayOf(-x, -y, z), floatArrayOf(x, -y, z), floatArrayOf(x, y, z), floatArrayOf(-x, y, z)
        )
        quad(verts, part, v[0], v[1], v[2], v[3], floatArrayOf(0f, 0f, -1f)) // front
        quad(verts, part, v[5], v[4], v[7], v[6], floatArrayOf(0f, 0f, 1f))  // back
        quad(verts, part, v[4], v[0], v[3], v[7], floatArrayOf(-1f, 0f, 0f)) // left
        quad(verts, part, v[1], v[5], v[6], v[2], floatArrayOf(1f, 0f, 0f))  // right
        quad(verts, part, v[3], v[2], v[6], v[7], floatArrayOf(0f, 1f, 0f))  // top
        quad(verts, part, v[4], v[5], v[1], v[0], floatArrayOf(0f, -1f, 0f)) // bottom
    }


    /** Chamfered box used by Ultra/MAX: catches edge highlights instead of razor-sharp CG corners. */
    private fun addBevelledBox(verts: ArrayList<Float>, part: WeaponPart) {
        val hx = part.sx / 2; val hy = part.sy / 2; val hz = part.sz / 2
        val b = minOf(0.007f, minOf(hx, minOf(hy, hz)) * 0.30f)
        fun pt(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) =
            emit(verts, part, x, y, z, nx, ny, nz)
        fun quadPts(a: FloatArray, bq: FloatArray, c: FloatArray, d: FloatArray, n: FloatArray) {
            pt(a[0], a[1], a[2], n[0], n[1], n[2]); pt(bq[0], bq[1], bq[2], n[0], n[1], n[2])
            pt(c[0], c[1], c[2], n[0], n[1], n[2]); pt(a[0], a[1], a[2], n[0], n[1], n[2])
            pt(c[0], c[1], c[2], n[0], n[1], n[2]); pt(d[0], d[1], d[2], n[0], n[1], n[2])
        }
        val ix = hx - b; val iy = hy - b; val iz = hz - b
        // Main faces (inset by the bevel).
        quadPts(floatArrayOf(-ix, -iy, -hz), floatArrayOf(ix, -iy, -hz), floatArrayOf(ix, iy, -hz), floatArrayOf(-ix, iy, -hz), floatArrayOf(0f, 0f, -1f))
        quadPts(floatArrayOf(ix, -iy, hz), floatArrayOf(-ix, -iy, hz), floatArrayOf(-ix, iy, hz), floatArrayOf(ix, iy, hz), floatArrayOf(0f, 0f, 1f))
        quadPts(floatArrayOf(-hx, -iy, iz), floatArrayOf(-hx, -iy, -iz), floatArrayOf(-hx, iy, -iz), floatArrayOf(-hx, iy, iz), floatArrayOf(-1f, 0f, 0f))
        quadPts(floatArrayOf(hx, -iy, -iz), floatArrayOf(hx, -iy, iz), floatArrayOf(hx, iy, iz), floatArrayOf(hx, iy, -iz), floatArrayOf(1f, 0f, 0f))
        quadPts(floatArrayOf(-ix, hy, -iz), floatArrayOf(ix, hy, -iz), floatArrayOf(ix, hy, iz), floatArrayOf(-ix, hy, iz), floatArrayOf(0f, 1f, 0f))
        quadPts(floatArrayOf(-ix, -hy, iz), floatArrayOf(ix, -hy, iz), floatArrayOf(ix, -hy, -iz), floatArrayOf(-ix, -hy, -iz), floatArrayOf(0f, -1f, 0f))
        val e = 0.7071f
        // Edge chamfers.
        quadPts(floatArrayOf(ix, -iy, -hz), floatArrayOf(ix, iy, -hz), floatArrayOf(hx, iy, -iz), floatArrayOf(hx, -iy, -iz), floatArrayOf(e, 0f, -e))
        quadPts(floatArrayOf(-ix, iy, -hz), floatArrayOf(-ix, -iy, -hz), floatArrayOf(-hx, -iy, -iz), floatArrayOf(-hx, iy, -iz), floatArrayOf(-e, 0f, -e))
        quadPts(floatArrayOf(-ix, -iy, hz), floatArrayOf(-ix, iy, hz), floatArrayOf(-hx, iy, iz), floatArrayOf(-hx, -iy, iz), floatArrayOf(-e, 0f, e))
        quadPts(floatArrayOf(ix, iy, hz), floatArrayOf(ix, -iy, hz), floatArrayOf(hx, -iy, iz), floatArrayOf(hx, iy, iz), floatArrayOf(e, 0f, e))
        quadPts(floatArrayOf(-ix, iy, -hz), floatArrayOf(ix, iy, -hz), floatArrayOf(ix, hy, -iz), floatArrayOf(-ix, hy, -iz), floatArrayOf(0f, e, -e))
        quadPts(floatArrayOf(ix, -iy, -hz), floatArrayOf(-ix, -iy, -hz), floatArrayOf(-ix, -hy, -iz), floatArrayOf(ix, -hy, -iz), floatArrayOf(0f, -e, -e))
        quadPts(floatArrayOf(ix, iy, hz), floatArrayOf(-ix, iy, hz), floatArrayOf(-ix, hy, iz), floatArrayOf(ix, hy, iz), floatArrayOf(0f, e, e))
        quadPts(floatArrayOf(-ix, -iy, hz), floatArrayOf(ix, -iy, hz), floatArrayOf(ix, -hy, iz), floatArrayOf(-ix, -hy, iz), floatArrayOf(0f, -e, e))
        quadPts(floatArrayOf(hx, iy, -iz), floatArrayOf(hx, iy, iz), floatArrayOf(ix, hy, iz), floatArrayOf(ix, hy, -iz), floatArrayOf(e, e, 0f))
        quadPts(floatArrayOf(-hx, iy, iz), floatArrayOf(-hx, iy, -iz), floatArrayOf(-ix, hy, -iz), floatArrayOf(-ix, hy, iz), floatArrayOf(-e, e, 0f))
        quadPts(floatArrayOf(hx, -iy, iz), floatArrayOf(hx, -iy, -iz), floatArrayOf(ix, -hy, -iz), floatArrayOf(ix, -hy, iz), floatArrayOf(e, -e, 0f))
        quadPts(floatArrayOf(-hx, -iy, -iz), floatArrayOf(-hx, -iy, iz), floatArrayOf(-ix, -hy, iz), floatArrayOf(-ix, -hy, -iz), floatArrayOf(-e, -e, 0f))
        // Corner triangles.
        for (sx in floatArrayOf(-1f, 1f)) for (sy in floatArrayOf(-1f, 1f)) for (sz in floatArrayOf(-1f, 1f)) {
            val n = floatArrayOf(sx * 0.5773f, sy * 0.5773f, sz * 0.5773f)
            pt(sx * ix, sy * iy, sz * hz, n[0], n[1], n[2])
            pt(sx * hx, sy * iy, sz * iz, n[0], n[1], n[2])
            pt(sx * ix, sy * hy, sz * iz, n[0], n[1], n[2])
        }
    }

    private fun addSphere(verts: ArrayList<Float>, part: WeaponPart) {
        val lon = when (effectsLevel) { 0 -> 12; 1 -> 18; 2 -> 28; 3 -> 44; else -> 64 }
        val lat = lon / 2
        fun point(theta: Double, phi: Double): FloatArray {
            val x = (part.sx * sin(theta) * cos(phi)).toFloat()
            val y = (part.sy * cos(theta)).toFloat()
            val z = (part.sz * sin(theta) * sin(phi)).toFloat()
            return floatArrayOf(x, y, z)
        }
        for (i in 0 until lat) {
            val t0 = i * Math.PI / lat
            val t1 = (i + 1) * Math.PI / lat
            for (j in 0 until lon) {
                val p0 = j * 2 * Math.PI / lon
                val p1 = (j + 1) * 2 * Math.PI / lon
                val a = point(t0, p0); val bq = point(t0, p1); val c = point(t1, p1); val d = point(t1, p0)
                fun emitSphere(q: FloatArray, u: Float, v: Float) {
                    val nx = q[0] / maxOf(part.sx * part.sx, 0.000001f)
                    val ny = q[1] / maxOf(part.sy * part.sy, 0.000001f)
                    val nz = q[2] / maxOf(part.sz * part.sz, 0.000001f)
                    emit(verts, part, q[0], q[1], q[2], nx, ny, nz, u, v)
                }
                emitSphere(a, j.toFloat() / lon, i.toFloat() / lat)
                emitSphere(bq, (j + 1).toFloat() / lon, i.toFloat() / lat)
                emitSphere(c, (j + 1).toFloat() / lon, (i + 1).toFloat() / lat)
                emitSphere(a, j.toFloat() / lon, i.toFloat() / lat)
                emitSphere(c, (j + 1).toFloat() / lon, (i + 1).toFloat() / lat)
                emitSphere(d, j.toFloat() / lon, (i + 1).toFloat() / lat)
            }
        }
    }

    private fun addCylinder(verts: ArrayList<Float>, part: WeaponPart) {
        val r = part.sx
        val half = part.sz / 2
        val segments = when (effectsLevel) { 0 -> 14; 1 -> 24; 2 -> 40; 3 -> 64; else -> 96 }
        for (i in 0 until segments) {
            val a0 = i * 2 * Math.PI / segments
            val a1 = (i + 1) * 2 * Math.PI / segments
            val x0 = (r * cos(a0)).toFloat(); val y0 = (r * sin(a0)).toFloat()
            val x1 = (r * cos(a1)).toFloat(); val y1 = (r * sin(a1)).toFloat()
            val nx0 = cos(a0).toFloat(); val ny0 = sin(a0).toFloat()
            val nx1 = cos(a1).toFloat(); val ny1 = sin(a1).toFloat()
            val u0 = i.toFloat() / segments; val u1 = (i + 1).toFloat() / segments
            // Smooth-shaded side.
            emit(verts, part, x0, y0, -half, nx0, ny0, 0f, u0, 0f)
            emit(verts, part, x1, y1, -half, nx1, ny1, 0f, u1, 0f)
            emit(verts, part, x1, y1, half, nx1, ny1, 0f, u1, 1f)
            emit(verts, part, x0, y0, -half, nx0, ny0, 0f, u0, 0f)
            emit(verts, part, x1, y1, half, nx1, ny1, 0f, u1, 1f)
            emit(verts, part, x0, y0, half, nx0, ny0, 0f, u0, 1f)
            // front cap
            emit(verts, part, 0f, 0f, -half, 0f, 0f, -1f)
            emit(verts, part, x1, y1, -half, 0f, 0f, -1f)
            emit(verts, part, x0, y0, -half, 0f, 0f, -1f)
            // back cap
            emit(verts, part, 0f, 0f, half, 0f, 0f, 1f)
            emit(verts, part, x0, y0, half, 0f, 0f, 1f)
            emit(verts, part, x1, y1, half, 0f, 0f, 1f)
        }
    }


    private fun emitDyn(verts: ArrayList<Float>, x: Float, y: Float, z: Float,
                        color: FloatArray, material: Float, u: Float = 0f, v: Float = 0f) {
        verts.add(x); verts.add(y); verts.add(z)
        verts.add(0f); verts.add(0f); verts.add(1f)
        verts.add(color[0]); verts.add(color[1]); verts.add(color[2]); verts.add(color[3])
        verts.add(x); verts.add(y); verts.add(z)
        verts.add(material)
        verts.add(u); verts.add(v)
    }

    /** Camera-facing textured effect quad. uvRect is (left, top, right, bottom) in the effects atlas. */
    private fun dynQuad(verts: ArrayList<Float>, cx: Float, cy: Float, cz: Float,
                        w: Float, h: Float, color: FloatArray, uvRect: FloatArray) {
        val x0 = cx - w / 2; val x1 = cx + w / 2
        val y0 = cy - h / 2; val y1 = cy + h / 2
        emitDyn(verts, x0, y0, cz, color, 10f, uvRect[0], uvRect[3])
        emitDyn(verts, x1, y0, cz, color, 10f, uvRect[2], uvRect[3])
        emitDyn(verts, x1, y1, cz, color, 10f, uvRect[2], uvRect[1])
        emitDyn(verts, x0, y0, cz, color, 10f, uvRect[0], uvRect[3])
        emitDyn(verts, x1, y1, cz, color, 10f, uvRect[2], uvRect[1])
        emitDyn(verts, x0, y1, cz, color, 10f, uvRect[0], uvRect[1])
    }

    private fun dynBox(verts: ArrayList<Float>, cx: Float, cy: Float, cz: Float,
                       sx: Float, sy: Float, sz: Float, color: FloatArray, material: Float = 4f) {
        val x = sx / 2; val y = sy / 2; val z = sz / 2
        val v = arrayOf(
            floatArrayOf(cx - x, cy - y, cz - z), floatArrayOf(cx + x, cy - y, cz - z),
            floatArrayOf(cx + x, cy + y, cz - z), floatArrayOf(cx - x, cy + y, cz - z),
            floatArrayOf(cx - x, cy - y, cz + z), floatArrayOf(cx + x, cy - y, cz + z),
            floatArrayOf(cx + x, cy + y, cz + z), floatArrayOf(cx - x, cy + y, cz + z)
        )
        val faces = arrayOf(
            intArrayOf(0, 1, 2, 0, 2, 3), intArrayOf(5, 4, 7, 5, 7, 6),
            intArrayOf(4, 0, 3, 4, 3, 7), intArrayOf(1, 5, 6, 1, 6, 2),
            intArrayOf(3, 2, 6, 3, 6, 7), intArrayOf(4, 5, 1, 4, 1, 0)
        )
        for (f in faces) for (i in f) emitDyn(verts, v[i][0], v[i][1], v[i][2], color, material)
    }

    private fun drawEffectVerts(verts: ArrayList<Float>) {
        if (verts.isEmpty()) return
        val arr = verts.toFloatArray()
        effectBuffer.clear(); effectBuffer.put(arr); effectBuffer.position(0)
        val stride = 16 * 4
        effectBuffer.position(0); GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, effectBuffer)
        effectBuffer.position(3); GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, stride, effectBuffer)
        effectBuffer.position(6); GLES20.glVertexAttribPointer(aColor, 4, GLES20.GL_FLOAT, false, stride, effectBuffer)
        effectBuffer.position(10); GLES20.glVertexAttribPointer(aLocal, 3, GLES20.GL_FLOAT, false, stride, effectBuffer)
        effectBuffer.position(13); GLES20.glVertexAttribPointer(aMaterial, 1, GLES20.GL_FLOAT, false, stride, effectBuffer)
        effectBuffer.position(14); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, stride, effectBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, arr.size / 16)
    }

    /** Muzzle flash, tracer, laser, smoke, sparks, brass and reload shells. */
    private fun drawEffects(modelDef: WeaponModel, now: Long, reloadProgress: Float, sprintAmt: Float, reloadAmt: Float) {
        val anim = WeaponAnimations.get(modelDef.weaponId)
        val since = now - firedAt
        val mx = modelDef.muzzleX; val my = modelDef.muzzleY; val mz = modelDef.muzzleZ

        // Ejected brass and shotgun reload shells use normal blending.
        val solid = ArrayList<Float>()
        if (since in 0..560) {
            val t = since / 1000f
            dynBox(solid, 0.075f + 0.55f * t, 0.025f + 0.55f * t - 1.7f * t * t, 0.02f + 0.12f * t,
                0.012f, 0.012f, 0.032f, floatArrayOf(0.95f, 0.62f, 0.18f, 1f), material = 1f)
        }
        if (modelDef.weaponId == "shotgun" && reloadProgress in 0.12f..0.82f) {
            val cycle = ((reloadProgress - 0.12f) / 0.70f * 3f) % 1f
            val insert = sin(cycle * Math.PI).toFloat()
            dynBox(solid, -0.01f, -0.16f + 0.075f * insert, -0.10f,
                0.018f, 0.018f, 0.045f, floatArrayOf(0.85f, 0.25f, 0.10f, 1f), material = 1f)
        }
        drawEffectVerts(solid)

        GLES20.glDepthMask(false)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        val glow = ArrayList<Float>()

        // Laser sight: subtle beam plus a bright dot far down the aim ray.
        if (effectsLevel >= 2 && sprintAmt < 0.35f && reloadAmt < 0.35f) {
            val laser = colorOf(anim.laserColor)
            dynBox(glow, 0.026f, 0.012f, mz - 1.45f, 0.0025f, 0.0025f, 2.9f,
                floatArrayOf(laser[0], laser[1], laser[2], 0.20f))
            dynBox(glow, 0.026f, 0.012f, mz - 2.92f, 0.018f, 0.018f, 0.018f,
                floatArrayOf(laser[0], laser[1], laser[2], 0.85f))
            if (effectsTex != 0) dynQuad(glow, 0.026f, 0.012f, mz - 2.93f, 0.11f, 0.11f,
                floatArrayOf(laser[0], laser[1], laser[2], 0.55f), floatArrayOf(0f, 0.5f, 0.5f, 1f))
        }

        if (since in 0..150) {
            val fade = 1f - since / 150f
            val tracer = colorOf(anim.tracerColor)
            val pellets = if (modelDef.weaponId == "shotgun") 7 else 1
            for (i in 0 until pellets) {
                val spreadX = if (pellets == 1) 0f else (i - 3) * 0.018f
                val spreadY = if (pellets == 1) 0f else ((i * 37) % 5 - 2) * 0.014f
                dynBox(glow, mx + spreadX, my + spreadY, mz - 1.55f, 0.011f, 0.011f, 3.1f,
                    floatArrayOf(tracer[0], tracer[1], tracer[2], 0.46f * fade))
                dynBox(glow, mx + spreadX, my + spreadY, mz - 1.55f, 0.004f, 0.004f, 3.1f,
                    floatArrayOf(1f, 1f, 1f, 0.92f * fade))
            }
        }
        if (since in 0..85) {
            val fade = 1f - since / 85f
            val flicker = 0.82f + 0.30f * sin(now * 0.11).toFloat()
            val size = (0.10f + 0.05f * modelDef.recoil) * flicker
            dynBox(glow, mx, my, mz - 0.085f, size * 0.36f, size * 0.36f, 0.22f,
                floatArrayOf(1f, 0.72f, 0.18f, 0.90f * fade))
            dynBox(glow, mx, my, mz - 0.050f, size * 1.65f, size * 0.20f, 0.11f,
                floatArrayOf(1f, 0.42f, 0.08f, 0.64f * fade))
            dynBox(glow, mx, my, mz - 0.050f, size * 0.20f, size * 1.65f, 0.11f,
                floatArrayOf(1f, 0.55f, 0.10f, 0.64f * fade))
            dynBox(glow, mx, my, mz - 0.038f, size * 0.76f, size * 0.76f, 0.075f,
                floatArrayOf(1f, 0.95f, 0.72f, 0.96f * fade))
            if (effectsTex != 0) {
                dynQuad(glow, mx, my, mz - 0.075f, size * 2.65f, size * 2.65f,
                    floatArrayOf(1f, 0.82f, 0.42f, 0.96f * fade), floatArrayOf(0f, 0f, 0.5f, 0.5f))
                dynQuad(glow, mx, my, mz - 0.090f, size * 3.6f, size * 3.6f,
                    floatArrayOf(1f, 0.55f, 0.16f, 0.42f * fade), floatArrayOf(0f, 0.5f, 0.5f, 1f))
                dynQuad(glow, mx, my, mz - 0.065f, size * 2.1f, size * 2.1f,
                    floatArrayOf(1f, 0.72f, 0.25f, 0.72f * fade), floatArrayOf(0.5f, 0.5f, 1f, 1f))
            }
            // Sparks.
            val sparkCount = if (effectsLevel >= 4) 46 else if (effectsLevel == 3) 28 else 10
            for (i in 0 until sparkCount) {
                val a = i * 2.399f + shotCount * 0.7f
                val dist = 0.05f + (since / 85f) * 0.16f
                dynBox(glow, mx + cos(a.toDouble()).toFloat() * dist,
                    my + sin(a.toDouble()).toFloat() * dist, mz - 0.06f - dist * 0.5f,
                    0.006f, 0.006f, 0.028f, floatArrayOf(1f, 0.62f, 0.15f, 0.8f * fade))
            }
        }
        drawEffectVerts(glow)

        // Smoke uses normal alpha blending so it reads as smoke, not glow.
        if (since in 40..900 && effectsLevel >= 2) {
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            val smoke = ArrayList<Float>()
            val k = (since - 40) / 860f
            val smokeCount = if (effectsLevel >= 4) 16 else if (effectsLevel == 3) 10 else 5
            for (i in 0 until smokeCount) {
                val drift = k * (0.05f + i * 0.014f)
                val size = 0.045f + k * 0.16f + i * 0.010f
                val sx = mx + sin(i * 2.1 + now * 0.002).toFloat() * 0.026f
                val sy = my + 0.025f + drift
                val sz = mz - 0.10f - i * 0.022f
                if (effectsTex != 0) {
                    dynQuad(smoke, sx, sy, sz, size * 1.55f, size * 1.25f,
                        floatArrayOf(0.78f, 0.82f, 0.86f, 0.20f * (1f - k)),
                        floatArrayOf(0.5f, 0f, 1f, 0.5f))
                } else {
                    dynBox(smoke, sx, sy, sz, size, size * 0.72f, size,
                        floatArrayOf(0.72f, 0.76f, 0.80f, 0.16f * (1f - k)), material = 0f)
                }
            }
            drawEffectVerts(smoke)
        }
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(true)
    }

    private fun buildProgram(): Int {
        fun shader(type: Int, src: String): Int {
            val id = GLES20.glCreateShader(type)
            GLES20.glShaderSource(id, src)
            GLES20.glCompileShader(id)
            val status = IntArray(1)
            GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) Log.e("CARE/graphics", "shader compile failed: " + GLES20.glGetShaderInfoLog(id))
            return id
        }
        val vs = shader(GLES20.GL_VERTEX_SHADER, vertexShader)
        val fs = shader(GLES20.GL_FRAGMENT_SHADER, fragmentShader)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        val status = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) Log.e("CARE/graphics", "program link failed: " + GLES20.glGetProgramInfoLog(p))
        return p
    }
}
