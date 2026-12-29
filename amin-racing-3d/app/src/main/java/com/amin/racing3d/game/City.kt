package com.amin.racing3d.game

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * v2.1 open-world city ("Golrokh"), used by Free Roam and the Taxi mode.
 *
 * A deterministic grid of N×N blocks between (N+1)×(N+1) street lines. Line 0 and line N are the
 * ring highway (wider, two lanes each way, guard-railed outer edge), line [AVENUE] is a two-lane
 * boulevard; every other line is a two-way street with one lane each way. One block column is a
 * river: every street crossing it is a bridge. Part of the north highway runs through a tunnel.
 *
 * World coordinates: x east, z south, y up; the city spans 0..SIZE on both axes.
 * Pure data + queries: no GL here (the renderer builds its meshes from it).
 */
object City {
    const val N = 10
    const val P = 84f
    const val SIZE = N * P
    const val SW = 3.6f          // sidewalk width
    const val CURB_H = 0.16f
    const val AVENUE = 5
    const val RIVER_COL = 7
    /** highway tunnel on the north ring (line z = 0) between these x */
    const val TUNNEL_X0 = 2 * P + 14f
    const val TUNNEL_X1 = 5 * P - 14f

    const val D_DOWNTOWN = 0
    const val D_COMMERCIAL = 1
    const val D_RESIDENTIAL = 2
    const val D_INDUSTRIAL = 3
    const val D_SUBURB = 4
    const val D_PARK = 5
    const val D_WATER = 6
    const val D_GAS = 7
    const val D_DEALER = 8
    const val D_GARAGE = 9
    const val D_PARKING = 10

    // ---------------------------------------------------------------- lines and lanes
    fun lineHalf(i: Int): Float = when (i) { 0, N -> 10.5f; AVENUE -> 9f; else -> 6.6f }
    fun lanesPerDir(i: Int): Int = if (i == 0 || i == N || i == AVENUE) 2 else 1
    /** centre offset of lane k (0 = inner) from the line centre, for one direction */
    fun laneOffset(i: Int, k: Int): Float = if (lanesPerDir(i) == 2) (if (k == 0) 2.3f else 6.0f) * (lineHalf(i) / 10f).coerceAtLeast(0.86f) else 3.2f
    fun lineCoord(i: Int): Float = i * P
    fun speedLimit(i: Int): Float = when (i) { 0, N -> 27f; AVENUE -> 19f; else -> 14f }   // m/s

    // ---------------------------------------------------------------- blocks
    class Block(val bi: Int, val bj: Int, val district: Int) {
        /** kerb rectangle (inside the streets) */
        var x0 = 0f; var z0 = 0f; var x1 = 0f; var z1 = 0f
        /** lot rectangle (inside the sidewalks) */
        val lx0 get() = x0 + SW
        val lz0 get() = z0 + SW
        val lx1 get() = x1 - SW
        val lz1 get() = z1 - SW
        val cx get() = (x0 + x1) * 0.5f
        val cz get() = (z0 + z1) * 0.5f
        /** solid rectangles (x0, z0, x1, z1)… for collisions */
        val solids = ArrayList<FloatArray>()
        val props = ArrayList<Prop>()
    }

    /** A placed object. kind = K_* ; (x, z) centre, yaw, scale (sx, sy, sz), tint rgb */
    class Prop(val kind: Int, val x: Float, val z: Float, val yaw: Float,
               val sx: Float, val sy: Float, val sz: Float, val r: Float = 1f, val g: Float = 1f, val b: Float = 1f)

    const val K_TOWER = 0
    const val K_BUILDING = 1
    const val K_HOUSE = 2
    const val K_WAREHOUSE = 3
    const val K_TANK = 4
    const val K_CHIMNEY = 5
    const val K_TREE = 6
    const val K_PINE = 7
    const val K_BUSH = 8
    const val K_LAMP = 9
    const val K_GAS = 10
    const val K_DEALER = 11
    const val K_PARKING = 12
    const val K_GARAGE = 13
    const val K_WATER = 14
    const val K_TLIGHT = 15
    const val K_BENCH = 16
    const val K_PARKED = 17
    const val K_SIGN = 18
    const val K_ROCK = 19
    // v3 decorations (generated after everything else, with their own seed: the v2 layout is unchanged)
    const val K_ROOF = 20       // parapet + gravel deck, (sx, sz) footprint, sy = roof height
    const val K_ROOFUNIT = 21   // AC units (r < 0.5) or water tanks, sy = roof height
    const val K_SPIRE = 22      // tower crown, sy = roof height
    const val K_SHOPFRONT = 23  // shop windows + awning, tint = awning colour
    const val K_PLANTER = 24
    const val K_SHELTER = 25
    const val K_CAMERA = 26     // v3.3 speed camera: pole on the kerb, arm over the road
    const val NUM_KINDS = 27

    private val TOWER_TINTS = arrayOf(floatArrayOf(0.62f, 0.72f, 0.86f), floatArrayOf(0.78f, 0.8f, 0.84f), floatArrayOf(0.5f, 0.62f, 0.7f),
        floatArrayOf(0.86f, 0.8f, 0.7f), floatArrayOf(0.58f, 0.66f, 0.62f))
    private val BUILD_TINTS = arrayOf(floatArrayOf(0.92f, 0.82f, 0.68f), floatArrayOf(0.8f, 0.56f, 0.46f), floatArrayOf(0.72f, 0.74f, 0.78f),
        floatArrayOf(0.95f, 0.9f, 0.8f), floatArrayOf(0.66f, 0.7f, 0.6f), floatArrayOf(0.85f, 0.7f, 0.55f))
    private val HOUSE_TINTS = arrayOf(floatArrayOf(0.96f, 0.92f, 0.84f), floatArrayOf(0.86f, 0.72f, 0.6f), floatArrayOf(0.72f, 0.82f, 0.9f),
        floatArrayOf(0.9f, 0.86f, 0.62f), floatArrayOf(0.8f, 0.88f, 0.76f), floatArrayOf(0.92f, 0.78f, 0.78f))

    val blocks: Array<Block>
    /** props outside the blocks: highway countryside, street lamps, traffic lights */
    val outerProps = ArrayList<Prop>()
    /** points of interest (x, z, type D_*) used by the map and interactions */
    val pois = ArrayList<FloatArray>()
    /**
     * v3.3 speed cameras: (poleX, poleZ, axis, lineCoord, lineHalf, along).
     * axis 0 = the road runs north-south (x = lineCoord), 1 = east-west (z = lineCoord);
     * a car "passes" the camera when its along-coordinate (z or x) crosses `along` on that road.
     */
    val speedCams = ArrayList<FloatArray>()

    private var seed = 1234567
    private fun rnd(): Float { seed = seed * 1103515245 + 12345; return ((seed ushr 8) and 0xFFFF) / 65536f }
    private fun rnd(a: Float, b: Float) = a + (b - a) * rnd()

    fun district(bi: Int, bj: Int): Int {
        if (bi == RIVER_COL) return D_WATER
        if ((bi == 1 && bj == 4) || (bi == 8 && bj == 7)) return D_GAS
        if (bi == 5 && bj == 1) return D_DEALER
        if (bi == 3 && bj == 8) return D_GARAGE
        if (bi == 4 && bj == 2) return D_PARKING
        if (bi == 2 && (bj == 6 || bj == 7)) return D_PARK
        if (bi >= 8 && bj <= 3) return D_INDUSTRIAL
        val d = max(abs(bi - 4.5f), abs(bj - 4.5f))
        return when {
            d < 1.6f -> D_DOWNTOWN
            d < 2.6f -> D_COMMERCIAL
            d > 3.6f -> D_SUBURB
            else -> D_RESIDENTIAL
        }
    }

    init {
        blocks = Array(N * N) { k -> Block(k % N, k / N, district(k % N, k / N)) }
        for (b in blocks) {
            b.x0 = lineCoord(b.bi) + lineHalf(b.bi); b.x1 = lineCoord(b.bi + 1) - lineHalf(b.bi + 1)
            b.z0 = lineCoord(b.bj) + lineHalf(b.bj); b.z1 = lineCoord(b.bj + 1) - lineHalf(b.bj + 1)
            seed = 9176 + b.bi * 131 + b.bj * 7919
            populate(b)
        }
        seed = 4242
        populateStreets()
        populateOutside()
        decorate()
        placeSpeedCams()
    }

    /** v3.3: eight speed cameras on the long straights (ring highway, the avenue and two inner streets). */
    private fun placeSpeedCams() {
        // (axis, line, block index along the road, side of the road the pole stands on)
        val spots = arrayOf(intArrayOf(0, 0, 2, 1), intArrayOf(0, N, 6, -1), intArrayOf(1, 0, 1, 1), intArrayOf(1, N, 8, -1),
            intArrayOf(0, AVENUE, 3, 1), intArrayOf(1, AVENUE, 2, -1), intArrayOf(0, 3, 7, -1), intArrayOf(1, 7, 5, 1))
        for (s in spots) {
            val axis = s[0]; val line = s[1]; val side = s[3].toFloat()
            val lc = lineCoord(line); val half = lineHalf(line)
            // mid-block, nudged away from the street lamps on that kerb
            val along = (s[2] + 0.5f) * P - side * 9f
            val across = lc + side * (half + 1.0f)
            val px = if (axis == 0) across else along
            val pz = if (axis == 0) along else across
            // the model's arm points along local +x; turn it towards the road
            val yaw = if (axis == 0) (if (side > 0) 3.1416f else 0f) else (if (side > 0) 1.5708f else -1.5708f)
            outerProps.add(Prop(K_CAMERA, px, pz, yaw, 1f, 1f, 1f))
            speedCams.add(floatArrayOf(px, pz, axis.toFloat(), lc, half, along))
        }
    }

    /** v3: roofs, rooftop clutter, tower crowns, shop fronts, street trees, planters and bus shelters. */
    private fun decorate() {
        // local on purpose: decorate() runs from init, before later object fields are initialised
        val AWNING_TINTS = arrayOf(floatArrayOf(0.78f, 0.16f, 0.14f), floatArrayOf(0.12f, 0.5f, 0.3f), floatArrayOf(0.16f, 0.34f, 0.66f),
            floatArrayOf(0.92f, 0.55f, 0.12f), floatArrayOf(0.9f, 0.86f, 0.72f), floatArrayOf(0.5f, 0.2f, 0.45f))
        seed = 31337
        for (b in blocks) {
            for (p in b.props.toList()) {
                if (p.kind != K_TOWER && p.kind != K_BUILDING) continue
                b.props.add(Prop(K_ROOF, p.x, p.z, 0f, p.sx, p.sy, p.sz, p.r, p.g, p.b))
                val n = (1 + (p.sx * p.sz / 170f).toInt()).coerceAtMost(3)
                for (k in 0 until n) {
                    val ux = p.x + rnd(-0.3f, 0.3f) * max(0f, p.sx - 5f)
                    val uz = p.z + rnd(-0.3f, 0.3f) * max(0f, p.sz - 5f)
                    val tank = rnd() < (if (p.kind == K_BUILDING) 0.55f else 0.2f)
                    b.props.add(Prop(K_ROOFUNIT, ux, uz, if (rnd() < 0.5f) 0f else 1.5708f, 1f, p.sy, 1f, if (tank) 1f else 0f))
                }
                if (p.kind == K_TOWER && p.sy > 58f && min(p.sx, p.sz) > 9f) b.props.add(Prop(K_SPIRE, p.x, p.z, 0f, 1f, p.sy, 1f))
                if (p.kind == K_BUILDING && (b.district == D_COMMERCIAL || b.district == D_GAS)) {
                    val c = AWNING_TINTS[(rnd() * AWNING_TINTS.size).toInt() % AWNING_TINTS.size]
                    b.props.add(Prop(K_SHOPFRONT, p.x, p.z, 0f, p.sx, 1f, p.sz, c[0], c[1], c[2]))
                }
            }
            val d = b.district
            if (d == D_WATER) continue
            // bus shelters on the avenue sidewalks
            val stops = ArrayList<FloatArray>()
            if (d == D_DOWNTOWN || d == D_COMMERCIAL || d == D_RESIDENTIAL || d == D_SUBURB) {
                if (b.bj == AVENUE) stops.add(floatArrayOf(b.cx + 6f, b.z0 + 2.9f, 1.5708f))
                if (b.bj + 1 == AVENUE) stops.add(floatArrayOf(b.cx - 6f, b.z1 - 2.9f, -1.5708f))
                if (b.bi == AVENUE) stops.add(floatArrayOf(b.x0 + 2.9f, b.cz + 6f, 3.1416f))
                if (b.bi + 1 == AVENUE) stops.add(floatArrayOf(b.x1 - 2.9f, b.cz - 6f, 0f))
            }
            for (st in stops) {
                b.props.add(Prop(K_SHELTER, st[0], st[1], st[2], 1f, 1f, 1f))
                val ns = abs(sin(st[2])) > 0.5f
                if (ns) solid(b, st[0] - 2.1f, st[1] - 0.7f, st[0] + 2.1f, st[1] + 0.7f) else solid(b, st[0] - 0.7f, st[1] - 2.1f, st[0] + 0.7f, st[1] + 2.1f)
            }
            if (d != D_DOWNTOWN && d != D_COMMERCIAL) continue
            // street trees (downtown) / planters (shop streets) 3 m in from the kerb, between the lamps
            val inset = 3.0f
            fun spot(x: Float, z: Float, yaw: Float) {
                for (st in stops) if (abs(st[0] - x) < 4.5f && abs(st[1] - z) < 4.5f) return
                if (d == D_DOWNTOWN) {
                    val sc = rnd(0.75f, 0.95f)
                    b.props.add(Prop(K_TREE, x, z, rnd(0f, 6.28f), sc, sc * rnd(0.95f, 1.15f), sc))
                    solid(b, x - 0.3f, z - 0.3f, x + 0.3f, z + 0.3f)
                } else if (rnd() < 0.7f) {
                    b.props.add(Prop(K_PLANTER, x, z, yaw, 1f, 1f, 1f))
                    if (abs(sin(yaw)) > 0.5f) solid(b, x - 0.95f, z - 0.4f, x + 0.95f, z + 0.4f) else solid(b, x - 0.4f, z - 0.95f, x + 0.4f, z + 0.95f)
                }
            }
            var x = b.x0 + 15f
            while (x < b.x1 - 10f) { spot(x, b.z0 + inset, 1.5708f); spot(x + 7f, b.z1 - inset, 1.5708f); x += 14f }
            var z = b.z0 + 19f
            while (z < b.z1 - 10f) { spot(b.x0 + inset, z, 0f); spot(b.x1 - inset, z + 7f, 0f); z += 14f }
        }
    }

    // ---------------------------------------------------------------- generation
    private fun solid(b: Block, x0: Float, z0: Float, x1: Float, z1: Float) { b.solids.add(floatArrayOf(x0, z0, x1, z1)) }

    private fun box(b: Block, kind: Int, x0: Float, z0: Float, x1: Float, z1: Float, h: Float, tint: FloatArray, yaw: Float = 0f) {
        b.props.add(Prop(kind, (x0 + x1) / 2, (z0 + z1) / 2, yaw, x1 - x0, h, z1 - z0, tint[0], tint[1], tint[2]))
        solid(b, x0, z0, x1, z1)
    }

    private fun tree(b: Block, x: Float, z: Float, pine: Boolean = false) {
        val s = rnd(0.8f, 1.25f)
        b.props.add(Prop(if (pine) K_PINE else K_TREE, x, z, rnd(0f, 6.28f), s, s * rnd(0.9f, 1.15f), s))
        solid(b, x - 0.35f, z - 0.35f, x + 0.35f, z + 0.35f)
    }

    private fun populate(b: Block) {
        val x0 = b.lx0; val z0 = b.lz0; val x1 = b.lx1; val z1 = b.lz1
        val w = x1 - x0; val d = z1 - z0
        when (b.district) {
            D_WATER -> {
                b.props.add(Prop(K_WATER, b.cx, b.cz, 0f, b.x1 - b.x0 + 0.2f, 1f, b.z1 - b.z0 + 0.2f))
                solid(b, b.x0, b.z0, b.x1, b.z1)
            }
            D_DOWNTOWN -> {
                // 2×2 or 2×3 parcels with towers, plazas left between some of them
                val nx = 2; val nz = if (rnd() < 0.5f) 2 else 3
                val pw = w / nx; val pd = d / nz
                for (i in 0 until nx) for (j in 0 until nz) {
                    if (rnd() < 0.12f) { tree(b, x0 + pw * (i + 0.5f), z0 + pd * (j + 0.5f)); continue }
                    val m = 2.2f
                    val h = rnd(28f, 92f) * (if (abs(b.bi - 4.5f) < 1f && abs(b.bj - 4.5f) < 1f) 1.25f else 1f)
                    box(b, K_TOWER, x0 + pw * i + m, z0 + pd * j + m, x0 + pw * (i + 1) - m, z0 + pd * (j + 1) - m, h, TOWER_TINTS[(rnd() * TOWER_TINTS.size).toInt() % TOWER_TINTS.size])
                }
            }
            D_COMMERCIAL -> {
                // perimeter row of mid-rise buildings with shops, courtyard trees
                val depth = min(18f, d * 0.32f)
                var x = x0
                while (x < x1 - 8f) {
                    val bw = min(rnd(12f, 20f), x1 - x)
                    box(b, K_BUILDING, x + 0.6f, z0, x + bw - 0.6f, z0 + depth, rnd(9f, 24f), BUILD_TINTS[(rnd() * BUILD_TINTS.size).toInt() % BUILD_TINTS.size])
                    box(b, K_BUILDING, x + 0.6f, z1 - depth, x + bw - 0.6f, z1, rnd(9f, 24f), BUILD_TINTS[(rnd() * BUILD_TINTS.size).toInt() % BUILD_TINTS.size])
                    x += bw
                }
                var z = z0 + depth + 1f
                while (z < z1 - depth - 6f) {
                    val bd = min(rnd(12f, 18f), z1 - depth - 1f - z)
                    box(b, K_BUILDING, x0, z + 0.5f, x0 + depth, z + bd - 0.5f, rnd(8f, 18f), BUILD_TINTS[(rnd() * BUILD_TINTS.size).toInt() % BUILD_TINTS.size])
                    box(b, K_BUILDING, x1 - depth, z + 0.5f, x1, z + bd - 0.5f, rnd(8f, 18f), BUILD_TINTS[(rnd() * BUILD_TINTS.size).toInt() % BUILD_TINTS.size])
                    z += bd
                }
                for (k in 0 until 4) tree(b, b.cx + rnd(-w * 0.18f, w * 0.18f), b.cz + rnd(-d * 0.18f, d * 0.18f))
            }
            D_RESIDENTIAL, D_SUBURB -> {
                val sub = b.district == D_SUBURB
                val hw = if (sub) 11f else 10f
                val hd = if (sub) 9f else 10f
                val setback = if (sub) 6f else 3f
                val gap = if (sub) 9f else 4f
                // houses facing the four streets, yards and trees behind
                var x = x0 + 3f
                while (x + hw < x1 - 3f) {
                    house(b, x + hw / 2, z0 + setback + hd / 2, hw, hd, sub, 0f)
                    house(b, x + hw / 2, z1 - setback - hd / 2, hw, hd, sub, 3.1416f)
                    if (rnd() < 0.7f) tree(b, x + hw / 2 + rnd(-3f, 3f), z0 + setback + hd + rnd(3f, 7f), sub && rnd() < 0.4f)
                    if (rnd() < 0.7f) tree(b, x + hw / 2 + rnd(-3f, 3f), z1 - setback - hd - rnd(3f, 7f), sub && rnd() < 0.4f)
                    x += hw + gap
                }
                var z = z0 + setback + hd + 10f
                while (z + hw < z1 - setback - hd - 6f) {
                    house(b, x0 + setback + hd / 2, z + hw / 2, hd, hw, sub, 1.5708f)
                    house(b, x1 - setback - hd / 2, z + hw / 2, hd, hw, sub, -1.5708f)
                    z += hw + gap
                }
                for (k in 0 until (if (sub) 7 else 4)) tree(b, b.cx + rnd(-w * 0.2f, w * 0.2f), b.cz + rnd(-d * 0.2f, d * 0.2f), sub && rnd() < 0.5f)
                // street-side bushes
                for (k in 0 until 6) b.props.add(Prop(K_BUSH, rnd(x0 + 2f, x1 - 2f), if (rnd() < 0.5f) z0 + 1.2f else z1 - 1.2f, rnd(0f, 6f), 1.2f, 1f, 1.2f, 0.85f, 1f, 0.85f))
            }
            D_INDUSTRIAL -> {
                val wh = rnd(26f, 34f)
                b.props.add(Prop(K_WAREHOUSE, x0 + wh / 2 + 4f, z0 + d * 0.3f, 0f, wh, 10f, 20f, 0.8f, 0.82f, 0.86f))
                solid(b, x0 + 4f - 2f, z0 + d * 0.3f - 11f, x0 + wh + 6f, z0 + d * 0.3f + 11f)
                b.props.add(Prop(K_WAREHOUSE, x1 - wh / 2 - 4f, z1 - d * 0.28f, 3.1416f, wh, 10f, 20f, 0.9f, 0.78f, 0.6f))
                solid(b, x1 - wh - 6f, z1 - d * 0.28f - 11f, x1 - 2f, z1 - d * 0.28f + 11f)
                for (k in 0 until 3) {
                    val tx = x1 - 10f - k * 9f; val tz = z0 + 10f
                    b.props.add(Prop(K_TANK, tx, tz, 0f, 1f, 1f, 1f))
                    solid(b, tx - 3.6f, tz - 3.6f, tx + 3.6f, tz + 3.6f)
                }
                b.props.add(Prop(K_CHIMNEY, x0 + 8f, z1 - 8f, 0f, 1f, 1f, 1f))
                solid(b, x0 + 6.5f, z1 - 9.5f, x0 + 9.5f, z1 - 6.5f)
            }
            D_PARK -> {
                for (k in 0 until 26) {
                    val px = rnd(x0 + 4f, x1 - 4f); val pz = rnd(z0 + 4f, z1 - 4f)
                    if (abs(px - b.cx) < 12f && abs(pz - b.cz) < 9f) continue
                    tree(b, px, pz, rnd() < 0.35f)
                }
                b.props.add(Prop(K_WATER, b.cx, b.cz, 0f, 20f, 1f, 14f))
                solid(b, b.cx - 10f, b.cz - 7f, b.cx + 10f, b.cz + 7f)
                for (k in 0 until 4) b.props.add(Prop(K_BENCH, b.cx + (if (k % 2 == 0) -13f else 13f), b.cz + (if (k < 2) -4f else 4f), if (k % 2 == 0) 1.5708f else -1.5708f, 1f, 1f, 1f))
                for (k in 0 until 14) b.props.add(Prop(K_BUSH, rnd(x0 + 2f, x1 - 2f), rnd(z0 + 2f, z1 - 2f), rnd(0f, 6f), 1.4f, 1.1f, 1.4f, 0.8f, 1f, 0.8f))
            }
            D_GAS -> {
                b.props.add(Prop(K_GAS, b.cx, z0 + 14f, 0f, 1f, 1f, 1f))
                solid(b, b.cx - 7f, z0 + 25.5f, b.cx + 7f, z0 + 34.5f)   // the shop behind the canopy (matches Models.gasStation)
                for (px in floatArrayOf(b.cx - 7f, b.cx + 7f)) for (pz in floatArrayOf(z0 + 13f, z0 + 23f)) solid(b, px - 0.3f, pz - 0.3f, px + 0.3f, pz + 0.3f)
                pois.add(floatArrayOf(b.cx, z0 + 10f, D_GAS.toFloat()))
                for (k in 0 until 3) box(b, K_BUILDING, x0 + 2f + k * 18f, z1 - 16f, x0 + 15f + k * 18f, z1 - 2f, rnd(7f, 12f), BUILD_TINTS[k % BUILD_TINTS.size])
            }
            D_DEALER -> {
                b.props.add(Prop(K_DEALER, b.cx, z0 + 16f, 0f, 1f, 1f, 1f))
                solid(b, b.cx - 15f, z0 + 29f, b.cx + 15f, z0 + 47.2f)   // glass showroom (matches Models.dealership)
                pois.add(floatArrayOf(b.cx, z0 + 8f, D_DEALER.toFloat()))
                for (k in 0 until 6) b.props.add(Prop(K_PARKED, x0 + 8f + k * 8f, z1 - 10f, 0f, 1f, 1f, 1f, rnd(0.3f, 1f), rnd(0.3f, 1f), rnd(0.3f, 1f)))
                for (k in 0 until 6) solid(b, x0 + 8f + k * 8f - 1.1f, z1 - 12.4f, x0 + 8f + k * 8f + 1.1f, z1 - 7.6f)
            }
            D_GARAGE -> {
                b.props.add(Prop(K_GARAGE, b.cx, z0 + 15f, 0f, 1f, 1f, 1f))
                solid(b, b.cx - 12f, z0 + 15f, b.cx + 12f, z0 + 26f)   // workshop (matches Models.garage)
                pois.add(floatArrayOf(b.cx, z0 + 9f, D_GARAGE.toFloat()))
                for (k in 0 until 3) house(b, x0 + 10f + k * 20f, z1 - 10f, 12f, 10f, false, 3.1416f)
            }
            D_PARKING -> {
                b.props.add(Prop(K_PARKING, b.cx, b.cz - 16f, 0f, 1f, 1f, 1f))   // stall row of the mesh lines up with the parked cars
                pois.add(floatArrayOf(b.cx, b.cz, D_PARKING.toFloat()))
                for (k in 0 until 8) {
                    if (k == 3 || k == 6) continue
                    val px = b.cx - 21f + k * 6f
                    b.props.add(Prop(K_PARKED, px, b.cz - 7f, 0f, 1f, 1f, 1f, rnd(0.2f, 1f), rnd(0.2f, 1f), rnd(0.2f, 1f)))
                    solid(b, px - 1.1f, b.cz - 9.4f, px + 1.1f, b.cz - 4.6f)
                }
            }
        }
    }

    private fun house(b: Block, x: Float, z: Float, w: Float, d: Float, sub: Boolean, yaw: Float) {
        val tint = HOUSE_TINTS[(rnd() * HOUSE_TINTS.size).toInt() % HOUSE_TINTS.size]
        val storeys = if (sub) 1f else (if (rnd() < 0.5f) 2f else 1f)
        b.props.add(Prop(K_HOUSE, x, z, yaw, w, storeys, d, tint[0], tint[1], tint[2]))
        solid(b, x - w / 2, z - d / 2, x + w / 2, z + d / 2)
    }

    private fun populateStreets() {
        // street lamps along every block edge (alternating sides), traffic lights at inner junctions
        for (b in blocks) {
            if (b.district == D_WATER) continue
            var x = b.x0 + 8f
            while (x < b.x1 - 6f) {
                outerProps.add(Prop(K_LAMP, x, b.z0 + 0.7f, 1.5708f, 1f, 1f, 1f))
                outerProps.add(Prop(K_LAMP, x + 14f, b.z1 - 0.7f, -1.5708f, 1f, 1f, 1f))
                x += 28f
            }
            var z = b.z0 + 12f
            while (z < b.z1 - 6f) {
                outerProps.add(Prop(K_LAMP, b.x0 + 0.7f, z, 3.1416f, 1f, 1f, 1f))
                outerProps.add(Prop(K_LAMP, b.x1 - 0.7f, z + 14f, 0f, 1f, 1f, 1f))
                z += 28f
            }
        }
        for (i in 1 until N) for (j in 1 until N) {
            if (!hasLights(i, j)) continue
            val x = lineCoord(i); val z = lineCoord(j)
            val hx = lineHalf(i) + 1.2f; val hz = lineHalf(j) + 1.2f
            // one signal per approach, standing at the far-right corner as seen by that approach
            outerProps.add(Prop(K_TLIGHT, x + hx, z + hz, 0f, 1f, 1f, 1f))          // for traffic heading north (-z)
            outerProps.add(Prop(K_TLIGHT, x - hx, z - hz, 3.1416f, 1f, 1f, 1f))     // heading south (+z)
            outerProps.add(Prop(K_TLIGHT, x - hx, z + hz, 1.5708f, 1f, 1f, 1f))     // heading east (+x)
            outerProps.add(Prop(K_TLIGHT, x + hx, z - hz, -1.5708f, 1f, 1f, 1f))    // heading west (-x)
        }
    }

    private fun populateOutside() {
        // countryside beyond the ring highway: trees and rocks, a hill over the tunnel
        val m = 20f
        for (k in 0 until 520) {
            val side = k % 4
            val t = rnd(-60f, SIZE + 60f)
            val off = rnd(m, 150f)
            val (x, z) = when (side) { 0 -> t to -off; 1 -> t to SIZE + off; 2 -> -off to t; else -> SIZE + off to t }
            if (side == 0 && x > TUNNEL_X0 - 20f && x < TUNNEL_X1 + 20f && off < 70f) continue
            outerProps.add(Prop(if (rnd() < 0.45f) K_PINE else K_TREE, x, z, rnd(0f, 6.28f), rnd(0.9f, 1.5f), rnd(0.9f, 1.6f), 1.2f))
        }
        for (k in 0 until 26) {
            val x = rnd(TUNNEL_X0, TUNNEL_X1); val z = rnd(-72f, -24f)
            outerProps.add(Prop(K_ROCK, x, z, rnd(0f, 6f), rnd(14f, 26f), rnd(10f, 20f), rnd(14f, 24f), 0.55f, 0.5f, 0.45f))
        }
        for (k in 0 until 18) {
            val x = rnd(TUNNEL_X0 + 10f, TUNNEL_X1 - 10f); val z = rnd(8f, 26f)
            outerProps.add(Prop(K_ROCK, x, -(z + 14f), rnd(0f, 6f), rnd(12f, 22f), rnd(8f, 14f), rnd(8f, 12f), 0.55f, 0.5f, 0.45f))
        }
    }

    /** junctions with signals: inner crossings (not on the ring, not next to the river) */
    fun hasLights(i: Int, j: Int): Boolean = i in 1 until N && j in 1 until N && i != RIVER_COL && i != RIVER_COL + 1

    fun isBridge(lineZ: Int, x: Float): Boolean = lineZ in 1 until N && x > lineCoord(RIVER_COL) + lineHalf(RIVER_COL) && x < lineCoord(RIVER_COL + 1) - lineHalf(RIVER_COL + 1)
    fun inTunnel(x: Float, z: Float): Boolean = abs(z) < 12f && x > TUNNEL_X0 && x < TUNNEL_X1

    // ---------------------------------------------------------------- queries
    fun blockAt(x: Float, z: Float): Block? {
        val bi = (x / P).toInt(); val bj = (z / P).toInt()
        if (x < 0f || z < 0f || bi >= N || bj >= N) return null
        val b = blocks[bj * N + bi]
        return if (x >= b.x0 && x <= b.x1 && z >= b.z0 && z <= b.z1) b else null
    }

    /** true on asphalt (streets, junctions, bridges, highway) */
    fun onRoad(x: Float, z: Float): Boolean {
        val i = Math.round(x / P); val j = Math.round(z / P)
        if (i in 0..N && abs(x - lineCoord(i)) <= lineHalf(i) && z >= -lineHalf(0) && z <= SIZE + lineHalf(N)) return true
        if (j in 0..N && abs(z - lineCoord(j)) <= lineHalf(j) && x >= -lineHalf(0) && x <= SIZE + lineHalf(N)) return true
        return false
    }

    const val BOUND_MIN = -10.5f - 0.6f
    const val BOUND_MAX = SIZE + 10.5f + 0.6f

    /**
     * Pushes a circle (x, z, r) out of solids and the outer barrier. Returns the push vector in
     * out[0], out[1] (0, 0 when free) and out[2] = 1 if it touched anything.
     */
    fun collide(x: Float, z: Float, r: Float, out: FloatArray) {
        var px = 0f; var pz = 0f; var hit = 0f
        val bi0 = ((x - r) / P).toInt().coerceIn(0, N - 1); val bi1 = ((x + r) / P).toInt().coerceIn(0, N - 1)
        val bj0 = ((z - r) / P).toInt().coerceIn(0, N - 1); val bj1 = ((z + r) / P).toInt().coerceIn(0, N - 1)
        val cx = x; val cz = z
        for (bj in bj0..bj1) for (bi in bi0..bi1) {
            val b = blocks[bj * N + bi]
            if (cx + r < b.x0 || cx - r > b.x1 || cz + r < b.z0 || cz - r > b.z1) continue
            for (s in b.solids) {
                val qx = (cx + px).coerceIn(s[0], s[2]); val qz = (cz + pz).coerceIn(s[1], s[3])
                val dx = cx + px - qx; val dz = cz + pz - qz
                val d2 = dx * dx + dz * dz
                if (d2 >= r * r) continue
                hit = 1f
                if (d2 > 1e-6f) {
                    val d = sqrt(d2); val k = (r - d) / d
                    px += dx * k; pz += dz * k
                } else {
                    // centre inside the rectangle: leave by the nearest edge
                    val l = cx + px - s[0]; val rr = s[2] - (cx + px); val t = cz + pz - s[1]; val bt = s[3] - (cz + pz)
                    val mn = min(min(l, rr), min(t, bt))
                    when (mn) { l -> px -= l + r; rr -> px += rr + r; t -> pz -= t + r; else -> pz += bt + r }
                }
            }
        }
        val nx = cx + px; val nz = cz + pz
        if (nx - r < BOUND_MIN) { px += BOUND_MIN - (nx - r); hit = 1f }
        if (nx + r > BOUND_MAX) { px -= nx + r - BOUND_MAX; hit = 1f }
        if (nz - r < BOUND_MIN) { pz += BOUND_MIN - (nz - r); hit = 1f }
        if (nz + r > BOUND_MAX) { pz -= nz + r - BOUND_MAX; hit = 1f }
        out[0] = px; out[1] = pz; out[2] = hit
    }

    // ---------------------------------------------------------------- names (original, fictional)
    private val NS_FA = arrayOf("بزرگراه غربی", "خیابان نسترن", "خیابان آفتاب", "خیابان سپیدار", "خیابان کوهسار", "بلوار گلرخ", "خیابان دریا", "خیابان رودکنار", "خیابان پل‌سنگی", "خیابان کارخانه", "بزرگراه شرقی")
    private val NS_EN = arrayOf("West Highway", "Nastaran St", "Aftab St", "Sepidar St", "Kuhsar St", "Golrokh Blvd", "Darya St", "Riverside St", "Stonebridge St", "Factory St", "East Highway")
    private val EW_FA = arrayOf("بزرگراه شمالی", "کوچه باغ", "خیابان ستاره", "خیابان بازار", "خیابان موج", "بلوار مرکزی", "خیابان یاس", "خیابان پارک", "خیابان کارگاه", "خیابان بیشه", "بزرگراه جنوبی")
    private val EW_EN = arrayOf("North Highway", "Orchard Ln", "Setareh St", "Bazaar St", "Mowj St", "Central Blvd", "Yas St", "Park St", "Workshop St", "Bisheh St", "South Highway")
    fun nsName(i: Int, fa: Boolean) = (if (fa) NS_FA else NS_EN)[i.coerceIn(0, N)]
    fun ewName(j: Int, fa: Boolean) = (if (fa) EW_FA else EW_EN)[j.coerceIn(0, N)]

    private val DIST_FA = arrayOf("مرکز شهر", "محله تجاری", "محله مسکونی", "منطقه صنعتی", "حومه", "پارک", "رودخانه", "پمپ بنزین", "نمایشگاه خودرو", "گاراژ", "پارکینگ")
    private val DIST_EN = arrayOf("Downtown", "Commercial", "Residential", "Industrial", "Suburbs", "Park", "River", "Gas station", "Dealership", "Garage", "Parking")
    fun districtName(d: Int, fa: Boolean) = (if (fa) DIST_FA else DIST_EN)[d.coerceIn(0, DIST_FA.size - 1)]

    /** name of the place at (x, z): the street you're on, or the district of the block */
    fun placeName(x: Float, z: Float, fa: Boolean): String {
        val b = blockAt(x, z)
        if (b != null) return districtName(b.district, fa)
        val i = Math.round(x / P).coerceIn(0, N); val j = Math.round(z / P).coerceIn(0, N)
        return if (abs(x - lineCoord(i)) < abs(z - lineCoord(j))) nsName(i, fa) else ewName(j, fa)
    }

    /** district of the nearest block (for HUD region banners) */
    fun districtAt(x: Float, z: Float): Int {
        val bi = (x / P).toInt().coerceIn(0, N - 1); val bj = (z / P).toInt().coerceIn(0, N - 1)
        return blocks[bj * N + bi].district
    }

    // ---------------------------------------------------------------- routing on the junction grid
    /** shortest path over junctions (4-neighbour grid; every line is two-way). Returns node ids j*(N+1)+i. */
    fun route(fromX: Float, fromZ: Float, toX: Float, toZ: Float, out: IntArray, yaw: Float = Float.NaN): Int {
        val t = nearestNode(toX, toZ)
        val s = if (yaw.isNaN()) nearestNode(fromX, fromZ) else startNode(fromX, fromZ, yaw, t)
        val nn = (N + 1) * (N + 1)
        val prev = IntArray(nn) { -1 }
        val seen = BooleanArray(nn)
        val q = IntArray(nn); var qh = 0; var qt = 0
        q[qt++] = s; seen[s] = true
        while (qh < qt) {
            val c = q[qh++]
            if (c == t) break
            val ci = c % (N + 1); val cj = c / (N + 1)
            for (dir in 0 until 4) {
                val ni = ci + intArrayOf(1, -1, 0, 0)[dir]; val nj = cj + intArrayOf(0, 0, 1, -1)[dir]
                if (ni < 0 || nj < 0 || ni > N || nj > N) continue
                val nb = nj * (N + 1) + ni
                if (seen[nb]) continue
                seen[nb] = true; prev[nb] = c; q[qt++] = nb
            }
        }
        var n = 0
        var c = t
        val tmp = IntArray(nn)
        while (c != -1 && n < nn) { tmp[n++] = c; if (c == s) break; c = prev[c] }
        // BFS gives the fewest junctions; with equal pitch that is also the shortest grid distance
        for (k in 0 until min(n, out.size)) out[k] = tmp[n - 1 - k]
        return min(n, out.size)
    }

    /** extra cost (m) of turning around on a street instead of driving on to the next junction */
    private const val UTURN_COST = 90f

    /**
     * Start junction for a car at (x, z) heading [yaw] (yaw convention: forward = (-sin, -cos)).
     * On a street the two junctions at its ends are compared: distance to the junction + grid
     * distance to [t], plus [UTURN_COST] for the one behind. Without this the nearest junction
     * (often the one just passed) made the arrow ask for a U-turn.
     */
    fun startNode(x: Float, z: Float, yaw: Float, t: Int): Int {
        val i = Math.round(x / P).coerceIn(0, N); val j = Math.round(z / P).coerceIn(0, N)
        val offNS = abs(x - lineCoord(i)); val offEW = abs(z - lineCoord(j))
        val fx = -sin(yaw); val fz = -cos(yaw)
        val ti = t % (N + 1); val tj = t / (N + 1)
        val a: Int; val b: Int; val aheadIsB: Boolean
        if (offNS <= offEW) {
            // on the north-south line i, between rows j0 and j0 + 1
            val j0 = floor(z / P).toInt().coerceIn(0, N - 1)
            a = j0 * (N + 1) + i; b = (j0 + 1) * (N + 1) + i; aheadIsB = fz > 0f
        } else {
            val i0 = floor(x / P).toInt().coerceIn(0, N - 1)
            a = j * (N + 1) + i0; b = j * (N + 1) + i0 + 1; aheadIsB = fx > 0f
        }
        fun cost(n: Int, ahead: Boolean): Float {
            val ni = n % (N + 1); val nj = n / (N + 1)
            return abs(nodeX(n) - x) + abs(nodeZ(n) - z) + (abs(ni - ti) + abs(nj - tj)) * P + (if (ahead) 0f else UTURN_COST)
        }
        val ca = cost(a, !aheadIsB); val cb = cost(b, aheadIsB)
        return if (ca <= cb) a else b
    }

    fun nearestNode(x: Float, z: Float): Int {
        val i = Math.round(x / P).coerceIn(0, N); val j = Math.round(z / P).coerceIn(0, N)
        return j * (N + 1) + i
    }
    fun nodeX(n: Int) = lineCoord(n % (N + 1))
    fun nodeZ(n: Int) = lineCoord(n / (N + 1))

    /** a random kerb-side point on a sidewalk next to a street (for taxi pick-ups / drop-offs) */
    fun kerbPoint(r: java.util.Random, out: FloatArray) {
        while (true) {
            val b = blocks[r.nextInt(blocks.size)]
            if (b.district == D_WATER) continue
            val side = r.nextInt(4)
            val t = 0.2f + 0.6f * r.nextFloat()
            when (side) {
                0 -> { out[0] = b.x0 + (b.x1 - b.x0) * t; out[1] = b.z0 + 1.4f; out[2] = 3.1416f }  // faces north street (-z)
                1 -> { out[0] = b.x0 + (b.x1 - b.x0) * t; out[1] = b.z1 - 1.4f; out[2] = 0f }
                2 -> { out[0] = b.x0 + 1.4f; out[1] = b.z0 + (b.z1 - b.z0) * t; out[2] = -1.5708f }
                else -> { out[0] = b.x1 - 1.4f; out[1] = b.z0 + (b.z1 - b.z0) * t; out[2] = 1.5708f }
            }
            // the kerb-side road point (where the car should stop)
            out[3] = when (side) { 0 -> out[0]; 1 -> out[0]; 2 -> b.x0 - 3f; else -> b.x1 + 3f }
            out[4] = when (side) { 0 -> b.z0 - 3f; 1 -> b.z1 + 3f; else -> out[1] }
            return
        }
    }
}
