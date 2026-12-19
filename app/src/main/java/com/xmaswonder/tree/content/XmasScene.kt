package com.xmaswonder.tree.content

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private const val CONFETTI_POOL = 70

/**
 * Owns the whole Christmas scene: entities, shared resources and animation state.
 *
 * Everything is authored in "design units" inside a 1.0 x 1.3 x 0.8 box centred on the
 * origin; [root] is scaled at runtime so the box fits the actual volume. All calls happen
 * on the main thread (SpatialView callbacks, tap callbacks and the ECS [XmasSystem]).
 */
class XmasScene {

    /** Listener for UI-facing state; invoked on the main thread. */
    var onStateChanged: ((XmasUiState) -> Unit)? = null

    val root = Entity().apply { setName("XmasRoot") }

    // ---- shared resources (one per geometry / look) ----
    private val physics = PhysicsMaterialResource()
    private val sphereMesh = MeshResource.createSphere(0.5f).apply { toGlobal() } // unit diameter, scaled per entity

    private val needleMat = pbr(Color4(0.05f, 0.42f, 0.18f, 1f), roughness = 0.85f)
    private val needleDarkMat = pbr(Color4(0.03f, 0.30f, 0.13f, 1f), roughness = 0.9f)
    private val trunkMat = pbr(Color4(0.42f, 0.24f, 0.12f, 1f), roughness = 0.9f)
    private val snowMat = pbr(Color4(0.96f, 0.97f, 1f, 1f), roughness = 0.6f)
    private val starGlowBase = Color4(0.9f, 0.65f, 0.1f, 1f)
    private val starGlowDark = Color4(0.50f, 0.30f, 0.05f, 1f)
    private val starGlowBright = Color4(1f, 0.90f, 0.45f, 1f)
    private val starMat = pbr(Color4(1f, 0.82f, 0.25f, 1f), metallic = 0.9f, roughness = 0.25f)
        .apply { setEmissiveColor(starGlowBase) }
    private val flakeMat = UnlitMaterial.create().apply { setBaseColor(Color4.WHITE); toGlobal() }
    private val giftMat = pbr(Color4(0.82f, 0.08f, 0.12f, 1f), roughness = 0.5f)
    private val ribbonMat = pbr(Color4(1f, 0.85f, 0.3f, 1f), metallic = 0.7f, roughness = 0.3f)

    private val ornamentColors = listOf(
        Color4(0.90f, 0.10f, 0.15f, 1f), // red
        Color4(1.00f, 0.78f, 0.20f, 1f), // gold
        Color4(0.20f, 0.45f, 0.95f, 1f), // blue
        Color4(0.85f, 0.85f, 0.92f, 1f), // silver
        Color4(0.65f, 0.20f, 0.85f, 1f), // purple
        Color4(1.00f, 0.45f, 0.65f, 1f), // pink
        Color4(0.15f, 0.75f, 0.65f, 1f), // teal
        Color4(1.00f, 0.55f, 0.10f, 1f), // orange
    )
    private val bulbRgb = listOf(
        floatArrayOf(1f, 0.25f, 0.25f),
        floatArrayOf(1f, 0.85f, 0.3f),
        floatArrayOf(0.35f, 0.7f, 1f),
        floatArrayOf(0.45f, 1f, 0.5f),
        floatArrayOf(1f, 0.5f, 0.9f),
    )
    private val bulbPalette = bulbRgb.map { Color4(it[0], it[1], it[2], 1f) }
    private val bulbOff = Color4(0.25f, 0.25f, 0.28f, 1f)

    /** One shared material per garland colour: twinkling updates 5 materials, not 30. */
    private val bulbMats = bulbRgb.map { UnlitMaterial.create().apply { setBaseColor(bulbOff); toGlobal() } }
    private var twinkleClock = 0f
    private var starGlowClock = 0f

    // ---- interactive entities ----
    private lateinit var star: Entity
    private lateinit var treeBody: Entity
    private lateinit var giftBox: Entity
    private lateinit var giftLid: Entity
    private val ornaments = mutableListOf<Ornament>()
    private val bulbs = mutableListOf<Bulb>()
    private val flakes = mutableListOf<Flake>()
    private val confetti = mutableListOf<Confetti>()

    // ---- state ----
    private var time = 0f
    private var lightsOn = false
    private var snowing = false
    private var starSpin = 0f
    private var starBurst = 0f
    private var lidTimer = -1f
    private var celebrated = false
    private var blessingIndex = -1
    private var message = "点一下彩球，把它挂上圣诞树吧"

    private val blessings = listOf(
        "🎄 圣诞快乐！愿你的冬天温暖又明亮",
        "⛄ 送你一个雪人：今年的烦恼统统冻住",
        "🎁 惊喜：明年的好运已经在路上",
        "✨ 许个愿吧，星星听得见",
        "🦌 驯鹿已出发，礼物今晚送达",
        "🔔 叮叮当~ 平安喜乐，万事胜意",
    )

    private class Ornament(
        val entity: Entity,
        val trayPos: Vector3,
        var hookPos: Vector3? = null,
        var flight: Float = -1f, // <0: idle, 0..1: flying to hook
        var hung: Boolean = false,
    )

    private class Bulb(val entity: Entity, val group: Int)

    private class Flake(val entity: Entity, var pos: Vector3, val speed: Float, val sway: Float)

    /** Pooled confetti piece: created once, shown/hidden instead of being destroyed. */
    private class Confetti(val entity: Entity, var pos: Vector3 = Vector3.ZERO, var vel: Vector3 = Vector3.ZERO, var life: Float = 0f)

    private val hooks: List<Vector3> = buildHooks()
    private var nextHook = 0

    // ------------------------------------------------------------------ build

    /** True once [build] has created every entity; ticks and taps are ignored before that. */
    var isBuilt = false
        private set

    fun build() {
        if (isBuilt) return
        // snowy ground disc
        root.addChild(model(MeshResource.createCylinder(0.03f, 0.44f), snowMat, Vector3(0f, -0.63f, 0f)))
        // trunk
        root.addChild(model(MeshResource.createCylinder(0.12f, 0.055f), trunkMat, Vector3(0f, -0.56f, 0f)))

        // three cone tiers grouped under one tappable body
        treeBody = Entity().apply { setName("TreeBody") }
        treeBody.addChild(model(MeshResource.createCone(0.44f, 0.36f), needleDarkMat, Vector3(0f, -0.29f, 0f)))
        treeBody.addChild(model(MeshResource.createCone(0.36f, 0.28f), needleMat, Vector3(0f, -0.07f, 0f)))
        treeBody.addChild(model(MeshResource.createCone(0.30f, 0.20f), needleDarkMat, Vector3(0f, 0.13f, 0f)))
        treeBody.makeTappable(ShapeResource.createCapsule(0.8f, 0.3f), Vector3(0f, -0.12f, 0f))
        root.addChild(treeBody)

        // star on top: an octahedron-like star from two rotated boxes + glowing core
        star = Entity().apply { setName("Star") }
        val starBox = MeshResource.createBox(Vector3(0.075f, 0.075f, 0.03f), 0.004f)
        star.addChild(model(starBox, starMat, Vector3.ZERO, EulerAngles(0f, 0f, 45f)))
        star.addChild(model(starBox, starMat, Vector3.ZERO))
        star.addChild(sphere(0.05f, starMat, Vector3.ZERO))
        star.transform().setPosition(Vector3(0f, 0.31f, 0f))
        star.makeTappable(ShapeResource.createSphere(0.07f), Vector3.ZERO)
        root.addChild(star)

        buildBulbs()
        buildOrnaments()
        buildGift()
        buildSnow()
        buildConfettiPool()
        isBuilt = true
        publish()
    }

    private fun buildBulbs() {
        // spiral garland wrapped around the cone tiers
        val count = 30
        for (i in 0 until count) {
            val t = i / (count - 1f)
            val y = -0.48f + t * 0.66f
            val r = coneRadiusAt(y) + 0.012f
            val a = t * 5.5f * 2f * PI.toFloat()
            val group = i % bulbMats.size
            val e = sphere(0.022f, bulbMats[group], Vector3(r * sin(a), y, r * cos(a)))
            root.addChild(e)
            bulbs += Bulb(e, group)
        }
    }

    private fun buildOrnaments() {
        val n = ornamentColors.size
        for (i in 0 until n) {
            // tray: an arc on the snow in front of the tree
            val a = (-0.62f + i * (1.24f / (n - 1))) // radians across the front
            val tray = Vector3(0.37f * sin(a), -0.585f, 0.37f * cos(a))
            val e = sphere(0.06f, pbr(ornamentColors[i], metallic = 0.6f, roughness = 0.2f), tray)
            e.setName("Ornament$i")
            e.makeTappable(ShapeResource.createSphere(0.045f), Vector3.ZERO)
            root.addChild(e)
            ornaments += Ornament(e, tray)
        }
    }

    private fun buildGift() {
        giftBox = Entity().apply { setName("Gift") }
        val base = Vector3(0.36f, -0.555f, -0.12f)
        giftBox.transform().setPosition(base)
        giftBox.addChild(model(MeshResource.createBox(Vector3(0.12f, 0.1f, 0.12f), 0.005f), giftMat, Vector3.ZERO))
        giftBox.addChild(model(MeshResource.createBox(Vector3(0.125f, 0.102f, 0.025f)), ribbonMat, Vector3.ZERO))
        giftBox.addChild(model(MeshResource.createBox(Vector3(0.025f, 0.102f, 0.125f)), ribbonMat, Vector3.ZERO))
        giftLid = Entity()
        giftLid.addChild(model(MeshResource.createBox(Vector3(0.135f, 0.03f, 0.135f), 0.006f), giftMat, Vector3.ZERO))
        giftLid.addChild(model(MeshResource.createTorus(0.03f, 0.008f), ribbonMat, Vector3(0f, 0.025f, 0f), EulerAngles(90f, 0f, 0f)))
        giftLid.transform().setPosition(Vector3(0f, 0.065f, 0f))
        giftBox.addChild(giftLid)
        giftBox.makeTappable(ShapeResource.createBox(Vector3(0.14f, 0.16f, 0.14f)), Vector3(0f, 0.02f, 0f))
        root.addChild(giftBox)
    }

    private fun buildSnow() {
        repeat(45) {
            val p = Vector3(rnd(-0.5f, 0.5f), rnd(-0.6f, 0.65f), rnd(-0.4f, 0.4f))
            val e = sphere(rnd(0.008f, 0.016f), flakeMat, p)
            e.enabled = false
            root.addChild(e)
            flakes += Flake(e, p, speed = rnd(0.06f, 0.14f), sway = rnd(0f, 6.28f))
        }
    }

    // ------------------------------------------------------------------ input

    /** Routes a tap on any descendant entity to the matching behaviour. */
    fun onTap(hit: Entity?) {
        if (!isBuilt) return
        val target = hit ?: return
        when {
            target.isUnder(star) -> toggleLights()
            target.isUnder(giftBox) -> openGift()
            target.isUnder(treeBody) -> toggleSnow()
            else -> ornaments.firstOrNull { target.isUnder(it.entity) }?.let { hang(it) }
        }
    }

    fun toggleLights() {
        if (!isBuilt) return
        lightsOn = !lightsOn
        starBurst = 1f
        message = if (lightsOn) "✨ 灯亮啦！再点星星可以关灯" else "灯关了，点星星重新点亮"
        if (!lightsOn) {
            bulbMats.forEach { it.setBaseColor(bulbOff) }
            starMat.setEmissiveColor(starGlowBase)
            starGlowClock = 0f
        }
        publish()
    }

    fun toggleSnow() {
        if (!isBuilt) return
        snowing = !snowing
        flakes.forEach { it.entity.enabled = snowing }
        message = if (snowing) "❄ 下雪了~ 点树身可以让雪停下" else "雪停了，点一下树身再下一场"
        publish()
    }

    private fun hang(o: Ornament) {
        if (o.hung || o.flight >= 0f) return
        if (nextHook >= hooks.size) return
        o.hookPos = hooks[nextHook++]
        o.flight = 0f
    }

    fun openGift() {
        if (!isBuilt) return
        if (lidTimer >= 0f) return
        lidTimer = 0f
        blessingIndex = (blessingIndex + 1 + Random.nextInt(blessings.size - 1)) % blessings.size
        message = blessings[blessingIndex]
        spawnConfetti(Vector3(0.36f, -0.47f, -0.12f), 40)
        publish()
    }

    fun reset() {
        if (!isBuilt) return
        ornaments.forEach {
            it.hung = false
            it.flight = -1f
            it.hookPos = null
            it.entity.transform().setPosition(it.trayPos)
        }
        nextHook = 0
        celebrated = false
        if (lightsOn) toggleLights()
        if (snowing) toggleSnow()
        message = "重新开始！点一下彩球，把它挂上圣诞树吧"
        publish()
    }

    // ------------------------------------------------------------------ per-frame

    fun tick(dtRaw: Float) {
        if (!isBuilt) return
        val dt = min(dtRaw, 0.05f)
        time += dt

        // star: slow spin, faster after a tap
        starBurst = max(0f, starBurst - dt * 1.2f)
        starSpin += dt * (25f + 360f * starBurst)
        val pulse = 1f + 0.25f * starBurst + if (lightsOn) 0.05f * sin(time * 4f) else 0f
        star.transform().setEulerAngles(EulerAngles(0f, starSpin, 0f))
        star.transform().setScaleVector(Vector3(pulse))

        // star glow: gentle breathing between dark and bright gold while the lights are on,
        // throttled to ~15 updates per second so the emissive state is not pushed every frame
        starGlowClock += dt
        if (lightsOn && starGlowClock >= 1f / 15f) {
            starGlowClock = 0f
            val k = 0.5f + 0.5f * sin(time * 9f) // ~1.4 breaths per second
            starMat.setEmissiveColor(
                Color4(
                    lerp(starGlowDark.red, starGlowBright.red, k),
                    lerp(starGlowDark.green, starGlowBright.green, k),
                    lerp(starGlowDark.blue, starGlowBright.blue, k),
                    1f,
                ),
            )
        }

        // twinkling garland, ~15 updates per second across 5 shared materials
        twinkleClock += dt
        if (lightsOn && twinkleClock >= 1f / 15f) {
            twinkleClock = 0f
            bulbMats.forEachIndexed { g, mat ->
                val rgb = bulbRgb[g]
                val k = 0.5f + 0.5f * sin(time * 3.2f + g * 1.26f)
                mat.setBaseColor(Color4(rgb[0] * k, rgb[1] * k, rgb[2] * k, 1f))
            }
        }

        // ornaments flying to their hooks along an arc
        var anyLanded = false
        for (o in ornaments) {
            if (o.flight < 0f) continue
            o.flight = min(1f, o.flight + dt / 0.7f)
            val t = easeInOut(o.flight)
            val to = o.hookPos!!
            val from = o.trayPos
            val arc = sin(t * PI.toFloat()) * 0.18f
            o.entity.transform().setPosition(
                Vector3(lerp(from.x, to.x, t), lerp(from.y, to.y, t) + arc, lerp(from.z, to.z, t) + arc * 0.5f),
            )
            if (o.flight >= 1f) {
                o.flight = -1f
                o.hung = true
                anyLanded = true
                spawnConfetti(to, 8)
            }
        }
        if (anyLanded) onOrnamentLanded()

        // gift lid pop: up + spin, then settle back
        if (lidTimer >= 0f) {
            lidTimer += dt
            val up = if (lidTimer < 2.2f) easeOutBack(min(1f, lidTimer / 0.45f)) else 1f - easeInOut(min(1f, (lidTimer - 2.2f) / 0.5f))
            giftLid.transform().setPosition(Vector3(0f, 0.065f + up * 0.16f, 0f))
            giftLid.transform().setEulerAngles(EulerAngles(up * 18f, lidTimer * 200f * up, 0f))
            if (lidTimer > 2.7f) {
                lidTimer = -1f
                giftLid.transform().setPosition(Vector3(0f, 0.065f, 0f))
                giftLid.transform().setEulerAngles(EulerAngles())
            }
        }

        // snow
        if (snowing) {
            for (f in flakes) {
                var y = f.pos.y - f.speed * dt
                if (y < -0.62f) y = 0.65f
                val x = f.pos.x + sin(time * 1.3f + f.sway) * 0.02f * dt
                f.pos = Vector3(x, y, f.pos.z)
                f.entity.transform().setPosition(f.pos)
            }
        }

        // confetti physics (pooled: expired pieces are hidden, never destroyed)
        for (c in confetti) {
            if (c.life <= 0f) continue
            c.life -= dt
            if (c.life <= 0f) {
                c.entity.enabled = false
                continue
            }
            c.vel = Vector3(c.vel.x * 0.98f, c.vel.y - 0.9f * dt, c.vel.z * 0.98f)
            c.pos = Vector3(c.pos.x + c.vel.x * dt, max(-0.6f, c.pos.y + c.vel.y * dt), c.pos.z + c.vel.z * dt)
            c.entity.transform().setPosition(c.pos)
            c.entity.transform().setEulerAngles(EulerAngles(time * 300f, time * 200f, 0f))
        }
    }

    private fun onOrnamentLanded() {
        val hung = ornaments.count { it.hung }
        message = if (hung < ornaments.size) "已挂上 $hung / ${ornaments.size} 个彩球" else "🎉 圣诞树装饰完成！"
        if (hung == ornaments.size && !celebrated) {
            celebrated = true
            if (!lightsOn) toggleLights()
            if (!snowing) toggleSnow()
            spawnConfetti(Vector3(0f, 0.32f, 0f), 60)
            message = "🎉 装饰完成！圣诞快乐！拆开礼物看看惊喜吧"
        }
        publish()
    }

    private fun buildConfettiPool() {
        repeat(CONFETTI_POOL) { i ->
            val e = model(confettiMesh, confettiMats[i % confettiMats.size], Vector3.ZERO)
            e.enabled = false
            root.addChild(e)
            confetti += Confetti(e)
        }
    }

    private fun spawnConfetti(at: Vector3, count: Int) {
        var spawned = 0
        // Prefer idle pieces; if the pool is busy, recycle the ones closest to expiring.
        val order = confetti.sortedBy { if (it.life <= 0f) -1f else it.life }
        for (c in order) {
            if (spawned >= count) break
            c.pos = at
            c.vel = Vector3(rnd(-0.35f, 0.35f), rnd(0.35f, 0.8f), rnd(-0.35f, 0.35f))
            c.life = rnd(1.2f, 2.0f)
            c.entity.transform().setPosition(at)
            c.entity.enabled = true
            spawned++
        }
    }

    // Shared resources reused by many entities are made global so destroying one entity
    // never releases them for the others; they are closed together in destroy().
    private val confettiMesh = MeshResource.createBox(Vector3(0.018f, 0.018f, 0.004f)).apply { toGlobal() }
    private val confettiMats: List<Material> = (ornamentColors + bulbPalette).map {
        UnlitMaterial.create().apply { setBaseColor(it); toGlobal() }
    }

    private fun publish() {
        onStateChanged?.invoke(
            XmasUiState(
                hung = ornaments.count { it.hung },
                total = ornaments.size,
                lightsOn = lightsOn,
                snowing = snowing,
                message = message,
            ),
        )
    }

    fun destroy() {
        onStateChanged = null
        confetti.clear()
        root.destroy(true)
        (listOf(sphereMesh, confettiMesh, flakeMat) + bulbMats + confettiMats).forEach { it.close() }
    }

    // ------------------------------------------------------------------ geometry helpers

    /** Outer radius of the stacked cones at height [y] (design units). */
    private fun coneRadiusAt(y: Float): Float {
        fun cone(centerY: Float, h: Float, r: Float): Float {
            val bottom = centerY - h / 2
            val top = centerY + h / 2
            if (y < bottom || y > top) return 0f
            return r * (top - y) / h
        }
        return max(
            cone(-0.29f, 0.44f, 0.36f),
            max(cone(-0.07f, 0.36f, 0.28f), cone(0.13f, 0.30f, 0.20f)),
        )
    }

    private fun buildHooks(): List<Vector3> {
        // Front-facing spots spread over the tiers so hung balls stay visible.
        val spots = listOf(
            -0.42f to -0.75f, -0.40f to 0.55f, -0.30f to 0.05f, -0.20f to -0.5f,
            -0.15f to 0.75f, -0.02f to 0.0f, 0.06f to -0.6f, 0.10f to 0.55f,
        )
        return spots.map { (y, a) ->
            val r = coneRadiusAt(y) + 0.02f
            Vector3(r * sin(a), y, r * cos(a))
        }
    }

    private fun model(mesh: MeshResource, mat: Material, pos: Vector3, rot: EulerAngles = EulerAngles()): Entity =
        Entity().apply {
            components.set(ModelComponent(mesh, mat))
            transform().setPosition(pos)
            transform().setEulerAngles(rot)
        }

    private fun sphere(diameter: Float, mat: Material, pos: Vector3): Entity =
        model(sphereMesh, mat, pos).apply { transform().setScaleVector(Vector3(diameter)) }

    private fun Entity.makeTappable(shape: ShapeResource, offset: Vector3) {
        val s = if (offset == Vector3.ZERO) shape else shape.offsetByTranslation(offset)
        components.set(CollisionComponent(listOf(s), physics))
        components.set(InteractableComponent())
        components.set(HoverEffectComponent())
        subtreeIds[id] = HashSet<Long>().also { collectIds(this, it) }
    }

    /** Entity ids of each tappable group's whole subtree, filled in [makeTappable]. */
    private val subtreeIds = HashMap<Long, Set<Long>>()

    private fun collectIds(e: Entity, out: MutableSet<Long>) {
        out += e.id
        e.getChildren().forEach { collectIds(it, out) }
    }

    private fun Entity.isUnder(ancestor: Entity): Boolean =
        id == ancestor.id || subtreeIds[ancestor.id]?.contains(id) == true

    private fun pbr(color: Color4, metallic: Float = 0f, roughness: Float = 0.6f) =
        PhysicallyBasedMaterial.create().apply {
            setBaseColor(color)
            setMetallic(metallic)
            setRoughness(roughness)
        }

    private fun rnd(a: Float, b: Float) = a + Random.nextFloat() * (b - a)
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun easeInOut(t: Float) = t * t * (3f - 2f * t)
    private fun easeOutBack(t: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val x = t - 1f
        return 1f + c3 * x * x * x + c1 * x * x
    }
}

internal fun Entity.transform(): TransformComponent =
    components[TransformComponent::class.java] ?: TransformComponent().also { components.set(it) }

data class XmasUiState(
    val hung: Int = 0,
    val total: Int = 8,
    val lightsOn: Boolean = false,
    val snowing: Boolean = false,
    val message: String = "",
)
