package com.amin.racing3d.render

import com.amin.racing3d.render.Models.AMBER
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
import com.amin.racing3d.render.Models.pillar
import com.amin.racing3d.render.Models.shell

/**
 * Iranian street cars (build 7). Original procedural models with real-world proportions of the
 * cars Iranians drive every day — the shapes are inspired by them, no logos or brand artwork.
 * Front of every model is -Z, like all other cars. Exhaust points must match World.IRAN_EXHAUST.
 */
object IranianModels {
    private const val BLACK = 0xFF0A0B0D.toInt()
    private const val PLASTIC = 0xFF1B1D21.toInt()

    /** Shared glasshouse: glass taper, interior, painted roof and the A/B/C pillars. */
    private fun cabin(b: MeshBuilder, hw: Float, zb0: Float, zb1: Float, yBelt: Float, zt0: Float, zt1: Float, yRoof: Float,
                      inset: Float = 0.08f, topInset: Float = 0.2f, cTz: Float = 0.2f, spec: Float = 0.6f) {
        b.glass()
        b.taper(-hw + inset, hw - inset, zb0, zb1, yBelt, -hw + topInset, hw - topInset, zt0, zt1, yRoof, bottom = false)
        interior(b, hw - inset, zb0, zb1, yBelt, zt0, zt1, yRoof, hw)
        paint(b, spec)
        b.box(0f, yRoof + 0.015f, (zt0 + zt1) / 2, (hw - topInset) * 2 + 0.02f, 0.03f, zt1 - zt0 + 0.02f)
        for (sd in floatArrayOf(-1f, 1f)) {
            val xb = sd * (hw - inset + 0.01f); val xt = sd * (hw - topInset + 0.01f)
            pillar(b, xb, zb0 + 0.04f, xt, zt0 + 0.02f, yBelt, yRoof)
            val zm = zt0 + (zt1 - zt0) * 0.5f
            pillar(b, xb, zm + (zb0 + zb1 - zt0 - zt1) * 0.1f, xt, zm, yBelt, yRoof, tz = 0.09f)
            pillar(b, xb, zb1 - 0.04f, xt, zt1 - 0.02f, yBelt, yRoof, tz = cTz)
        }
    }

    private fun plate(b: MeshBuilder, y: Float, z: Float, front: Boolean) {
        // Iranian plate: white with the blue strip on the left
        b.color(0xFFF2F2F2.toInt(), 0f, 0, 0.3f)
        b.box(0f, y, z, 0.52f, 0.12f, 0.015f)
        b.color(0xFF1E4FB8.toInt(), 0f, 0, 0.3f)
        b.box(-0.23f, y, z + (if (front) -0.004f else 0.004f), 0.06f, 0.12f, 0.016f)
        b.color(BLACK, 0f, 0, 0.2f)
        b.box(0.03f, y, z + (if (front) -0.005f else 0.005f), 0.34f, 0.04f, 0.016f)
    }

    /** 206: short rounded hatch, swept cat-eye headlights, big wrap tail lamps. */
    fun hatch206(): VehicleModel {
        val b = MeshBuilder()
        val l = 3.84f; val w = 1.68f; val hw = w / 2; val r = 0.3f
        val zs = floatArrayOf(-l * 0.32f, l * 0.31f)
        val zb0 = -l * 0.17f; val zb1 = l / 2 - 0.12f
        paint(b, 0.75f)
        shell(b, Shell(l - 0.08f, w, zs, r, sill = 0.27f, belt = 0.8f, zCowl = zb0, zDeck = zb1 - 0.02f,
            noseTop = 0.6f, tailTop = 0.8f, noseRound = 0.55f, tailRound = 0.25f, noseMinW = 0.72f, tailMinW = 0.86f,
            tumble = 0.11f, crown = 0.04f, flare = 0.03f))
        val zt0 = zb0 + 0.78f; val zt1 = zb1 - 0.32f
        cabin(b, hw, zb0, zb1, 0.8f, zt0, zt1, 1.38f, topInset = 0.22f, cTz = 0.34f, spec = 0.75f)
        // swept headlights reaching up the fenders, slim upper grille, wide lower intake
        b.color(HEAD, 0f, 1, 1f)
        for (sd in floatArrayOf(-1f, 1f)) {
            b.box(sd * (hw - 0.24f), 0.62f, -l / 2 + 0.12f, 0.34f, 0.08f, 0.14f)
            b.box(sd * (hw - 0.12f), 0.66f, -l / 2 + 0.24f, 0.14f, 0.06f, 0.18f)
        }
        b.color(BLACK, 0f, 0, 0.3f)
        b.box(0f, 0.6f, -l / 2 + 0.06f, 0.44f, 0.05f, 0.04f)
        b.color(PLASTIC, 0f, 0, 0.25f)
        b.box(0f, 0.38f, -l / 2 + 0.02f, w - 0.06f, 0.2f, 0.1f)
        b.color(BLACK, 0f, 0, 0.2f)
        b.box(0f, 0.36f, -l / 2 - 0.02f, 0.9f, 0.1f, 0.03f)
        plate(b, 0.42f, -l / 2 - 0.035f, true)
        // rear: big vertical tail lamps on the hatch corners, black rubbing strips on the doors
        b.color(TAIL, 0f, 2, 0.8f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.12f), 0.84f, l / 2 - 0.08f, 0.2f, 0.26f, 0.08f)
        b.color(PLASTIC, 0f, 0, 0.25f)
        b.box(0f, 0.4f, l / 2 - 0.01f, w - 0.06f, 0.2f, 0.1f)
        b.box(-(hw + 0.005f), 0.5f, 0.1f, 0.012f, 0.06f, l * 0.5f)
        b.box(hw + 0.005f, 0.5f, 0.1f, 0.012f, 0.06f, l * 0.5f)
        plate(b, 0.6f, l / 2 - 0.01f, false)
        b.color(BLACK, 0f, 0, 0.4f)
        b.box(0f, 1.36f, zt1 + 0.12f, w - 0.5f, 0.04f, 0.2f)
        blinkers(b, hw, 0.56f, -l / 2 + 0.06f, 0.62f, l / 2 - 0.04f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.45f, 0.26f, l / 2 + 0.02f, 0.035f, 0.12f, 8)
        mirrors(b, hw, 0.9f, zb0 + 0.25f)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.24f), 0.62f, -l / 2, hw - 0.24f, 0.62f, -l / 2),
            floatArrayOf(-(hw - 0.12f), 0.84f, l / 2, hw - 0.12f, 0.84f, l / 2),
            floatArrayOf(-0.45f, 0.26f, l / 2 + 0.08f))
    }

    /** Pride 131: small boxy sedan, flat panels, square lamps, black bumpers. */
    fun pride(): VehicleModel {
        val b = MeshBuilder()
        val l = 3.94f; val w = 1.6f; val hw = w / 2; val r = 0.28f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        val zb0 = -l * 0.2f; val zb1 = l * 0.25f
        paint(b, 0.5f)
        shell(b, Shell(l - 0.08f, w, zs, r, sill = 0.26f, belt = 0.8f, zCowl = zb0, zDeck = zb1,
            noseTop = 0.7f, tailTop = 0.8f, noseRound = 0.25f, tailRound = 0.2f, noseMinW = 0.9f, tailMinW = 0.92f,
            tumble = 0.06f, crown = 0.02f, flare = 0.015f))
        val zt0 = zb0 + 0.6f; val zt1 = zb1 - 0.38f
        cabin(b, hw, zb0, zb1, 0.8f, zt0, zt1, 1.38f, topInset = 0.16f, spec = 0.5f)
        b.color(PLASTIC, 0f, 0, 0.2f)
        b.box(0f, 0.38f, -l / 2 + 0.0f, w + 0.02f, 0.16f, 0.12f)
        b.box(0f, 0.4f, l / 2 + 0.0f, w + 0.02f, 0.16f, 0.12f)
        b.color(BLACK, 0f, 0, 0.3f)
        b.box(0f, 0.62f, -l / 2 + 0.03f, w * 0.38f, 0.12f, 0.04f)
        for (i in 0 until 3) b.box(0f, 0.585f + i * 0.035f, -l / 2 + 0.005f, w * 0.36f, 0.012f, 0.02f)
        b.color(HEAD, 0f, 1, 1f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.24f), 0.62f, -l / 2 + 0.04f, 0.3f, 0.13f, 0.05f)
        b.color(TAIL, 0f, 2, 0.8f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.2f), 0.66f, l / 2 - 0.03f, 0.3f, 0.12f, 0.05f)
        b.color(AMBER, 0f, 0, 0.5f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.06f), 0.66f, l / 2 - 0.03f, 0.06f, 0.12f, 0.05f)
        plate(b, 0.4f, -l / 2 - 0.065f, true); plate(b, 0.6f, l / 2 - 0.02f, false)
        b.color(PLASTIC, 0f, 0, 0.25f)
        b.box(-(hw + 0.005f), 0.52f, 0f, 0.012f, 0.05f, l * 0.55f)
        b.box(hw + 0.005f, 0.52f, 0f, 0.012f, 0.05f, l * 0.55f)
        blinkers(b, hw, 0.5f, -l / 2 + 0.02f, 0.55f, l / 2 - 0.02f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(0.45f, 0.26f, l / 2 + 0.02f, 0.03f, 0.1f, 8)
        mirrors(b, hw, 0.9f, zb0 + 0.22f)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.24f), 0.62f, -l / 2, hw - 0.24f, 0.62f, -l / 2),
            floatArrayOf(-(hw - 0.2f), 0.66f, l / 2, hw - 0.2f, 0.66f, l / 2),
            floatArrayOf(0.45f, 0.26f, l / 2 + 0.07f))
    }

    /** Peykan: long 60s three-box sedan, twin square headlights, lots of chrome. */
    fun peykan(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.32f; val w = 1.63f; val hw = w / 2; val r = 0.3f
        val zs = floatArrayOf(-l * 0.29f, l * 0.3f)
        val zb0 = -l * 0.16f; val zb1 = l * 0.22f
        paint(b, 0.45f)
        shell(b, Shell(l - 0.08f, w, zs, r, sill = 0.3f, belt = 0.86f, zCowl = zb0, zDeck = zb1,
            noseTop = 0.78f, tailTop = 0.84f, noseRound = 0.18f, tailRound = 0.16f, noseMinW = 0.94f, tailMinW = 0.95f,
            tumble = 0.05f, crown = 0.015f, flare = 0.01f, lift = 0.04f))
        val zt0 = zb0 + 0.42f; val zt1 = zb1 - 0.3f
        cabin(b, hw, zb0, zb1, 0.86f, zt0, zt1, 1.42f, topInset = 0.14f, cTz = 0.12f, spec = 0.45f)
        // full-width grille with twin square lamps, chrome bumpers with overriders
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.66f, -l / 2 + 0.02f, w - 0.12f, 0.2f, 0.04f)
        b.box(0f, 0.42f, -l / 2 - 0.02f, w + 0.04f, 0.1f, 0.1f)
        b.box(0f, 0.44f, l / 2 + 0.02f, w + 0.04f, 0.1f, 0.1f)
        for (sx in floatArrayOf(-0.35f, 0.35f)) b.box(sx, 0.48f, -l / 2 - 0.07f, 0.06f, 0.16f, 0.06f)
        b.box(-(hw + 0.005f), 0.62f, 0f, 0.01f, 0.025f, l * 0.9f)
        b.box(hw + 0.005f, 0.62f, 0f, 0.01f, 0.025f, l * 0.9f)
        b.color(BLACK, 0f, 0, 0.3f)
        for (i in 0 until 4) b.box(0f, 0.6f + i * 0.04f, -l / 2 + 0.0f, 0.62f, 0.014f, 0.02f)
        b.color(HEAD, 0f, 1, 1f)
        for (sd in floatArrayOf(-1f, 1f)) for (k in 0..1) b.box(sd * (hw - 0.17f - k * 0.2f), 0.66f, -l / 2 + 0.0f, 0.16f, 0.15f, 0.03f)
        b.color(TAIL, 0f, 2, 0.8f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.14f), 0.7f, l / 2 - 0.02f, 0.2f, 0.16f, 0.05f)
        b.color(AMBER, 0f, 0, 0.5f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.32f), 0.7f, l / 2 - 0.02f, 0.12f, 0.1f, 0.05f)
        plate(b, 0.55f, -l / 2 - 0.08f + 0.06f, true); plate(b, 0.6f, l / 2 - 0.0f, false)
        // vent wing windows (dark frame) and roof gutters
        b.color(CHROME, 0f, 0, 1f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.1f), 1.12f, zb0 + 0.38f, 0.02f, 0.5f, 0.02f)
        blinkers(b, hw, 0.52f, -l / 2 + 0.02f, 0.56f, l / 2 - 0.02f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.5f, 0.28f, l / 2 + 0.03f, 0.03f, 0.14f, 8)
        mirrors(b, hw, 0.98f, zb0 + 0.12f)
        archesAndUnder(b, w, l, zs, r, 0.24f)
        return VehicleModel(b.build(), l, w, hw - 0.12f, zs, r,
            floatArrayOf(-(hw - 0.27f), 0.66f, -l / 2, hw - 0.27f, 0.66f, -l / 2),
            floatArrayOf(-(hw - 0.14f), 0.7f, l / 2, hw - 0.14f, 0.7f, l / 2),
            floatArrayOf(-0.5f, 0.28f, l / 2 + 0.1f))
    }

    /** Samand: rounded family sedan, tall boot, wide oval grille, smoky tail lamps. */
    fun samand(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.5f; val w = 1.74f; val hw = w / 2; val r = 0.32f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        val zb0 = -l * 0.19f; val zb1 = l * 0.25f
        paint(b, 0.65f)
        shell(b, Shell(l - 0.08f, w, zs, r, sill = 0.28f, belt = 0.84f, zCowl = zb0, zDeck = zb1,
            noseTop = 0.68f, tailTop = 0.86f, noseRound = 0.5f, tailRound = 0.36f, noseMinW = 0.78f, tailMinW = 0.84f,
            tumble = 0.1f, crown = 0.04f, flare = 0.025f))
        val zt0 = zb0 + 0.66f; val zt1 = zb1 - 0.42f
        cabin(b, hw, zb0, zb1, 0.84f, zt0, zt1, 1.44f, cTz = 0.3f, spec = 0.65f)
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.38f, -l / 2 + 0.02f, w - 0.06f, 0.18f, 0.1f)
        b.box(0f, 0.4f, l / 2 - 0.02f, w - 0.06f, 0.18f, 0.1f)
        b.color(BLACK, 0f, 0, 0.3f)
        b.box(0f, 0.6f, -l / 2 + 0.07f, 0.5f, 0.12f, 0.05f)
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.67f, -l / 2 + 0.06f, 0.54f, 0.025f, 0.05f)
        b.box(0f, 0.53f, -l / 2 + 0.06f, 0.54f, 0.025f, 0.05f)
        b.color(HEAD, 0f, 1, 1f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.27f), 0.63f, -l / 2 + 0.1f, 0.4f, 0.11f, 0.1f)
        b.color(TAIL, 0f, 2, 0.8f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.2f), 0.76f, l / 2 - 0.08f, 0.36f, 0.14f, 0.08f)
        b.color(0xFF5A0A0A.toInt(), 0f, 0, 0.6f)
        b.box(0f, 0.76f, l / 2 - 0.05f, 0.62f, 0.08f, 0.04f)
        plate(b, 0.42f, -l / 2 - 0.035f, true); plate(b, 0.6f, l / 2 - 0.02f, false)
        b.color(CHROME, 0f, 0, 1f)
        b.box(-(hw + 0.004f), 0.56f, 0f, 0.008f, 0.03f, l * 0.5f)
        b.box(hw + 0.004f, 0.56f, 0f, 0.008f, 0.03f, l * 0.5f)
        blinkers(b, hw, 0.52f, -l / 2 + 0.06f, 0.6f, l / 2 - 0.05f)
        b.cylinderZ(0.5f, 0.28f, l / 2 + 0.02f, 0.035f, 0.12f, 8)
        mirrors(b, hw, 0.95f, zb0 + 0.24f)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.27f), 0.63f, -l / 2, hw - 0.27f, 0.63f, -l / 2),
            floatArrayOf(-(hw - 0.2f), 0.76f, l / 2, hw - 0.2f, 0.76f, l / 2),
            floatArrayOf(0.5f, 0.28f, l / 2 + 0.08f))
    }

    /** Pars: wedge sedan with a low nose, slim full-width headlights and a lip on the boot. */
    fun pars(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.42f; val w = 1.72f; val hw = w / 2; val r = 0.32f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        val zb0 = -l * 0.18f; val zb1 = l * 0.25f
        paint(b, 0.7f)
        shell(b, Shell(l - 0.08f, w, zs, r, sill = 0.27f, belt = 0.82f, zCowl = zb0, zDeck = zb1,
            noseTop = 0.62f, tailTop = 0.86f, noseRound = 0.42f, tailRound = 0.26f, noseMinW = 0.8f, tailMinW = 0.9f,
            tumble = 0.09f, crown = 0.03f, flare = 0.02f))
        val zt0 = zb0 + 0.68f; val zt1 = zb1 - 0.4f
        cabin(b, hw, zb0, zb1, 0.82f, zt0, zt1, 1.41f, cTz = 0.26f, spec = 0.7f)
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.36f, -l / 2 + 0.02f, w - 0.04f, 0.18f, 0.1f)
        b.box(0f, 0.4f, l / 2 - 0.02f, w - 0.04f, 0.18f, 0.1f)
        b.color(BLACK, 0f, 0, 0.3f)
        b.box(0f, 0.27f, -l / 2 + 0.0f, 0.8f, 0.06f, 0.06f)
        b.box(0f, 0.57f, -l / 2 + 0.07f, 0.42f, 0.06f, 0.04f)
        b.color(HEAD, 0f, 1, 1f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.3f), 0.58f, -l / 2 + 0.1f, 0.48f, 0.08f, 0.12f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(0f, 0.74f, l / 2 - 0.05f, w - 0.14f, 0.12f, 0.05f)
        b.color(0xFFE8E8E8.toInt(), 0f, 0, 0.6f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.5f), 0.74f, l / 2 - 0.02f, 0.14f, 0.12f, 0.02f)
        paint(b, 0.7f)
        b.box(0f, 0.885f, l / 2 - 0.12f, w - 0.3f, 0.04f, 0.14f)
        plate(b, 0.42f, -l / 2 - 0.035f, true); plate(b, 0.58f, l / 2 - 0.02f, false)
        b.color(PLASTIC, 0f, 0, 0.25f)
        b.box(-(hw + 0.005f), 0.48f, 0f, 0.012f, 0.06f, l * 0.55f)
        b.box(hw + 0.005f, 0.48f, 0f, 0.012f, 0.06f, l * 0.55f)
        blinkers(b, hw, 0.5f, -l / 2 + 0.06f, 0.6f, l / 2 - 0.05f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.5f, 0.27f, l / 2 + 0.02f, 0.035f, 0.12f, 8)
        mirrors(b, hw, 0.93f, zb0 + 0.24f)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.3f), 0.58f, -l / 2, hw - 0.3f, 0.58f, -l / 2),
            floatArrayOf(-(hw - 0.2f), 0.74f, l / 2, hw - 0.2f, 0.74f, l / 2),
            floatArrayOf(-0.5f, 0.27f, l / 2 + 0.08f))
    }

    /** Zamyad pickup ("vanet Nissan"): flat cab-forward nose, round lamps, long steel bed. */
    fun zamyad(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.72f; val w = 1.7f; val hw = w / 2; val r = 0.36f
        val zs = floatArrayOf(-l * 0.29f, l * 0.27f)
        val zc0 = -l / 2 + 0.75f; val zc1 = zc0 + 1.25f
        paint(b, 0.4f)
        shell(b, Shell(l - 0.06f, w, zs, r, sill = 0.5f, belt = 1.06f, zCowl = zc0, zDeck = l / 2 - 0.05f,
            noseTop = 1.0f, tailTop = 1.04f, noseRound = 0.22f, tailRound = 0.1f, noseMinW = 0.92f, tailMinW = 0.97f,
            tumble = 0.04f, crown = 0.015f, flare = 0.02f, lift = 0.05f))
        b.glass()
        b.taper(-hw + 0.07f, hw - 0.07f, zc0, zc1, 1.04f, -hw + 0.13f, hw - 0.13f, zc0 + 0.3f, zc1 - 0.04f, 1.74f, bottom = false)
        interior(b, hw - 0.07f, zc0, zc1, 1.04f, zc0 + 0.3f, zc1 - 0.04f, 1.74f, hw)
        paint(b, 0.4f)
        b.box(0f, 1.755f, (zc0 + 0.3f + zc1 - 0.04f) / 2, w - 0.24f, 0.03f, zc1 - zc0 - 0.32f)
        b.box(0f, 1.38f, zc1 - 0.02f, w - 0.12f, 0.68f, 0.06f)
        for (sd in floatArrayOf(-1f, 1f)) {
            pillar(b, sd * (hw - 0.06f), zc0 + 0.03f, sd * (hw - 0.12f), zc0 + 0.31f, 1.04f, 1.74f)
            pillar(b, sd * (hw - 0.06f), zc1 - 0.04f, sd * (hw - 0.12f), zc1 - 0.06f, 1.04f, 1.74f, tz = 0.1f)
        }
        // steel bed with drop sides and rails, dark floor
        val bedLen = l / 2 - zc1
        b.color(0xFF2B2E33.toInt(), 0f, 0, 0.35f)
        b.box(-(hw - 0.03f), 1.22f, zc1 + bedLen / 2, 0.05f, 0.32f, bedLen - 0.02f)
        b.box(hw - 0.03f, 1.22f, zc1 + bedLen / 2, 0.05f, 0.32f, bedLen - 0.02f)
        b.box(0f, 1.22f, l / 2 - 0.04f, w, 0.32f, 0.05f)
        b.color(0xFF141518.toInt(), 0f, 0, 0.15f)
        b.box(0f, 1.075f, zc1 + bedLen / 2, w - 0.1f, 0.02f, bedLen - 0.06f)
        b.color(0xFF2B2E33.toInt(), 0f, 0, 0.35f)
        b.box(0f, 1.62f, zc1 + 0.08f, w - 0.2f, 0.04f, 0.04f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.14f), 1.45f, zc1 + 0.08f, 0.04f, 0.34f, 0.04f)
        // flat nose: black grille between round headlamps, chrome bumper
        b.color(BLACK, 0f, 0, 0.3f)
        b.box(0f, 0.86f, -l / 2 + 0.02f, w - 0.62f, 0.22f, 0.04f)
        b.color(HEAD, 0f, 1, 1f)
        for (sd in floatArrayOf(-1f, 1f)) b.diskZ(sd * (hw - 0.2f), 0.86f, -l / 2 + 0.0f, 0.1f, 14, false)
        b.color(CHROME, 0f, 0, 1f)
        for (sd in floatArrayOf(-1f, 1f)) b.cylinderZ(sd * (hw - 0.2f), 0.86f, -l / 2 + 0.03f, 0.12f, 0.03f, 14)
        b.box(0f, 0.56f, -l / 2 - 0.02f, w + 0.02f, 0.14f, 0.1f)
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.58f, l / 2 + 0.0f, w + 0.02f, 0.12f, 0.1f)
        b.color(TAIL, 0f, 2, 0.8f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.1f), 0.8f, l / 2 + 0.0f, 0.16f, 0.14f, 0.05f)
        plate(b, 0.58f, -l / 2 - 0.075f, true); plate(b, 0.8f, l / 2 + 0.03f, false)
        blinkers(b, hw, 0.7f, -l / 2 + 0.02f, 0.8f, l / 2 - 0.0f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(0.55f, 0.42f, l / 2 - 0.1f, 0.035f, 0.16f, 8)
        mirrors(b, hw, 1.28f, zc0 + 0.2f)
        archesAndUnder(b, w, l, zs, r, 0.42f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.2f), 0.86f, -l / 2, hw - 0.2f, 0.86f, -l / 2),
            floatArrayOf(-(hw - 0.1f), 0.8f, l / 2, hw - 0.1f, 0.8f, l / 2),
            floatArrayOf(0.55f, 0.42f, l / 2 + 0.0f))
    }
}
