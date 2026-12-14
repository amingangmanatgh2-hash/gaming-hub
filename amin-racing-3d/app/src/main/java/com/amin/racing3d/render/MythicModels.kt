package com.amin.racing3d.render

import com.amin.racing3d.game.GameData
import com.amin.racing3d.render.Models.CHROME
import com.amin.racing3d.render.Models.DARK
import com.amin.racing3d.render.Models.HEAD
import com.amin.racing3d.render.Models.TAIL
import com.amin.racing3d.render.Models.Shell
import com.amin.racing3d.render.Models.archesAndUnder
import com.amin.racing3d.render.Models.blinkers
import com.amin.racing3d.render.Models.interior
import com.amin.racing3d.render.Models.mirrors
import com.amin.racing3d.render.Models.paint
import com.amin.racing3d.render.Models.shell
import kotlin.math.sqrt

/**
 * The 15 mythic cars (gift-code rewards, level 1..15). Every level is its own design: its own
 * lofted body proportions (the dimensions come from its CarSpec), cabin type (coupe, fighter
 * canopy, open speedster, tall off-road cab), aero package, light signature, exhaust layout and
 * accent colour. Procedural like every other model in the game — no external files.
 */
object MythicModels {

    private const val CABIN_COUPE = 0
    private const val CABIN_CANOPY = 1
    private const val CABIN_OPEN = 2
    private const val CABIN_TALL = 3

    private const val WING_NONE = 0
    private const val WING_LIP = 1
    private const val WING_SWAN = 2
    private const val WING_TWIN = 3
    private const val WING_DELTA = 4

    private const val LIGHT_SLIM = 0
    private const val LIGHT_QUAD = 1
    private const val LIGHT_BAR = 2
    private const val LIGHT_BLADES = 3

    private const val EXH_TWIN = 0
    private const val EXH_QUAD = 1
    private const val EXH_SIDE = 2
    private const val EXH_ELECTRIC = 3

    private class P(
        val sill: Float, val belt: Float, val noseTop: Float, val tailTop: Float,
        val noseRound: Float, val tailRound: Float, val noseMinW: Float, val tailMinW: Float,
        val tumble: Float, val bulge: Float, val flare: Float,
        /** axles at -l*wf and +l*wr */
        val wf: Float, val wr: Float,
        /** glasshouse from -l*cabF to +l*cabR */
        val cabF: Float, val cabR: Float, val roof: Float, val cabin: Int,
        val wing: Int, val lights: Int, val exhaust: Int,
        /** emissive accent (always lit) and fixed trim colour */
        val neon: Int, val accent: Int,
        val fin: Boolean = false, val spine: Int = 0, val pods: Boolean = false,
        /** 0 none, 1 roof/air-box scoop, 2 supercharger blower through the hood */
        val scoop: Int = 0, val louvres: Int = 0, val boom: Boolean = false,
        val doubleBubble: Boolean = false, val glassRoof: Boolean = false, val offroad: Boolean = false,
        val flames: Boolean = false, val crown: Boolean = false, val facets: Boolean = false
    )

    private val CARBON = 0xFF121317.toInt()
    private val GOLD = 0xFFE0A632.toInt()

    // keep the WING column in sync with GameData.MYTHIC_WING (aftermarket spoilers are hidden on winged cars)
    private val table = arrayOf(
        // 1 Simorgh – wedge hypercar, swan-neck wing, shark fin
        P(0.25f, 0.68f, 0.44f, 0.78f, 0.9f, 0.28f, 0.55f, 0.92f, 0.26f, 0.05f, 0.05f, 0.31f, 0.30f, 0.16f, 0.16f, 1.06f,
            CABIN_COUPE, WING_SWAN, LIGHT_SLIM, EXH_TWIN, 0xFF33E0FF.toInt(), CARBON, fin = true, louvres = 4),
        // 2 Rakhsh – long-hood front-engine grand tourer, double-bubble roof, quad round lamps
        P(0.27f, 0.74f, 0.56f, 0.74f, 0.6f, 0.45f, 0.75f, 0.8f, 0.2f, 0.04f, 0.04f, 0.33f, 0.30f, 0.02f, 0.27f, 1.14f,
            CABIN_COUPE, WING_NONE, LIGHT_QUAD, EXH_QUAD, 0xFFFFB13D.toInt(), CHROME, doubleBubble = true),
        // 3 Tondar – longtail with side pods and a twin-plane wing, vertical light blades
        P(0.24f, 0.67f, 0.43f, 0.76f, 0.85f, 0.55f, 0.6f, 0.74f, 0.27f, 0.06f, 0.06f, 0.30f, 0.24f, 0.15f, 0.09f, 1.04f,
            CABIN_COUPE, WING_TWIN, LIGHT_BLADES, EXH_QUAD, 0xFFB57BFF.toInt(), CARBON, pods = true, louvres = 5),
        // 4 Toofan – open-cockpit speedster with headrest humps and side exhausts
        P(0.26f, 0.7f, 0.5f, 0.74f, 0.7f, 0.35f, 0.7f, 0.88f, 0.22f, 0.05f, 0.05f, 0.31f, 0.31f, 0.13f, 0.12f, 0.98f,
            CABIN_OPEN, WING_NONE, LIGHT_SLIM, EXH_SIDE, 0xFF39FF88.toInt(), CHROME),
        // 5 Shahin – fighter-jet bubble canopy, delta wing between twin tail fins
        P(0.24f, 0.66f, 0.42f, 0.74f, 1.0f, 0.3f, 0.5f, 0.9f, 0.3f, 0.06f, 0.05f, 0.30f, 0.30f, 0.22f, 0.1f, 1.12f,
            CABIN_CANOPY, WING_DELTA, LIGHT_SLIM, EXH_TWIN, 0xFF4FA8FF.toInt(), CARBON, pods = true),
        // 6 Zagros – off-road hyper truck: tall cab, skid plates, fender flares, roof light bar
        P(0.46f, 0.98f, 0.86f, 0.92f, 0.45f, 0.35f, 0.82f, 0.88f, 0.12f, 0.08f, 0.09f, 0.31f, 0.31f, 0.1f, 0.2f, 1.56f,
            CABIN_TALL, WING_NONE, LIGHT_BAR, EXH_TWIN, 0xFFFFA012.toInt(), 0xFF2A2D33.toInt(), offroad = true),
        // 7 Ghoghnoos – phoenix: glowing flame strakes, swan-neck wing, louvred deck
        P(0.25f, 0.69f, 0.45f, 0.79f, 0.85f, 0.3f, 0.55f, 0.8f, 0.26f, 0.06f, 0.05f, 0.31f, 0.29f, 0.15f, 0.15f, 1.06f,
            CABIN_COUPE, WING_SWAN, LIGHT_BLADES, EXH_QUAD, 0xFFFF6A1A.toInt(), CARBON, flames = true, louvres = 6),
        // 8 Homa – wide-body with pods, roof scoop and a delta wing with fins
        P(0.25f, 0.7f, 0.46f, 0.78f, 0.75f, 0.3f, 0.62f, 0.9f, 0.3f, 0.1f, 0.09f, 0.31f, 0.30f, 0.15f, 0.15f, 1.07f,
            CABIN_COUPE, WING_DELTA, LIGHT_QUAD, EXH_QUAD, 0xFFFF4FD8.toInt(), CARBON, pods = true, scoop = 1),
        // 9 Azhdaha – dragon: very long and low, spiked spine, pointed tail, side exhausts
        P(0.23f, 0.64f, 0.4f, 0.7f, 1.0f, 0.6f, 0.5f, 0.55f, 0.24f, 0.07f, 0.06f, 0.32f, 0.26f, 0.13f, 0.1f, 1.0f,
            CABIN_COUPE, WING_NONE, LIGHT_BLADES, EXH_SIDE, 0xFFFF2B2B.toInt(), 0xFF3A0C10.toInt(), spine = 7),
        // 10 Shabdiz – night horse: faceted stealth panels, lip spoiler, long louvre pack
        P(0.24f, 0.67f, 0.42f, 0.75f, 0.8f, 0.25f, 0.6f, 0.94f, 0.34f, 0.03f, 0.04f, 0.31f, 0.30f, 0.16f, 0.14f, 1.03f,
            CABIN_COUPE, WING_LIP, LIGHT_SLIM, EXH_TWIN, 0xFF9B5CFF.toInt(), CARBON, facets = true, louvres = 8),
        // 11 Kaveh – mythic muscle: blower through the hood, quad lamps, side pipes
        P(0.28f, 0.77f, 0.66f, 0.71f, 0.35f, 0.3f, 0.88f, 0.9f, 0.16f, 0.07f, 0.06f, 0.32f, 0.30f, 0.06f, 0.2f, 1.2f,
            CABIN_COUPE, WING_NONE, LIGHT_QUAD, EXH_SIDE, 0xFFFFE14D.toInt(), CHROME, scoop = 2),
        // 12 Damavand – electric hyper GT: panoramic glass roof, full-width light bars, no exhaust
        P(0.25f, 0.7f, 0.47f, 0.76f, 0.8f, 0.35f, 0.62f, 0.86f, 0.2f, 0.03f, 0.04f, 0.31f, 0.30f, 0.12f, 0.24f, 1.1f,
            CABIN_COUPE, WING_NONE, LIGHT_BAR, EXH_ELECTRIC, 0xFF7FE8FF.toInt(), 0xFFDDE3EA.toInt(), glassRoof = true),
        // 13 Tir – arrow: needle-nose prototype, narrow canopy, big shark fin, side pods
        P(0.22f, 0.64f, 0.38f, 0.74f, 1.25f, 0.25f, 0.4f, 0.94f, 0.3f, 0.08f, 0.06f, 0.30f, 0.31f, 0.2f, 0.1f, 1.08f,
            CABIN_CANOPY, WING_SWAN, LIGHT_SLIM, EXH_TWIN, 0xFFB6FF3D.toInt(), CARBON, fin = true, pods = true),
        // 14 Arash – twin-boom tail carrying a twin-plane wing, canopy cockpit
        P(0.24f, 0.66f, 0.42f, 0.72f, 0.95f, 0.3f, 0.5f, 0.86f, 0.28f, 0.07f, 0.06f, 0.30f, 0.30f, 0.21f, 0.08f, 1.1f,
            CABIN_CANOPY, WING_TWIN, LIGHT_BLADES, EXH_QUAD, 0xFF2BE0C8.toInt(), CARBON, boom = true),
        // 15 Jamshid – the crown: gold trim, delta wing with fins, fin, pods, air-box, full light bars
        P(0.25f, 0.69f, 0.45f, 0.79f, 0.85f, 0.28f, 0.58f, 0.92f, 0.28f, 0.08f, 0.07f, 0.31f, 0.30f, 0.16f, 0.15f, 1.07f,
            CABIN_COUPE, WING_DELTA, LIGHT_BAR, EXH_QUAD, 0xFFFFC23D.toInt(), GOLD, fin = true, pods = true, scoop = 1,
            louvres = 6, crown = true)
    )

    fun hasWing(level: Int) = table[level.coerceIn(1, table.size) - 1].wing != WING_NONE

    /**
     * Exhaust outlets (x, y, z triples in car space) of mythic [level], the same points the model
     * uses. Pure maths (no GL), so the game logic can place nitro flames / backfires.
     */
    fun exhaustLocal(level: Int): FloatArray {
        val p = table[level.coerceIn(1, table.size) - 1]
        val spec = GameData.cars[GameData.mythicCarId(level)]
        val l = spec.length; val hw = spec.width / 2; val r = spec.wheelRadius
        val z1 = (l - 0.1f) / 2
        val ye = p.sill + 0.12f
        return when (p.exhaust) {
            EXH_QUAD -> floatArrayOf(-0.23f, ye, z1 + 0.1f, 0.23f, ye, z1 + 0.1f)
            EXH_SIDE -> { val zb = l * p.wr - r - 0.08f; floatArrayOf(-(hw + 0.09f), p.sill + 0.06f, zb + 0.06f, hw + 0.09f, p.sill + 0.06f, zb + 0.06f) }
            EXH_ELECTRIC -> floatArrayOf()
            else -> floatArrayOf(-0.13f, ye, z1 + 0.1f, 0.13f, ye, z1 + 0.1f)
        }
    }

    fun build(level: Int): VehicleModel {
        val p = table[level.coerceIn(1, table.size) - 1]
        val spec = GameData.cars[GameData.mythicCarId(level)]
        val b = MeshBuilder()
        val l = spec.length; val w = spec.width; val hw = w / 2; val r = spec.wheelRadius
        val ls = l - 0.1f
        val z0 = -ls / 2; val z1 = ls / 2
        val zs = floatArrayOf(-l * p.wf, l * p.wr)
        val zCowl = -l * p.cabF; val zDeck = l * p.cabR

        // shell formulas (same as Models.shell) to place details on the surface
        fun hoodY(z: Float): Float { val u = ((z - z0) / (zCowl - z0)).coerceIn(0f, 1f); return p.noseTop + (p.belt - p.noseTop) * (1f - (1f - u) * (1f - u)) }
        fun deckY(z: Float): Float { val u = ((z1 - z) / (z1 - zDeck)).coerceIn(0f, 1f); return p.tailTop + (p.belt - p.tailTop) * (1f - (1f - u) * (1f - u)) }
        fun topY(z: Float) = if (z < zCowl) hoodY(z) else if (z > zDeck) deckY(z) else p.belt
        fun hwAt(z: Float): Float {
            val dF = z - z0; val dR = z1 - z
            val pf = if (dF < p.noseRound) p.noseMinW + (1f - p.noseMinW) * sqrt(maxOf(0f, 1f - (1f - dF / p.noseRound).let { it * it })) else 1f
            val pr = if (dR < p.tailRound) p.tailMinW + (1f - p.tailMinW) * sqrt(maxOf(0f, 1f - (1f - dR / p.tailRound).let { it * it })) else 1f
            return hw * minOf(pf, pr)
        }

        paint(b, 0.9f)
        shell(b, Shell(ls, w, zs, r, sill = p.sill, belt = p.belt, zCowl = zCowl, zDeck = zDeck,
            noseTop = p.noseTop, tailTop = p.tailTop, noseRound = p.noseRound, tailRound = p.tailRound,
            noseMinW = p.noseMinW, tailMinW = p.tailMinW, flare = p.flare, crown = 0.03f, tumble = p.tumble,
            lift = if (p.offroad) 0.12f else 0.04f, archBulge = p.bulge))

        // ---------------------------------------------------------------- cabin
        val ya = p.belt; val yb = p.roof
        val xb = hw - p.tumble - 0.02f
        var roofTopY = yb
        var zt0 = zCowl; var zt1 = zDeck
        when (p.cabin) {
            CABIN_CANOPY -> {
                val xc = xb * 0.74f
                val ym = ya + (yb - ya) * 0.55f
                val zm0 = zCowl + 0.35f; val zm1 = zDeck - 0.12f
                zt0 = zCowl + 0.7f; zt1 = maxOf(zt0 + 0.25f, zDeck - 0.36f)
                b.glass()
                b.taper(-xc, xc, zCowl, zDeck, ya, -xc * 0.95f, xc * 0.95f, zm0, zm1, ym, bottom = false)
                b.taper(-xc * 0.95f, xc * 0.95f, zm0, zm1, ym, -xc * 0.55f, xc * 0.55f, zt0, zt1, yb, bottom = false)
                interior(b, xc, zCowl, zDeck, ya, zm0, zm1, yb - 0.04f, hw)
                // canopy frame: centre spine and a hoop behind the seats
                b.color(p.accent, 0f, 0, 0.7f)
                b.box(0f, yb + 0.006f, (zt0 + zt1) / 2, 0.04f, 0.014f, zt1 - zt0)
                b.taper(-xc * 0.95f, xc * 0.95f, zm1 - 0.03f, zm1 + 0.03f, ym, -xc * 0.55f, xc * 0.55f, zt1 - 0.03f, zt1 + 0.03f, yb + 0.01f, bottom = false)
            }
            CABIN_OPEN -> {
                // windscreen only, low cockpit tub, two headrest humps behind the seats
                val ys = ya + 0.3f
                roofTopY = ya + 0.45f
                zt0 = zCowl + 0.3f; zt1 = zDeck
                b.glass()
                b.taper(-xb, xb, zCowl, zCowl + 0.05f, ya, -xb + 0.1f, xb - 0.1f, zCowl + 0.2f, zCowl + 0.24f, ys, bottom = false)
                b.color(0xFF101114.toInt(), 0.5f, 0, 0.15f)
                b.box(0f, ya + 0.008f, (zCowl + zDeck) / 2, xb * 2f - 0.04f, 0.016f, zDeck - zCowl)
                interior(b, xb, zCowl, zDeck, ya, zt0, zt1, ya + 0.45f, hw)
                paint(b, 0.9f)
                for (sx in floatArrayOf(-1f, 1f)) {
                    val x = sx * xb * 0.45f
                    b.taper(x - 0.2f, x + 0.2f, zDeck - 0.05f, zDeck + 0.9f, deckY(zDeck + 0.3f) - 0.02f,
                        x - 0.13f, x + 0.13f, zDeck + 0.02f, zDeck + 0.3f, ya + 0.36f)
                }
                b.color(CHROME, 0f, 0, 1f)
                b.box(0f, ya + 0.22f, zCowl + 0.12f, xb * 2f - 0.18f, 0.02f, 0.02f)
            }
            CABIN_TALL -> {
                zt0 = zCowl + 0.42f; zt1 = zDeck - 0.08f
                val xt = xb - 0.08f
                b.glass()
                b.taper(-xb, xb, zCowl, zDeck, ya, -xt, xt, zt0, zt1, yb, bottom = false)
                interior(b, xb, zCowl, zDeck, ya, zt0, zt1, yb, hw)
                paint(b, 0.85f)
                b.box(0f, yb + 0.012f, (zt0 + zt1) / 2, xt * 2f + 0.03f, 0.024f, zt1 - zt0 + 0.03f)
                // roof rack + light bar
                b.color(DARK, 0f, 0, 0.3f)
                for (sx in floatArrayOf(-1f, 1f)) b.box(sx * (xt - 0.05f), yb + 0.07f, (zt0 + zt1) / 2, 0.04f, 0.04f, zt1 - zt0 - 0.1f)
                b.box(0f, yb + 0.1f, zt0 + 0.08f, xt * 2f - 0.05f, 0.06f, 0.07f)
                b.color(HEAD, 0f, 1, 1f)
                for (k in -3..3) b.box(k * (xt / 3.6f), yb + 0.1f, zt0 + 0.04f, 0.1f, 0.04f, 0.01f)
                roofTopY = yb + 0.14f
            }
            else -> {
                val rise = yb - ya
                zt0 = zCowl + rise * 1.55f; zt1 = maxOf(zt0 + 0.3f, zDeck - rise * (if (p.doubleBubble) 0.9f else 0.55f))
                val xt = xb - 0.17f
                b.glass()
                b.taper(-xb, xb, zCowl, zDeck, ya, -xt, xt, zt0, zt1, yb, bottom = false)
                interior(b, xb, zCowl, zDeck, ya, zt0, zt1, yb, hw)
                if (p.glassRoof) {
                    // panoramic roof: only a thin frame around the glass
                    b.color(p.accent, 0f, 0, 0.8f)
                    for (sx in floatArrayOf(-1f, 1f)) b.box(sx * (xt - 0.02f), yb + 0.008f, (zt0 + zt1) / 2, 0.05f, 0.016f, zt1 - zt0 + 0.02f)
                    b.box(0f, yb + 0.008f, zt0 + 0.02f, xt * 2f, 0.016f, 0.05f)
                    b.box(0f, yb + 0.008f, zt1 - 0.02f, xt * 2f, 0.016f, 0.05f)
                } else {
                    paint(b, 0.9f)
                    b.box(0f, yb + 0.01f, (zt0 + zt1) / 2, xt * 2f + 0.02f, 0.02f, zt1 - zt0 + 0.02f)
                    if (p.doubleBubble) for (sx in floatArrayOf(-1f, 1f))
                        b.taper(sx * xt * 0.45f - xt * 0.36f, sx * xt * 0.45f + xt * 0.36f, zt0 + 0.05f, zt1 - 0.05f, yb + 0.015f,
                            sx * xt * 0.45f - xt * 0.26f, sx * xt * 0.45f + xt * 0.26f, zt0 + 0.15f, zt1 - 0.12f, yb + 0.05f)
                    roofTopY = yb + 0.02f
                }
            }
        }

        // ---------------------------------------------------------------- body details
        val accentSpec = if (p.accent == GOLD || p.accent == CHROME) 1f else 0.5f
        // splitter, skirts, diffuser
        b.color(CARBON, 0f, 0, 0.5f)
        b.box(0f, p.sill + 0.005f, z0 + 0.12f, hwAt(z0 + 0.12f) * 2f + 0.04f, 0.025f, 0.3f)
        for (sx in floatArrayOf(-1f, 1f)) b.box(sx * (hw + 0.02f), p.sill + 0.02f, (zs[0] + zs[1]) / 2, 0.05f, 0.06f, zs[1] - zs[0] - r * 2.2f)
        for (i in -3..3) b.box(i * 0.19f, p.sill + 0.06f, z1 - 0.02f, 0.02f, 0.13f, 0.28f)

        // emissive sill line in the car's own colour
        b.color(p.neon, 0f, 5, 0.6f)
        for (sx in floatArrayOf(-1f, 1f)) b.box(sx * (hw + 0.047f), p.sill + 0.02f, (zs[0] + zs[1]) / 2, 0.006f, 0.018f, zs[1] - zs[0] - r * 2.4f)

        if (p.pods) {
            val za = zs[0] + r + 0.25f; val zb = zs[1] - r - 0.12f
            for (sx in floatArrayOf(-1f, 1f)) {
                paint(b, 0.9f)
                val xi = sx * (hw - 0.03f); val xo = sx * (hw + 0.07f)
                b.taper(minOf(xi, xo), maxOf(xi, xo), za, zb, p.sill + 0.06f, minOf(xi, xo) + sx * 0.02f, maxOf(xi, xo) - sx * 0.02f, za + 0.12f, zb - 0.05f, p.belt - 0.14f)
                b.color(0xFF050505.toInt(), 0f, 0, 0.1f)
                b.box(xo - sx * 0.04f, (p.sill + p.belt) / 2 - 0.02f, za + 0.005f, 0.07f, (p.belt - p.sill) * 0.45f, 0.012f)
            }
        }

        if (p.facets) {
            // angular stealth panels on the doors and the hood
            b.color(CARBON, 0f, 0, 0.35f)
            for (sx in floatArrayOf(-1f, 1f)) {
                b.taper(sx * (hw + 0.004f) - 0.004f, sx * (hw + 0.004f) + 0.004f, zs[0] + r + 0.1f, zs[1] - r - 0.2f, p.sill + 0.12f,
                    sx * (hw + 0.004f) - 0.004f, sx * (hw + 0.004f) + 0.004f, zs[0] + r + 0.5f, zs[1] - r - 0.6f, p.belt - 0.12f)
            }
            val zh = (z0 + zCowl) / 2
            b.taper(-0.34f, 0.34f, zh - 0.3f, zh + 0.35f, hoodY(zh) + 0.004f, -0.12f, 0.12f, zh - 0.1f, zh + 0.35f, hoodY(zh) + 0.03f)
        }

        if (p.flames) {
            // phoenix flame strakes (always lit)
            b.color(p.neon, 0f, 5, 0.6f)
            for (sx in floatArrayOf(-1f, 1f)) for (k in 0 until 3) {
                val zz = zs[0] + r + 0.25f + k * 0.42f
                val yy = p.sill + 0.17f + k * 0.07f
                b.taper(sx * (hw + 0.006f) - 0.004f, sx * (hw + 0.006f) + 0.004f, zz, zz + 0.65f, yy,
                    sx * (hw + 0.006f) - 0.004f, sx * (hw + 0.006f) + 0.004f, zz + 0.35f, zz + 0.7f, yy + 0.05f)
            }
        }

        if (p.offroad) {
            // fender flares, skid plates, bull bar and a spare wheel cover
            b.color(DARK, 0f, 0, 0.15f)
            for (zw in zs) for (sx in floatArrayOf(-1f, 1f)) b.box(sx * (hw + 0.05f), r + 0.28f, zw, 0.1f, 0.08f, r * 2.5f)
            b.color(0xFF7A7F88.toInt(), 0f, 0, 0.8f)
            b.box(0f, p.sill - 0.04f, z0 + 0.35f, w - 0.5f, 0.04f, 0.6f)
            b.box(0f, p.sill - 0.04f, z1 - 0.3f, w - 0.5f, 0.04f, 0.5f)
            b.color(DARK, 0f, 0, 0.4f)
            b.box(0f, p.sill + 0.18f, z0 - 0.06f, w - 0.4f, 0.06f, 0.06f)
            for (sx in floatArrayOf(-0.45f, 0.45f)) b.box(sx, p.sill + 0.32f, z0 - 0.06f, 0.06f, 0.3f, 0.06f)
            b.cylinderZ(0f, p.tailTop - 0.12f, z1 + 0.06f, 0.33f, 0.16f, 18)
        }

        if (p.louvres > 0) {
            b.color(0xFF050608.toInt(), 0f, 0, 0.15f)
            for (i in 0 until p.louvres) {
                val zz = zDeck + 0.18f + i * 0.11f
                if (zz > z1 - 0.35f) break
                b.box(0f, deckY(zz) + 0.012f, zz, (hwAt(zz) - p.tumble) * 2f - 0.1f, 0.012f, 0.045f)
            }
        }

        if (p.spine > 0) {
            // dragon spine: spikes from the hood over the roof down the deck
            b.color(p.accent, 0f, 0, 0.6f)
            for (i in 0 until p.spine) {
                val zz = z0 + 0.5f + i * ((ls - 1.0f) / (p.spine - 1))
                val y = if (zz in zt0..zt1) roofTopY else topY(zz) + 0.02f
                val h = 0.09f + 0.05f * (1f - kotlin.math.abs(i - (p.spine - 1) / 2f) / p.spine)
                b.taper(-0.05f, 0.05f, zz - 0.11f, zz + 0.11f, y - 0.02f, -0.006f, 0.006f, zz + 0.06f, zz + 0.09f, y + h)
            }
            b.color(p.neon, 0f, 5, 0.6f)
            b.box(0f, roofTopY + 0.004f, (zt0 + zt1) / 2, 0.02f, 0.008f, zt1 - zt0 - 0.1f)
        }

        when (p.scoop) {
            1 -> {
                paint(b, 0.9f)
                val zA = if (p.cabin == CABIN_CANOPY) zDeck + 0.05f else zt1 - 0.15f
                val yTop = roofTopY + if (p.cabin == CABIN_CANOPY) -0.08f else 0.1f
                b.taper(-0.17f, 0.17f, zA, zA + 0.7f, deckY(zA + 0.3f) - 0.02f, -0.12f, 0.12f, zA, zA + 0.25f, yTop)
                b.color(0xFF050505.toInt(), 0f, 0, 0.1f)
                b.box(0f, yTop - 0.06f, zA - 0.004f, 0.2f, 0.09f, 0.012f)
            }
            2 -> {
                val zB = (z0 + zCowl) / 2 + 0.1f
                val hy = hoodY(zB)
                b.color(CHROME, 0f, 0, 1f)
                b.box(0f, hy + 0.1f, zB, 0.44f, 0.22f, 0.5f)
                for (k in -2..2) b.box(k * 0.08f, hy + 0.13f, zB, 0.02f, 0.2f, 0.52f)
                b.color(DARK, 0f, 0, 0.3f)
                b.box(0f, hy + 0.27f, zB - 0.04f, 0.38f, 0.12f, 0.3f)
                b.color(0xFF050505.toInt(), 0f, 0, 0.1f)
                b.box(0f, hy + 0.335f, zB - 0.04f, 0.3f, 0.01f, 0.24f)
            }
        }

        if (p.boom) {
            paint(b, 0.9f)
            for (sx in floatArrayOf(-1f, 1f)) {
                val x = sx * (hw - 0.24f)
                b.taper(x - 0.12f, x + 0.12f, zDeck, z1 + 0.3f, deckY(zDeck + 0.4f) - 0.06f, x - 0.09f, x + 0.09f, zDeck + 0.3f, z1 + 0.28f, p.tailTop + 0.12f)
                b.color(TAIL, 0f, 2, 0.8f)
                b.box(x, p.tailTop + 0.02f, z1 + 0.29f, 0.14f, 0.05f, 0.02f)
                paint(b, 0.9f)
            }
        }

        if (p.fin) {
            paint(b, 0.9f)
            val zf0 = if (p.cabin == CABIN_CANOPY) zt1 - 0.1f else zt1 - 0.25f
            b.taper(-0.018f, 0.018f, zf0, z1 - 0.2f, deckY(z1 - 0.6f) - 0.02f, -0.012f, 0.012f, zf0 + 0.05f, minOf(zf0 + 0.6f, z1 - 0.3f), roofTopY - 0.01f)
        }

        if (p.crown) {
            // gold crown emblem on the roof and gold belt-line trim
            b.color(GOLD, 0f, 0, 1f)
            val zc = zt0 + 0.25f
            b.box(0f, roofTopY + 0.02f, zc, 0.22f, 0.03f, 0.08f)
            for (k in -2..2) b.taper(k * 0.05f - 0.015f, k * 0.05f + 0.015f, zc - 0.015f, zc + 0.015f, roofTopY + 0.035f,
                k * 0.05f - 0.004f, k * 0.05f + 0.004f, zc - 0.004f, zc + 0.004f, roofTopY + 0.08f + (if (k == 0) 0.03f else 0f))
            for (sx in floatArrayOf(-1f, 1f)) b.box(sx * (hw - p.tumble * 0.3f), p.belt - 0.03f, 0f, 0.012f, 0.02f, zs[1] - zs[0])
        }

        // ---------------------------------------------------------------- wings
        val wingY = maxOf(p.tailTop + 0.3f, roofTopY - 0.02f)
        val zw = z1 - 0.24f
        b.color(p.accent, 0f, 0, accentSpec)
        when (p.wing) {
            WING_LIP -> {
                paint(b, 0.9f)
                b.taper(-hwAt(z1 - 0.12f) + 0.12f, hwAt(z1 - 0.12f) - 0.12f, z1 - 0.3f, z1 - 0.02f, p.tailTop - 0.01f,
                    -hwAt(z1 - 0.12f) + 0.16f, hwAt(z1 - 0.12f) - 0.16f, z1 - 0.1f, z1 + 0.04f, p.tailTop + 0.07f)
            }
            WING_SWAN -> {
                b.box(0f, wingY, zw, w - 0.06f, 0.04f, 0.42f)
                for (sx in floatArrayOf(-1f, 1f)) {
                    b.box(sx * (hw - 0.04f), wingY - 0.06f, zw, 0.03f, 0.22f, 0.5f)
                    b.taper(sx * 0.42f - 0.025f, sx * 0.42f + 0.025f, zw - 0.02f, zw + 0.12f, deckY(zw) - 0.02f,
                        sx * 0.42f - 0.025f, sx * 0.42f + 0.025f, zw - 0.12f, zw - 0.02f, wingY + 0.02f)
                }
            }
            WING_TWIN -> {
                val zz = if (p.boom) z1 + 0.15f else zw
                val ww = if (p.boom) (hw - 0.24f) * 2f else w - 0.08f
                b.box(0f, wingY - 0.06f, zz, ww, 0.035f, 0.38f)
                b.box(0f, wingY + 0.1f, zz + 0.06f, ww, 0.03f, 0.26f)
                if (!p.boom) for (sx in floatArrayOf(-1f, 1f)) {
                    b.box(sx * (hw - 0.04f), wingY, zz, 0.03f, 0.34f, 0.5f)
                    b.box(sx * 0.4f, (deckY(zz) + wingY) / 2 - 0.04f, zz, 0.05f, wingY - deckY(zz), 0.12f)
                }
            }
            WING_DELTA -> {
                for (sx in floatArrayOf(-1f, 1f)) {
                    val x = sx * (hw - 0.26f)
                    paint(b, 0.9f)
                    b.taper(x - 0.022f, x + 0.022f, zDeck + 0.2f, z1 - 0.08f, deckY(zDeck + 0.5f) - 0.03f,
                        x - 0.016f, x + 0.016f, z1 - 0.5f, z1 - 0.12f, wingY + 0.14f)
                }
                b.color(p.accent, 0f, 0, accentSpec)
                b.box(0f, wingY + 0.1f, z1 - 0.28f, w - 0.1f, 0.04f, 0.36f)
                b.color(p.neon, 0f, 5, 0.6f)
                b.box(0f, wingY + 0.122f, z1 - 0.11f, w - 0.14f, 0.008f, 0.012f)
            }
        }

        // ---------------------------------------------------------------- lights
        val zH = z0 + 0.14f
        val hwH = hwAt(zH)
        val yH = topY(zH) - 0.06f
        val heads: FloatArray
        when (p.lights) {
            LIGHT_QUAD -> {
                val zF = z0 + 0.06f
                val hwF = hwAt(zF + 0.04f)
                val xs = floatArrayOf(hwF - 0.18f, hwF - 0.38f)
                b.color(CHROME, 0f, 0, 1f)
                for (x in xs) for (sx in floatArrayOf(-1f, 1f)) b.cylinderZ(sx * x, yH, zF + 0.05f, 0.095f, 0.1f, 14)
                b.color(HEAD, 0f, 1, 1f)
                for (x in xs) for (sx in floatArrayOf(-1f, 1f)) b.diskZ(sx * x, yH, zF - 0.005f, 0.075f, 14, false)
                heads = floatArrayOf(-xs[0], yH, zF, xs[0], yH, zF)
            }
            LIGHT_BAR -> {
                b.color(HEAD, 0f, 1, 1f)
                b.box(0f, yH, zH - 0.04f, hwH * 2f - 0.2f, 0.035f, 0.1f)
                b.color(p.neon, 0f, 5, 0.6f)
                b.box(0f, yH - 0.05f, zH - 0.02f, hwH * 2f - 0.5f, 0.012f, 0.08f)
                heads = floatArrayOf(-(hwH - 0.3f), yH, zH - 0.06f, hwH - 0.3f, yH, zH - 0.06f)
            }
            LIGHT_BLADES -> {
                b.color(HEAD, 0f, 1, 1f)
                val x0 = hwH - 0.16f
                for (sx in floatArrayOf(-1f, 1f)) for (k in 0 until 3)
                    b.box(sx * (x0 - k * 0.09f), yH - 0.02f, zH + k * 0.02f, 0.03f, 0.13f, 0.12f)
                heads = floatArrayOf(-(x0 - 0.09f), yH, zH, x0 - 0.09f, yH, zH)
            }
            else -> {
                b.color(HEAD, 0f, 1, 1f)
                val xc = hwH - 0.3f
                for (sx in floatArrayOf(-1f, 1f))
                    b.taper(sx * xc - 0.22f, sx * xc + 0.22f, zH - 0.06f, zH + 0.1f, yH - 0.015f, sx * xc - 0.2f, sx * xc + 0.2f, zH - 0.02f, zH + 0.12f, yH + 0.025f)
                b.color(p.neon, 0f, 5, 0.6f)
                for (sx in floatArrayOf(-1f, 1f)) b.box(sx * xc, yH - 0.045f, zH - 0.03f, 0.36f, 0.01f, 0.06f)
                heads = floatArrayOf(-xc, yH, zH - 0.05f, xc, yH, zH - 0.05f)
            }
        }
        val zT = z1 - 0.05f
        val hwT = hwAt(zT - 0.06f)
        val yT = topY(zT) - 0.12f
        val tails: FloatArray
        b.color(TAIL, 0f, 2, 0.8f)
        when (p.lights) {
            LIGHT_QUAD -> {
                val xs = floatArrayOf(hwT - 0.2f, hwT - 0.42f)
                for (x in xs) for (sx in floatArrayOf(-1f, 1f)) b.diskZ(sx * x, yT, zT + 0.04f, 0.08f, 14, true)
                tails = floatArrayOf(-xs[0], yT, zT, xs[0], yT, zT)
            }
            LIGHT_BLADES -> {
                for (sx in floatArrayOf(-1f, 1f)) for (k in 0 until 3) b.box(sx * (hwT - 0.14f - k * 0.08f), yT, zT, 0.028f, 0.14f, 0.06f)
                b.box(0f, yT + 0.05f, zT, hwT * 2f - 0.6f, 0.02f, 0.05f)
                tails = floatArrayOf(-(hwT - 0.2f), yT, zT, hwT - 0.2f, yT, zT)
            }
            else -> {
                b.box(0f, yT + 0.03f, zT, hwT * 2f - 0.18f, 0.04f, 0.06f)
                if (p.lights == LIGHT_SLIM) for (sx in floatArrayOf(-1f, 1f)) b.box(sx * (hwT - 0.22f), yT, zT, 0.28f, 0.08f, 0.06f)
                tails = floatArrayOf(-(hwT - 0.22f), yT + 0.02f, zT, hwT - 0.22f, yT + 0.02f, zT)
            }
        }
        blinkers(b, minOf(hwH, hwT) - 0.04f, yH - 0.08f, zH - 0.04f, yT - 0.08f, zT)

        // ---------------------------------------------------------------- exhausts
        val ye = p.sill + 0.12f
        val exh: FloatArray = when (p.exhaust) {
            EXH_QUAD -> {
                b.color(CHROME, 0f, 0, 1f)
                val xs = floatArrayOf(-0.32f, -0.14f, 0.14f, 0.32f)
                for (x in xs) b.cylinderZ(x, ye, z1 + 0.03f, 0.055f, 0.12f, 10)
                floatArrayOf(-0.23f, ye, z1 + 0.1f, 0.23f, ye, z1 + 0.1f)
            }
            EXH_SIDE -> {
                b.color(CHROME, 0f, 0, 1f)
                val za = zs[0] + r + 0.12f; val zb = zs[1] - r - 0.08f
                for (sx in floatArrayOf(-1f, 1f)) {
                    b.cylinderZ(sx * (hw + 0.09f), p.sill + 0.06f, (za + zb) / 2, 0.06f, zb - za, 10)
                    b.color(0xFF050505.toInt(), 0f, 0, 0.1f)
                    b.diskZ(sx * (hw + 0.09f), p.sill + 0.06f, zb + 0.002f, 0.045f, 10, true)
                    b.color(CHROME, 0f, 0, 1f)
                }
                floatArrayOf(-(hw + 0.09f), p.sill + 0.06f, zb + 0.06f, hw + 0.09f, p.sill + 0.06f, zb + 0.06f)
            }
            EXH_ELECTRIC -> {
                b.color(p.neon, 0f, 5, 0.6f)
                b.box(0f, ye, z1 + 0.01f, 0.6f, 0.012f, 0.02f)
                floatArrayOf()
            }
            else -> {
                b.color(CHROME, 0f, 0, 1f)
                b.cylinderZ(-0.13f, ye, z1 + 0.03f, 0.065f, 0.12f, 10)
                b.cylinderZ(0.13f, ye, z1 + 0.03f, 0.065f, 0.12f, 10)
                floatArrayOf(-0.13f, ye, z1 + 0.1f, 0.13f, ye, z1 + 0.1f)
            }
        }

        if (p.cabin != CABIN_CANOPY) mirrors(b, xb + 0.05f, p.belt + 0.1f, zCowl + 0.25f)
        archesAndUnder(b, w, l, zs, r, p.sill - 0.05f)
        return VehicleModel(b.build(), l, w, hw - 0.09f, zs, r, heads, tails, exh)
    }
}
