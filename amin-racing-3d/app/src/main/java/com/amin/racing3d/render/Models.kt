package com.amin.racing3d.render

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Geometry plus metadata needed to animate and decorate a vehicle. */
class VehicleModel(
    val mesh: Mesh,
    val length: Float,
    val width: Float,
    val wheelX: Float,
    val wheelZ: FloatArray,
    val wheelR: Float,
    /** local (x, y, z) of headlight glows */
    val headLights: FloatArray,
    /** local (x, y, z) of tail light glows */
    val tailLights: FloatArray,
    /** local (x, y, z) of exhaust tips (nitro flames) */
    val exhausts: FloatArray
) {
    /** Window glass (translucent pass), shares the vertex buffer of [mesh]. */
    val glass: Mesh? = MeshBuilder.takeGlass()
    /** spoiler mount: top of the rear deck (measured from the painted body) */
    val deckY: Float = MeshBuilder.lastDeckY
    val deckZ: Float = MeshBuilder.lastDeckZ
    /** player cars get painted performance brake calipers */
    var sporty = false
}

/**
 * Builds every 3D model of the game procedurally: player cars, traffic, wheels and scenery.
 * All geometry is original and generated at startup — no external model files.
 */
object Models {
    internal const val WHITE = 0xFFFFFFFF.toInt()
    internal const val GLASS = 0xFF0C1420.toInt()
    internal const val DARK = 0xFF16181D.toInt()
    internal const val TRIM = 0xFF2A2D33.toInt()
    internal const val CHROME = 0xFFCDD3DC.toInt()
    internal const val HEAD = 0xFFFFF4DA.toInt()
    internal const val TAIL = 0xFFFF1E1E.toInt()
    internal const val AMBER = 0xFFFFA012.toInt()

    internal fun paint(b: MeshBuilder, spec: Float = 0.7f) = b.color(WHITE, 1f, 0, spec)

    // --------------------------------------------------------------------------------------
    // Lofted body shell (v2.1): rounded plan-view ends, crowned hood/deck, tumblehome shoulders,
    // flared fenders and real wheel-arch cut-outs instead of stacked boxes.
    // --------------------------------------------------------------------------------------
    class Shell(
        val l: Float, val w: Float, val zs: FloatArray, val r: Float,
        /** bottom of the body sides */
        val sill: Float,
        /** top of the body under the glasshouse (belt line) */
        val belt: Float,
        /** glasshouse span on the body: the hood ends at [zCowl], the rear deck starts at [zDeck] */
        val zCowl: Float, val zDeck: Float,
        /** body top at the very nose / tail */
        val noseTop: Float, val tailTop: Float,
        val noseRound: Float = 0.5f, val tailRound: Float = 0.38f,
        /** plan-view width at the extreme nose / tail relative to the full width */
        val noseMinW: Float = 0.8f, val tailMinW: Float = 0.86f,
        val flare: Float = 0.035f, val crown: Float = 0.035f, val tumble: Float = 0.12f,
        /** how far the bumpers' lower edge lifts at the ends (approach angle) */
        val lift: Float = 0.07f,
        /** extra body bulge above the arches (muscle / race cars) */
        val archBulge: Float = 0f,
        /** 1 = player car; traffic uses ~0.5 (fewer stations) */
        val detail: Float = 1f
    )

    /** Height of the shell's top surface at (x, z) — for parts laid on the bonnet / boot. */
    internal fun shellTopAt(s: Shell, x: Float, z: Float): Float {
        val z0 = -s.l / 2; val z1 = s.l / 2
        var top = when {
            z < s.zCowl -> { val u = ((z - z0) / (s.zCowl - z0)).coerceIn(0f, 1f); s.noseTop + (s.belt - s.noseTop) * (1f - (1f - u) * (1f - u)) }
            z > s.zDeck -> { val u = ((z1 - z) / (z1 - s.zDeck)).coerceIn(0f, 1f); s.tailTop + (s.belt - s.tailTop) * (1f - (1f - u) * (1f - u)) }
            else -> s.belt
        }
        val dF = z - z0; val dR = z1 - z
        if (dF < 0.1f) top -= 0.05f * (1f - dF / 0.1f).let { it * it }
        if (dR < 0.08f) top -= 0.03f * (1f - dR / 0.08f).let { it * it }
        val hw = shellHalfWidthAt(s, z)
        val u = (kotlin.math.abs(x) / (hw - s.tumble).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        val rim = if (kotlin.math.abs(x) > hw - s.tumble) ((kotlin.math.abs(x) - (hw - s.tumble)) / s.tumble).coerceIn(0f, 1f) else 0f
        return top + s.crown * (1f - 0.5f * u * u) - 0.018f * rim * rim
    }

    internal fun shellHalfWidthAt(s: Shell, z: Float): Float {
        val z0 = -s.l / 2; val z1 = s.l / 2
        val dF = z - z0; val dR = z1 - z
        val pf = if (dF < s.noseRound) s.noseMinW + (1f - s.noseMinW) * sqrt((1f - (1f - dF / s.noseRound).let { it * it }).coerceAtLeast(0f)) else 1f
        val pr = if (dR < s.tailRound) s.tailMinW + (1f - s.tailMinW) * sqrt((1f - (1f - dR / s.tailRound).let { it * it }).coerceAtLeast(0f)) else 1f
        return s.w / 2 * minOf(pf, pr) - s.flare * 0.5f
    }

    /** Hexahedron from 8 corners: bottom face 0..3, top face 4..7 (same order). Flat shaded. */
    internal fun prism(b: MeshBuilder, p: FloatArray) {
        var cx = 0f; var cy = 0f; var cz = 0f
        for (i in 0 until 8) { cx += p[i * 3]; cy += p[i * 3 + 1]; cz += p[i * 3 + 2] }
        cx /= 8; cy /= 8; cz /= 8
        val faces = arrayOf(intArrayOf(0, 1, 2, 3), intArrayOf(4, 5, 6, 7), intArrayOf(0, 1, 5, 4), intArrayOf(1, 2, 6, 5), intArrayOf(2, 3, 7, 6), intArrayOf(3, 0, 4, 7))
        for (f in faces) {
            var fx = 0f; var fy = 0f; var fz = 0f
            for (i in f) { fx += p[i * 3]; fy += p[i * 3 + 1]; fz += p[i * 3 + 2] }
            fx = fx / 4 - cx; fy = fy / 4 - cy; fz = fz / 4 - cz
            b.quad(p[f[0] * 3], p[f[0] * 3 + 1], p[f[0] * 3 + 2], p[f[1] * 3], p[f[1] * 3 + 1], p[f[1] * 3 + 2],
                p[f[2] * 3], p[f[2] * 3 + 1], p[f[2] * 3 + 2], p[f[3] * 3], p[f[3] * 3 + 1], p[f[3] * 3 + 2], fx, fy, fz)
        }
    }

    /**
     * A flat part laid on the shell's top surface (swept headlights on the bonnet corners, vents,
     * bonnet stripes): quad (x,z) corners in order, [lift] above the paint, [sink] below it.
     */
    internal fun onTop(b: MeshBuilder, s: Shell, xz: FloatArray, lift: Float = 0.012f, sink: Float = 0.05f) {
        val p = FloatArray(24)
        for (i in 0 until 4) {
            val z = xz[i * 2 + 1]; val lim = shellHalfWidthAt(s, z) - 0.025f
            val x = xz[i * 2].coerceIn(-lim, lim); val y = shellTopAt(s, x, z)
            p[i * 3] = x; p[i * 3 + 1] = y - sink; p[i * 3 + 2] = z
            p[(i + 4) * 3] = x; p[(i + 4) * 3 + 1] = y + lift; p[(i + 4) * 3 + 2] = z
        }
        prism(b, p)
    }

    /** Lamp unit: dark bezel, lens, optional chrome reflector bowls (count across). */
    internal fun lampUnit(b: MeshBuilder, x: Float, y: Float, z: Float, sw: Float, sh: Float, lens: Int, emissive: Int,
                          front: Boolean, bowls: Int = 0, bezel: Int = 0xFF16181C.toInt()) {
        val dir = if (front) -1f else 1f
        b.color(bezel, 0f, 0, 0.9f)
        b.box(x, y, z, sw + 0.035f, sh + 0.035f, 0.06f)
        b.color(lens, 0f, emissive, 1f)
        b.box(x, y, z + dir * 0.012f, sw, sh, 0.06f)
        if (bowls > 0) {
            b.color(0xFFF4F7FF.toInt(), 0f, emissive, 1f)
            val r = minOf(sh * 0.36f, sw / bowls * 0.34f)
            for (i in 0 until bowls) {
                val bx = x - sw / 2 + sw * (i + 0.5f) / bowls
                b.diskZ(bx, y, z + dir * 0.043f, r, 12, !front)
            }
        }
    }

    /** the last shell built (for door lines etc. added after it) */
    internal var lastShell: Shell? = null

    internal fun shell(b: MeshBuilder, s: Shell) {
        lastShell = s
        val hw = s.w / 2
        val z0 = -s.l / 2; val z1 = s.l / 2
        // stations: fine near the ends and around the wheel arches, coarser elsewhere
        val list = ArrayList<Float>()
        var z = z0
        while (z < z1 - 1e-4f) {
            list.add(z)
            val dEnd = minOf(z - z0, z1 - z)
            var nearArch = false
            for (zw in s.zs) if (kotlin.math.abs(z - zw) < s.r + 0.12f) nearArch = true
            z += when { dEnd < 0.2f -> 0.04f; nearArch -> 0.05f; dEnd < 0.6f -> 0.08f; else -> 0.16f } / s.detail
        }
        list.add(z1)
        val n = list.size
        val zsArr = FloatArray(n) { list[it] }
        val prof = Array(n) { FloatArray(16) }
        for (k in 0 until n) {
            val zz = zsArr[k]
            val dF = zz - z0; val dR = z1 - zz
            val pf = if (dF < s.noseRound) s.noseMinW + (1f - s.noseMinW) * sqrt(1f - (1f - dF / s.noseRound).let { it * it }) else 1f
            val pr = if (dR < s.tailRound) s.tailMinW + (1f - s.tailMinW) * sqrt(1f - (1f - dR / s.tailRound).let { it * it }) else 1f
            var bump = 0f
            for (zw in s.zs) { val u = (zz - zw) / (s.r * 1.9f); if (kotlin.math.abs(u) < 1f) bump = maxOf(bump, (1f - u * u).let { it * it }) }
            val hwz = hw * minOf(pf, pr) + s.flare * bump - s.flare * 0.5f
            var top = when {
                zz < s.zCowl -> { val u = ((zz - z0) / (s.zCowl - z0)).coerceIn(0f, 1f); s.noseTop + (s.belt - s.noseTop) * (1f - (1f - u) * (1f - u)) }
                zz > s.zDeck -> { val u = ((z1 - zz) / (z1 - s.zDeck)).coerceIn(0f, 1f); s.tailTop + (s.belt - s.tailTop) * (1f - (1f - u) * (1f - u)) }
                else -> s.belt
            }
            top += s.archBulge * bump
            // soften the very top edge of the bumpers
            if (dF < 0.1f) top -= 0.05f * (1f - dF / 0.1f).let { it * it }
            if (dR < 0.08f) top -= 0.03f * (1f - dR / 0.08f).let { it * it }
            var bot = s.sill
            if (dF < s.noseRound) bot += s.lift * (1f - dF / s.noseRound).let { it * it }
            if (dR < s.tailRound) bot += s.lift * 0.7f * (1f - dR / s.tailRound).let { it * it }
            for (zw in s.zs) {
                val rr = s.r + 0.055f
                val dz = kotlin.math.abs(zz - zw)
                if (dz < rr) bot = maxOf(bot, minOf(s.r + sqrt(rr * rr - dz * dz), top - 0.09f))
            }
            val h = top - bot
            val crown = s.crown * minOf(pf, pr)
            val t = s.tumble
            val p = prof[k]
            p[0] = 0f; p[1] = bot
            p[2] = hwz - 0.05f; p[3] = bot
            p[4] = hwz; p[5] = bot + minOf(0.05f, h * 0.2f)
            p[6] = hwz + 0.01f; p[7] = bot + h * 0.42f
            p[8] = hwz - 0.005f; p[9] = bot + h * 0.78f
            p[10] = hwz - t * 0.45f; p[11] = top - 0.018f
            p[12] = hwz - t; p[13] = top + crown * 0.5f
            p[14] = 0f; p[15] = top + crown
        }
        val sharp = booleanArrayOf(false, true, false, false, false, false, false, false)
        b.loft(zsArr, prof, sharp, 0xFF07080A.toInt())
    }

    // --------------------------------------------------------------------------------------
    // Lofted greenhouse (build 10): one smooth surface from belt to belt over the roof — side glass
    // leaning in (tumblehome), crowned roof, windshield and rear glass curving into the roof — with
    // the materials painted on per band: black belt trim, glass, painted A/C pillars and roof
    // rail, black B pillar. Replaces the old flat glass box + roof plate + pillar sticks.
    // --------------------------------------------------------------------------------------
    /**
     * [hwB] half width at the belt, [hwT] half width at the roof edge. The windshield runs from
     * [zA] (cowl, at the belt) up to the roof front [zR0]; the roof to [zR1]; the rear glass down to
     * [zC] where it meets the body at height [yEnd]. [cSolid] metres of the side glass in front of
     * zC are painted (thick C pillar of hatchbacks / saloons). [blackRoof] gives the floating-roof
     * look (black pillars and roof).
     */
    internal fun greenhouse(
        b: MeshBuilder, hwB: Float, zA: Float, zC: Float, yBelt: Float, hwT: Float, zR0: Float, zR1: Float, yRoof: Float,
        yEnd: Float = yBelt, cSolid: Float = 0.06f, bPillar: Boolean = true, blackRoof: Boolean = false,
        crown: Float = 0.05f, spec: Float = 0.75f, roofArc: Float = 0.025f, hwBody: Float = hwB + 0.09f,
        roofDrop: Float = 0f, tailPinch: Float = 0f, beltColor: Int = 0xFF08090B.toInt(), bWidth: Float = 0.09f,
        detail: Float = 1f
    ) {
        val H = (yRoof - yBelt).coerceAtLeast(0.05f)
        fun ease(u: Float) = 1f - (1f - u) * (1f - u)
        fun yTop(z: Float): Float = when {
            z <= zR0 -> yBelt + H * ease(((z - zA) / (zR0 - zA)).coerceIn(0f, 1f))
            z >= zR1 -> yEnd + (yRoof - roofDrop - yEnd) * ease(((zC - z) / (zC - zR1)).coerceIn(0f, 1f))
            else -> yRoof - roofDrop * (z - zR0) / (zR1 - zR0) + roofArc * sin(Math.PI.toFloat() * (z - zR0) / (zR1 - zR0))
        }
        // stations: fine on the curved glass, every material boundary hit exactly
        val zb = zR1 - 0.0f
        val bz = (zR0 + (zR1 - zR0) * 0.52f).coerceIn(zR0 + 0.1f, zR1 - 0.1f)
        val marks = ArrayList<Float>()
        fun addRange(a0: Float, a1: Float, step: Float) { var z = a0; while (z < a1 - 1e-4f) { marks.add(z); z += step }; }
        addRange(zA, zR0, 0.045f / detail); addRange(zR0, zb, 0.12f / detail); addRange(zR1, zC, 0.045f / detail); marks.add(zC)
        val extra = floatArrayOf(zR0 - 0.05f, zR1 + 0.05f, bz - bWidth / 2, bz + bWidth / 2, zC - cSolid, zA + 0.05f)
        for (e in extra) if (e > zA && e < zC) marks.add(e)
        marks.sort()
        val zs = ArrayList<Float>(); for (z in marks) if (zs.isEmpty() || z - zs.last() > 0.012f) zs.add(z)
        val n = zs.size
        val m = 5
        // half profile per station: P0 belt, P1 top of the belt trim, P2 top of the side glass, P3 roof edge, P4 centre
        val px = Array(n) { FloatArray(m) }; val py = Array(n) { FloatArray(m) }
        for (k in 0 until n) {
            val z = zs[k]; val yt = yTop(z); val h = (yt - yBelt).coerceAtLeast(0f); val s = (h / H).coerceIn(0f, 1f)
            val lean = hwB - hwT
            val pin = 1f - tailPinch * (1f - ((zC - z) / 0.5f).coerceIn(0f, 1f)).let { it * it }
            px[k][0] = hwB * pin; py[k][0] = yBelt
            px[k][1] = (hwB - lean * 0.04f) * pin; py[k][1] = yBelt + minOf(0.035f, h * 0.12f)
            px[k][2] = (hwB - lean * 0.78f) * pin; py[k][2] = yBelt + h * 0.8f
            px[k][3] = hwT * pin; py[k][3] = yBelt + h * 0.96f + crown * 0.25f * s
            px[k][4] = 0f; py[k][4] = yt + crown * s
        }
        val ring = 2 * m - 1   // P0..P4..P0 mirrored
        fun rx(k: Int, i: Int) = if (i < m) px[k][i] else -px[k][ring - 1 - i]
        fun ry(k: Int, i: Int) = if (i < m) py[k][i] else py[k][ring - 1 - i]
        val nrm = FloatArray(3)
        fun normal(k: Int, i: Int, out: FloatArray) {
            val ia = minOf(i + 1, ring - 1); val ib = maxOf(i - 1, 0)
            val tix = rx(k, ia) - rx(k, ib); val tiy = ry(k, ia) - ry(k, ib)
            val ka = minOf(k + 1, n - 1); val kb = maxOf(k - 1, 0)
            val tzx = rx(ka, i) - rx(kb, i); val tzy = ry(ka, i) - ry(kb, i); val tzz = zs[ka] - zs[kb]
            var nx = tiy * tzz; var ny = -tix * tzz; var nz = tix * tzy - tiy * tzx
            if (nx * rx(k, i) + ny * (ry(k, i) - yBelt + 0.3f) < 0f) { nx = -nx; ny = -ny; nz = -nz }
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            out[0] = nx / len; out[1] = ny / len; out[2] = nz / len
        }
        fun material(band: Int, z: Float) {
            when (band) {
                0 -> b.color(beltColor, 0f, 0, if (beltColor == CHROME) 1f else 0.5f)   // belt trim
                1 -> when {                                                          // side glass
                    z > zC - cSolid -> paint(b, spec)
                    bPillar && kotlin.math.abs(z - bz) < bWidth / 2 -> b.color(0xFF08090B.toInt(), 0f, 0, 0.6f)
                    else -> b.glass()
                }
                2 -> if (blackRoof) b.color(0xFF0B0C0F.toInt(), 0f, 0, 0.8f) else paint(b, spec)  // pillars + roof rail
                else -> when {                                                       // windshield / roof / rear glass
                    z < zR0 - 0.05f || z > zR1 + 0.05f -> b.glass()
                    blackRoof -> b.color(0xFF0B0C0F.toInt(), 0f, 0, 0.8f)
                    else -> paint(b, spec)
                }
            }
        }
        for (i in 0 until ring - 1) {
            val band = if (i < m - 1) i else ring - 2 - i
            for (k in 0 until n - 1) {
                material(band, (zs[k] + zs[k + 1]) * 0.5f)
                normal(k, i, nrm); val a = b.vertex(rx(k, i), ry(k, i), zs[k], nrm[0], nrm[1], nrm[2], 0f, 0f)
                normal(k, i + 1, nrm); val c = b.vertex(rx(k, i + 1), ry(k, i + 1), zs[k], nrm[0], nrm[1], nrm[2], 0f, 0f)
                normal(k + 1, i + 1, nrm); val d = b.vertex(rx(k + 1, i + 1), ry(k + 1, i + 1), zs[k + 1], nrm[0], nrm[1], nrm[2], 0f, 0f)
                normal(k + 1, i, nrm); val e = b.vertex(rx(k + 1, i), ry(k + 1, i), zs[k + 1], nrm[0], nrm[1], nrm[2], 0f, 0f)
                b.orientedTri(a, c, d); b.orientedTri(a, d, e)
            }
        }
        // rear cap where the glass meets a raised tail (hatchbacks)
        if (yEnd > yBelt + 0.02f) {
            paint(b, spec)
            val k = n - 1
            val c0 = b.vertex(0f, yBelt, zs[k], 0f, 0f, 1f, 0f, 0f)
            val first = b.vertexCount
            for (i in 0 until ring) b.vertex(rx(k, i), ry(k, i), zs[k], 0f, 0f, 1f, 0f, 0f)
            for (i in 0 until ring - 1) b.orientedTri(c0, first + i, first + i + 1)
        }
        // interior (seen through the glass): the old cabin helper fits inside this volume
        interior(b, hwB - 0.02f, zA, zC, yBelt, zR0, zR1, yRoof - roofDrop * 0.5f, hwBody)
        // wipers parked at the base of the windshield
        b.color(0xFF0B0C0E.toInt(), 0f, 0, 0.3f)
        for (sx in floatArrayOf(-0.3f, 0.22f)) b.box(sx * hwB / 0.8f, yBelt + 0.03f, zA + 0.07f, hwB * 0.62f, 0.018f, 0.025f)
        paint(b, spec)
    }

    /** Door lines placed from the wheelbase: 2- or 4-door. */
    internal fun autoDoors(b: MeshBuilder, four: Boolean, handleColor: Int = 0xFF15171A.toInt()) {
        val s = lastShell ?: return
        val zf = s.zs[0]; val zr = s.zs[s.zs.size - 1]
        val c0 = zf + s.r + 0.16f
        if (four) {
            val c2 = zr - s.r - 0.08f; val c1 = (c0 + c2) / 2 - 0.04f
            doors(b, s, floatArrayOf(c0, c1, c2), floatArrayOf(c1 - 0.14f, c2 - 0.14f), handleColor = handleColor)
        } else {
            val c1 = minOf(c0 + 1.15f, zr - s.r - 0.06f)
            doors(b, s, floatArrayOf(c0, c1), floatArrayOf(c1 - 0.16f), handleColor = handleColor)
        }
    }

    /** Door shut lines (dark hairlines down the body sides) and handles. */
    internal fun doors(b: MeshBuilder, s: Shell, cuts: FloatArray, handles: FloatArray, yTop: Float = s.belt - 0.02f,
                       handleColor: Int = 0xFF15171A.toInt(), handleY: Float = s.belt - 0.1f) {
        b.color(0xFF0A0B0D.toInt(), 0f, 0, 0.2f)
        val y0 = s.sill + 0.06f; val hh = yTop - y0
        for (z in cuts) {
            val x = shellHalfWidthAt(s, z) + 0.013f
            for (sd in floatArrayOf(-1f, 1f)) b.box(sd * x, y0 + hh / 2, z, 0.008f, hh, 0.012f)
        }
        b.color(handleColor, 0f, 0, 0.8f)
        for (z in handles) {
            val x = shellHalfWidthAt(s, z) + 0.016f
            for (sd in floatArrayOf(-1f, 1f)) b.box(sd * x, handleY, z, 0.02f, 0.03f, 0.13f)
        }
    }

    /** A swept lamp lying on the bonnet / boot surface: dark bezel plus lens, mirrored on both sides. */
    internal fun topLamp(b: MeshBuilder, s: Shell, xz: FloatArray, lens: Int, emissive: Int) {
        for (sd in floatArrayOf(-1f, 1f)) {
            val q = FloatArray(8); for (i in 0 until 4) { q[i * 2] = sd * xz[i * 2]; q[i * 2 + 1] = xz[i * 2 + 1] }
            b.color(0xFF16181C.toInt(), 0f, 0, 0.9f)
            onTop(b, s, q, 0.012f, 0.06f)
            var cx = 0f; var cz = 0f; for (i in 0 until 4) { cx += q[i * 2] / 4; cz += q[i * 2 + 1] / 4 }
            val r = FloatArray(8); for (i in 0 until 4) { r[i * 2] = q[i * 2] + (cx - q[i * 2]) * 0.24f; r[i * 2 + 1] = q[i * 2 + 1] + (cz - q[i * 2 + 1]) * 0.24f }
            b.color(lens, 0f, emissive, 1f)
            onTop(b, s, r, 0.022f, 0.02f)
        }
    }

    // --------------------------------------------------------------------------------------
    // Shared car details
    // --------------------------------------------------------------------------------------
    internal fun archesAndUnder(b: MeshBuilder, w: Float, l: Float, zs: FloatArray, r: Float, yUnder: Float, decals: Boolean = false) {
        val hw = w / 2
        b.color(0xFF050608.toInt(), 0f, 0, 0f)
        if (decals) for (z in zs) {
            b.box(-(hw + 0.004f), r + 0.05f, z, 0.008f, r * 1.25f, r * 2.45f)
            b.box(hw + 0.004f, r + 0.05f, z, 0.008f, r * 1.25f, r * 2.45f)
        }
        b.color(DARK, 0f, 0, 0.05f)
        b.box(0f, yUnder, 0f, w - 0.3f, 0.06f, l - 0.6f)
    }

    internal fun blinkers(b: MeshBuilder, hw: Float, yF: Float, zF: Float, yR: Float, zR: Float) {
        b.color(AMBER, 0f, 3, 0.6f)
        b.box(-(hw - 0.07f), yF, zF, 0.12f, 0.05f, 0.05f)
        b.box(-(hw - 0.07f), yR, zR, 0.1f, 0.06f, 0.04f)
        b.color(AMBER, 0f, 4, 0.6f)
        b.box(hw - 0.07f, yF, zF, 0.12f, 0.05f, 0.05f)
        b.box(hw - 0.07f, yR, zR, 0.1f, 0.06f, 0.04f)
    }

    // --------------------------------------------------------------------------------------
    // Cabin interior (seen through the translucent glass) and door handles
    // --------------------------------------------------------------------------------------
    /**
     * Dashboard, instrument binnacle, steering wheel, seats with headrests (rear bench in long
     * cabins) and door handles. Parameters come from the glasshouse: lower edge (z0..z1 at
     * height ya) and roof edge (zt0..zt1 at height yb). Left-hand drive (driver on -X).
     */
    internal fun interior(b: MeshBuilder, hwIn: Float, z0: Float, z1: Float, ya: Float, zt0: Float, zt1: Float, yb: Float, hwBody: Float) {
        val hc = yb - ya
        val iw = hwIn * 2f - 0.12f
        // dashboard + binnacle + centre screen
        b.color(0xFF17191E.toInt(), 0f, 0, 0.15f)
        val zDash = z0 + (zt0 - z0) * 0.55f
        b.box(0f, ya + hc * 0.06f, zDash, iw, hc * 0.2f, (zt0 - z0) * 0.7f)
        b.box(-hwIn * 0.45f, ya + hc * 0.2f, zDash + 0.06f, 0.36f, hc * 0.12f, 0.16f)
        b.color(0xFF0E3B4C.toInt(), 0f, 5, 0.6f)
        b.box(-hwIn * 0.45f, ya + hc * 0.19f, zDash + 0.145f, 0.3f, hc * 0.08f, 0.01f)
        b.box(0f, ya + hc * 0.16f, zDash + 0.12f, 0.22f, hc * 0.13f, 0.01f)
        // steering wheel: rim of 12 segments facing the driver, hub and column
        b.color(0xFF101114.toInt(), 0f, 0, 0.35f)
        val swx = -hwIn * 0.45f; val swy = ya + hc * 0.2f; val swz = zDash + 0.32f; val swr = minOf(0.18f, hc * 0.42f)
        for (k in 0 until 12) {
            val a = k * (Math.PI.toFloat() / 6f)
            b.box(swx + cos(a) * swr, swy + sin(a) * swr, swz, 0.075f, 0.075f, 0.035f)
        }
        b.box(swx, swy, swz + 0.01f, 0.1f, 0.1f, 0.04f)
        b.box(swx, swy - swr * 0.5f, swz + 0.01f, 0.035f, swr, 0.03f)
        b.box(swx, swy - 0.02f, swz - 0.14f, 0.05f, 0.05f, 0.28f)
        // front seats: cushion, backrest (two-tone), headrest
        val zSeat = (zt0 + zt1) * 0.5f + (zt1 - zt0) * 0.12f
        for (side in 0..1) {
            val sx = (side * 2 - 1) * hwIn * 0.45f
            b.color(WHITE, 0.5f, 0, 0.2f)
            b.box(sx, ya + hc * 0.32f, zSeat, 0.44f, hc * 0.64f, 0.13f)
            b.color(0xFF8E1B2A.toInt(), 0f, 0, 0.25f)
            b.box(sx, ya + hc * 0.32f, zSeat - 0.07f, 0.16f, hc * 0.56f, 0.012f)
            b.color(WHITE, 0.5f, 0, 0.2f)
            b.box(sx, ya + hc * 0.74f, zSeat + 0.01f, 0.24f, hc * 0.2f, 0.1f)
            b.box(sx, ya + hc * 0.62f, zSeat + 0.01f, 0.04f, hc * 0.1f, 0.03f)
        }
        // rear bench when the cabin is long enough
        if (zt1 - zt0 > 1.0f) {
            val zr = zt1 - 0.12f
            b.color(WHITE, 0.5f, 0, 0.2f)
            b.box(0f, ya + hc * 0.28f, zr, iw - 0.1f, hc * 0.56f, 0.13f)
            for (side in 0..1) b.box((side * 2 - 1) * hwIn * 0.45f, ya + hc * 0.66f, zr + 0.01f, 0.24f, hc * 0.18f, 0.1f)
        }
        // door handles (chrome), slightly below the glass line, on the front doors
        b.color(CHROME, 0f, 0, 1f)
        val zh = z0 + (z1 - z0) * 0.45f
        b.box(-(hwBody + 0.012f), ya - 0.07f, zh, 0.025f, 0.035f, 0.17f)
        b.box(hwBody + 0.012f, ya - 0.07f, zh, 0.025f, 0.035f, 0.17f)
        if (zt1 - zt0 > 1.0f) {
            val zh2 = zh + (z1 - z0) * 0.32f
            b.box(-(hwBody + 0.012f), ya - 0.07f, zh2, 0.025f, 0.035f, 0.15f)
            b.box(hwBody + 0.012f, ya - 0.07f, zh2, 0.025f, 0.035f, 0.15f)
        }
    }

    // --------------------------------------------------------------------------------------
    // v3.1 detail kit: number plates seated on whatever the bumper looks like (found with ray
    // probes, so every body style gets a plate that sits flush and never covers a lamp), plus an
    // optional shark-fin antenna and a third brake light at the rear edge of the roof.
    // --------------------------------------------------------------------------------------
    const val PLATE_WHITE = 0xFFF2F2F2.toInt()
    const val PLATE_TAXI = 0xFFF2C21B.toInt()

    /** best (y, zInner, zOuter) for a plate between [yLo] and [yHi], closest to [target]; null if no flat spot */
    private fun seatPlate(b: MeshBuilder, rear: Boolean, yLo: Float, yHi: Float, target: Float): FloatArray? {
        var best: FloatArray? = null; var bestScore = Float.MAX_VALUE
        var y = yLo
        while (y <= yHi + 1e-4f) {
            var zIn = 0f; var zOut = 0f; var ok = true; var first = true
            loop@ for (sx in floatArrayOf(-0.29f, -0.15f, 0f, 0.15f, 0.29f)) for (sy in floatArrayOf(-0.075f, 0f, 0.075f)) {
                val z = b.rayZ(sx, y + sy, rear)
                if (z.isNaN() || b.hitEmissive) { ok = false; break@loop }
                if (first) { zIn = z; zOut = z; first = false }
                else if (rear) { zIn = minOf(zIn, z); zOut = maxOf(zOut, z) } else { zIn = maxOf(zIn, z); zOut = minOf(zOut, z) }
            }
            if (ok) {
                val spread = kotlin.math.abs(zOut - zIn)
                val score = spread * 14f + kotlin.math.abs(y - target)
                if (spread < 0.14f && score < bestScore) { bestScore = score; best = floatArrayOf(y, zIn, zOut) }
            }
            y += 0.02f
        }
        return best
    }

    internal fun plate(b: MeshBuilder, y: Float, zIn: Float, zOut: Float, rear: Boolean, color: Int = PLATE_WHITE) {
        val d = if (rear) 1f else -1f
        // holder fills any gap to a curved bumper
        b.color(0xFF0D0E11.toInt(), 0f, 0, 0.3f)
        val depth = kotlin.math.abs(zOut - zIn) + 0.02f
        b.box(0f, y, (zIn + zOut) / 2 + d * 0.005f, 0.56f, 0.155f, depth)
        val zf = zOut + d * 0.014f
        b.color(color, 0f, 0, 0.35f)
        b.box(0f, y, zf, 0.52f, 0.12f, 0.012f)
        // Iranian layout: blue strip on the left, the number in the middle, the region box on the right
        b.color(0xFF1E4FB8.toInt(), 0f, 0, 0.3f)
        b.box(-0.23f, y, zf + d * 0.004f, 0.06f, 0.12f, 0.012f)
        b.color(0xFF0A0B0D.toInt(), 0f, 0, 0.2f)
        b.box(-0.01f, y, zf + d * 0.005f, 0.3f, 0.045f, 0.012f)
        b.box(0.185f, y + 0.045f, zf + d * 0.005f, 0.1f, 0.006f, 0.012f)
        b.box(0.185f, y - 0.01f, zf + d * 0.005f, 0.07f, 0.035f, 0.012f)
    }

    /** light kit picked by the last [detailKit] call, applied by [finish] (it needs the lamp positions) */
    private var pendingLights = LIGHTS_NONE
    const val LIGHTS_NONE = 0
    /** LED daytime running lights under the headlamps + a full-width LED tail bar between the tail lamps */
    const val LIGHTS_MODERN = 1
    /** daytime running lights only */
    const val LIGHTS_DRL = 2

    internal fun detailKit(b: MeshBuilder, fin: Boolean = false, brake3: Boolean = false, plates: Boolean = true,
                           plateColor: Int = PLATE_WHITE, lights: Int = LIGHTS_NONE) {
        pendingLights = lights
        val s = lastShell ?: return
        if (plates) {
            val tTop = maxOf(s.tailTop, s.sill + 0.3f)
            seatPlate(b, true, s.sill + 0.04f, tTop + 0.1f, s.sill + (tTop - s.sill) * 0.42f)?.let { plate(b, it[0], it[1], it[2], true, plateColor) }
            val nTop = maxOf(s.noseTop, s.sill + 0.25f)
            seatPlate(b, false, s.sill + 0.02f, nTop, s.sill + (nTop - s.sill) * 0.3f)?.let { plate(b, it[0], it[1], it[2], false, plateColor) }
        }
        if (fin || brake3) {
            // roof profile along the centre line
            var roofY = -1f; var z = -s.l / 2
            val ys = ArrayList<Float>(); val zs = ArrayList<Float>()
            while (z <= s.l / 2) { val y = b.rayY(0f, z); if (!y.isNaN()) { ys.add(y); zs.add(z); roofY = maxOf(roofY, y) }; z += 0.03f }
            var zEnd = Float.NaN
            for (i in ys.indices) if (ys[i] > roofY - 0.03f) zEnd = zs[i]
            if (zEnd.isNaN() || roofY < s.belt + 0.2f) return
            if (fin) {
                val zc = zEnd - 0.16f; val y0 = b.rayY(0f, zc) - 0.01f
                b.color(0xFF0B0C0F.toInt(), 0f, 0, 0.9f)
                b.taper(-0.035f, 0.035f, zc - 0.1f, zc + 0.1f, y0, -0.012f, 0.012f, zc + 0.03f, zc + 0.09f, y0 + 0.085f, bottom = false)
            }
            if (brake3) {
                val zb = zEnd + 0.04f; val yb = b.rayY(0f, zb)
                if (!yb.isNaN()) {
                    b.color(0xFF101114.toInt(), 0f, 0, 0.6f)
                    b.box(0f, yb - 0.004f, zb, 0.42f, 0.03f, 0.05f)
                    b.color(TAIL, 0f, 2, 0.8f)
                    b.box(0f, yb + 0.006f, zb + 0.008f, 0.36f, 0.018f, 0.04f)
                }
            }
        }
    }

    /**
     * v3.2 lamp detail, seated with ray probes so it follows every nose and tail: a thin LED strip
     * (always lit) just under each headlamp, and on modern cars a full-width LED bar in a black
     * housing joining the tail lamps (lit with the tail lights, brighter when braking).
     */
    private fun lightKit(b: MeshBuilder, style: Int, head: FloatArray, tail: FloatArray) {
        if (style == LIGHTS_NONE) return
        // DRL strips
        var i = 0
        while (i + 2 < head.size) {
            val hx = head[i]; val hy = head[i + 1]
            var ys = Float.NaN
            var dy = 0.03f
            while (dy <= 0.16f) {
                val z = b.rayZ(hx, hy - dy, false)
                if (!z.isNaN() && !b.hitEmissive) { ys = hy - dy - 0.016f; break }
                dy += 0.01f
            }
            if (!ys.isNaN()) {
                val inner = if (hx < 0) 1f else -1f
                val n = 5; val span = 0.3f
                for (k in 0 until n) {
                    val x = hx - inner * span * 0.35f + inner * span * (k + 0.5f) / n
                    val z = b.rayZ(x, ys, false)
                    if (z.isNaN()) continue
                    b.color(0xFF0C0D10.toInt(), 0f, 0, 0.8f)
                    b.box(x, ys, z + 0.006f, span / n + 0.004f, 0.046f, 0.05f)
                    b.color(0xFFEAF3FF.toInt(), 0f, 5, 1f)
                    b.box(x, ys, z - 0.012f, span / n + 0.002f, 0.024f, 0.05f)
                }
            }
            i += 3
        }
        // full-width tail bar
        if (style == LIGHTS_MODERN && tail.size >= 6) {
            val y = tail[1]; val xr = kotlin.math.abs(tail[0]) - 0.04f
            val n = 14
            var prev = Float.NaN
            for (k in 0 until n) {
                val x = -xr + 2f * xr * (k + 0.5f) / n
                val z = b.rayZ(x, y, true)
                if (z.isNaN() || b.hitEmissive) { prev = Float.NaN; continue }
                if (!prev.isNaN() && kotlin.math.abs(z - prev) > 0.08f) continue
                prev = z
                b.color(0xFF0C0D10.toInt(), 0f, 0, 0.9f)
                b.box(x, y, z - 0.006f, 2f * xr / n + 0.004f, 0.06f, 0.04f)
                b.color(TAIL, 0f, 2, 0.8f)
                b.box(x, y, z + 0.012f, 2f * xr / n + 0.002f, 0.026f, 0.03f)
            }
        }
    }

    /** Ends every detailed car: applies the pending light kit, then uploads the mesh. */
    private fun finish(b: MeshBuilder, l: Float, w: Float, wheelX: Float, wheelZ: FloatArray, wheelR: Float,
                       head: FloatArray, tail: FloatArray, exh: FloatArray): VehicleModel {
        lightKit(b, pendingLights, head, tail)
        pendingLights = LIGHTS_NONE
        return VehicleModel(b.build(), l, w, wheelX, wheelZ, wheelR, head, tail, exh)
    }

    internal fun mirrors(b: MeshBuilder, hw: Float, y: Float, z: Float) {
        paint(b)
        b.box(-(hw + 0.07f), y, z, 0.14f, 0.08f, 0.16f)
        b.box(hw + 0.07f, y, z, 0.14f, 0.08f, 0.16f)
        b.color(DARK, 0f, 0, 0.2f)
        b.box(-(hw + 0.01f), y - 0.03f, z + 0.02f, 0.06f, 0.03f, 0.06f)
        b.box(hw + 0.01f, y - 0.03f, z + 0.02f, 0.06f, 0.03f, 0.06f)
    }

    // --------------------------------------------------------------------------------------
    // Player cars
    // --------------------------------------------------------------------------------------
    fun sports(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.4f; val w = 1.9f; val hw = w / 2; val r = 0.34f
        val zf = -l * 0.32f; val zr = l * 0.31f
        paint(b)
        shell(b, Shell(l - 0.1f, w, floatArrayOf(zf, zr), r, sill = 0.27f, belt = 0.755f, zCowl = -l * 0.14f, zDeck = l * 0.24f,
            noseTop = 0.6f, tailTop = 0.78f, noseRound = 0.55f, noseMinW = 0.76f))
        // cabin glass + roof
        greenhouse(b, hw - 0.1f, -l * 0.14f, l * 0.24f, 0.755f, hw - 0.3f, -l * 0.14f + 0.72f, l * 0.24f - 0.56f, 1.15f,
            cSolid = 0.3f, bPillar = false, crown = 0.04f, roofArc = 0.015f, spec = 0.7f, hwBody = hw)
        // side sculpt line
        b.color(TRIM, 0f, 0, 0.4f)
        b.box(-(hw + 0.003f), 0.5f, 0.1f, 0.006f, 0.035f, l * 0.45f)
        b.box(hw + 0.003f, 0.5f, 0.1f, 0.006f, 0.035f, l * 0.45f)
        // front
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.36f, -l / 2 + 0.01f, w - 0.1f, 0.2f, 0.1f)
        b.color(0xFF050505.toInt(), 0f, 0, 0.1f)
        b.box(0f, 0.4f, -l / 2 - 0.035f, w * 0.52f, 0.12f, 0.03f)
        b.box(0f, 0.25f, -l / 2 + 0.05f, w - 0.05f, 0.03f, 0.2f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.3f), 0.63f, -l / 2 + 0.1f, 0.46f, 0.07f, 0.16f)
        b.box(hw - 0.3f, 0.63f, -l / 2 + 0.1f, 0.46f, 0.07f, 0.16f)
        // rear
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.38f, l / 2 - 0.01f, w - 0.1f, 0.18f, 0.1f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.33f), 0.67f, l / 2 - 0.06f, 0.5f, 0.08f, 0.06f)
        b.box(hw - 0.33f, 0.67f, l / 2 - 0.06f, 0.5f, 0.08f, 0.06f)
        b.box(0f, 0.7f, l / 2 - 0.09f, w - 1.1f, 0.03f, 0.04f)
        blinkers(b, hw, 0.55f, -l / 2 + 0.02f, 0.6f, l / 2 - 0.02f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.42f, 0.32f, l / 2 + 0.03f, 0.05f, 0.14f, 8)
        b.cylinderZ(0.42f, 0.32f, l / 2 + 0.03f, 0.05f, 0.14f, 8)
        // spoiler
        b.color(0xFF1D1F25.toInt(), 0f, 0, 0.5f)
        b.box(0f, 0.98f, l / 2 - 0.2f, w - 0.3f, 0.035f, 0.32f)
        b.box(-0.5f, 0.88f, l / 2 - 0.2f, 0.05f, 0.17f, 0.12f)
        b.box(0.5f, 0.88f, l / 2 - 0.2f, 0.05f, 0.17f, 0.12f)
        mirrors(b, hw, 0.86f, -l * 0.12f)
        autoDoors(b, false)
        archesAndUnder(b, w, l, floatArrayOf(zf, zr), r, 0.22f)
        detailKit(b, fin = true, brake3 = true, lights = LIGHTS_MODERN)
        return finish(b,
            l, w, hw - 0.1f, floatArrayOf(zf, zr), r,
            floatArrayOf(-(hw - 0.3f), 0.63f, -l / 2, hw - 0.3f, 0.63f, -l / 2),
            floatArrayOf(-(hw - 0.33f), 0.67f, l / 2, hw - 0.33f, 0.67f, l / 2),
            floatArrayOf(-0.42f, 0.32f, l / 2 + 0.1f, 0.42f, 0.32f, l / 2 + 0.1f)
        )
    }

    fun muscle(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.9f; val w = 2.0f; val hw = w / 2; val r = 0.36f
        val zf = -l * 0.31f; val zr = l * 0.3f
        paint(b)
        shell(b, Shell(l - 0.1f, w, floatArrayOf(zf, zr), r, sill = 0.27f, belt = 0.8f, zCowl = -l * 0.12f, zDeck = l * 0.22f,
            noseTop = 0.72f, tailTop = 0.79f, noseRound = 0.3f, tailRound = 0.25f, noseMinW = 0.9f, tailMinW = 0.92f,
            tumble = 0.07f, crown = 0.02f, archBulge = 0.025f, flare = 0.05f))
        val roofLen = l * 0.34f - 1.02f
        greenhouse(b, hw - 0.1f, -l * 0.12f, l * 0.22f, 0.8f, hw - 0.24f, -l * 0.12f + 0.52f, l * 0.22f - 0.5f, 1.22f,
            cSolid = 0.34f, bPillar = false, crown = 0.025f, roofArc = 0.005f, spec = 0.7f, hwBody = hw, beltColor = CHROME)
        // hood scoop
        b.color(0xFF101114.toInt(), 0f, 0, 0.5f)
        b.taper(-0.3f, 0.3f, -l * 0.36f, -l * 0.18f, 0.79f, -0.26f, 0.26f, -l * 0.33f, -l * 0.18f, 0.9f, bottom = false)
        // racing stripes
        b.color(0xFFF4F4F4.toInt(), 0f, 0, 0.6f)
        for (sx in floatArrayOf(-0.17f, 0.17f)) {
            b.box(sx, 0.795f, (-l / 2 + 0.12f - l * 0.12f) / 2, 0.16f, 0.012f, l * 0.38f - 0.12f)
            b.box(sx, 1.247f, (-l * 0.12f + 0.52f + l * 0.22f - 0.5f) / 2, 0.16f, 0.012f, roofLen - 0.04f)
            b.box(sx, 0.806f, (l * 0.22f + l / 2 - 0.1f) / 2, 0.16f, 0.012f, l * 0.28f - 0.1f)
        }
        // chrome bumpers and grille
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.36f, -l / 2 + 0.0f, w - 0.04f, 0.12f, 0.1f)
        b.box(0f, 0.38f, l / 2 - 0.0f, w - 0.04f, 0.12f, 0.1f)
        b.color(0xFF070707.toInt(), 0f, 0, 0.2f)
        b.box(0f, 0.56f, -l / 2 + 0.02f, w - 0.5f, 0.16f, 0.06f)
        b.color(HEAD, 0f, 1, 1f)
        for (sx in floatArrayOf(-0.78f, -0.58f, 0.58f, 0.78f)) b.box(sx, 0.57f, -l / 2 + 0.02f, 0.16f, 0.14f, 0.07f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.35f), 0.62f, l / 2 - 0.03f, 0.56f, 0.12f, 0.06f)
        b.box(hw - 0.35f, 0.62f, l / 2 - 0.03f, 0.56f, 0.12f, 0.06f)
        blinkers(b, hw, 0.44f, -l / 2 + 0.02f, 0.52f, l / 2 - 0.0f)
        b.color(CHROME, 0f, 0, 1f)
        for (sx in floatArrayOf(-0.62f, -0.48f, 0.48f, 0.62f)) b.cylinderZ(sx, 0.3f, l / 2 + 0.04f, 0.045f, 0.16f, 8)
        mirrors(b, hw, 0.9f, -l * 0.1f)
        autoDoors(b, false)
        archesAndUnder(b, w, l, floatArrayOf(zf, zr), r, 0.23f)
        detailKit(b)
        return finish(b,
            l, w, hw - 0.1f, floatArrayOf(zf, zr), r,
            floatArrayOf(-0.68f, 0.57f, -l / 2, 0.68f, 0.57f, -l / 2),
            floatArrayOf(-(hw - 0.35f), 0.62f, l / 2, hw - 0.35f, 0.62f, l / 2),
            floatArrayOf(-0.55f, 0.3f, l / 2 + 0.12f, 0.55f, 0.3f, l / 2 + 0.12f)
        )
    }

    fun suv(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.8f; val w = 2.05f; val hw = w / 2; val r = 0.42f
        val zf = -l * 0.31f; val zr = l * 0.31f
        paint(b, 0.6f)
        shell(b, Shell(l - 0.1f, w, floatArrayOf(zf, zr), r, sill = 0.46f, belt = 1.06f, zCowl = -l * 0.18f, zDeck = l / 2 - 0.06f,
            noseTop = 1.0f, tailTop = 1.06f, noseRound = 0.4f, tailRound = 0.25f, noseMinW = 0.86f, tailMinW = 0.92f,
            tumble = 0.08f, crown = 0.03f, flare = 0.06f, lift = 0.12f))
        b.glass()
        b.taper(-hw + 0.08f, hw - 0.08f, -l * 0.18f, l / 2 - 0.12f, 1.02f, -hw + 0.18f, hw - 0.18f, -l * 0.18f + 0.5f, l / 2 - 0.22f, 1.74f, bottom = false)
        interior(b, hw - 0.08f, -l * 0.18f, l / 2 - 0.12f, 1.02f, -l * 0.18f + 0.5f, l / 2 - 0.22f, 1.74f, hw)
        paint(b, 0.6f)
        b.box(0f, 1.755f, (-l * 0.18f + 0.5f + l / 2 - 0.22f) / 2, w - 0.34f, 0.04f, l * 0.68f - 0.6f)
        // pillars
        b.box(0f, 1.38f, l * 0.06f, w - 0.14f, 0.7f, 0.1f)
        b.box(0f, 1.38f, l / 2 - 0.2f, w - 0.2f, 0.7f, 0.12f)
        b.box(0f, 1.1f, l / 2 - 0.12f, w - 0.1f, 0.18f, 0.12f)
        // roof rack
        b.color(0xFF22252B.toInt(), 0f, 0, 0.5f)
        b.box(-(hw - 0.3f), 1.82f, 0.3f, 0.06f, 0.06f, l * 0.55f)
        b.box(hw - 0.3f, 1.82f, 0.3f, 0.06f, 0.06f, l * 0.55f)
        b.box(0f, 1.84f, -0.3f, w - 0.6f, 0.03f, 0.05f)
        b.box(0f, 1.84f, 0.9f, w - 0.6f, 0.03f, 0.05f)
        // cladding
        b.color(0xFF1B1D21.toInt(), 0f, 0, 0.1f)
        b.box(0f, 0.52f, 0f, w + 0.03f, 0.14f, l - 0.3f)
        b.box(0f, 0.55f, -l / 2 + 0.02f, w - 0.02f, 0.26f, 0.12f)
        b.box(0f, 0.55f, l / 2 - 0.02f, w - 0.02f, 0.26f, 0.12f)
        b.color(0xFF0A0A0A.toInt(), 0f, 0, 0.3f)
        b.box(0f, 0.86f, -l / 2 + 0.02f, w - 0.7f, 0.22f, 0.04f)
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.86f, -l / 2 + 0.0f, w - 0.9f, 0.03f, 0.04f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.22f), 0.9f, -l / 2 + 0.04f, 0.32f, 0.12f, 0.05f)
        b.box(hw - 0.22f, 0.9f, -l / 2 + 0.04f, 0.32f, 0.12f, 0.05f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.1f), 1.05f, l / 2 - 0.03f, 0.16f, 0.42f, 0.06f)
        b.box(hw - 0.1f, 1.05f, l / 2 - 0.03f, 0.16f, 0.42f, 0.06f)
        blinkers(b, hw, 0.76f, -l / 2 + 0.0f, 0.78f, l / 2 - 0.0f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(0.55f, 0.4f, l / 2 + 0.04f, 0.055f, 0.14f, 8)
        mirrors(b, hw, 1.2f, -l * 0.15f)
        autoDoors(b, true)
        archesAndUnder(b, w, l, floatArrayOf(zf, zr), r, 0.4f)
        detailKit(b, brake3 = true, lights = LIGHTS_MODERN)
        return finish(b,
            l, w, hw - 0.12f, floatArrayOf(zf, zr), r,
            floatArrayOf(-(hw - 0.22f), 0.9f, -l / 2, hw - 0.22f, 0.9f, -l / 2),
            floatArrayOf(-(hw - 0.1f), 1.05f, l / 2, hw - 0.1f, 1.05f, l / 2),
            floatArrayOf(0.55f, 0.4f, l / 2 + 0.1f, 0.55f, 0.4f, l / 2 + 0.1f)
        )
    }

    fun supercar(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.6f; val w = 2.02f; val hw = w / 2; val r = 0.36f
        val zf = -l * 0.31f; val zr = l * 0.3f
        paint(b, 0.8f)
        shell(b, Shell(l - 0.1f, w, floatArrayOf(zf, zr), r, sill = 0.25f, belt = 0.7f, zCowl = -l * 0.14f, zDeck = l * 0.16f,
            noseTop = 0.47f, tailTop = 0.76f, noseRound = 0.8f, tailRound = 0.3f, noseMinW = 0.6f, tailMinW = 0.9f,
            tumble = 0.24f, crown = 0.03f, archBulge = 0.05f, flare = 0.05f, lift = 0.04f))
        greenhouse(b, hw - 0.24f, -l * 0.17f, l * 0.18f, 0.7f, hw - 0.42f, -l * 0.17f + 0.76f, l * 0.18f - 0.3f, 1.08f,
            yEnd = 0.74f, cSolid = 0.24f, bPillar = false, blackRoof = true, crown = 0.04f, roofArc = 0.01f, spec = 0.8f, hwBody = hw)
        // side intakes
        b.color(0xFF050505.toInt(), 0f, 0, 0.1f)
        b.taper(-(hw + 0.006f), -(hw - 0.004f), l * 0.02f, l * 0.22f, 0.44f, -(hw + 0.006f), -(hw - 0.004f), l * 0.06f, l * 0.22f, 0.66f)
        b.taper(hw - 0.004f, hw + 0.006f, l * 0.02f, l * 0.22f, 0.44f, hw - 0.004f, hw + 0.006f, l * 0.06f, l * 0.22f, 0.66f)
        // engine cover louvres
        for (i in 0 until 4) b.box(0f, 0.77f, l * 0.26f + i * 0.14f, w - 1.0f, 0.012f, 0.05f)
        // front splitter & intakes
        b.box(0f, 0.27f, -l / 2 + 0.05f, w, 0.03f, 0.3f)
        b.box(-(hw - 0.35f), 0.38f, -l / 2 - 0.0f, 0.4f, 0.14f, 0.04f)
        b.box(hw - 0.35f, 0.38f, -l / 2 - 0.0f, 0.4f, 0.14f, 0.04f)
        b.color(HEAD, 0f, 1, 1f)
        b.taper(-(hw - 0.12f), -(hw - 0.5f), -l / 2 + 0.12f, -l / 2 + 0.3f, 0.52f, -(hw - 0.16f), -(hw - 0.5f), -l / 2 + 0.2f, -l / 2 + 0.34f, 0.57f)
        b.taper(hw - 0.5f, hw - 0.12f, -l / 2 + 0.12f, -l / 2 + 0.3f, 0.52f, hw - 0.5f, hw - 0.16f, -l / 2 + 0.2f, -l / 2 + 0.34f, 0.57f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(0f, 0.62f, l / 2 - 0.04f, w - 0.2f, 0.05f, 0.06f)
        b.box(-(hw - 0.2f), 0.6f, l / 2 - 0.04f, 0.3f, 0.1f, 0.06f)
        b.box(hw - 0.2f, 0.6f, l / 2 - 0.04f, 0.3f, 0.1f, 0.06f)
        b.color(0xFF0B0C0E.toInt(), 0f, 0, 0.3f)
        b.box(0f, 0.36f, l / 2 - 0.02f, w - 0.2f, 0.16f, 0.08f)
        blinkers(b, hw, 0.45f, -l / 2 + 0.06f, 0.52f, l / 2 - 0.03f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.12f, 0.36f, l / 2 + 0.03f, 0.06f, 0.12f, 10)
        b.cylinderZ(0.12f, 0.36f, l / 2 + 0.03f, 0.06f, 0.12f, 10)
        // rear wing
        b.color(0xFF141519.toInt(), 0f, 0, 0.6f)
        b.box(0f, 1.0f, l / 2 - 0.26f, w - 0.1f, 0.04f, 0.4f)
        b.box(-(hw - 0.06f), 0.94f, l / 2 - 0.26f, 0.03f, 0.18f, 0.44f)
        b.box(hw - 0.06f, 0.94f, l / 2 - 0.26f, 0.03f, 0.18f, 0.44f)
        b.box(-0.45f, 0.87f, l / 2 - 0.26f, 0.06f, 0.22f, 0.14f)
        b.box(0.45f, 0.87f, l / 2 - 0.26f, 0.06f, 0.22f, 0.14f)
        mirrors(b, hw - 0.12f, 0.8f, -l * 0.12f)
        autoDoors(b, false)
        archesAndUnder(b, w, l, floatArrayOf(zf, zr), r, 0.2f)
        detailKit(b, lights = LIGHTS_DRL)
        return finish(b,
            l, w, hw - 0.1f, floatArrayOf(zf, zr), r,
            floatArrayOf(-(hw - 0.3f), 0.55f, -l / 2 + 0.15f, hw - 0.3f, 0.55f, -l / 2 + 0.15f),
            floatArrayOf(-(hw - 0.2f), 0.6f, l / 2, hw - 0.2f, 0.6f, l / 2),
            floatArrayOf(-0.12f, 0.36f, l / 2 + 0.1f, 0.12f, 0.36f, l / 2 + 0.1f)
        )
    }

    // --------------------------------------------------------------------------------------
    // v2 vehicle classes
    // --------------------------------------------------------------------------------------
    private fun roundLamp(b: MeshBuilder, x: Float, y: Float, zFace: Float, r: Float, front: Boolean) {
        val d = if (front) 1f else -1f
        b.cylinderZ(x, y, zFace + d * 0.03f, r, 0.06f, 14)
        b.diskZ(x, y, zFace, r, 14, !front)
    }

    /** 1960s grand-tourer coupe: long bonnet, chrome trim, round lamps, slim roof pillars. */
    fun classic(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.7f; val w = 1.86f; val hw = w / 2; val r = 0.35f
        val zf = -l * 0.33f; val zr = l * 0.31f
        paint(b, 0.8f)
        shell(b, Shell(l - 0.14f, w, floatArrayOf(zf, zr), r, sill = 0.31f, belt = 0.78f, zCowl = -l * 0.05f, zDeck = l * 0.26f,
            noseTop = 0.7f, tailTop = 0.73f, noseRound = 0.35f, tailRound = 0.4f, noseMinW = 0.88f, tailMinW = 0.86f,
            tumble = 0.08f, crown = 0.045f, archBulge = 0.04f, flare = 0.06f))
        val zt0 = -l * 0.05f + 0.42f; val zt1 = l * 0.26f - 0.38f
        greenhouse(b, hw - 0.12f, -l * 0.05f, l * 0.26f, 0.78f, hw - 0.26f, zt0, zt1, 1.2f,
            cSolid = 0.14f, bPillar = false, crown = 0.03f, roofArc = 0.01f, spec = 0.8f, hwBody = hw, beltColor = CHROME)
        // chrome: bumpers with overriders, beltline strip, window surround
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.36f, -l / 2 + 0.03f, w + 0.02f, 0.09f, 0.1f)
        b.box(0f, 0.38f, l / 2 - 0.03f, w + 0.02f, 0.09f, 0.1f)
        for (sx in floatArrayOf(-0.42f, 0.42f)) {
            b.box(sx, 0.43f, -l / 2 + 0.0f, 0.06f, 0.16f, 0.06f)
            b.box(sx, 0.45f, l / 2 - 0.0f, 0.06f, 0.16f, 0.06f)
        }
        b.box(-(hw + 0.004f), 0.6f, 0f, 0.008f, 0.025f, l * 0.8f)
        b.box(hw + 0.004f, 0.6f, 0f, 0.008f, 0.025f, l * 0.8f)
        b.box(0f, 0.785f, -l * 0.05f + 0.01f, w - 0.26f, 0.015f, 0.02f)
        // grille with chrome slats and a bonnet ornament
        b.color(0xFF0A0A0A.toInt(), 0f, 0, 0.4f)
        b.box(0f, 0.53f, -l / 2 + 0.06f, w * 0.42f, 0.18f, 0.04f)
        b.color(CHROME, 0f, 0, 1f)
        for (i in 0 until 5) b.box(0f, 0.46f + i * 0.035f, -l / 2 + 0.035f, w * 0.42f, 0.008f, 0.012f)
        b.box(0f, 0.8f, -l / 2 + 0.3f, 0.03f, 0.04f, 0.12f)
        // round headlights with chrome bezels, round tail lights
        for (sx in floatArrayOf(-(hw - 0.24f), hw - 0.24f)) {
            b.color(CHROME, 0f, 0, 1f)
            b.cylinderZ(sx, 0.6f, -l / 2 + 0.08f, 0.115f, 0.05f, 14)
            b.color(HEAD, 0f, 1, 1f)
            roundLamp(b, sx, 0.6f, -l / 2 + 0.05f, 0.1f, true)
        }
        b.color(TAIL, 0f, 2, 0.8f)
        for (sx in floatArrayOf(-(hw - 0.2f), -(hw - 0.42f), hw - 0.42f, hw - 0.2f)) roundLamp(b, sx, 0.6f, l / 2 - 0.04f, 0.075f, false)
        blinkers(b, hw, 0.44f, -l / 2 + 0.05f, 0.47f, l / 2 - 0.05f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.5f, 0.3f, l / 2 + 0.02f, 0.045f, 0.18f, 8)
        mirrors(b, hw, 0.84f, -l * 0.02f)
        autoDoors(b, false, handleColor = CHROME)
        archesAndUnder(b, w, l, floatArrayOf(zf, zr), r, 0.24f)
        detailKit(b)
        return finish(b,
            l, w, hw - 0.1f, floatArrayOf(zf, zr), r,
            floatArrayOf(-(hw - 0.24f), 0.6f, -l / 2, hw - 0.24f, 0.6f, -l / 2),
            floatArrayOf(-(hw - 0.3f), 0.6f, l / 2, hw - 0.3f, 0.6f, l / 2),
            floatArrayOf(-0.5f, 0.3f, l / 2 + 0.1f)
        )
    }

    /** Four-door performance saloon: lowered, quad exhausts, lip spoiler, front splitter. */
    fun sportSedan(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.8f; val w = 1.9f; val hw = w / 2; val r = 0.35f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        sedanBody(b, l, w, r)
        b.color(0xFF0B0C0E.toInt(), 0f, 0, 0.4f)
        b.box(0f, 0.27f, -l / 2 + 0.08f, w + 0.02f, 0.03f, 0.22f)
        b.box(-(hw + 0.02f), 0.3f, 0f, 0.04f, 0.06f, l * 0.5f)
        b.box(hw + 0.02f, 0.3f, 0f, 0.04f, 0.06f, l * 0.5f)
        b.box(0f, 0.835f, l / 2 - 0.12f, w - 0.3f, 0.025f, 0.12f)
        b.box(0f, 0.3f, l / 2 + 0.01f, w - 0.5f, 0.1f, 0.06f)
        b.color(CHROME, 0f, 0, 1f)
        for (sx in floatArrayOf(-0.62f, -0.46f, 0.46f, 0.62f)) b.cylinderZ(sx, 0.31f, l / 2 + 0.04f, 0.05f, 0.12f, 10)
        autoDoors(b, true)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        detailKit(b, fin = true, brake3 = true, lights = LIGHTS_MODERN)
        return finish(b, l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.25f), 0.62f, -l / 2, hw - 0.25f, 0.62f, -l / 2),
            floatArrayOf(-(hw - 0.22f), 0.68f, l / 2, hw - 0.22f, 0.68f, l / 2),
            floatArrayOf(-0.54f, 0.31f, l / 2 + 0.1f, 0.54f, 0.31f, l / 2 + 0.1f))
    }

    /** Full-size pickup: tall nose, chrome grille, crew cab and an open load bed. */
    fun pickup(): VehicleModel {
        val b = MeshBuilder()
        val l = 5.5f; val w = 2.06f; val hw = w / 2; val r = 0.45f
        val zs = floatArrayOf(-l * 0.32f, l * 0.3f)
        val zc0 = -l * 0.2f; val zc1 = zc0 + 1.75f
        paint(b, 0.55f)
        shell(b, Shell(l - 0.08f, w, zs, r, sill = 0.58f, belt = 1.22f, zCowl = zc0, zDeck = l / 2 - 0.05f,
            noseTop = 1.16f, tailTop = 1.2f, noseRound = 0.3f, tailRound = 0.15f, noseMinW = 0.92f, tailMinW = 0.96f,
            tumble = 0.05f, crown = 0.02f, flare = 0.07f, lift = 0.1f))
        b.glass()
        b.taper(-hw + 0.08f, hw - 0.08f, zc0, zc1, 1.18f, -hw + 0.16f, hw - 0.16f, zc0 + 0.5f, zc1 - 0.06f, 1.95f, bottom = false)
        interior(b, hw - 0.08f, zc0, zc1, 1.18f, zc0 + 0.5f, zc1 - 0.06f, 1.95f, hw)
        paint(b, 0.55f)
        b.box(0f, 1.965f, (zc0 + 0.5f + zc1 - 0.06f) / 2, w - 0.3f, 0.04f, zc1 - zc0 - 0.54f)
        b.box(0f, 1.56f, zc0 + 0.95f, w - 0.14f, 0.76f, 0.09f)
        // load bed: side walls, tailgate, dark floor
        val bedLen = l / 2 - zc1
        b.box(-(hw - 0.04f), 1.33f, zc1 + bedLen / 2, 0.08f, 0.3f, bedLen - 0.04f)
        b.box(hw - 0.04f, 1.33f, zc1 + bedLen / 2, 0.08f, 0.3f, bedLen - 0.04f)
        b.box(0f, 1.33f, l / 2 - 0.06f, w, 0.3f, 0.08f)
        b.color(0xFF141518.toInt(), 0f, 0, 0.15f)
        b.box(0f, 1.19f, zc1 + bedLen / 2, w - 0.16f, 0.02f, bedLen - 0.1f)
        for (i in 0 until 5) b.box(-0.6f + i * 0.3f, 1.205f, zc1 + bedLen / 2, 0.05f, 0.012f, bedLen - 0.2f)
        // chrome grille and bumpers
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.98f, -l / 2 + 0.02f, w - 0.56f, 0.34f, 0.05f)
        b.box(0f, 0.6f, -l / 2 + 0.0f, w + 0.02f, 0.2f, 0.12f)
        b.box(0f, 0.62f, l / 2 + 0.0f, w + 0.02f, 0.18f, 0.12f)
        b.color(0xFF0A0A0A.toInt(), 0f, 0, 0.3f)
        for (i in 0 until 4) b.box(0f, 0.86f + i * 0.08f, -l / 2 - 0.005f, w - 0.66f, 0.035f, 0.02f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.2f), 1.02f, -l / 2 + 0.03f, 0.3f, 0.18f, 0.06f)
        b.box(hw - 0.2f, 1.02f, -l / 2 + 0.03f, 0.3f, 0.18f, 0.06f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.05f), 1.2f, l / 2 - 0.02f, 0.1f, 0.42f, 0.06f)
        b.box(hw - 0.05f, 1.2f, l / 2 - 0.02f, 0.1f, 0.42f, 0.06f)
        blinkers(b, hw, 0.84f, -l / 2 + 0.0f, 0.95f, l / 2 + 0.0f)
        b.color(DARK, 0f, 0, 0.3f)
        b.box(-(hw + 0.04f), 0.62f, (zc0 + zc1) / 2, 0.08f, 0.05f, zc1 - zc0)
        b.box(hw + 0.04f, 0.62f, (zc0 + zc1) / 2, 0.08f, 0.05f, zc1 - zc0)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(0.62f, 0.5f, l / 2 - 0.02f, 0.06f, 0.16f, 8)
        mirrors(b, hw, 1.42f, zc0 + 0.32f)
        autoDoors(b, true)
        archesAndUnder(b, w, l, zs, r, 0.48f)
        detailKit(b, lights = LIGHTS_DRL)
        return finish(b, l, w, hw - 0.12f, zs, r,
            floatArrayOf(-(hw - 0.2f), 1.02f, -l / 2, hw - 0.2f, 1.02f, -l / 2),
            floatArrayOf(-(hw - 0.05f), 1.2f, l / 2, hw - 0.05f, 1.2f, l / 2),
            floatArrayOf(0.62f, 0.5f, l / 2 + 0.06f))
    }

    /** Short-wheelbase off-roader: upright glass, slotted grille, roof lamps, snorkel, spare wheel. */
    fun offroad(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.3f; val w = 2.0f; val hw = w / 2; val r = 0.48f
        val zs = floatArrayOf(-l * 0.3f, l * 0.29f)
        val zg0 = -l * 0.12f; val zg1 = l / 2 - 0.2f
        paint(b, 0.4f)
        shell(b, Shell(l - 0.3f, w, zs, r, sill = 0.6f, belt = 1.36f, zCowl = zg0, zDeck = l / 2 - 0.16f,
            noseTop = 1.3f, tailTop = 1.34f, noseRound = 0.18f, tailRound = 0.14f, noseMinW = 0.95f, tailMinW = 0.96f,
            tumble = 0.04f, crown = 0.012f, flare = 0.1f, lift = 0.06f))
        b.glass()
        b.taper(-hw + 0.06f, hw - 0.06f, zg0, zg1, 1.32f, -hw + 0.08f, hw - 0.08f, zg0 + 0.24f, zg1 - 0.02f, 2.04f, bottom = false)
        interior(b, hw - 0.06f, zg0, zg1, 1.32f, zg0 + 0.24f, zg1 - 0.02f, 2.04f, hw)
        paint(b, 0.4f)
        b.box(0f, 2.06f, (zg0 + 0.24f + zg1 - 0.02f) / 2, w - 0.12f, 0.05f, zg1 - zg0 - 0.22f)
        b.box(0f, 1.68f, l * 0.06f, w - 0.1f, 0.72f, 0.08f)
        // steel bumpers, fender flares, rock sliders
        b.color(0xFF1A1B1E.toInt(), 0f, 0, 0.25f)
        b.box(0f, 0.62f, -l / 2 + 0.08f, w + 0.12f, 0.2f, 0.2f)
        b.box(0f, 0.62f, l / 2 - 0.08f, w + 0.12f, 0.2f, 0.2f)
        for (z in zs) {
            b.box(-(hw + 0.05f), 1.06f, z, 0.14f, 0.1f, r * 2.6f)
            b.box(hw + 0.05f, 1.06f, z, 0.14f, 0.1f, r * 2.6f)
        }
        b.box(-(hw + 0.05f), 0.6f, 0f, 0.1f, 0.08f, l * 0.36f)
        b.box(hw + 0.05f, 0.6f, 0f, 0.1f, 0.08f, l * 0.36f)
        // slotted grille and round headlamps
        b.color(0xFF0B0B0C.toInt(), 0f, 0, 0.2f)
        for (i in -3..3) b.box(i * 0.12f, 1.06f, -l / 2 + 0.14f, 0.05f, 0.3f, 0.02f)
        for (sx in floatArrayOf(-(hw - 0.28f), hw - 0.28f)) {
            b.color(0xFF0B0B0C.toInt(), 0f, 0, 0.2f)
            b.cylinderZ(sx, 1.08f, -l / 2 + 0.15f, 0.135f, 0.04f, 14)
            b.color(HEAD, 0f, 1, 1f)
            roundLamp(b, sx, 1.08f, -l / 2 + 0.11f, 0.115f, true)
        }
        // roof lamp bar
        b.color(0xFF141518.toInt(), 0f, 0, 0.3f)
        b.box(0f, 2.12f, zg0 + 0.32f, w - 0.36f, 0.08f, 0.1f)
        b.color(HEAD, 0f, 1, 1f)
        for (i in 0 until 4) b.box(-0.54f + i * 0.36f, 2.12f, zg0 + 0.265f, 0.22f, 0.06f, 0.02f)
        // tail lamps, spare wheel on the tailgate, snorkel
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.08f), 1.0f, l / 2 - 0.145f, 0.12f, 0.24f, 0.04f)
        b.box(hw - 0.08f, 1.0f, l / 2 - 0.145f, 0.12f, 0.24f, 0.04f)
        b.color(0xFF18181A.toInt(), 0f, 0, 0.05f)
        b.cylinderZ(0f, 1.3f, l / 2 - 0.02f, r * 0.95f, 0.26f, 18)
        b.diskZ(0f, 1.3f, l / 2 + 0.11f, r * 0.95f, 18, true)
        b.color(0xFF505359.toInt(), 0f, 0, 0.6f)
        b.diskZ(0f, 1.3f, l / 2 + 0.115f, r * 0.55f, 14, true)
        b.color(0xFF141518.toInt(), 0f, 0, 0.3f)
        b.box(hw + 0.05f, 1.62f, zg0 + 0.05f, 0.09f, 0.86f, 0.09f)
        b.box(hw + 0.05f, 2.04f, zg0 - 0.02f, 0.09f, 0.08f, 0.22f)
        blinkers(b, hw, 0.92f, -l / 2 + 0.15f, 0.86f, l / 2 - 0.15f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.62f, 0.56f, l / 2 - 0.06f, 0.055f, 0.14f, 8)
        mirrors(b, hw, 1.58f, zg0 + 0.12f)
        autoDoors(b, false)
        archesAndUnder(b, w, l, zs, r, 0.56f)
        detailKit(b)
        return finish(b, l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.28f), 1.08f, -l / 2 + 0.1f, hw - 0.28f, 1.08f, -l / 2 + 0.1f),
            floatArrayOf(-(hw - 0.08f), 1.0f, l / 2 - 0.12f, hw - 0.08f, 1.0f, l / 2 - 0.12f),
            floatArrayOf(-0.62f, 0.56f, l / 2 + 0.02f))
    }

    /** Police interceptor: saloon with livery panels, push bar and a red/blue strobe light bar. */
    fun police(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.9f; val w = 1.92f; val hw = w / 2; val r = 0.36f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        sedanBody(b, l, w, r)
        // white door panels and a dark lower stripe (fixed livery over the chosen paint)
        b.color(0xFFF2F4F6.toInt(), 0f, 0, 0.5f)
        b.box(-(hw + 0.005f), 0.56f, l * 0.03f, 0.01f, 0.28f, l * 0.42f)
        b.box(hw + 0.005f, 0.56f, l * 0.03f, 0.01f, 0.28f, l * 0.42f)
        b.color(0xFF0F2A6B.toInt(), 0f, 0, 0.4f)
        b.box(-(hw + 0.008f), 0.42f, 0f, 0.01f, 0.05f, l * 0.8f)
        b.box(hw + 0.008f, 0.42f, 0f, 0.01f, 0.05f, l * 0.8f)
        // push bar
        b.color(0xFF101114.toInt(), 0f, 0, 0.4f)
        b.box(0f, 0.62f, -l / 2 - 0.1f, w * 0.62f, 0.06f, 0.06f)
        b.box(0f, 0.42f, -l / 2 - 0.1f, w * 0.62f, 0.06f, 0.06f)
        for (sx in floatArrayOf(-0.5f, -0.2f, 0.2f, 0.5f)) b.box(sx, 0.52f, -l / 2 - 0.1f, 0.06f, 0.3f, 0.06f)
        // light bar: base, red and blue strobes (emissive 6 / 7), centre take-down lamps
        b.color(0xFF0D0E10.toInt(), 0f, 0, 0.5f)
        b.box(0f, 1.475f, l * 0.03f, 1.2f, 0.06f, 0.3f)
        b.color(0xFFFF1A2E.toInt(), 0f, 6, 0.9f)
        b.box(-0.32f, 1.54f, l * 0.03f, 0.5f, 0.08f, 0.26f)
        b.color(0xFF1A5BFF.toInt(), 0f, 7, 0.9f)
        b.box(0.32f, 1.54f, l * 0.03f, 0.5f, 0.08f, 0.26f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(0f, 1.53f, l * 0.03f - 0.135f, 0.12f, 0.06f, 0.02f)
        // grille strobes and antenna
        b.color(0xFFFF1A2E.toInt(), 0f, 6, 0.9f)
        b.box(-0.18f, 0.58f, -l / 2 - 0.005f, 0.12f, 0.04f, 0.02f)
        b.color(0xFF1A5BFF.toInt(), 0f, 7, 0.9f)
        b.box(0.18f, 0.58f, -l / 2 - 0.005f, 0.12f, 0.04f, 0.02f)
        b.color(0xFF101114.toInt(), 0f, 0, 0.3f)
        b.box(0.3f, 1.7f, l * 0.2f, 0.015f, 0.5f, 0.015f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.5f, 0.3f, l / 2 + 0.03f, 0.05f, 0.14f, 8)
        b.cylinderZ(0.5f, 0.3f, l / 2 + 0.03f, 0.05f, 0.14f, 8)
        autoDoors(b, true)
        archesAndUnder(b, w, l, zs, r, 0.24f)
        detailKit(b, lights = LIGHTS_DRL)
        return finish(b, l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.25f), 0.62f, -l / 2, hw - 0.25f, 0.62f, -l / 2),
            floatArrayOf(-(hw - 0.22f), 0.68f, l / 2, hw - 0.22f, 0.68f, l / 2),
            floatArrayOf(-0.5f, 0.3f, l / 2 + 0.1f, 0.5f, 0.3f, l / 2 + 0.1f))
    }

    /** GT race car: very low and wide, roll cage, number roundels, splitter, diffuser, swan-neck wing. */
    fun raceCar(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.7f; val w = 2.08f; val hw = w / 2; val r = 0.37f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        val zt0 = -l * 0.16f + 0.6f; val zt1 = l * 0.16f - 0.1f
        paint(b, 0.9f)
        shell(b, Shell(l - 0.1f, w, zs, r, sill = 0.24f, belt = 0.68f, zCowl = -l * 0.16f, zDeck = l * 0.16f,
            noseTop = 0.42f, tailTop = 0.74f, noseRound = 0.9f, tailRound = 0.25f, noseMinW = 0.55f, tailMinW = 0.94f,
            tumble = 0.28f, crown = 0.03f, archBulge = 0.07f, flare = 0.06f, lift = 0.03f))
        greenhouse(b, hw - 0.28f, -l * 0.16f, l * 0.16f, 0.68f, hw - 0.45f, zt0 + 0.08f, zt1 - 0.12f, 1.06f,
            yEnd = 0.72f, cSolid = 0.26f, bPillar = false, crown = 0.04f, roofArc = 0.01f, spec = 0.9f, hwBody = hw)
        // roll cage behind the seats
        b.color(0xFFB0B4BA.toInt(), 0f, 0, 0.8f)
        b.box(0f, 0.98f, zt1 - 0.05f, w - 1.0f, 0.03f, 0.03f)
        b.box(-(hw - 0.52f), 0.83f, zt1 - 0.05f, 0.03f, 0.3f, 0.03f)
        b.box(hw - 0.52f, 0.83f, zt1 - 0.05f, 0.03f, 0.3f, 0.03f)
        paint(b, 0.9f)
        // livery: white roundels with a dark number plate, side stripe
        b.color(0xFFF4F4F4.toInt(), 0f, 0, 0.5f)
        b.diskX(hw + 0.006f, 0.42f, l * 0.02f, 0.17f, 18, true)
        b.diskX(-(hw + 0.006f), 0.42f, l * 0.02f, 0.17f, 18, false)
        b.color(0xFF111111.toInt(), 0f, 0, 0.3f)
        b.box(hw + 0.008f, 0.42f, l * 0.02f, 0.004f, 0.12f, 0.06f)
        b.box(-(hw + 0.008f), 0.42f, l * 0.02f, 0.004f, 0.12f, 0.06f)
        b.color(0xFFFFC21A.toInt(), 0f, 0, 0.5f)
        b.box(-(hw + 0.004f), 0.3f, 0f, 0.008f, 0.04f, l * 0.9f)
        b.box(hw + 0.004f, 0.3f, 0f, 0.008f, 0.04f, l * 0.9f)
        // aero: splitter, canards, skirts, diffuser fins
        b.color(0xFF0B0C0E.toInt(), 0f, 0, 0.5f)
        b.box(0f, 0.245f, -l / 2 + 0.02f, w + 0.06f, 0.025f, 0.36f)
        for (sx in floatArrayOf(-1f, 1f)) {
            b.box(sx * (hw - 0.12f), 0.42f, -l / 2 + 0.12f, 0.2f, 0.015f, 0.12f)
            b.box(sx * (hw + 0.025f), 0.27f, 0f, 0.05f, 0.06f, l * 0.5f)
        }
        for (i in -3..3) b.box(i * 0.2f, 0.3f, l / 2 + 0.02f, 0.02f, 0.12f, 0.26f)
        // swan-neck rear wing
        b.box(0f, 1.14f, l / 2 - 0.16f, w - 0.04f, 0.04f, 0.44f)
        b.box(-(hw - 0.03f), 1.06f, l / 2 - 0.16f, 0.03f, 0.26f, 0.52f)
        b.box(hw - 0.03f, 1.06f, l / 2 - 0.16f, 0.03f, 0.26f, 0.52f)
        b.box(-0.4f, 0.94f, l / 2 - 0.24f, 0.05f, 0.38f, 0.1f)
        b.box(0.4f, 0.94f, l / 2 - 0.24f, 0.05f, 0.38f, 0.1f)
        // lights
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.32f), 0.52f, -l / 2 + 0.22f, 0.42f, 0.06f, 0.14f)
        b.box(hw - 0.32f, 0.52f, -l / 2 + 0.22f, 0.42f, 0.06f, 0.14f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(0f, 0.6f, l / 2 - 0.07f, w - 0.3f, 0.05f, 0.06f)
        b.box(-(hw - 0.2f), 0.58f, l / 2 - 0.06f, 0.28f, 0.1f, 0.06f)
        b.box(hw - 0.2f, 0.58f, l / 2 - 0.06f, 0.28f, 0.1f, 0.06f)
        blinkers(b, hw, 0.42f, -l / 2 + 0.08f, 0.5f, l / 2 - 0.04f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.15f, 0.34f, l / 2 + 0.03f, 0.065f, 0.12f, 10)
        b.cylinderZ(0.15f, 0.34f, l / 2 + 0.03f, 0.065f, 0.12f, 10)
        mirrors(b, hw - 0.15f, 0.8f, -l * 0.13f)
        autoDoors(b, false)
        archesAndUnder(b, w, l, zs, r, 0.2f)
        detailKit(b, plates = false)
        return finish(b, l, w, hw - 0.08f, zs, r,
            floatArrayOf(-(hw - 0.32f), 0.52f, -l / 2 + 0.15f, hw - 0.32f, 0.52f, -l / 2 + 0.15f),
            floatArrayOf(-(hw - 0.2f), 0.58f, l / 2, hw - 0.2f, 0.58f, l / 2),
            floatArrayOf(-0.15f, 0.34f, l / 2 + 0.1f, 0.15f, 0.34f, l / 2 + 0.1f))
    }

    // --------------------------------------------------------------------------------------
    // v2 additions: rally hatchback, electric GT, taxi, drift coupe
    // --------------------------------------------------------------------------------------
    /** Rally hot hatch: short nose, tall glasshouse with a steep hatch, roof scoop, spot-light pod, mud flaps. */
    /** slanted window pillar from (xb, zb) at the belt line y0 up to (xt, zt) at the roof y1 */
    internal fun pillar(b: MeshBuilder, xb: Float, zb: Float, xt: Float, zt: Float, y0: Float, y1: Float, tx: Float = 0.05f, tz: Float = 0.09f) {
        b.taper(xb - tx / 2, xb + tx / 2, zb - tz / 2, zb + tz / 2, y0, xt - tx / 2, xt + tx / 2, zt - tz / 2, zt + tz / 2, y1, bottom = false)
    }

    fun hotHatch(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.1f; val w = 1.84f; val hw = w / 2; val r = 0.34f
        val zs = floatArrayOf(-l * 0.33f, l * 0.32f)
        val zb0 = -l * 0.2f; val zb1 = l / 2 - 0.05f
        paint(b, 0.75f)
        shell(b, Shell(l - 0.1f, w, zs, r, sill = 0.27f, belt = 0.82f, zCowl = zb0, zDeck = zb1 - 0.02f,
            noseTop = 0.67f, tailTop = 0.82f, noseRound = 0.4f, tailRound = 0.18f, noseMinW = 0.82f, tailMinW = 0.93f,
            tumble = 0.08f, flare = 0.05f))
        val zt0 = zb0 + 0.72f; val zt1 = zb1 - 0.17f
        greenhouse(b, hw - 0.08f, zb0, zb1 - 0.04f, 0.82f, hw - 0.2f, zt0, zt1 - 0.4f, 1.42f,
            yEnd = 0.98f, cSolid = 0.5f, crown = 0.05f, roofArc = 0.01f, roofDrop = 0.05f, tailPinch = 0.06f, spec = 0.75f, hwBody = hw)
        // rally kit: roof scoop, roof spoiler, hood vents, mud flaps, side livery
        b.color(0xFF15171B.toInt(), 0f, 0, 0.45f)
        b.box(0f, 1.49f, zt0 + 0.25f, 0.36f, 0.09f, 0.42f)
        b.box(0f, 1.43f, zt1 - 0.36f, w - 0.36f, 0.035f, 0.3f)
        for (sx in floatArrayOf(-0.3f, 0.3f)) b.box(sx, 0.806f, -l * 0.33f, 0.3f, 0.012f, 0.34f)
        b.color(0xFF0E0F12.toInt(), 0f, 0, 0.1f)
        for (z in zs) for (sx in floatArrayOf(-1f, 1f)) b.box(sx * (hw - 0.14f), 0.2f, z + r + 0.18f, 0.26f, 0.28f, 0.02f)
        b.color(0xFFF4F4F4.toInt(), 0f, 0, 0.5f)
        b.box(-(hw + 0.004f), 0.56f, 0.1f, 0.008f, 0.07f, l * 0.84f)
        b.box(hw + 0.004f, 0.56f, 0.1f, 0.008f, 0.07f, l * 0.84f)
        b.box(-0.18f, 0.807f, -l * 0.33f, 0.12f, 0.006f, l * 0.3f)
        b.box(0.18f, 0.807f, -l * 0.33f, 0.12f, 0.006f, l * 0.3f)
        // front: bumper, grille, headlights, four-spot light pod
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.36f, -l / 2 + 0.01f, w - 0.06f, 0.18f, 0.1f)
        b.box(0f, 0.38f, l / 2 - 0.01f, w - 0.06f, 0.18f, 0.1f)
        b.color(0xFF060606.toInt(), 0f, 0, 0.2f)
        b.box(0f, 0.6f, -l / 2 + 0.03f, w * 0.42f, 0.12f, 0.05f)
        b.box(0f, 0.53f, -l / 2 - 0.03f, 1.5f, 0.04f, 0.04f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.26f), 0.66f, -l / 2 + 0.06f, 0.36f, 0.1f, 0.08f)
        b.box(hw - 0.26f, 0.66f, -l / 2 + 0.06f, 0.36f, 0.1f, 0.08f)
        for (sx in floatArrayOf(-0.58f, -0.2f, 0.2f, 0.58f)) b.cylinderZ(sx, 0.53f, -l / 2 - 0.08f, 0.085f, 0.07f, 10)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.17f), 0.78f, l / 2 - 0.04f, 0.28f, 0.16f, 0.06f)
        b.box(hw - 0.17f, 0.78f, l / 2 - 0.04f, 0.28f, 0.16f, 0.06f)
        blinkers(b, hw, 0.55f, -l / 2 + 0.02f, 0.6f, l / 2 - 0.02f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.5f, 0.3f, l / 2 + 0.03f, 0.065f, 0.14f, 10)
        mirrors(b, hw, 0.9f, -l * 0.17f)
        autoDoors(b, false)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        detailKit(b, fin = true, brake3 = true, lights = LIGHTS_MODERN)
        return finish(b, l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.26f), 0.66f, -l / 2, hw - 0.26f, 0.66f, -l / 2),
            floatArrayOf(-(hw - 0.17f), 0.78f, l / 2, hw - 0.17f, 0.78f, l / 2),
            floatArrayOf(-0.5f, 0.3f, l / 2 + 0.1f))
    }

    /** Electric GT: smooth fastback with a panoramic glass roof, light bars front and rear, no grille or exhaust. */
    fun electricGT(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.85f; val w = 1.98f; val hw = w / 2; val r = 0.37f
        val zs = floatArrayOf(-l * 0.3f, l * 0.31f)
        val zb0 = -l * 0.16f; val zb1 = l * 0.34f
        paint(b, 0.85f)
        shell(b, Shell(l - 0.1f, w, zs, r, sill = 0.27f, belt = 0.76f, zCowl = zb0, zDeck = zb1, noseTop = 0.6f, tailTop = 0.79f,
            noseRound = 0.6f, noseMinW = 0.74f, tumble = 0.1f))
        val zt0 = zb0 + 0.75f; val zt1 = 0.75f
        // long fastback glasshouse; the roof itself is glass (panoramic)
        // long fastback with a black panoramic roof (floating-roof look)
        greenhouse(b, hw - 0.09f, zb0, zb1, 0.76f, hw - 0.3f, zt0, zt1 - 0.15f, 1.3f,
            yEnd = 0.8f, cSolid = 0.34f, blackRoof = true, crown = 0.05f, roofArc = 0.015f, roofDrop = 0.03f, spec = 0.85f, hwBody = hw)
        // closed nose with a lower intake, light bar across the front, full-width tail bar
        b.color(0xFF0B0C0E.toInt(), 0f, 0, 0.4f)
        b.box(0f, 0.38f, -l / 2 + 0.01f, w * 0.55f, 0.1f, 0.06f)
        b.box(0f, 0.3f, l / 2 - 0.02f, w - 0.3f, 0.12f, 0.12f)
        for (i in -3..3) b.box(i * 0.2f, 0.27f, l / 2 + 0.02f, 0.02f, 0.08f, 0.16f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(0f, 0.72f, -l / 2 + 0.33f, w - 0.36f, 0.022f, 0.04f)
        b.box(-(hw - 0.25f), 0.67f, -l / 2 + 0.2f, 0.34f, 0.05f, 0.12f)
        b.box(hw - 0.25f, 0.67f, -l / 2 + 0.2f, 0.34f, 0.05f, 0.12f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(0f, 0.73f, l / 2 - 0.1f, w - 0.22f, 0.035f, 0.06f)
        b.box(-(hw - 0.2f), 0.7f, l / 2 - 0.08f, 0.3f, 0.07f, 0.06f)
        b.box(hw - 0.2f, 0.7f, l / 2 - 0.08f, 0.3f, 0.07f, 0.06f)
        // glowing cyan accent along the sills + charge port flap
        b.color(0xFF19D3FF.toInt(), 0f, 5, 0.5f)
        b.box(-(hw + 0.004f), 0.31f, 0f, 0.008f, 0.02f, l * 0.5f)
        b.box(hw + 0.004f, 0.31f, 0f, 0.008f, 0.02f, l * 0.5f)
        b.color(0xFF1A1C21.toInt(), 0f, 0, 0.4f)
        b.box(-(hw + 0.003f), 0.68f, l * 0.36f, 0.006f, 0.09f, 0.13f)
        blinkers(b, hw, 0.62f, -l / 2 + 0.14f, 0.66f, l / 2 - 0.08f)
        mirrors(b, hw, 0.88f, -l * 0.13f)
        autoDoors(b, true)
        archesAndUnder(b, w, l, zs, r, 0.21f)
        detailKit(b, fin = true, brake3 = true, lights = LIGHTS_MODERN)
        return finish(b, l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.25f), 0.67f, -l / 2 + 0.1f, hw - 0.25f, 0.67f, -l / 2 + 0.1f),
            floatArrayOf(-(hw - 0.2f), 0.7f, l / 2, hw - 0.2f, 0.7f, l / 2),
            floatArrayOf())
    }

    /** City taxi (player car): sedan with a lit roof sign and checker stripes; body takes the chosen paint. */
    fun taxiCar(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.7f; val w = 1.86f; val hw = w / 2; val r = 0.33f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        sedanBody(b, l, w, r)
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 1.46f, 0.05f, 0.72f, 0.03f, 0.3f)
        b.color(0xFFFFF3C0.toInt(), 0f, 5, 0.3f)
        b.box(0f, 1.56f, 0.05f, 0.62f, 0.17f, 0.26f)
        b.color(0xFF101010.toInt(), 0f, 0, 0.3f)
        b.box(0f, 1.56f, 0.05f, 0.4f, 0.07f, 0.27f)
        // checker band on both flanks (two staggered rows)
        for (i in 0 until 18) {
            val z = -1.02f + i * 0.12f
            for (row in 0..1) {
                b.color(if ((i + row) % 2 == 0) 0xFF111111.toInt() else 0xFFF2F2F2.toInt(), 0f, 0, 0.4f)
                val y = 0.6f + row * 0.06f
                b.box(-(hw + 0.004f), y, z, 0.008f, 0.06f, 0.12f)
                b.box(hw + 0.004f, y, z, 0.008f, 0.06f, 0.12f)
            }
        }
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(0.5f, 0.3f, l / 2 + 0.03f, 0.045f, 0.12f, 8)
        autoDoors(b, true)
        archesAndUnder(b, w, l, zs, r, 0.23f)
        detailKit(b, plateColor = PLATE_TAXI)
        return finish(b, l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.25f), 0.62f, -l / 2, hw - 0.25f, 0.62f, -l / 2),
            floatArrayOf(-(hw - 0.22f), 0.68f, l / 2, hw - 0.22f, 0.68f, l / 2),
            floatArrayOf(0.5f, 0.3f, l / 2 + 0.1f))
    }

    /** Drift coupe: low wedge, wide fender flares, carbon hood, big wing, quad round tail lights, single rotary tip. */
    fun driftCoupe(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.45f; val w = 1.88f; val hw = w / 2; val r = 0.34f
        val zs = floatArrayOf(-l * 0.32f, l * 0.31f)
        val zb0 = -l * 0.12f; val zb1 = l * 0.26f
        val bw = w - 0.1f; val bh = bw / 2
        paint(b, 0.8f)
        shell(b, Shell(l - 0.1f, bw, zs, r, sill = 0.26f, belt = 0.72f, zCowl = zb0, zDeck = zb1,
            noseTop = 0.56f, tailTop = 0.76f, noseRound = 0.55f, tailRound = 0.3f, noseMinW = 0.78f, tailMinW = 0.9f,
            tumble = 0.1f, archBulge = 0.03f, flare = 0.07f))
        val zt0 = zb0 + 0.62f; val zt1 = zb1 - 0.4f
        greenhouse(b, bh - 0.1f, zb0, zb1, 0.72f, bh - 0.28f, zt0, zt1 - 0.06f, 1.13f,
            yEnd = 0.75f, cSolid = 0.3f, bPillar = false, crown = 0.035f, roofArc = 0.01f, spec = 0.8f, hwBody = bh)
        // wide fender flares over all four wheels
        for (z in zs) {
            b.box(-(hw - 0.03f), 0.5f, z, 0.16f, 0.2f, r * 2.7f)
            b.box(hw - 0.03f, 0.5f, z, 0.16f, 0.2f, r * 2.7f)
        }
        // carbon hood + vent, front lip with canards, red tow hook, side skirts
        b.color(0xFF1E2024.toInt(), 0f, 0, 0.85f)
        b.box(0f, 0.723f, (-l / 2 + 0.25f + zb0) / 2, bw - 0.24f, 0.006f, zb0 + l / 2 - 0.3f)
        b.color(0xFF0B0C0E.toInt(), 0f, 0, 0.4f)
        b.box(0f, 0.728f, -l * 0.25f, 0.6f, 0.008f, 0.26f)
        b.box(0f, 0.25f, -l / 2 + 0.03f, w, 0.03f, 0.3f)
        for (sx in floatArrayOf(-1f, 1f)) {
            b.box(sx * (hw - 0.1f), 0.4f, -l / 2 + 0.1f, 0.18f, 0.015f, 0.12f)
            b.box(sx * (hw - 0.04f), 0.27f, 0f, 0.07f, 0.05f, l * 0.48f)
        }
        b.color(0xFFE01020.toInt(), 0f, 0, 0.5f)
        b.box(0.45f, 0.33f, -l / 2 - 0.04f, 0.05f, 0.05f, 0.12f)
        // big rear wing
        b.color(0xFF16171B.toInt(), 0f, 0, 0.6f)
        b.box(0f, 1.06f, l / 2 - 0.18f, w - 0.1f, 0.04f, 0.36f)
        b.box(-(hw - 0.07f), 1.0f, l / 2 - 0.18f, 0.02f, 0.2f, 0.42f)
        b.box(hw - 0.07f, 1.0f, l / 2 - 0.18f, 0.02f, 0.2f, 0.42f)
        b.box(-0.45f, 0.9f, l / 2 - 0.2f, 0.04f, 0.3f, 0.1f)
        b.box(0.45f, 0.9f, l / 2 - 0.2f, 0.04f, 0.3f, 0.1f)
        // lights: bumper headlights, quad round tail lights on a black panel
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.36f, l / 2 - 0.01f, bw, 0.16f, 0.1f)
        b.box(0f, 0.66f, l / 2 - 0.07f, bw - 0.2f, 0.15f, 0.04f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.28f), 0.5f, -l / 2 + 0.06f, 0.34f, 0.07f, 0.06f)
        b.box(hw - 0.28f, 0.5f, -l / 2 + 0.06f, 0.34f, 0.07f, 0.06f)
        b.color(TAIL, 0f, 2, 0.8f)
        for (sx in floatArrayOf(-0.72f, -0.52f, 0.52f, 0.72f)) b.diskZ(sx, 0.66f, l / 2 - 0.045f, 0.075f, 12, true)
        blinkers(b, bh, 0.5f, -l / 2 + 0.06f, 0.58f, l / 2 - 0.04f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(0.42f, 0.3f, l / 2 + 0.03f, 0.08f, 0.16f, 12)
        mirrors(b, bh, 0.85f, -l * 0.1f)
        autoDoors(b, false)
        archesAndUnder(b, w + 0.12f, l, zs, r, 0.2f)
        detailKit(b, fin = true, lights = LIGHTS_DRL)
        return finish(b, l, w, hw - 0.06f, zs, r,
            floatArrayOf(-(hw - 0.28f), 0.5f, -l / 2, hw - 0.28f, 0.5f, -l / 2),
            floatArrayOf(-0.62f, 0.66f, l / 2, 0.62f, 0.66f, l / 2),
            floatArrayOf(0.42f, 0.3f, l / 2 + 0.12f))
    }

    // --------------------------------------------------------------------------------------
    // Traffic vehicles
    // --------------------------------------------------------------------------------------
    private fun sedanBody(b: MeshBuilder, l: Float, w: Float, r: Float = 0.34f, detail: Float = 1f) {
        val hw = w / 2
        paint(b, 0.55f)
        shell(b, Shell(l - 0.1f, w, floatArrayOf(-l * 0.31f, l * 0.3f), r, sill = 0.28f, belt = 0.81f, zCowl = -l * 0.2f, zDeck = l * 0.26f,
            noseTop = 0.69f, tailTop = 0.8f, noseRound = 0.45f, tailRound = 0.35f, noseMinW = 0.82f, tailMinW = 0.88f,
            tumble = 0.09f, detail = detail))
        greenhouse(b, hw - 0.08f, -l * 0.2f, l * 0.26f, 0.81f, hw - 0.2f, -l * 0.2f + 0.66f, l * 0.26f - 0.56f, 1.43f,
            yEnd = 0.83f, cSolid = 0.22f, crown = 0.05f, roofArc = 0.012f, spec = 0.55f, hwBody = hw, detail = detail)
        b.color(DARK, 0f, 0, 0.2f)
        b.box(0f, 0.36f, -l / 2 + 0.0f, w - 0.04f, 0.16f, 0.1f)
        b.box(0f, 0.38f, l / 2 - 0.0f, w - 0.04f, 0.16f, 0.1f)
        b.color(0xFF0A0A0A.toInt(), 0f, 0, 0.3f)
        b.box(0f, 0.58f, -l / 2 + 0.02f, w * 0.45f, 0.14f, 0.05f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.25f), 0.62f, -l / 2 + 0.04f, 0.36f, 0.12f, 0.06f)
        b.box(hw - 0.25f, 0.62f, -l / 2 + 0.04f, 0.36f, 0.12f, 0.06f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.22f), 0.68f, l / 2 - 0.04f, 0.38f, 0.12f, 0.06f)
        b.box(hw - 0.22f, 0.68f, l / 2 - 0.04f, 0.38f, 0.12f, 0.06f)
        blinkers(b, hw, 0.5f, -l / 2 + 0.0f, 0.55f, l / 2 + 0.0f)
        mirrors(b, hw, 0.92f, -l * 0.17f)
    }

    fun sedan(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.5f; val w = 1.85f; val r = 0.32f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        sedanBody(b, l, w, r, detail = 0.5f)
        autoDoors(b, true)
        archesAndUnder(b, w, l, zs, r, 0.24f)
        detailKit(b)
        return finish(b, l, w, w / 2 - 0.1f, zs, r,
            floatArrayOf(-(w / 2 - 0.25f), 0.62f, -l / 2, w / 2 - 0.25f, 0.62f, -l / 2),
            floatArrayOf(-(w / 2 - 0.22f), 0.68f, l / 2, w / 2 - 0.22f, 0.68f, l / 2), floatArrayOf())
    }

    fun taxi(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.6f; val w = 1.85f; val r = 0.32f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        sedanBody(b, l, w, r, detail = 0.5f)
        b.color(0xFFFFF3C0.toInt(), 0f, 5, 0.3f)
        b.box(0f, 1.53f, 0.05f, 0.62f, 0.16f, 0.26f)
        b.color(0xFF111111.toInt(), 0f, 0, 0.2f)
        for (i in 0 until 6) {
            val z = -0.9f + i * 0.36f
            b.box(-(w / 2 + 0.004f), 0.62f, z, 0.008f, 0.08f, 0.16f)
            b.box(w / 2 + 0.004f, 0.62f, z, 0.008f, 0.08f, 0.16f)
        }
        archesAndUnder(b, w, l, zs, r, 0.24f)
        detailKit(b, plateColor = PLATE_TAXI)
        return finish(b, l, w, w / 2 - 0.1f, zs, r,
            floatArrayOf(-(w / 2 - 0.25f), 0.62f, -l / 2, w / 2 - 0.25f, 0.62f, -l / 2),
            floatArrayOf(-(w / 2 - 0.22f), 0.68f, l / 2, w / 2 - 0.22f, 0.68f, l / 2), floatArrayOf())
    }

    fun van(): VehicleModel {
        val b = MeshBuilder()
        val l = 5.2f; val w = 2.0f; val hw = w / 2; val r = 0.36f
        val zs = floatArrayOf(-l * 0.31f, l * 0.32f)
        paint(b, 0.45f)
        b.box(0f, 0.62f, 0f, w, 0.6f, l - 0.06f)
        b.box(0f, 1.56f, (-l / 2 + 1.2f + l / 2 - 0.03f) / 2, w, 1.28f, l - 1.23f)
        b.taper(-hw, hw, -l / 2 + 0.03f, -l / 2 + 1.25f, 0.92f, -hw + 0.04f, hw - 0.04f, -l / 2 + 0.3f, -l / 2 + 1.25f, 1.06f, bottom = false)
        b.glass()
        b.taper(-hw + 0.06f, hw - 0.06f, -l / 2 + 0.3f, -l / 2 + 1.24f, 1.06f, -hw + 0.08f, hw - 0.08f, -l / 2 + 1.12f, -l / 2 + 1.24f, 2.12f, bottom = false)
        interior(b, hw - 0.06f, -l / 2 + 0.3f, -l / 2 + 1.24f, 1.06f, -l / 2 + 1.12f, -l / 2 + 1.24f, 2.12f, hw)
        b.box(-(hw + 0.005f), 1.62f, -l / 2 + 1.75f, 0.01f, 0.56f, 0.95f)
        b.box(hw + 0.005f, 1.62f, -l / 2 + 1.75f, 0.01f, 0.56f, 0.95f)
        b.box(0f, 1.7f, l / 2 + 0.0f, w - 0.5f, 0.52f, 0.02f)
        paint(b, 0.45f)
        b.box(0f, 2.18f, -l / 2 + 1.0f, w - 0.06f, 0.08f, 0.5f)
        b.color(0xFF1C1E22.toInt(), 0f, 0, 0.1f)
        b.box(0f, 0.42f, -l / 2 + 0.0f, w + 0.0f, 0.22f, 0.1f)
        b.box(0f, 0.42f, l / 2 - 0.0f, w + 0.0f, 0.22f, 0.1f)
        b.box(0f, 1.2f, l / 2 + 0.003f, 0.012f, 1.5f, 0.006f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.22f), 0.8f, -l / 2 + 0.03f, 0.34f, 0.16f, 0.06f)
        b.box(hw - 0.22f, 0.8f, -l / 2 + 0.03f, 0.34f, 0.16f, 0.06f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.08f), 0.95f, l / 2 - 0.01f, 0.12f, 0.4f, 0.06f)
        b.box(hw - 0.08f, 0.95f, l / 2 - 0.01f, 0.12f, 0.4f, 0.06f)
        blinkers(b, hw, 0.62f, -l / 2 + 0.0f, 0.68f, l / 2 + 0.02f)
        mirrors(b, hw, 1.3f, -l / 2 + 1.3f)
        archesAndUnder(b, w, l, zs, r, 0.28f, decals = true)
        return VehicleModel(b.build(), l, w, hw - 0.12f, zs, r,
            floatArrayOf(-(hw - 0.22f), 0.8f, -l / 2, hw - 0.22f, 0.8f, -l / 2),
            floatArrayOf(-(hw - 0.08f), 0.95f, l / 2, hw - 0.08f, 0.95f, l / 2), floatArrayOf())
    }

    fun truck(): VehicleModel {
        val b = MeshBuilder()
        val l = 9.6f; val w = 2.5f; val hw = w / 2; val r = 0.5f
        val zs = floatArrayOf(-l / 2 + 1.25f, l / 2 - 2.8f, l / 2 - 1.6f)
        b.color(0xFF202226.toInt(), 0f, 0, 0.2f)
        b.box(0f, 0.78f, 0.2f, 1.3f, 0.32f, l - 0.6f)
        // cab
        paint(b, 0.55f)
        b.box(0f, 1.88f, -l / 2 + 1.2f, w, 2.2f, 2.3f)
        b.taper(-hw + 0.05f, hw - 0.05f, -l / 2 + 0.4f, -l / 2 + 2.3f, 2.98f, -hw + 0.15f, hw - 0.15f, -l / 2 + 1.4f, -l / 2 + 2.3f, 3.5f, bottom = false)
        b.color(GLASS, 0f, 0, 0.9f)
        b.box(0f, 2.36f, -l / 2 + 0.045f, w - 0.3f, 0.86f, 0.02f)
        b.box(-(hw + 0.005f), 2.4f, -l / 2 + 0.9f, 0.01f, 0.7f, 1.0f)
        b.box(hw + 0.005f, 2.4f, -l / 2 + 0.9f, 0.01f, 0.7f, 1.0f)
        b.color(0xFF0E0F11.toInt(), 0f, 0, 0.4f)
        b.box(0f, 1.36f, -l / 2 + 0.04f, 1.5f, 0.78f, 0.02f)
        b.color(CHROME, 0f, 0, 1f)
        for (i in 0 until 5) b.box(0f, 1.06f + i * 0.15f, -l / 2 + 0.03f, 1.5f, 0.03f, 0.02f)
        b.color(0xFF2A2C30.toInt(), 0f, 0, 0.3f)
        b.box(0f, 0.72f, -l / 2 + 0.05f, w, 0.3f, 0.14f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.3f), 0.98f, -l / 2 + 0.03f, 0.4f, 0.18f, 0.06f)
        b.box(hw - 0.3f, 0.98f, -l / 2 + 0.03f, 0.4f, 0.18f, 0.06f)
        b.color(0xFFFFB020.toInt(), 0f, 5, 0.4f)
        for (sx in floatArrayOf(-0.5f, -0.25f, 0f, 0.25f, 0.5f)) b.box(sx, 3.0f, -l / 2 + 0.45f, 0.1f, 0.06f, 0.06f)
        // cargo box
        b.color(0xFFE4E7EC.toInt(), 0f, 0, 0.3f)
        val cz0 = -l / 2 + 2.5f
        b.box(0f, 2.22f, (cz0 + l / 2) / 2, w, 2.6f, l / 2 - cz0)
        paint(b, 0.4f)
        b.box(0f, 1.3f, (cz0 + l / 2) / 2, w + 0.02f, 0.3f, l / 2 - cz0 - 0.1f)
        b.color(0xFF8E949C.toInt(), 0f, 0, 0.4f)
        for (i in 0 until 8) {
            val z = cz0 + 0.4f + i * ((l / 2 - cz0 - 0.8f) / 7f)
            b.box(-(hw + 0.006f), 2.22f, z, 0.012f, 2.5f, 0.06f)
            b.box(hw + 0.006f, 2.22f, z, 0.012f, 2.5f, 0.06f)
        }
        b.box(0f, 2.22f, l / 2 + 0.006f, 0.04f, 2.5f, 0.012f)
        b.color(0xFFFF8C1A.toInt(), 0f, 5, 0.3f)
        for (i in 0 until 5) {
            val z = cz0 + 0.5f + i * 1.5f
            b.box(-(hw + 0.01f), 0.98f, z, 0.02f, 0.06f, 0.1f)
            b.box(hw + 0.01f, 0.98f, z, 0.02f, 0.06f, 0.1f)
        }
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.3f), 0.95f, l / 2 + 0.02f, 0.4f, 0.14f, 0.05f)
        b.box(hw - 0.3f, 0.95f, l / 2 + 0.02f, 0.4f, 0.14f, 0.05f)
        b.color(0xFF2A2C30.toInt(), 0f, 0, 0.3f)
        b.box(0f, 0.6f, l / 2 - 0.05f, w - 0.2f, 0.12f, 0.12f)
        blinkers(b, hw, 0.98f, -l / 2 + 0.02f, 0.95f, l / 2 + 0.02f)
        mirrors(b, hw + 0.05f, 2.3f, -l / 2 + 0.4f)
        archesAndUnder(b, w, l, floatArrayOf(), r, 0.55f, decals = true)
        return VehicleModel(b.build(), l, w, hw - 0.2f, zs, r,
            floatArrayOf(-(hw - 0.3f), 0.98f, -l / 2, hw - 0.3f, 0.98f, -l / 2),
            floatArrayOf(-(hw - 0.3f), 0.95f, l / 2, hw - 0.3f, 0.95f, l / 2), floatArrayOf())
    }

    fun bus(): VehicleModel {
        val b = MeshBuilder()
        val l = 11.6f; val w = 2.55f; val hw = w / 2; val r = 0.5f
        val zs = floatArrayOf(-l / 2 + 2.5f, l / 2 - 2.9f)
        paint(b, 0.5f)
        b.box(0f, 1.78f, 0f, w, 2.86f, l)
        b.box(0f, 3.28f, 0.6f, 1.6f, 0.2f, 2.6f)
        b.color(0xFFF0F0F0.toInt(), 0f, 0, 0.4f)
        b.box(0f, 1.05f, 0f, w + 0.012f, 0.18f, l - 0.2f)
        // lit passenger windows
        b.color(0xFF3A3424.toInt(), 0f, 1, 0.9f)
        b.box(-(hw + 0.006f), 2.3f, 0.7f, 0.012f, 0.95f, l - 2.8f)
        b.box(hw + 0.006f, 2.3f, 0.7f, 0.012f, 0.95f, l - 2.8f)
        b.color(GLASS, 0f, 0, 0.9f)
        b.box(0f, 2.15f, -l / 2 - 0.006f, w - 0.2f, 1.7f, 0.012f)
        b.box(0f, 2.3f, l / 2 + 0.006f, w - 0.5f, 0.8f, 0.012f)
        b.box(hw + 0.008f, 1.7f, -l / 2 + 1.2f, 0.012f, 2.2f, 1.1f)
        b.color(0xFFFFB800.toInt(), 0f, 5, 0.2f)
        b.box(0f, 3.04f, -l / 2 - 0.01f, w - 0.6f, 0.24f, 0.012f)
        b.color(0xFF1C1E22.toInt(), 0f, 0, 0.2f)
        b.box(0f, 0.5f, -l / 2 - 0.02f, w, 0.32f, 0.1f)
        b.box(0f, 0.5f, l / 2 + 0.02f, w, 0.32f, 0.1f)
        b.color(HEAD, 0f, 1, 1f)
        b.box(-(hw - 0.3f), 0.85f, -l / 2 - 0.02f, 0.42f, 0.18f, 0.05f)
        b.box(hw - 0.3f, 0.85f, -l / 2 - 0.02f, 0.42f, 0.18f, 0.05f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(-(hw - 0.15f), 1.0f, l / 2 + 0.02f, 0.2f, 0.5f, 0.05f)
        b.box(hw - 0.15f, 1.0f, l / 2 + 0.02f, 0.2f, 0.5f, 0.05f)
        blinkers(b, hw, 0.62f, -l / 2 - 0.02f, 1.35f, l / 2 + 0.02f)
        mirrors(b, hw + 0.1f, 2.4f, -l / 2 + 0.2f)
        archesAndUnder(b, w, l, zs, r, 0.32f, decals = true)
        return VehicleModel(b.build(), l, w, hw - 0.22f, zs, r,
            floatArrayOf(-(hw - 0.3f), 0.85f, -l / 2, hw - 0.3f, 0.85f, -l / 2),
            floatArrayOf(-(hw - 0.15f), 1.0f, l / 2, hw - 0.15f, 1.0f, l / 2), floatArrayOf())
    }

    // --------------------------------------------------------------------------------------
    // Wheel (radius 1, width 0.7, detailed rim on +X side)
    // --------------------------------------------------------------------------------------
    /**
     * Wheel with rim [style]: 0 sport 10-spoke, 1 turbine (16 thin curved spokes), 2 deep-dish
     * classic (wide polished lip, 5 broad spokes). Rim face parts carry paint mask 1, so the
     * instance tint sets the rim colour (white = original metal colours).
     */
    fun wheel(style: Int = 0): Mesh {
        val b = MeshBuilder()
        b.color(0xFF18181A.toInt(), 0f, 0, 0.05f)
        b.cylinderX(0f, 0f, 0f, 0.96f, 0.7f, 26, capNeg = true, capPos = false)
        // tread: two rows of staggered blocks with a centre groove, plus shoulder blocks
        b.color(0xFF1C1C1F.toInt(), 0f, 0, 0.04f)
        val blocks = 26
        val step = (Math.PI * 2 / blocks).toFloat()
        for (i in 0 until blocks) {
            val a0 = i * step + step * 0.08f
            val a1 = (i + 1) * step - step * 0.08f
            val off = if (i % 2 == 0) 0f else step * 0.25f
            treadBlock(b, a0 + off, a1 + off - step * 0.2f, -0.33f, -0.04f, 0.96f, 1.0f)
            treadBlock(b, a0 - off + step * 0.2f, a1 - off, 0.04f, 0.33f, 0.96f, 1.0f)
        }
        // sidewall + rim lip
        b.color(0xFF232327.toInt(), 0f, 0, 0.08f)
        b.ringX(0.35f, 0f, 0f, 0.7f, 0.97f, 26, true)
        b.color(0xFF34353A.toInt(), 0f, 0, 0.1f)
        b.ringX(0.351f, 0f, 0f, 0.86f, 0.88f, 26, true)
        b.color(CHROME, 0f, 0, 1f)
        b.ringX(0.352f, 0f, 0f, 0.62f, 0.7f, 26, true)
        // brake disc (ventilated look: dark hat + drilled ring) visible between the spokes
        b.color(0xFF2A2C31.toInt(), 0f, 0, 0.2f)
        b.diskX(0.12f, 0f, 0f, 0.62f, 22, true)
        b.color(0xFF9A9EA6.toInt(), 0f, 0, 0.7f)
        b.ringX(0.14f, 0f, 0f, 0.26f, 0.56f, 22, true)
        b.color(0xFF3A3C42.toInt(), 0f, 0, 0.3f)
        for (i in 0 until 10) {
            val a = i * 0.6283f
            b.box(0.142f, cos(a) * 0.42f, sin(a) * 0.42f, 0.004f, 0.04f, 0.04f)
        }
        b.color(0xFF5B5F68.toInt(), 0f, 0, 0.5f)
        b.diskX(0.15f, 0f, 0f, 0.24f, 14, true)
        // rim barrel
        b.color(0xFF25282E.toInt(), 0f, 0, 0.3f)
        b.ringX(0.29f, 0f, 0f, 0.6f, 0.63f, 26, true)
        when (style) {
            1 -> {
                // turbine: 16 thin spokes with a twist, small hub
                b.color(0xFF7E838C.toInt(), 1f, 0, 0.6f)
                b.ringX(0.3f, 0f, 0f, 0.16f, 0.24f, 18, true)
                b.color(0xFFD0D5DD.toInt(), 1f, 0, 1f)
                for (i in 0 until 16) {
                    val a = i * (Math.PI.toFloat() / 8f)
                    b.spokeX(0.34f, 0f, 0f, a, 0.14f, 0.36f, 0.03f, 0.028f)
                    b.spokeX(0.341f, 0f, 0f, a + 0.09f, 0.34f, 0.62f, 0.028f, 0.022f)
                }
                b.ringX(0.342f, 0f, 0f, 0.33f, 0.37f, 24, true)
                b.diskX(0.345f, 0f, 0f, 0.12f, 12, true)
            }
            2 -> {
                // deep dish: polished wide lip, recessed 5 broad spokes, riveted lip ring
                b.color(CHROME, 0f, 0, 1f)
                b.ringX(0.355f, 0f, 0f, 0.5f, 0.64f, 26, true)
                b.color(0xFF3A3D44.toInt(), 0f, 0, 0.6f)
                for (i in 0 until 16) {
                    val a = i * (Math.PI.toFloat() / 8f)
                    b.box(0.358f, cos(a) * 0.57f, sin(a) * 0.57f, 0.008f, 0.022f, 0.022f)
                }
                b.color(0xFFC9CED6.toInt(), 1f, 0, 0.9f)
                for (i in 0 until 5) {
                    val a = (i * 72f) * (Math.PI / 180f).toFloat()
                    b.spokeX(0.25f, 0f, 0f, a, 0.12f, 0.5f, 0.13f, 0.16f)
                }
                b.ringX(0.252f, 0f, 0f, 0.46f, 0.5f, 22, true)
                b.diskX(0.255f, 0f, 0f, 0.15f, 12, true)
            }
            else -> {
                // sport: ten-spoke face (5 split spokes), centre cap
                b.color(0xFF7E838C.toInt(), 1f, 0, 0.6f)
                b.ringX(0.3f, 0f, 0f, 0.18f, 0.3f, 18, true)
                b.color(0xFFD9DEE6.toInt(), 1f, 0, 1f)
                for (i in 0 until 5) {
                    val a = (i * 72f) * (Math.PI / 180f).toFloat()
                    b.spokeX(0.34f, 0f, 0f, a - 0.11f, 0.12f, 0.63f, 0.06f, 0.035f)
                    b.spokeX(0.34f, 0f, 0f, a + 0.11f, 0.12f, 0.63f, 0.06f, 0.035f)
                }
                b.color(0xFF9EA3AB.toInt(), 0f, 0, 0.9f)
                for (i in 0 until 5) {
                    val a = (i * 72f + 36f) * (Math.PI / 180f).toFloat()
                    b.box(0.345f, cos(a) * 0.15f, sin(a) * 0.15f, 0.01f, 0.035f, 0.035f)
                }
                b.color(0xFFD9DEE6.toInt(), 1f, 0, 1f)
                b.diskX(0.345f, 0f, 0f, 0.11f, 12, true)
            }
        }
        b.color(0xFFC81E28.toInt(), 0f, 0, 0.5f)
        b.diskX(0.347f, 0f, 0f, 0.05f, 10, true)
        return b.build()
    }

    /** One tread block on the tyre surface between angles a0..a1, x0..x1, radius r0..r1. */
    private fun treadBlock(b: MeshBuilder, a0: Float, a1: Float, x0: Float, x1: Float, r0: Float, r1: Float) {
        val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
        val cm = cos((a0 + a1) / 2); val sm = sin((a0 + a1) / 2)
        // outer face
        b.quad(x0, c0 * r1, s0 * r1, x1, c0 * r1, s0 * r1, x1, c1 * r1, s1 * r1, x0, c1 * r1, s1 * r1, 0f, cm, sm)
        // leading / trailing faces
        b.quad(x0, c0 * r0, s0 * r0, x1, c0 * r0, s0 * r0, x1, c0 * r1, s0 * r1, x0, c0 * r1, s0 * r1, 0f, s0, -c0)
        b.quad(x0, c1 * r0, s1 * r0, x1, c1 * r0, s1 * r0, x1, c1 * r1, s1 * r1, x0, c1 * r1, s1 * r1, 0f, -s1, c1)
        // side faces
        b.quad(x0, c0 * r0, s0 * r0, x0, c1 * r0, s1 * r0, x0, c1 * r1, s1 * r1, x0, c0 * r1, s0 * r1, -1f, 0f, 0f)
        b.quad(x1, c0 * r0, s0 * r0, x1, c1 * r0, s1 * r0, x1, c1 * r1, s1 * r1, x1, c0 * r1, s0 * r1, 1f, 0f, 0f)
    }

    /**
     * Brake caliper in wheel space (radius 1 units), drawn with the wheel transform but without
     * the wheel spin. Painted part follows the instance tint.
     */
    fun caliper(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 1f, 0, 0.6f)
        // sits over the top-rear of the disc
        for (k in 0 until 4) {
            val a = 0.95f + k * 0.17f
            b.box(0.19f, sin(a) * 0.46f, cos(a) * 0.46f, 0.12f, 0.16f, 0.16f)
        }
        b.color(0xFFE8E8E8.toInt(), 0f, 0, 0.4f)
        b.box(0.252f, sin(1.2f) * 0.46f, cos(1.2f) * 0.46f, 0.004f, 0.06f, 0.2f)
        return b.build()
    }

    /**
     * Aftermarket spoiler in mount space: origin = rear deck centre, +Z = rearwards, unit width
     * (scaled by the car width). kind 1 ducktail lip, 2 GT wing (painted), 3 GT wing (carbon).
     */
    fun spoiler(kind: Int): Mesh {
        val b = MeshBuilder()
        if (kind == 1) {
            paint(b)
            b.taper(-0.46f, 0.46f, -0.12f, 0.2f, 0f, -0.44f, 0.44f, 0.08f, 0.22f, 0.07f, bottom = false)
            b.box(0f, 0.035f, 0.21f, 0.88f, 0.07f, 0.03f)
        } else {
            // swan-neck uprights + end plates + main plane + gurney flap
            b.color(0xFF1B1C20.toInt(), 0f, 0, 0.5f)
            b.box(-0.3f, 0.16f, 0.06f, 0.035f, 0.32f, 0.16f)
            b.box(0.3f, 0.16f, 0.06f, 0.035f, 0.32f, 0.16f)
            if (kind == 3) b.color(0xFF1E2024.toInt(), 0f, 0, 0.85f) else paint(b)
            b.taper(-0.52f, 0.52f, -0.08f, 0.24f, 0.33f, -0.52f, 0.52f, -0.04f, 0.24f, 0.375f, bottom = true)
            b.color(0xFF141518.toInt(), 0f, 0, 0.4f)
            b.box(0f, 0.385f, 0.235f, 1.04f, 0.035f, 0.012f)
            b.box(-0.525f, 0.33f, 0.08f, 0.012f, 0.16f, 0.36f)
            b.box(0.525f, 0.33f, 0.08f, 0.012f, 0.16f, 0.36f)
        }
        return b.build()
    }

    // --------------------------------------------------------------------------------------
    // People (v2.0): the on-foot driver and taxi passengers. Built from three meshes so the
    // limbs can swing: torso/head (origin on the ground), leg (origin at the hip joint) and
    // arm (origin at the shoulder). Paint mask = clothing, tinted per instance.
    // Facing -Z like the cars.
    // --------------------------------------------------------------------------------------
    private const val SKIN = 0xFFC9946E.toInt()
    private const val HAIR = 0xFF2A1E18.toInt()

    /** v2.5 (build 8): three body types so a crowd doesn't look cloned.
     *  0 = young man (open jacket over a T-shirt), 1 = woman (headscarf + manteau),
     *  2 = older man (beard, flat cap, buttoned coat). Tinted part = jacket / manteau / coat. */
    const val PERSON_LOOKS = 3

    fun personTorso(look: Int = 0): Mesh {
        val b = MeshBuilder()
        val skin = when (look) { 1 -> 0xFFD7A887.toInt(); 2 -> 0xFFB98463.toInt(); else -> SKIN }
        // belt / hips
        b.color(0xFF262A33.toInt(), 0f, 0, 0.1f)
        b.taper(-0.17f, 0.17f, -0.1f, 0.1f, 0.86f, -0.18f, 0.18f, -0.11f, 0.11f, 1.0f)
        // body: waist → chest → shoulders (tinted), slightly narrower for the woman
        val sh = if (look == 1) 0.225f else 0.25f
        b.color(WHITE, 1f, 0, 0.12f)
        if (look == 1) {
            // manteau: flares from the chest to mid-thigh (the legs swing inside it)
            b.taper(-0.2f, 0.2f, -0.13f, 0.13f, 0.66f, -0.17f, 0.17f, -0.11f, 0.11f, 1.0f)
        }
        b.taper(-0.18f, 0.18f, -0.11f, 0.11f, 0.98f, -0.2f, 0.2f, -0.13f, 0.12f, 1.28f)
        b.taper(-0.2f, 0.2f, -0.13f, 0.12f, 1.28f, -sh, sh, -0.12f, 0.11f, 1.44f)
        b.taper(-sh, sh, -0.12f, 0.11f, 1.44f, -0.12f, 0.12f, -0.07f, 0.07f, 1.5f)
        // rounded shoulders + chest so the silhouette isn't a box
        b.blob(-sh + 0.05f, 1.42f, -0.005f, 0.075f, 0.065f, 0.11f, 4, 8, 0f, 11)
        b.blob(sh - 0.05f, 1.42f, -0.005f, 0.075f, 0.065f, 0.11f, 4, 8, 0f, 12)
        b.blob(0f, 1.3f, -0.03f, 0.17f, 0.13f, 0.1f, 4, 10, 0f, 13)
        when (look) {
            0 -> {
                // T-shirt showing between the open jacket, plus the jacket's lapels and zip line
                b.color(0xFFE9E6DF.toInt(), 0f, 0, 0.08f)
                b.taper(-0.07f, 0.07f, -0.137f, -0.12f, 0.99f, -0.085f, 0.085f, -0.142f, -0.12f, 1.42f, true, false)
                b.color(0xFF1E2128.toInt(), 0f, 0, 0.3f)
                b.box(-0.083f, 1.2f, -0.137f, 0.012f, 0.42f, 0.01f)
                b.box(0.083f, 1.2f, -0.137f, 0.012f, 0.42f, 0.01f)
            }
            1 -> {
                // buttons + belt of the manteau
                b.color(0xFF2A2420.toInt(), 0f, 0, 0.4f)
                for (k in 0 until 4) b.box(0f, 1.36f - k * 0.13f, -0.137f, 0.018f, 0.018f, 0.01f)
                b.box(0f, 1.0f, 0f, 0.37f, 0.035f, 0.245f)
            }
            else -> {
                // collared shirt + coat buttons
                b.color(0xFFDCD7CC.toInt(), 0f, 0, 0.08f)
                b.taper(-0.045f, 0.045f, -0.137f, -0.12f, 1.3f, -0.07f, 0.07f, -0.14f, -0.12f, 1.46f, true, false)
                b.color(0xFF2A2420.toInt(), 0f, 0, 0.4f)
                for (k in 0 until 3) b.box(0f, 1.24f - k * 0.12f, -0.137f, 0.018f, 0.018f, 0.01f)
            }
        }
        // neck + head (smoother than before: 8 rings x 12 segments)
        b.color(skin, 0f, 0, 0.15f)
        b.cylinderY(0f, 1.46f, 0f, 0.055f, 0.05f, 0.1f, 8)
        b.blob(0f, 1.66f, -0.005f, 0.102f, 0.125f, 0.113f, 8, 12, 0f, 1)
        b.blob(0f, 1.612f, -0.07f, 0.06f, 0.045f, 0.05f, 4, 8, 0f, 4)          // jaw / chin
        b.blob(0f, 1.637f, -0.112f, 0.016f, 0.03f, 0.022f, 3, 6, 0f, 16)        // nose
        if (look != 1) {
            b.blob(-0.103f, 1.65f, 0f, 0.016f, 0.03f, 0.024f, 3, 6, 0f, 5)      // ears
            b.blob(0.103f, 1.65f, 0f, 0.016f, 0.03f, 0.024f, 3, 6, 0f, 6)
        }
        // eyes: white + dark iris, brows and mouth give the face an expression
        b.color(0xFFF1EDE6.toInt(), 0f, 0, 0.5f)
        b.box(-0.04f, 1.682f, -0.106f, 0.03f, 0.017f, 0.008f)
        b.box(0.04f, 1.682f, -0.106f, 0.03f, 0.017f, 0.008f)
        b.color(0xFF2B1C12.toInt(), 0f, 0, 0.7f)
        b.box(-0.04f, 1.682f, -0.111f, 0.015f, 0.016f, 0.006f)
        b.box(0.04f, 1.682f, -0.111f, 0.015f, 0.016f, 0.006f)
        val brow = if (look == 2) 0xFF8E8A84.toInt() else HAIR
        b.color(brow, 0f, 0, 0.2f)
        b.box(-0.042f, 1.708f, -0.108f, 0.036f, 0.009f, 0.01f)
        b.box(0.042f, 1.708f, -0.108f, 0.036f, 0.009f, 0.01f)
        b.color(0xFF8A4B3E.toInt(), 0f, 0, 0.3f)
        b.box(0f, 1.592f, -0.108f, 0.04f, 0.009f, 0.008f)
        when (look) {
            0 -> {
                // short hair with a fade, styled up at the front
                b.color(HAIR, 0f, 0, 0.25f)
                b.blob(0f, 1.735f, 0.012f, 0.11f, 0.07f, 0.12f, 5, 12, 0f, 2)
                b.blob(0f, 1.76f, -0.06f, 0.075f, 0.035f, 0.05f, 3, 8, 0f, 7)
                b.box(0f, 1.69f, 0.085f, 0.2f, 0.11f, 0.05f)
            }
            1 -> {
                // headscarf framing the face, falling onto the shoulders
                b.color(0xFF1F2433.toInt(), 0f, 0, 0.12f)
                b.blob(0f, 1.69f, 0.018f, 0.125f, 0.135f, 0.13f, 6, 12, 0f, 8)
                b.taper(-0.12f, 0.12f, -0.07f, 0.14f, 1.44f, -0.105f, 0.105f, -0.04f, 0.12f, 1.62f, true, false)
                b.blob(0f, 1.475f, -0.02f, 0.15f, 0.045f, 0.13f, 4, 10, 0f, 15)
            }
            else -> {
                // grey beard + moustache, flat cap
                b.color(0xFF9A958D.toInt(), 0f, 0, 0.15f)
                b.blob(0f, 1.6f, -0.07f, 0.085f, 0.06f, 0.06f, 4, 10, 0f, 9)
                b.box(0f, 1.608f, -0.112f, 0.06f, 0.014f, 0.012f)
                b.box(0f, 1.66f, 0.09f, 0.19f, 0.06f, 0.04f)
                b.color(0xFF4A4036.toInt(), 0f, 0, 0.15f)
                b.blob(0f, 1.745f, 0.0f, 0.118f, 0.05f, 0.125f, 4, 12, 0f, 10)
                b.taper(-0.1f, 0.1f, -0.2f, -0.06f, 1.735f, -0.09f, 0.09f, -0.19f, -0.06f, 1.75f)   // peak
            }
        }
        return b.build()
    }

    fun personLeg(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 1f, 0, 0.08f)
        b.taper(-0.075f, 0.075f, -0.08f, 0.08f, -0.47f, -0.085f, 0.085f, -0.09f, 0.09f, 0.04f)   // thigh
        b.taper(-0.06f, 0.06f, -0.06f, 0.065f, -0.86f, -0.072f, 0.072f, -0.075f, 0.075f, -0.45f)  // shin
        // trainers
        b.color(0xFFF2F2F2.toInt(), 0f, 0, 0.3f)
        b.taper(-0.06f, 0.06f, -0.2f, 0.06f, -0.92f, -0.055f, 0.055f, -0.13f, 0.055f, -0.85f)
        b.color(0xFF1C1C1C.toInt(), 0f, 0, 0.2f)
        b.box(0f, -0.915f, -0.07f, 0.125f, 0.02f, 0.27f)
        return b.build()
    }

    fun personArm(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 1f, 0, 0.1f)
        b.taper(-0.05f, 0.05f, -0.055f, 0.055f, -0.27f, -0.065f, 0.065f, -0.065f, 0.065f, 0.03f)   // sleeve
        b.blob(0f, -0.005f, 0f, 0.07f, 0.065f, 0.07f, 4, 8, 0f, 14)                                  // shoulder cap
        b.color(SKIN, 0f, 0, 0.15f)
        b.taper(-0.04f, 0.04f, -0.042f, 0.042f, -0.55f, -0.047f, 0.047f, -0.048f, 0.048f, -0.26f)   // forearm
        b.blob(0f, -0.6f, 0f, 0.045f, 0.06f, 0.05f, 4, 8, 0f, 3)                                      // hand
        return b.build()
    }

    /** Glowing ground ring + low bollards for taxi pick-up / drop-off spots (tinted per instance). */
    fun markerRing(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 1f, 5, 0.2f)
        val seg = 36
        val r0 = 2.0f; val r1 = 2.35f
        for (i in 0 until seg) {
            val a0 = (Math.PI * 2 * i / seg).toFloat(); val a1 = (Math.PI * 2 * (i + 1) / seg).toFloat()
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            b.quad(r0 * c0, 0.03f, r0 * s0, r1 * c0, 0.03f, r1 * s0, r1 * c1, 0.03f, r1 * s1, r0 * c1, 0.03f, r0 * s1, 0f, 1f, 0f)
        }
        // inner arrow chevrons pointing up the road (-Z)
        for (k in 0 until 2) {
            val z = 0.5f - k * 0.75f
            b.quad(-0.9f, 0.03f, z + 0.45f, -0.6f, 0.03f, z + 0.45f, 0f, 0.03f, z - 0.15f, 0f, 0.03f, z - 0.55f, 0f, 1f, 0f)
            b.quad(0.6f, 0.03f, z + 0.45f, 0.9f, 0.03f, z + 0.45f, 0f, 0.03f, z - 0.55f, 0f, 0.03f, z - 0.15f, 0f, 1f, 0f)
        }
        // four glowing bollards
        for (i in 0 until 4) {
            val a = (Math.PI / 4 + Math.PI / 2 * i).toFloat()
            b.cylinderY(cos(a) * 2.6f, 0f, sin(a) * 2.6f, 0.09f, 0.07f, 0.9f, 8)
        }
        return b.build()
    }

    fun coin(): Mesh {
        val b = MeshBuilder()
        b.color(0xFFFFC21A.toInt(), 0f, 0, 1f)
        b.cylinderZ(0f, 0f, 0f, 0.45f, 0.08f, 20)
        b.color(0xFFFFE27A.toInt(), 0f, 0, 1f)
        b.cylinderZ(0f, 0f, 0f, 0.3f, 0.11f, 16)
        return b.build()
    }

    // --------------------------------------------------------------------------------------
    // Scenery
    // --------------------------------------------------------------------------------------
    /** Street light with the arm pointing towards +X. */
    fun streetLamp(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF9AA0A8.toInt(), 0f, 0, 0.3f)
        b.box(0f, 0.4f, 0f, 0.42f, 0.8f, 0.42f)
        b.color(0xFF7C838C.toInt(), 0f, 0, 0.6f)
        b.cylinderY(0f, 0.8f, 0f, 0.12f, 0.08f, 7.8f, 8)
        b.box(1.3f, 8.45f, 0f, 2.6f, 0.12f, 0.14f)
        b.color(0xFF2B2E33.toInt(), 0f, 0, 0.4f)
        b.box(2.65f, 8.35f, 0f, 0.95f, 0.2f, 0.42f)
        b.color(0xFFFFE0A6.toInt(), 0f, 1, 0f)
        b.box(2.65f, 8.235f, 0f, 0.75f, 0.04f, 0.3f)
        return b.build()
    }

    /** 20 m guardrail section; the rail faces +X. */
    fun guardrail(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF5D636B.toInt(), 0f, 0, 0.3f)
        for (i in 0 until 5) b.box(0f, 0.42f, -10f + i * 4f + 2f, 0.12f, 0.84f, 0.12f)
        b.color(0xFFC3C9D1.toInt(), 0f, 0, 0.85f)
        b.box(0.1f, 0.68f, 0f, 0.06f, 0.3f, 20.02f)
        b.box(0.1f, 0.88f, 0f, 0.05f, 0.06f, 20.02f)
        b.color(0xFFFFFFFF.toInt(), 0f, 1, 0.2f)
        b.box(0.135f, 0.68f, 0f, 0.01f, 0.06f, 0.16f)
        return b.build()
    }

    fun building(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 1f, 0, 0.15f)
        b.box(0f, 0.5f, 0f, 1f, 1f, 1f, topUv = false)
        return b.build()
    }

    // ---------------------------------------------------------------- v3 city details
    /** Roof of a city building: unit footprint (scaled per instance), gravel deck + parapet tinted like the facade. */
    fun roofParapet(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF5B5E63.toInt(), 0f, 0, 0.05f)
        b.planeY(-0.49f, -0.49f, 0.49f, 0.49f, 0.04f)
        b.color(0xFFE2E0DA.toInt(), 1f, 0, 0.08f)
        b.box(0f, 0.45f, -0.497f, 1.006f, 0.9f, 0.014f)
        b.box(0f, 0.45f, 0.497f, 1.006f, 0.9f, 0.014f)
        b.box(-0.497f, 0.45f, 0f, 0.014f, 0.9f, 0.98f)
        b.box(0.497f, 0.45f, 0f, 0.014f, 0.9f, 0.98f)
        // coping stone
        b.color(0xFFBDB8AE.toInt(), 0f, 0, 0.12f)
        b.box(0f, 0.93f, -0.497f, 1.012f, 0.06f, 0.02f)
        b.box(0f, 0.93f, 0.497f, 1.012f, 0.06f, 0.02f)
        b.box(-0.497f, 0.93f, 0f, 0.02f, 0.06f, 0.99f)
        b.box(0.497f, 0.93f, 0f, 0.02f, 0.06f, 0.99f)
        return b.build()
    }

    /** Rooftop air-conditioning units with a duct and a stair hut. */
    fun roofAc(): Mesh {
        val b = MeshBuilder()
        b.color(0xFFB8BCC2.toInt(), 0f, 0, 0.4f)
        b.box(-0.9f, 0.5f, 0f, 1.3f, 1.0f, 0.9f)
        b.box(0.7f, 0.45f, 0.3f, 1.1f, 0.9f, 0.8f)
        b.color(0xFF34383E.toInt(), 0f, 0, 0.3f)
        b.box(-0.9f, 1.01f, 0f, 0.8f, 0.02f, 0.7f)
        b.box(0.7f, 0.91f, 0.3f, 0.7f, 0.02f, 0.6f)
        b.color(0xFF8E949C.toInt(), 0f, 0, 0.6f)
        b.box(-0.1f, 0.25f, -0.7f, 2.4f, 0.3f, 0.3f)
        b.color(0xFFA9A49A.toInt(), 0f, 0, 0.1f)
        b.box(1.9f, 1.25f, -1.4f, 2.2f, 2.5f, 2.0f)
        b.color(0xFF4A4E55.toInt(), 0f, 0, 0.3f)
        b.box(1.9f, 1.05f, -0.39f, 0.9f, 1.9f, 0.04f)
        return b.build()
    }

    /** Rooftop water tanks on a steel stand (a very Tehran roof) and a satellite dish. */
    fun roofTanks(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF5E636B.toInt(), 0f, 0, 0.4f)
        b.box(0f, 0.35f, 0f, 2.6f, 0.1f, 1.3f)
        for (x in floatArrayOf(-1.2f, 1.2f)) for (z in floatArrayOf(-0.55f, 0.55f)) b.box(x, 0.17f, z, 0.08f, 0.34f, 0.08f)
        b.color(0xFFEDEDE8.toInt(), 0f, 0, 0.3f)
        b.cylinderY(-0.65f, 0.4f, 0f, 0.55f, 0.55f, 1.25f, 10)
        b.color(0xFF2F6FB0.toInt(), 0f, 0, 0.3f)
        b.cylinderY(0.65f, 0.4f, 0f, 0.55f, 0.55f, 1.25f, 10)
        b.color(0xFFD9D9D4.toInt(), 0f, 0, 0.5f)
        b.box(-1.9f, 0.6f, 0.9f, 0.06f, 1.2f, 0.06f)
        b.cylinderY(-1.9f, 1.05f, 0.9f, 0.05f, 0.5f, 0.32f, 10, false)
        return b.build()
    }

    /** Crown of a tall tower: machine room, mast and a red aviation light. */
    fun spire(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF3A3F47.toInt(), 0f, 0, 0.5f)
        b.box(0f, 1.6f, 0f, 4.2f, 3.2f, 4.2f)
        b.color(0xFFB6BCC4.toInt(), 0f, 0, 0.7f)
        b.cylinderY(0f, 3.2f, 0f, 0.3f, 0.09f, 13f, 6)
        b.box(0f, 8f, 0f, 1.6f, 0.08f, 0.08f)
        b.box(0f, 11f, 0f, 0.08f, 0.08f, 1.2f)
        b.color(0xFFFF2A2A.toInt(), 0f, 5, 0f)
        b.box(0f, 16.3f, 0f, 0.3f, 0.3f, 0.3f)
        b.box(2.05f, 3.25f, 2.05f, 0.2f, 0.2f, 0.2f)
        b.box(-2.05f, 3.25f, -2.05f, 0.2f, 0.2f, 0.2f)
        return b.build()
    }

    /** Shop fronts: unit footprint (x/z scaled per instance, y in metres) — lit display windows + a tinted awning. */
    fun shopFront(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF6E6252.toInt(), 0f, 1, 0.65f)
        val e = 0.503f
        b.box(0f, 1.55f, -e, 1.0f, 2.1f, 0.004f)
        b.box(0f, 1.55f, e, 1.0f, 2.1f, 0.004f)
        b.box(-e, 1.55f, 0f, 0.004f, 2.1f, 1.0f)
        b.box(e, 1.55f, 0f, 0.004f, 2.1f, 1.0f)
        b.color(0xFFF4F1EA.toInt(), 1f, 0, 0.1f)
        val o = 0.56f; val i = 0.5f
        b.quad(-o, 2.95f, -o, o, 2.95f, -o, i, 3.45f, -i, -i, 3.45f, -i, 0f, 1f, -1f)
        b.quad(-o, 2.95f, o, o, 2.95f, o, i, 3.45f, i, -i, 3.45f, i, 0f, 1f, 1f)
        b.quad(-o, 2.95f, -o, -o, 2.95f, o, -i, 3.45f, i, -i, 3.45f, -i, -1f, 1f, 0f)
        b.quad(o, 2.95f, -o, o, 2.95f, o, i, 3.45f, i, i, 3.45f, -i, 1f, 1f, 0f)
        // a contrasting valance under the awning edge
        b.color(0xFF2A2A2A.toInt(), 0f, 0, 0.1f)
        b.box(0f, 2.9f, -o, 2f * o, 0.1f, 0.006f)
        b.box(0f, 2.9f, o, 2f * o, 0.1f, 0.006f)
        b.box(-o, 2.9f, 0f, 0.006f, 0.1f, 2f * o)
        b.box(o, 2.9f, 0f, 0.006f, 0.1f, 2f * o)
        return b.build()
    }

    /** Concrete street planter with a flowering shrub. */
    fun planter(): Mesh {
        val b = MeshBuilder()
        b.color(0xFFB3AEA4.toInt(), 0f, 0, 0.1f)
        b.box(0f, 0.3f, 0f, 1.9f, 0.6f, 0.8f)
        b.color(0xFF4A3526.toInt(), 0f, 0, 0.02f)
        b.box(0f, 0.6f, 0f, 1.7f, 0.02f, 0.62f)
        b.color(0xFF3F8D3C.toInt(), 0f, 0, 0.05f)
        b.blob(-0.45f, 0.82f, 0f, 0.55f, 0.36f, 0.34f, 3, 6, 0.2f, 21)
        b.blob(0.45f, 0.8f, 0.02f, 0.5f, 0.34f, 0.32f, 3, 6, 0.2f, 23)
        b.color(0xFFE84A6F.toInt(), 0f, 0, 0.1f)
        for (k in 0 until 6) b.box(-0.7f + k * 0.28f, 1.06f + (k % 2) * 0.06f, if (k % 2 == 0) 0.1f else -0.12f, 0.12f, 0.1f, 0.12f)
        return b.build()
    }

    /** Bus shelter facing +X: roof, back panel, bench and a lit advert board. */
    /** v3.3 speed camera: kerbside pole, arm over the road along +x, a box camera watching both ways. */
    fun speedCamera(): Mesh {
        val b = MeshBuilder()
        // pole + base
        b.color(0xFF3A3F46.toInt(), 0f, 0, 0.5f)
        b.box(0f, 0.12f, 0f, 0.42f, 0.24f, 0.42f)
        b.color(0xFF9AA1A8.toInt(), 0f, 0, 0.7f)
        b.cylinderY(0f, 0.2f, 0f, 0.1f, 0.08f, 5.5f, 8)
        b.box(1.3f, 5.55f, 0f, 2.7f, 0.12f, 0.12f)
        b.box(0.55f, 5.25f, 0f, 1.0f, 0.06f, 0.06f)
        // camera housing (yellow body, dark hood, a lens and a red "armed" LED at each end)
        b.color(0xFFF2C21B.toInt(), 0f, 0, 0.5f)
        b.box(2.45f, 5.2f, 0f, 0.46f, 0.42f, 0.86f)
        b.color(0xFF22262B.toInt(), 0f, 0, 0.7f)
        b.box(2.45f, 5.45f, 0f, 0.56f, 0.07f, 1.0f)
        b.box(2.45f, 5.48f, 0f, 0.1f, 0.14f, 0.1f)
        for (e in floatArrayOf(-1f, 1f)) {
            b.color(0xFF101215.toInt(), 0f, 0, 0.95f)
            b.box(2.45f, 5.18f, e * 0.44f, 0.3f, 0.26f, 0.04f)
            b.color(0xFF2F6BA8.toInt(), 0f, 0, 1f)
            b.box(2.45f, 5.18f, e * 0.455f, 0.16f, 0.14f, 0.03f)
            b.color(0xFFFF2A20.toInt(), 0f, 5, 0.6f)
            b.box(2.62f, 5.34f, e * 0.45f, 0.05f, 0.05f, 0.03f)
        }
        // blue "speed camera" plate on the pole, readable from both directions
        b.color(0xFF1F4FA8.toInt(), 0f, 0, 0.4f)
        b.box(0f, 2.9f, 0f, 0.82f, 0.82f, 0.05f)
        b.color(0xFFF4F6F8.toInt(), 0f, 0, 0.3f)
        for (e in floatArrayOf(-1f, 1f)) {
            b.box(0f, 2.86f, e * 0.03f, 0.48f, 0.3f, 0.012f)
            b.box(-0.08f, 3.05f, e * 0.03f, 0.16f, 0.08f, 0.012f)
        }
        b.color(0xFF1F4FA8.toInt(), 0f, 0, 0.4f)
        for (e in floatArrayOf(-1f, 1f)) b.box(0f, 2.86f, e * 0.037f, 0.16f, 0.16f, 0.008f)
        return b.build()
    }

    fun busShelter(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF4B525C.toInt(), 0f, 0, 0.6f)
        for (z in floatArrayOf(-1.9f, 1.9f)) { b.box(-0.6f, 1.25f, z, 0.1f, 2.5f, 0.1f); b.box(0.55f, 1.25f, z, 0.08f, 2.5f, 0.08f) }
        b.color(0xFFD7DBE0.toInt(), 0f, 0, 0.4f)
        b.box(0f, 2.55f, 0f, 1.6f, 0.12f, 4.2f)
        b.color(0xFF22303D.toInt(), 0f, 0, 0.9f)
        b.box(-0.62f, 1.4f, 0f, 0.04f, 1.9f, 3.7f)
        b.color(0xFF8A5A34.toInt(), 0f, 0, 0.15f)
        b.box(-0.35f, 0.48f, 0f, 0.4f, 0.06f, 2.6f)
        b.color(0xFF2B2E33.toInt(), 0f, 0, 0.3f)
        for (z in floatArrayOf(-1.1f, 1.1f)) b.box(-0.35f, 0.24f, z, 0.3f, 0.48f, 0.06f)
        b.color(0xFF46B4E8.toInt(), 0f, 1, 0.3f)
        b.box(-0.2f, 1.35f, 2.0f, 0.9f, 1.6f, 0.05f)
        b.color(0xFFFFC24A.toInt(), 0f, 0, 0.3f)
        b.box(0.7f, 2.35f, -2.15f, 0.06f, 0.36f, 0.36f)
        return b.build()
    }

    fun pine(snowy: Boolean): Mesh {
        val b = MeshBuilder()
        b.color(0xFF5A3B22.toInt(), 0f, 0, 0.05f)
        b.cylinderY(0f, 0f, 0f, 0.25f, 0.18f, 1.6f, 6)
        val c1 = if (snowy) 0xFF2E5A44.toInt() else 0xFF1E5A2E.toInt()
        val c2 = if (snowy) 0xFF35664C.toInt() else 0xFF246B35.toInt()
        val c3 = if (snowy) 0xFF3B7054.toInt() else 0xFF2D7B3F.toInt()
        b.color(c1, 0f, 0, 0.05f); b.cylinderY(0f, 1.2f, 0f, 1.9f, 0f, 3.0f, 8, false)
        b.color(c2, 0f, 0, 0.05f); b.cylinderY(0f, 2.6f, 0f, 1.5f, 0f, 2.6f, 8, false)
        b.color(c3, 0f, 0, 0.05f); b.cylinderY(0f, 3.9f, 0f, 1.05f, 0f, 2.2f, 8, false)
        if (snowy) {
            b.color(0xFFF4F8FF.toInt(), 0f, 0, 0.2f)
            b.cylinderY(0f, 2.9f, 0f, 1.05f, 0f, 1.32f, 8, false)
            b.cylinderY(0f, 4.15f, 0f, 0.78f, 0f, 1.06f, 8, false)
            b.cylinderY(0f, 5.2f, 0f, 0.5f, 0f, 0.92f, 8, false)
        }
        return b.build()
    }

    fun broadleaf(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF6A4A2C.toInt(), 0f, 0, 0.05f)
        b.cylinderY(0f, 0f, 0f, 0.24f, 0.16f, 2.4f, 6)
        b.color(0xFF3C8A3A.toInt(), 0f, 0, 0.05f)
        b.blob(0f, 3.3f, 0f, 1.8f, 1.5f, 1.8f, 4, 7, 0.18f, 3)
        b.color(0xFF4D9C42.toInt(), 0f, 0, 0.05f)
        b.blob(0.8f, 2.7f, 0.4f, 1.2f, 1.0f, 1.2f, 3, 6, 0.2f, 7)
        b.color(0xFF347A33.toInt(), 0f, 0, 0.05f)
        b.blob(-0.7f, 2.9f, -0.3f, 1.1f, 1.0f, 1.1f, 3, 6, 0.2f, 11)
        return b.build()
    }

    fun bush(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 1f, 0, 0.05f)
        b.blob(0f, 0.45f, 0f, 1.0f, 0.7f, 1.0f, 3, 6, 0.22f, 5)
        b.blob(0.6f, 0.35f, 0.3f, 0.6f, 0.5f, 0.6f, 3, 5, 0.2f, 9)
        return b.build()
    }

    fun cactus(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF4E8A3B.toInt(), 0f, 0, 0.1f)
        b.cylinderY(0f, 0f, 0f, 0.32f, 0.27f, 3.4f, 8)
        b.box(0.5f, 1.5f, 0f, 0.65f, 0.28f, 0.28f)
        b.cylinderY(0.78f, 1.4f, 0f, 0.22f, 0.19f, 1.25f, 7)
        b.box(-0.45f, 2.0f, 0f, 0.55f, 0.26f, 0.26f)
        b.cylinderY(-0.68f, 1.9f, 0f, 0.2f, 0.17f, 0.95f, 7)
        return b.build()
    }

    fun rock(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 1f, 0, 0.1f)
        b.blob(0f, 0.35f, 0f, 1.4f, 0.95f, 1.1f, 3, 6, 0.3f, 21)
        return b.build()
    }

    // Atlas layout (see Textures.atlas): green sign, blue sign, billboard, checkpoint banner.
    private const val WU = 0.9f
    private const val WV = 0.95f

    /** Roadside guide sign facing +Z (towards approaching drivers). */
    fun roadSign(variant: Int): Mesh {
        val b = MeshBuilder()
        b.color(0xFF8A9098.toInt(), 0f, 0, 0.4f).uvFixed(WU, WV)
        b.box(-1.9f, 2.4f, 0f, 0.16f, 4.8f, 0.16f)
        b.box(1.9f, 2.4f, 0f, 0.16f, 4.8f, 0.16f)
        b.color(0xFF3A3F46.toInt(), 0f, 0, 0.2f)
        b.box(0f, 4.6f, -0.02f, 4.8f, 2.3f, 0.1f)
        b.uvFree().color(WHITE, 0f, 0, 0.25f)
        val u0 = if (variant == 0) 0f else 0.5f
        b.quad(-2.4f, 3.45f, 0.035f, 2.4f, 3.45f, 0.035f, 2.4f, 5.75f, 0.035f, -2.4f, 5.75f, 0.035f, 0f, 0f, 1f,
            u0 + 0.004f, 0.008f, u0 + 0.496f, 0.492f)
        return b.build()
    }

    fun billboard(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF6E747C.toInt(), 0f, 0, 0.4f).uvFixed(WU, WV)
        b.box(-3.5f, 3.5f, 0.2f, 0.35f, 7f, 0.35f)
        b.box(3.5f, 3.5f, 0.2f, 0.35f, 7f, 0.35f)
        b.color(0xFF22252B.toInt(), 0f, 0, 0.2f)
        b.box(0f, 8.6f, 0f, 12.4f, 4.2f, 0.3f)
        b.color(0xFFFFE6B0.toInt(), 0f, 1, 0.2f)
        b.box(0f, 10.85f, 0.5f, 10f, 0.08f, 0.15f)
        b.uvFree().color(WHITE, 0f, 0, 0.2f)
        b.quad(-6f, 6.7f, 0.16f, 6f, 6.7f, 0.16f, 6f, 10.5f, 0.16f, -6f, 10.5f, 0.16f, 0f, 0f, 1f,
            0.002f, 0.502f, 0.998f, 0.873f)
        return b.build()
    }

    /** Time attack checkpoint gantry spanning the road. */
    fun checkpoint(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF2A2E36.toInt(), 0f, 0, 0.5f).uvFixed(WU, WV)
        b.box(-9.6f, 3.6f, 0f, 0.7f, 7.2f, 0.7f)
        b.box(9.6f, 3.6f, 0f, 0.7f, 7.2f, 0.7f)
        b.box(0f, 7.0f, 0f, 20f, 1.6f, 0.6f)
        b.color(0xFF00E5FF.toInt(), 0f, 5, 0.2f)
        b.box(-9.6f, 3.6f, 0.36f, 0.12f, 7.0f, 0.04f)
        b.box(9.6f, 3.6f, 0.36f, 0.12f, 7.0f, 0.04f)
        b.color(0xFFFF2D95.toInt(), 0f, 5, 0.2f)
        b.box(0f, 6.15f, 0.32f, 19f, 0.1f, 0.04f)
        b.box(0f, 7.85f, 0.32f, 19f, 0.1f, 0.04f)
        b.uvFree().color(WHITE, 0f, 0, 0.2f)
        b.quad(-7f, 6.3f, 0.31f, 7f, 6.3f, 0.31f, 7f, 7.7f, 0.31f, -7f, 7.7f, 0.31f, 0f, 0f, 1f,
            0.002f, 0.877f, 0.498f, 0.998f)
        return b.build()
    }



    /** Slanted ceiling slab from the wall top (xw, yw) to (xi, yt), full length [len] along Z. */
    private fun MeshBuilder.taperSlab(xw: Float, yw: Float, xi: Float, yt: Float, len: Float) {
        val h = len / 2f
        val sd = if (xw > xi) 1f else -1f
        quad(xw, yw, -h, xi, yt, -h, xi, yt, h, xw, yw, h, -sd, -1f, 0f)
        quad(xw, yw + 0.8f, -h, xi, yt + 0.8f, -h, xi, yt + 0.8f, h, xw, yw + 0.8f, h, sd, 1f, 0f)
    }

    /** Diagonal beam in the YZ plane at x, from (y0, z0) to (y1, z1), thickness t. */
    private fun MeshBuilder.slantZ(x: Float, y0: Float, z0: Float, y1: Float, z1: Float, t: Float) {
        val dy = y1 - y0; val dz = z1 - z0
        val l = kotlin.math.sqrt(dy * dy + dz * dz)
        val py = -dz / l * t / 2f; val pz = dy / l * t / 2f
        for (sx in floatArrayOf(-1f, 1f)) {
            val xx = x + sx * t / 2f
            quad(xx, y0 + py, z0 + pz, xx, y1 + py, z1 + pz, xx, y1 - py, z1 - pz, xx, y0 - py, z0 - pz, sx, 0f, 0f)
        }
        quad(x - t / 2f, y0 + py, z0 + pz, x + t / 2f, y0 + py, z0 + pz, x + t / 2f, y1 + py, z1 + pz, x - t / 2f, y1 + py, z1 + pz, 0f, py, pz)
        quad(x - t / 2f, y0 - py, z0 - pz, x + t / 2f, y0 - py, z0 - pz, x + t / 2f, y1 - py, z1 - pz, x - t / 2f, y1 - py, z1 - pz, 0f, -py, -pz)
    }

    /** Gable roof over a box of size sx × sz at height y. */
    private fun MeshBuilder.taperRoof(cx: Float, y: Float, cz: Float, sx: Float, h: Float, sz: Float) {
        taper(cx - sx / 2f, cx + sx / 2f, cz - sz / 2f, cz + sz / 2f, y, cx - 0.01f, cx + 0.01f, cz - sz / 2f, cz + sz / 2f, y + h)
    }

    // ------------------------------------------------------------------ v2 landmarks
    /** 20 m tunnel tube section over the road (centred on z = 0). Walls face the road. */
    fun tunnelSection(): Mesh {
        val b = MeshBuilder()
        val hw = 9.6f
        b.color(0xFF8E8C86.toInt(), 0f, 0, 0.12f)
        b.box(-hw - 0.6f, 3.2f, 0f, 1.2f, 6.4f, 20.02f)
        b.box(hw + 0.6f, 3.2f, 0f, 1.2f, 6.4f, 20.02f)
        // vaulted ceiling: three slanted slabs
        b.box(0f, 8.1f, 0f, 12f, 0.8f, 20.02f)
        b.color(0xFF7A7872.toInt(), 0f, 0, 0.1f)
        b.taperSlab(-hw, 6.4f, -6f, 7.7f, 20.02f)
        b.taperSlab(hw, 6.4f, 6f, 7.7f, 20.02f)
        // white tiled lower band and kerbs
        b.color(0xFFDADCD8.toInt(), 0f, 0, 0.45f)
        b.box(-hw + 0.02f, 1.1f, 0f, 0.06f, 2.2f, 20.02f)
        b.box(hw - 0.02f, 1.1f, 0f, 0.06f, 2.2f, 20.02f)
        b.color(0xFF505256.toInt(), 0f, 0, 0.1f)
        b.box(-hw + 0.4f, 0.15f, 0f, 0.8f, 0.3f, 20.02f)
        b.box(hw - 0.4f, 0.15f, 0f, 0.8f, 0.3f, 20.02f)
        // sodium lamp strips (always lit) + emergency signs
        b.color(0xFFFFC27A.toInt(), 0f, 5, 0f)
        for (k in 0 until 4) {
            val z = -7.5f + k * 5f
            b.box(-hw + 0.08f, 5.9f, z, 0.1f, 0.18f, 2.2f)
            b.box(hw - 0.08f, 5.9f, z, 0.1f, 0.18f, 2.2f)
        }
        b.color(0xFF19C46A.toInt(), 0f, 5, 0f)
        b.box(-hw + 0.06f, 2.6f, 4f, 0.05f, 0.35f, 0.7f)
        return b.build()
    }

    /** Tunnel portal facade with the hillside around it; the opening faces +Z. */
    fun tunnelPortal(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF6F6D68.toInt(), 0f, 0, 0.12f)
        b.box(-15.6f, 6f, 0f, 12f, 12f, 1.6f)
        b.box(15.6f, 6f, 0f, 12f, 12f, 1.6f)
        b.box(0f, 10.4f, 0f, 19.2f, 3.2f, 1.6f)
        b.color(0xFFF2C230.toInt(), 0f, 0, 0.2f)
        b.box(0f, 8.62f, 0.82f, 19.2f, 0.36f, 0.05f)
        b.color(0xFF3A5A34.toInt(), 0f, 0, 0.05f)
        // hill mass over and around the portal
        b.blob(0f, 17f, -10f, 34f, 8f, 14f, 6, 12, 0.18f, 11)
        b.blob(-30f, 6f, -6f, 16f, 10f, 12f, 5, 10, 0.2f, 12)
        b.blob(30f, 6f, -6f, 16f, 10f, 12f, 5, 10, 0.2f, 13)
        return b.build()
    }

    /** 20 m bridge deck section: parapets, steel truss and piers down to the water. */
    fun bridgeSection(): Mesh {
        val b = MeshBuilder()
        val hw = 9.4f
        // deck slab: its top stays 25 cm under the road surface (the road mesh is the driving surface),
        // so the two never share a plane and cannot z-fight
        b.color(0xFF77746D.toInt(), 0f, 0, 0.1f)
        b.box(0f, -1.25f, 0f, 2f * hw + 1f, 2.0f, 20f)
        // raised edge beams / walkways from the road edge to the outside of the deck
        b.color(0xFFA9A69E.toInt(), 0f, 0, 0.15f)
        b.box(-(hw), -0.91f, 0f, 1.0f, 2.18f, 20f)
        b.box(hw, -0.91f, 0f, 1.0f, 2.18f, 20f)
        // parapets standing on the walkways
        b.color(0xFFB9B6AE.toInt(), 0f, 0, 0.2f)
        b.box(-(hw + 0.25f), 0.73f, 0f, 0.4f, 1.1f, 20f)
        b.box(hw + 0.25f, 0.73f, 0f, 0.4f, 1.1f, 20f)
        // expansion joint plates at the segment ends (steel, flush with the walkway)
        b.color(0xFF3A3C40.toInt(), 0f, 0, 0.6f)
        b.box(-hw, 0.185f, -9.95f, 1.0f, 0.01f, 0.1f)
        b.box(hw, 0.185f, -9.95f, 1.0f, 0.01f, 0.1f)
        // truss: verticals and diagonals in painted steel
        b.color(0xFFB8322A.toInt(), 0f, 0, 0.55f)
        for (sd in intArrayOf(-1, 1)) {
            val x = sd * (hw + 0.25f)
            b.box(x, 3.6f, -10f, 0.45f, 7.2f, 0.45f)
            b.box(x, 7.2f, 0f, 0.5f, 0.5f, 20.02f)
            b.slantZ(x, 0.4f, -10f, 7.2f, 10f, 0.35f)
        }
        b.box(0f, 7.2f, -10f, 2f * hw + 1.6f, 0.4f, 0.4f)
        // pier
        b.color(0xFF8C8A84.toInt(), 0f, 0, 0.1f)
        b.box(0f, -9f, -10f, 6f, 16f, 3f)
        return b.build()
    }

    /** Big still water plane under bridges and along the coast. */
    fun water(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF1C4A66.toInt(), 0f, 0, 0.95f)
        // unit width along +X (scaled per instance), 400 m along Z, gridded for depth precision
        var z = -200f
        while (z < 200f) {
            var x = 0f
            while (x < 1f) {
                b.planeY(x, z, x + 0.125f, z + 50f, 0f)
                x += 0.125f
            }
            z += 50f
        }
        return b.build()
    }

    /** Gas station: canopy over pumps, shop with lit windows and a price pylon. Road on -X side. */
    fun gasStation(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF34373D.toInt(), 0f, 0, 0.3f)
        b.planeY(-5.3f, -22f, 22f, 22f, 0.03f)
        b.color(0xFFE8E8EA.toInt(), 0f, 0, 0.4f)
        for (px in floatArrayOf(-1f, 9f)) for (pz in floatArrayOf(-7f, 7f)) b.box(px, 2.7f, pz, 0.45f, 5.4f, 0.45f)
        b.color(0xFFD62828.toInt(), 0f, 0, 0.5f)
        b.box(4f, 5.75f, 0f, 13f, 0.7f, 18f)
        b.color(0xFFFFFFFF.toInt(), 0f, 5, 0f)
        b.box(4f, 5.38f, 0f, 11f, 0.04f, 15f)
        b.color(0xFF2A2D33.toInt(), 0f, 0, 0.3f)
        for (pz in floatArrayOf(-4f, 4f)) {
            b.box(4f, 0.12f, pz, 1.4f, 0.24f, 3.4f)
            b.box(4f, 1.0f, pz - 0.8f, 0.6f, 1.6f, 0.7f)
            b.box(4f, 1.0f, pz + 0.8f, 0.6f, 1.6f, 0.7f)
        }
        b.color(0xFF35E07A.toInt(), 0f, 5, 0f)
        for (pz in floatArrayOf(-4.8f, -3.2f, 3.2f, 4.8f)) b.box(3.68f, 1.4f, pz, 0.02f, 0.3f, 0.4f)
        // shop
        b.color(0xFFD8D2C4.toInt(), 0f, 0, 0.1f)
        b.box(16f, 2.2f, 0f, 9f, 4.4f, 14f)
        b.color(0xFFFFE2A8.toInt(), 0f, 1, 0.6f)
        b.box(11.47f, 1.6f, 0f, 0.05f, 2.2f, 10f)
        b.color(0xFFD62828.toInt(), 0f, 0, 0.4f)
        b.box(16f, 4.6f, 0f, 9.2f, 0.4f, 14.2f)
        // pylon
        b.color(0xFF2A2D33.toInt(), 0f, 0, 0.3f)
        b.box(-4f, 4f, -14f, 0.5f, 8f, 0.5f)
        b.color(0xFFD62828.toInt(), 0f, 1, 0.3f)
        b.box(-4f, 8.4f, -14f, 2.6f, 2.4f, 0.5f)
        b.color(0xFFFFF4DA.toInt(), 0f, 5, 0f)
        b.box(-4f, 7.6f, -13.73f, 2.0f, 0.5f, 0.02f)
        return b.build()
    }

    /** Open-air parking lot with markings and lamp posts. Road on -X side. */
    fun parkingLot(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF2C2E33.toInt(), 0f, 0, 0.25f)
        b.planeY(-3f, -28f, 30f, 28f, 0.03f)
        b.color(0xFFE8E8E8.toInt(), 0f, 0, 0.2f)
        for (k in 0..9) {
            val z = -25f + k * 5.5f
            b.box(9f, 0.045f, z, 6f, 0.02f, 0.14f)
            b.box(21f, 0.045f, z, 6f, 0.02f, 0.14f)
        }
        b.box(15f, 0.045f, 0f, 0.14f, 0.02f, 50f)
        b.color(0xFF5A6068.toInt(), 0f, 0, 0.3f)
        for (pz in floatArrayOf(-20f, 0f, 20f)) {
            b.box(15f, 3.5f, pz, 0.25f, 7f, 0.25f)
            b.box(15f, 7f, pz, 3.4f, 0.2f, 0.4f)
        }
        b.color(0xFFFFE0A6.toInt(), 0f, 1, 0f)
        for (pz in floatArrayOf(-20f, 0f, 20f)) b.box(15f, 6.88f, pz, 3f, 0.04f, 0.3f)
        // kerb island trees planters
        b.color(0xFF8A8A84.toInt(), 0f, 0, 0.1f)
        b.box(27.5f, 0.2f, 0f, 1f, 0.4f, 50f)
        return b.build()
    }

    /** Car dealership: glass showroom, logo tower and a forecourt. Road on -X side. */
    fun dealership(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF505358.toInt(), 0f, 0, 0.5f)
        b.planeY(-4f, -24f, 32f, 24f, 0.03f)
        b.color(0xFFE6E8EC.toInt(), 0f, 0, 0.5f)
        b.box(22f, 6.6f, 0f, 18f, 0.6f, 30f)
        b.box(22f, 0.15f, 0f, 18f, 0.3f, 30f)
        for (pz in floatArrayOf(-15f, -5f, 5f, 15f)) b.box(13.2f, 3.3f, pz, 0.3f, 6.6f, 0.3f)
        // illuminated glass front (cool white, always on)
        b.color(0xFF9FC8E8.toInt(), 0f, 5, 0.9f)
        for (pz in floatArrayOf(-10f, 0f, 10f)) b.box(13.25f, 3.3f, pz, 0.05f, 6f, 9.6f)
        b.color(0xFF0C1420.toInt(), 0f, 0, 0.9f)
        b.box(31f, 3.3f, 0f, 0.3f, 6.6f, 30f)
        // logo tower
        b.color(0xFF1E2228.toInt(), 0f, 0, 0.5f)
        b.box(10f, 6f, -19f, 2f, 12f, 2f)
        b.color(0xFF00E5FF.toInt(), 0f, 5, 0f)
        b.box(10f, 10.5f, -17.98f, 1.6f, 1.6f, 0.04f)
        b.color(0xFFFF2D95.toInt(), 0f, 5, 0f)
        b.box(8.98f, 10.5f, -19f, 0.04f, 1.6f, 1.6f)
        // flag poles along the road
        b.color(0xFFC0C4CA.toInt(), 0f, 0, 0.7f)
        for (pz in floatArrayOf(-12f, -4f, 4f, 12f)) b.box(-2f, 4f, pz, 0.12f, 8f, 0.12f)
        b.color(0xFFD62828.toInt(), 0f, 0, 0.2f)
        for (pz in floatArrayOf(-12f, 4f)) b.box(-2f, 7f, pz + 0.8f, 0.04f, 1.6f, 1.5f)
        b.color(0xFF1C3F8A.toInt(), 0f, 0, 0.2f)
        for (pz in floatArrayOf(-4f, 12f)) b.box(-2f, 7f, pz + 0.8f, 0.04f, 1.6f, 1.5f)
        return b.build()
    }

    /** Industrial props: warehouse hall (scaled per instance), tall chimney and a storage tank. */
    fun warehouse(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 1f, 0, 0.25f)
        b.box(0f, 0.4f, 0f, 1f, 0.8f, 1f)
        b.color(0xFF6A6E74.toInt(), 0f, 0, 0.5f)
        b.taperRoof(0f, 0.8f, 0f, 1.02f, 0.2f, 1.02f)
        b.color(0xFF2A2D33.toInt(), 0f, 0, 0.2f)
        b.box(0.505f, 0.26f, 0f, 0.01f, 0.5f, 0.35f)
        b.color(0xFFFFE2A8.toInt(), 0f, 1, 0.2f)
        b.box(0.506f, 0.7f, 0f, 0.01f, 0.05f, 0.8f)
        return b.build()
    }

    fun chimney(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF8E5A48.toInt(), 0f, 0, 0.1f)
        b.cylinderY(0f, 0f, 0f, 1.6f, 1.0f, 34f, 12)
        b.color(0xFFE8E8EA.toInt(), 0f, 0, 0.2f)
        b.cylinderY(0f, 26f, 0f, 1.22f, 1.18f, 1.6f, 12, false)
        b.cylinderY(0f, 30f, 0f, 1.12f, 1.08f, 1.6f, 12, false)
        b.color(0xFFFF2020.toInt(), 0f, 5, 0f)
        b.box(0f, 34.1f, 0f, 0.3f, 0.3f, 0.3f)
        return b.build()
    }

    fun tank(): Mesh {
        val b = MeshBuilder()
        b.color(0xFFD9DCE0.toInt(), 0f, 0, 0.6f)
        b.cylinderY(0f, 0f, 0f, 1f, 1f, 1f, 18)
        b.color(0xFF8A8E94.toInt(), 0f, 0, 0.3f)
        b.cylinderY(0f, 1f, 0f, 1f, 0.2f, 0.18f, 18)
        return b.build()
    }

    /** Palm tree for the coast. */
    fun palm(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF8A6A48.toInt(), 0f, 0, 0.05f)
        for (k in 0 until 6) {
            val y = k * 1.3f
            b.cylinderY(k * 0.12f, y, 0f, 0.26f - k * 0.02f, 0.24f - k * 0.02f, 1.32f, 7, false)
        }
        b.color(0xFF2F7A3A.toInt(), 0f, 0, 0.15f)
        val top = 7.8f
        for (k in 0 until 7) {
            val a = k / 7f * 6.283f
            val dx = cos(a); val dz = sin(a)
            b.quad(0.72f, top, 0f,
                0.72f + dx * 3.6f - dz * 0.5f, top - 1.4f, dz * 3.6f + dx * 0.5f,
                0.72f + dx * 3.6f + dz * 0.5f, top - 1.4f, dz * 3.6f - dx * 0.5f,
                0.72f, top + 0.05f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 1f)
            b.quad(0.72f, top + 0.05f, 0f,
                0.72f + dx * 3.6f + dz * 0.5f, top - 1.4f, dz * 3.6f - dx * 0.5f,
                0.72f + dx * 3.6f - dz * 0.5f, top - 1.4f, dz * 3.6f + dx * 0.5f,
                0.72f, top, 0f, 0f, -1f, 0f, 0f, 0f, 1f, 1f)
        }
        return b.build()
    }

    /** Distant mountain ring (drawn around the camera, tinted per environment). */
    fun mountains(seed: Int): Mesh {
        val b = MeshBuilder()
        val segs = 72
        val radius = 1100f
        for (layer in 0..1) {
            val rad = radius - layer * 260f
            val shade = if (layer == 0) 0.75f else 1f
            for (i in 0 until segs) {
                val a0 = (i.toFloat() / segs) * Math.PI.toFloat() * 2f
                val a1 = ((i + 1).toFloat() / segs) * Math.PI.toFloat() * 2f
                val h0 = height(i, seed + layer * 31, layer)
                val h1 = height((i + 1) % segs, seed + layer * 31, layer)
                val x0 = cos(a0) * rad; val z0 = sin(a0) * rad
                val x1 = cos(a1) * rad; val z1 = sin(a1) * rad
                b.colorF(shade * 0.82f, shade * 0.82f, shade * 0.82f, 1f, 0, 0f)
                val nx = -(x0 + x1) / (2 * rad); val nz = -(z0 + z1) / (2 * rad)
                val v0 = b.vertex(x0, -20f, z0, nx, 0.4f, nz, 0f, 0f)
                val v1 = b.vertex(x1, -20f, z1, nx, 0.4f, nz, 0f, 0f)
                b.colorF(shade, shade, shade, 1f, 0, 0f)
                val v2 = b.vertex(x1, h1, z1, nx, 0.6f, nz, 0f, 0f)
                val v3 = b.vertex(x0, h0, z0, nx, 0.6f, nz, 0f, 0f)
                // faces inward (towards the camera at the center)
                b.tri(v0, v1, v2); b.tri(v0, v2, v3)
            }
        }
        return b.build()
    }

    private fun height(i: Int, seed: Int, layer: Int): Float {
        var h = 0f
        var amp = if (layer == 0) 190f else 110f
        var freq = 1
        for (o in 0 until 4) {
            val p = (i * freq) / 6f
            val i0 = p.toInt()
            val f = p - i0
            val n0 = hashF(i0 + seed * 97 + o * 13)
            val n1 = hashF(i0 + 1 + seed * 97 + o * 13)
            val t = f * f * (3 - 2 * f)
            h += (n0 + (n1 - n0) * t) * amp
            amp *= 0.5f
            freq *= 2
        }
        return h + 20f
    }

    private fun hashF(n: Int): Float {
        var x = n * 1103515245 + 12345
        x = x xor (x ushr 16)
        x *= 0x45d9f3b
        x = x xor (x ushr 16)
        return (x and 0xFFFF) / 65535f
    }

    /** Road strip (relative to the player). UV.x spans the full road width. */
    fun road(halfWidth: Float): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 0f, 0, 0.35f)
        // split in segments along Z for better depth interpolation on some GPUs
        var z = -640f
        while (z < 80f) {
            b.planeY(-halfWidth, z, halfWidth, z + 40f, 0f, 0f, 0f, 1f, 1f)
            z += 40f
        }
        return b.build()
    }

    fun ground(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 0f, 0, 0.02f)
        val s = 1400f
        // 6 cm under the road: far enough apart for 16-bit depth buffers at the near distances
        b.planeY(-s, -s, s, s, -0.06f)
        return b.build()
    }

    /** 20 m of paved sidewalk (top surface only; textured in world space, side +X, mirrored by yaw). */
    fun sidewalk(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 0f, 0, 0.12f)
        b.planeY(SW_IN + 0.25f, -10f, SW_OUT, 10f, 0.16f)
        return b.build()
    }

    /** Kerb stones, outer edge and a little street furniture for one 20 m sidewalk piece. */
    fun curb(): Mesh {
        val b = MeshBuilder()
        b.color(0xFFC9C6BE.toInt(), 0f, 0, 0.15f)
        // kerb with a slightly chamfered top edge facing the road
        b.box(SW_IN + 0.135f, 0.05f, 0f, 0.23f, 0.22f, 20f)
        b.taper(SW_IN, SW_IN + 0.04f, -10f, 10f, -0.06f, SW_IN + 0.03f, SW_IN + 0.04f, -10f, 10f, 0.15f, bottom = false)
        b.color(0xFF9C9992.toInt(), 0f, 0, 0.1f)
        b.box(SW_OUT + 0.05f, 0.05f, 0f, 0.1f, 0.22f, 20f)
        // dark joints between kerb stones every 2 m
        b.color(0xFF55534E.toInt(), 0f, 0, 0.05f)
        var z = -9f
        while (z < 10f) { b.box(SW_IN + 0.135f, 0.05f, z, 0.235f, 0.225f, 0.025f); z += 2f }
        // street furniture: bollards, a litter bin and a fire hydrant
        b.color(0xFF2B2F36.toInt(), 0f, 0, 0.4f)
        for (bz in floatArrayOf(-3f, -1.5f)) b.cylinderY(SW_IN + 0.6f, 0.16f, bz, 0.08f, 0.07f, 0.85f, 8)
        b.color(0xFF2E5E3A.toInt(), 0f, 0, 0.3f)
        b.cylinderY(SW_IN + 0.7f, 0.16f, 4f, 0.24f, 0.26f, 0.9f, 10)
        b.color(0xFF15171A.toInt(), 0f, 0, 0.2f)
        b.cylinderY(SW_IN + 0.7f, 1.06f, 4f, 0.27f, 0.27f, 0.05f, 10)
        b.color(0xFFC62828.toInt(), 0f, 0, 0.5f)
        b.cylinderY(SW_IN + 0.55f, 0.16f, 8.5f, 0.12f, 0.1f, 0.62f, 8)
        b.cylinderY(SW_IN + 0.55f, 0.78f, 8.5f, 0.1f, 0.03f, 0.1f, 8)
        b.box(SW_IN + 0.55f, 0.55f, 8.5f, 0.36f, 0.08f, 0.08f)
        return b.build()
    }

    // ------------------------------------------------------------------ v2.1 open-world city props
    /**
     * Detached house, footprint 1 x 1 (scaled per instance to the lot), real height in metres.
     * Front door faces -Z. Walls take the instance tint, windows glow at night (emissive 1).
     */
    fun house(storeys: Int): Mesh {
        val b = MeshBuilder()
        val h = 3.0f * storeys
        b.color(WHITE, 1f, 0, 0.12f)
        b.box(0f, h / 2f, 0f, 1f, h, 1f)
        // plinth
        b.color(0xFF8C8478.toInt(), 0f, 0, 0.08f)
        b.box(0f, 0.25f, 0f, 1.02f, 0.5f, 1.02f)
        // gable roof, ridge parallel to the street, eaves overhang
        b.color(0xFF8A3A2C.toInt(), 0f, 0, 0.2f)
        b.taper(-0.56f, 0.56f, -0.58f, 0.58f, h, -0.56f, 0.56f, -0.01f, 0.01f, h + 2.2f)
        b.color(0xFFECE6DA.toInt(), 0f, 0, 0.1f)
        b.box(0f, h + 0.06f, 0f, 1.04f, 0.12f, 1.06f)
        // door with canopy and step
        b.color(0xFF5A3A26.toInt(), 0f, 0, 0.25f)
        b.box(0.24f, 1.05f, -0.505f, 0.1f, 2.1f, 0.01f)
        b.color(0xFF6E6A64.toInt(), 0f, 0, 0.1f)
        b.box(0.24f, 0.1f, -0.56f, 0.16f, 0.2f, 0.1f)
        b.box(0.24f, 2.3f, -0.55f, 0.16f, 0.08f, 0.1f)
        // windows: dark glass by day, warm light at night
        for (st in 0 until storeys) {
            val y = 1.55f + st * 3f
            for (wx in floatArrayOf(-0.28f, 0.0f)) {
                if (st == 0 && wx == 0.0f) continue
                b.color(0xFFEDE7DA.toInt(), 0f, 0, 0.1f)
                b.box(wx, y, -0.504f, 0.15f, 1.35f, 0.006f)
                b.color(0xFF2A3644.toInt(), 0f, 1, 0.7f)
                b.box(wx, y, -0.508f, 0.12f, 1.15f, 0.006f)
            }
            if (st > 0) {
                b.color(0xFFEDE7DA.toInt(), 0f, 0, 0.1f); b.box(0.24f, y, -0.504f, 0.15f, 1.35f, 0.006f)
                b.color(0xFF2A3644.toInt(), 0f, 1, 0.7f); b.box(0.24f, y, -0.508f, 0.12f, 1.15f, 0.006f)
            }
            for (wz in floatArrayOf(-0.2f, 0.2f)) for (sd in intArrayOf(-1, 1)) {
                b.color(0xFF2A3644.toInt(), 0f, 1, 0.7f)
                b.box(sd * 0.504f, y, wz, 0.006f, 1.15f, 0.14f)
            }
            for (wx in floatArrayOf(-0.25f, 0.25f)) {
                b.color(0xFF2A3644.toInt(), 0f, 1, 0.7f)
                b.box(wx, y, 0.504f, 0.14f, 1.15f, 0.006f)
            }
        }
        // v3: window sills, a balcony with railing on two-storey houses, a split A/C unit on the side
        b.color(0xFFD8D2C6.toInt(), 0f, 0, 0.1f)
        for (st in 0 until storeys) for (wx in floatArrayOf(-0.28f, 0.0f, 0.24f)) {
            if (st == 0 && wx != -0.28f) continue
            b.box(wx, 0.86f + st * 3f, -0.515f, 0.17f, 0.07f, 0.03f)
        }
        if (storeys >= 2) {
            b.color(0xFFCFC8BB.toInt(), 0f, 0, 0.1f)
            b.box(0.12f, 3.02f, -0.545f, 0.42f, 0.14f, 0.09f)
            b.color(0xFF2E3238.toInt(), 0f, 0, 0.5f)
            b.box(0.12f, 3.95f, -0.588f, 0.42f, 0.05f, 0.008f)
            b.box(-0.09f, 3.5f, -0.545f, 0.008f, 0.95f, 0.09f)
            b.box(0.33f, 3.5f, -0.545f, 0.008f, 0.95f, 0.09f)
            for (k in 0 until 9) b.box(-0.07f + k * 0.0475f, 3.5f, -0.588f, 0.006f, 0.9f, 0.006f)
        }
        b.color(0xFFE9EAEA.toInt(), 0f, 0, 0.3f)
        b.box(0.53f, 2.2f, 0.25f, 0.06f, 0.6f, 0.16f)
        b.color(0xFF3A3E44.toInt(), 0f, 0, 0.3f)
        b.box(0.561f, 2.2f, 0.25f, 0.004f, 0.36f, 0.07f)
        // chimney
        b.color(0xFF7A5446.toInt(), 0f, 0, 0.08f)
        b.box(-0.3f, h + 1.7f, 0.2f, 0.07f, 1.8f, 0.07f)
        return b.build()
    }

    /** Car repair garage: workshop with three roll-up doors facing -Z, office and a sign. Real metres. */
    fun garage(): Mesh {
        val b = MeshBuilder()
        b.color(0xFFB9B4AA.toInt(), 0f, 0, 0.15f)
        b.box(0f, 3.5f, 5.5f, 24f, 7f, 11f)
        b.color(0xFF5E6168.toInt(), 0f, 0, 0.35f)
        b.box(0f, 7.15f, 5.5f, 24.4f, 0.3f, 11.4f)
        for (k in 0 until 3) {
            val x = -7f + k * 6.4f
            b.color(0xFF8E959E.toInt(), 0f, 0, 0.5f)
            b.box(x, 2.1f, -0.03f, 4.6f, 4.2f, 0.06f)
            b.color(0xFF6C727A.toInt(), 0f, 0, 0.3f)
            var y = 0.4f
            while (y < 4.2f) { b.box(x, y, -0.07f, 4.6f, 0.05f, 0.02f); y += 0.42f }
            b.color(0xFFF2C230.toInt(), 0f, 0, 0.2f)
            b.box(x - 2.45f, 2.1f, -0.06f, 0.18f, 4.2f, 0.1f)
            b.box(x + 2.45f, 2.1f, -0.06f, 0.18f, 4.2f, 0.1f)
        }
        // office glass + door
        b.color(0xFF2A3644.toInt(), 0f, 1, 0.8f)
        b.box(10.2f, 2.0f, -0.04f, 2.8f, 2.4f, 0.04f)
        // sign board with lit letters band
        b.color(0xFF1C3D6E.toInt(), 0f, 0, 0.3f)
        b.box(0f, 6.1f, -0.15f, 14f, 1.4f, 0.3f)
        b.color(0xFFFFE08A.toInt(), 0f, 5, 0f)
        b.box(0f, 6.1f, -0.32f, 10f, 0.35f, 0.04f)
        // oil drums and a tyre stack beside the doors
        b.color(0xFF2F6E3E.toInt(), 0f, 0, 0.3f)
        b.cylinderY(-11.2f, 0f, -1.4f, 0.32f, 0.32f, 0.95f, 10)
        b.cylinderY(-10.4f, 0f, -1.2f, 0.32f, 0.32f, 0.95f, 10)
        b.color(0xFF18191B.toInt(), 0f, 0, 0.15f)
        for (k in 0 until 4) b.cylinderY(11.8f, k * 0.24f, -1.3f, 0.36f, 0.36f, 0.22f, 12)
        return b.build()
    }

    /** Traffic signal on a mast arm. Pole at the origin, arm over the road towards -X, heads face +Z. */
    fun trafficLight(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF3A3D42.toInt(), 0f, 0, 0.4f)
        b.cylinderY(0f, 0f, 0f, 0.11f, 0.09f, 6.0f, 8)
        b.box(-1.9f, 5.85f, 0f, 3.8f, 0.12f, 0.12f)
        for (hx in floatArrayOf(-3.5f, 0f)) {
            val y = if (hx == 0f) 2.9f else 5.0f
            b.color(0xFF17181A.toInt(), 0f, 0, 0.3f)
            b.box(hx, y, 0.05f, 0.36f, 1.15f, 0.3f)
            b.color(0xFFF2C230.toInt(), 0f, 0, 0.15f)
            b.box(hx, y, -0.12f, 0.5f, 1.3f, 0.04f)
            // dark lenses (the lit one is drawn on top as its own instance)
            b.color(0xFF2A2C30.toInt(), 0f, 0, 0.8f)
            for (k in 0 until 3) b.box(hx, y + 0.36f - k * 0.36f, 0.205f, 0.22f, 0.22f, 0.02f)
            // visors
            b.color(0xFF101113.toInt(), 0f, 0, 0.2f)
            for (k in 0 until 3) b.box(hx, y + 0.48f - k * 0.36f, 0.3f, 0.26f, 0.03f, 0.18f)
        }
        // push button box for pedestrians
        b.color(0xFFF2C230.toInt(), 0f, 0, 0.2f)
        b.box(0f, 1.1f, 0.12f, 0.14f, 0.22f, 0.08f)
        return b.build()
    }

    /** One lit signal lens (instance tint = colour, always emissive). */
    fun signalLens(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 1f, 5, 0f)
        b.box(0f, 0f, 0f, 0.2f, 0.2f, 0.03f)
        return b.build()
    }

    /** Park bench facing +Z. */
    fun bench(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF2B2E33.toInt(), 0f, 0, 0.4f)
        for (x in floatArrayOf(-0.8f, 0.8f)) { b.box(x, 0.22f, 0f, 0.06f, 0.44f, 0.45f); b.box(x, 0.65f, -0.2f, 0.06f, 0.5f, 0.06f) }
        b.color(0xFF8A5A34.toInt(), 0f, 0, 0.15f)
        for (k in 0 until 3) b.box(0f, 0.46f, -0.15f + k * 0.15f, 1.8f, 0.04f, 0.12f)
        for (k in 0 until 2) b.box(0f, 0.65f + k * 0.18f, -0.22f, 1.8f, 0.12f, 0.03f)
        return b.build()
    }

    /** Park pond: unit footprint water surface with a stone rim (scaled per instance). */
    fun pond(): Mesh {
        val b = MeshBuilder()
        b.color(0xFF9A968C.toInt(), 0f, 0, 0.1f)
        b.box(0f, 0.12f, -0.5f, 1.02f, 0.24f, 0.03f)
        b.box(0f, 0.12f, 0.5f, 1.02f, 0.24f, 0.03f)
        b.box(-0.5f, 0.12f, 0f, 0.02f, 0.24f, 1.0f)
        b.box(0.5f, 0.12f, 0f, 0.02f, 0.24f, 1.0f)
        b.color(0xFF22506A.toInt(), 0f, 0, 0.95f)
        b.planeY(-0.5f, -0.5f, 0.5f, 0.5f, 0.2f)
        return b.build()
    }

    private const val SW_IN = 8.9f
    private const val SW_OUT = 13.0f

    fun shadowDecal(): Mesh {
        val b = MeshBuilder()
        b.color(WHITE, 0f, 0, 0f)
        b.planeY(-0.5f, -0.5f, 0.5f, 0.5f, 0.025f, 0f, 0f, 1f, 1f)
        return b.build()
    }

    /** Garage showroom turntable with neon ring. */
    fun showroom(): Mesh {
        val b = MeshBuilder()
        val segs = 48
        b.color(0xFF0E1220.toInt(), 0f, 0, 0.9f)
        diskY(b, 0f, 0.0f, 0f, 4.2f, segs)
        b.color(0xFF00E5FF.toInt(), 0f, 5, 0f)
        ringY(b, 0.01f, 4.2f, 4.45f, segs)
        b.color(0xFFFF2D95.toInt(), 0f, 5, 0f)
        ringY(b, 0.012f, 5.6f, 5.7f, segs)
        b.color(0xFF070910.toInt(), 0f, 0, 0.6f)
        diskY(b, 0f, -0.01f, 0f, 60f, segs)
        return b.build()
    }

    private fun diskY(b: MeshBuilder, cx: Float, y: Float, cz: Float, r: Float, segs: Int) {
        val c = b.vertex(cx, y, cz, 0f, 1f, 0f, 0.5f, 0.5f)
        val base = b.vertexCount
        for (i in 0..segs) {
            val a = (i.toFloat() / segs) * Math.PI.toFloat() * 2f
            b.vertex(cx + cos(a) * r, y, cz + sin(a) * r, 0f, 1f, 0f, 0f, 0f)
        }
        for (i in 0 until segs) b.tri(c, base + i + 1, base + i)
    }

    private fun ringY(b: MeshBuilder, y: Float, r0: Float, r1: Float, segs: Int) {
        val base = b.vertexCount
        for (i in 0..segs) {
            val a = (i.toFloat() / segs) * Math.PI.toFloat() * 2f
            b.vertex(cos(a) * r0, y, sin(a) * r0, 0f, 1f, 0f, 0f, 0f)
            b.vertex(cos(a) * r1, y, sin(a) * r1, 0f, 1f, 0f, 0f, 0f)
        }
        for (i in 0 until segs) {
            val a = base + i * 2
            b.tri(a, a + 3, a + 1); b.tri(a, a + 2, a + 3)
        }
    }
}
