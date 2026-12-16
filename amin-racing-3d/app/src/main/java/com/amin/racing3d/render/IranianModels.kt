package com.amin.racing3d.render

import com.amin.racing3d.render.Models.AMBER
import com.amin.racing3d.render.Models.CHROME
import com.amin.racing3d.render.Models.DARK
import com.amin.racing3d.render.Models.HEAD
import com.amin.racing3d.render.Models.TAIL
import com.amin.racing3d.render.Models.Shell
import com.amin.racing3d.render.Models.doors
import com.amin.racing3d.render.Models.greenhouse
import com.amin.racing3d.render.Models.lampUnit
import com.amin.racing3d.render.Models.onTop
import com.amin.racing3d.render.Models.topLamp
import com.amin.racing3d.render.Models.archesAndUnder
import com.amin.racing3d.render.Models.blinkers
import com.amin.racing3d.render.Models.mirrors
import com.amin.racing3d.render.Models.paint
import com.amin.racing3d.render.Models.shell

/**
 * Iranian street cars (build 7). Original procedural models with real-world proportions of the
 * cars Iranians drive every day — the shapes are inspired by them, no logos or brand artwork.
 * Front of every model is -Z, like all other cars. Exhaust points must match World.IRAN_EXHAUST.
 */
object IranianModels {
    private const val BLACK = 0xFF0A0B0D.toInt()
    private const val PLASTIC = 0xFF1B1D21.toInt()

    private fun plate(b: MeshBuilder, y: Float, z: Float, front: Boolean) {
        // Iranian plate: white with the blue strip on the left
        b.color(0xFFF2F2F2.toInt(), 0f, 0, 0.3f)
        b.box(0f, y, z, 0.52f, 0.12f, 0.015f)
        b.color(0xFF1E4FB8.toInt(), 0f, 0, 0.3f)
        b.box(-0.23f, y, z + (if (front) -0.004f else 0.004f), 0.06f, 0.12f, 0.016f)
        b.color(BLACK, 0f, 0, 0.2f)
        b.box(0.03f, y, z + (if (front) -0.005f else 0.005f), 0.34f, 0.04f, 0.016f)
    }

    private fun antenna(b: MeshBuilder, x: Float, y: Float, z: Float, len: Float = 0.34f) {
        b.color(BLACK, 0f, 0, 0.3f)
        b.box(x, y + 0.015f, z, 0.04f, 0.03f, 0.06f)
        b.cylinderY(x, y, z + 0.01f, 0.007f, 0.004f, len, 5)
    }

    /** Egg-crate / slatted grille panel facing -Z. */
    private fun grille(b: MeshBuilder, cx: Float, cy: Float, z: Float, gw: Float, gh: Float, slats: Int, frame: Int, frameT: Float = 0.025f) {
        b.color(0xFF050607.toInt(), 0f, 0, 0.1f)
        b.box(cx, cy, z + 0.01f, gw, gh, 0.03f)
        b.color(frame, 0f, 0, if (frame == CHROME) 1f else 0.4f)
        b.box(cx, cy + gh / 2, z - 0.005f, gw + frameT, frameT, 0.03f)
        b.box(cx, cy - gh / 2, z - 0.005f, gw + frameT, frameT, 0.03f)
        b.box(cx - gw / 2, cy, z - 0.005f, frameT, gh, 0.03f)
        b.box(cx + gw / 2, cy, z - 0.005f, frameT, gh, 0.03f)
        for (i in 1 until slats) b.box(cx, cy - gh / 2 + gh * i / slats, z - 0.002f, gw, frameT * 0.45f, 0.022f)
    }

    /** 206: short rounded hatch, swept cat-eye headlights up the bonnet, big wrap tail lamps, wide mouth. */
    fun hatch206(): VehicleModel {
        val b = MeshBuilder()
        val l = 3.84f; val w = 1.68f; val hw = w / 2; val r = 0.3f
        val zs = floatArrayOf(-l * 0.32f, l * 0.31f)
        val zb0 = -l * 0.17f
        paint(b, 0.75f)
        val sh = Shell(l - 0.08f, w, zs, r, sill = 0.27f, belt = 0.8f, zCowl = zb0, zDeck = l / 2 - 0.14f,
            noseTop = 0.58f, tailTop = 0.8f, noseRound = 0.6f, tailRound = 0.28f, noseMinW = 0.7f, tailMinW = 0.86f,
            tumble = 0.11f, crown = 0.045f, flare = 0.035f)
        shell(b, sh)
        // fast windshield, roof falling to a rounded, slightly raked hatch; thick C pillar
        greenhouse(b, hw - 0.07f, zb0, l / 2 - 0.07f, 0.8f, hw - 0.25f, zb0 + 0.9f, l / 2 - 0.82f, 1.41f,
            yEnd = 0.95f, cSolid = 0.5f, crown = 0.06f, roofArc = 0.015f, roofDrop = 0.06f, tailPinch = 0.08f, hwBody = hw)
        // cat-eye headlights sweeping back up the front wings
        topLamp(b, sh, floatArrayOf(0.22f, -l / 2 + 0.06f, 0.63f, -l / 2 + 0.07f, 0.79f, -l / 2 + 0.47f, 0.58f, -l / 2 + 0.3f), HEAD, 1)
        // slim upper grille slot between the lamps and the wide lower mouth with fog lamps
        b.color(BLACK, 0f, 0, 0.3f)
        onTop(b, sh, floatArrayOf(-0.26f, -l / 2 + 0.05f, 0.26f, -l / 2 + 0.05f, 0.22f, -l / 2 + 0.12f, -0.22f, -l / 2 + 0.12f), 0.01f, 0.04f)
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.545f, -l / 2 + 0.06f, 0.1f, 0.06f, 0.03f)
        grille(b, 0f, 0.37f, -l / 2 + 0.0f, 0.86f, 0.15f, 3, BLACK)
        for (sd in floatArrayOf(-1f, 1f)) {
            b.color(BLACK, 0f, 0, 0.4f); b.box(sd * 0.6f, 0.36f, -l / 2 + 0.07f, 0.2f, 0.11f, 0.04f)
            b.color(HEAD, 0f, 1, 1f); b.diskZ(sd * 0.6f, 0.36f, -l / 2 + 0.045f, 0.04f, 12, false)
        }
        b.color(BLACK, 0f, 0, 0.2f)
        b.box(0f, 0.285f, -l / 2 + 0.06f, w - 0.3f, 0.04f, 0.1f)
        plate(b, 0.5f, -l / 2 + 0.02f, true)
        // rear: tall tail lamps on the hatch corners wrapping round the sides, black lower bumper
        for (sd in floatArrayOf(-1f, 1f)) {
            lampUnit(b, sd * (hw - 0.15f), 0.86f, l / 2 - 0.07f, 0.2f, 0.26f, TAIL, 2, false)
            b.color(0xFFEDEDED.toInt(), 0f, 0, 0.8f); b.box(sd * (hw - 0.15f), 0.78f, l / 2 - 0.05f, 0.16f, 0.05f, 0.05f)
            b.color(TAIL, 0f, 2, 0.8f); b.box(sd * (hw - 0.1f), 0.86f, l / 2 - 0.16f, 0.05f, 0.18f, 0.16f)
        }
        b.color(PLASTIC, 0f, 0, 0.25f)
        b.box(0f, 0.34f, l / 2 - 0.02f, w - 0.14f, 0.12f, 0.08f)
        b.box(-(hw + 0.005f), 0.5f, 0.05f, 0.016f, 0.07f, l * 0.48f)
        b.box(hw + 0.005f, 0.5f, 0.05f, 0.016f, 0.07f, l * 0.48f)
        plate(b, 0.6f, l / 2 - 0.02f, false)
        // roof spoiler lip, rear wiper, antenna
        paint(b, 0.75f)
        b.box(0f, 1.345f, l / 2 - 0.76f, w - 0.56f, 0.03f, 0.14f)
        b.color(BLACK, 0f, 0, 0.3f)
        b.box(0.05f, 1.04f, l / 2 - 0.12f, 0.36f, 0.018f, 0.02f)
        antenna(b, 0f, 1.43f, -0.05f)
        doors(b, sh, floatArrayOf(-0.72f, 0.44f), floatArrayOf(0.3f))
        blinkers(b, hw, 0.56f, -l / 2 + 0.08f, 0.62f, l / 2 - 0.04f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.45f, 0.26f, l / 2 + 0.02f, 0.035f, 0.12f, 8)
        mirrors(b, hw, 0.9f, zb0 + 0.25f)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.2f), 0.64f, -l / 2 + 0.12f, hw - 0.2f, 0.64f, -l / 2 + 0.12f),
            floatArrayOf(-(hw - 0.15f), 0.86f, l / 2, hw - 0.15f, 0.86f, l / 2),
            floatArrayOf(-0.45f, 0.26f, l / 2 + 0.08f))
    }

    /** Pride: small boxy notchback, upright glass, rectangular lamps with amber corners, black bumpers. */
    fun pride(): VehicleModel {
        val b = MeshBuilder()
        val l = 3.94f; val w = 1.6f; val hw = w / 2; val r = 0.28f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        val zb0 = -l * 0.2f
        paint(b, 0.5f)
        val sh = Shell(l - 0.08f, w, zs, r, sill = 0.27f, belt = 0.8f, zCowl = zb0, zDeck = l * 0.26f,
            noseTop = 0.7f, tailTop = 0.79f, noseRound = 0.22f, tailRound = 0.18f, noseMinW = 0.92f, tailMinW = 0.93f,
            tumble = 0.06f, crown = 0.02f, flare = 0.015f)
        shell(b, sh)
        greenhouse(b, hw - 0.06f, zb0, l * 0.26f, 0.8f, hw - 0.15f, zb0 + 0.6f, l * 0.13f, 1.41f,
            cSolid = 0.26f, crown = 0.025f, roofArc = 0.006f, spec = 0.5f, hwBody = hw)
        // black full-width bumpers
        b.color(PLASTIC, 0f, 0, 0.2f)
        b.box(0f, 0.38f, -l / 2 - 0.01f, w + 0.02f, 0.15f, 0.12f)
        b.box(0f, 0.4f, l / 2 + 0.01f, w + 0.02f, 0.15f, 0.12f)
        // face: rectangular headlamps, amber corners, black slatted grille with a centre badge
        for (sd in floatArrayOf(-1f, 1f)) {
            lampUnit(b, sd * (hw - 0.27f), 0.62f, -l / 2 + 0.04f, 0.3f, 0.13f, HEAD, 1, true, bowls = 1)
            b.color(AMBER, 0f, 0, 0.6f); b.box(sd * (hw - 0.06f), 0.62f, -l / 2 + 0.07f, 0.08f, 0.13f, 0.06f)
        }
        grille(b, 0f, 0.62f, -l / 2 + 0.03f, w * 0.36f, 0.12f, 4, BLACK)
        b.color(CHROME, 0f, 0, 1f); b.box(0f, 0.62f, -l / 2 + 0.0f, 0.08f, 0.05f, 0.02f)
        // rear: square tail lamps (red / amber / clear), plate in the middle of the boot face
        for (sd in floatArrayOf(-1f, 1f)) {
            lampUnit(b, sd * (hw - 0.2f), 0.64f, l / 2 - 0.03f, 0.3f, 0.12f, TAIL, 2, false)
            b.color(AMBER, 0f, 0, 0.5f); b.box(sd * (hw - 0.07f), 0.64f, l / 2 - 0.0f, 0.06f, 0.12f, 0.03f)
            b.color(0xFFEDEDED.toInt(), 0f, 0, 0.8f); b.box(sd * (hw - 0.4f), 0.64f, l / 2 - 0.0f, 0.06f, 0.12f, 0.03f)
        }
        plate(b, 0.43f, -l / 2 - 0.075f, true); plate(b, 0.62f, l / 2 - 0.02f, false)
        b.color(PLASTIC, 0f, 0, 0.25f)
        b.box(-(hw + 0.005f), 0.52f, 0f, 0.014f, 0.05f, l * 0.55f)
        b.box(hw + 0.005f, 0.52f, 0f, 0.014f, 0.05f, l * 0.55f)
        // rain gutters on the roof edge
        b.color(BLACK, 0f, 0, 0.3f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.15f), 1.39f, (zb0 + 0.6f + l * 0.13f) / 2, 0.015f, 0.015f, l * 0.13f - zb0 - 0.62f)
        antenna(b, -(hw - 0.1f), 0.8f, zb0 + 0.05f, 0.5f)
        doors(b, sh, floatArrayOf(-0.76f, 0.02f, 0.86f), floatArrayOf(-0.08f, 0.76f))
        blinkers(b, hw, 0.5f, -l / 2 + 0.02f, 0.55f, l / 2 - 0.02f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(0.45f, 0.26f, l / 2 + 0.02f, 0.03f, 0.1f, 8)
        mirrors(b, hw, 0.9f, zb0 + 0.22f)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.27f), 0.62f, -l / 2, hw - 0.27f, 0.62f, -l / 2),
            floatArrayOf(-(hw - 0.2f), 0.64f, l / 2, hw - 0.2f, 0.64f, l / 2),
            floatArrayOf(0.45f, 0.26f, l / 2 + 0.07f))
    }

    /** Peykan: long flat 60s three-box saloon, slim pillars, big glass, twin lamps, lots of chrome. */
    fun peykan(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.32f; val w = 1.63f; val hw = w / 2; val r = 0.3f
        val zs = floatArrayOf(-l * 0.29f, l * 0.3f)
        val zb0 = -l * 0.15f
        paint(b, 0.45f)
        val sh = Shell(l - 0.08f, w, zs, r, sill = 0.3f, belt = 0.86f, zCowl = zb0, zDeck = l * 0.22f,
            noseTop = 0.8f, tailTop = 0.84f, noseRound = 0.16f, tailRound = 0.14f, noseMinW = 0.95f, tailMinW = 0.95f,
            tumble = 0.05f, crown = 0.015f, flare = 0.01f, lift = 0.04f)
        shell(b, sh)
        greenhouse(b, hw - 0.06f, zb0, l * 0.22f, 0.86f, hw - 0.13f, zb0 + 0.48f, l * 0.1f, 1.43f,
            cSolid = 0.1f, crown = 0.02f, roofArc = 0.008f, spec = 0.45f, hwBody = hw, beltColor = CHROME, bWidth = 0.06f)
        // chrome: full-width grille with twin square lamps, bumpers with overriders, side spear
        grille(b, 0f, 0.66f, -l / 2 + 0.0f, w - 0.16f, 0.2f, 5, CHROME)
        for (sd in floatArrayOf(-1f, 1f)) for (k in 0..1)
            lampUnit(b, sd * (hw - 0.18f - k * 0.21f), 0.66f, -l / 2 - 0.01f, 0.15f, 0.14f, HEAD, 1, true, bowls = 1, bezel = CHROME)
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.42f, -l / 2 - 0.03f, w + 0.04f, 0.09f, 0.09f)
        b.box(0f, 0.44f, l / 2 + 0.02f, w + 0.04f, 0.09f, 0.09f)
        for (sx in floatArrayOf(-0.35f, 0.35f)) b.box(sx, 0.47f, -l / 2 - 0.08f, 0.06f, 0.16f, 0.05f)
        b.box(-(hw + 0.006f), 0.64f, 0f, 0.01f, 0.022f, l * 0.88f)
        b.box(hw + 0.006f, 0.64f, 0f, 0.01f, 0.022f, l * 0.88f)
        b.box(0f, 0.86f, l / 2 - 0.03f, w - 0.2f, 0.018f, 0.03f)
        // boot face: upright tail lamps with amber tops, chrome finisher between them
        for (sd in floatArrayOf(-1f, 1f)) {
            lampUnit(b, sd * (hw - 0.14f), 0.66f, l / 2 - 0.02f, 0.18f, 0.12f, TAIL, 2, false, bezel = CHROME)
            b.color(AMBER, 0f, 0, 0.6f); b.box(sd * (hw - 0.14f), 0.76f, l / 2 - 0.0f, 0.18f, 0.06f, 0.04f)
        }
        b.color(CHROME, 0f, 0, 1f); b.box(0f, 0.7f, l / 2 + 0.0f, w - 0.62f, 0.05f, 0.03f)
        plate(b, 0.55f, -l / 2 - 0.02f, true); plate(b, 0.56f, l / 2 + 0.02f, false)
        // quarter-light (vent window) frames and chrome rain gutters
        b.color(CHROME, 0f, 0, 1f)
        for (sd in floatArrayOf(-1f, 1f)) {
            b.box(sd * (hw - 0.085f), 1.1f, zb0 + 0.34f, 0.015f, 0.44f, 0.018f)
            b.box(sd * (hw - 0.13f), 1.415f, (zb0 + 0.48f + l * 0.1f) / 2, 0.014f, 0.014f, l * 0.1f - zb0 - 0.5f)
        }
        antenna(b, hw - 0.12f, 0.86f, zb0 + 0.04f, 0.55f)
        doors(b, sh, floatArrayOf(-0.62f, 0.12f, 0.92f), floatArrayOf(0.0f, 0.82f), handleColor = CHROME, handleY = 0.78f)
        blinkers(b, hw, 0.52f, -l / 2 + 0.02f, 0.56f, l / 2 - 0.02f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.5f, 0.28f, l / 2 + 0.03f, 0.03f, 0.14f, 8)
        mirrors(b, hw, 0.98f, zb0 + 0.12f)
        archesAndUnder(b, w, l, zs, r, 0.24f)
        return VehicleModel(b.build(), l, w, hw - 0.12f, zs, r,
            floatArrayOf(-(hw - 0.28f), 0.66f, -l / 2, hw - 0.28f, 0.66f, -l / 2),
            floatArrayOf(-(hw - 0.14f), 0.66f, l / 2, hw - 0.14f, 0.66f, l / 2),
            floatArrayOf(-0.5f, 0.28f, l / 2 + 0.1f))
    }

    /** Samand: rounded family saloon, long sloping rear glass onto a high boot, oval chrome grille. */
    fun samand(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.5f; val w = 1.74f; val hw = w / 2; val r = 0.32f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        val zb0 = -l * 0.19f
        paint(b, 0.65f)
        val sh = Shell(l - 0.08f, w, zs, r, sill = 0.28f, belt = 0.84f, zCowl = zb0, zDeck = l * 0.25f,
            noseTop = 0.66f, tailTop = 0.9f, noseRound = 0.55f, tailRound = 0.38f, noseMinW = 0.76f, tailMinW = 0.84f,
            tumble = 0.11f, crown = 0.045f, flare = 0.025f)
        shell(b, sh)
        greenhouse(b, hw - 0.08f, zb0, l * 0.25f, 0.84f, hw - 0.24f, zb0 + 0.74f, l * 0.06f, 1.44f,
            yEnd = 0.88f, cSolid = 0.36f, crown = 0.06f, roofArc = 0.02f, spec = 0.65f, tailPinch = 0.03f, hwBody = hw)
        // face: wide slanted headlamps, oval chrome-ringed grille, painted bumper with black intake
        topLamp(b, sh, floatArrayOf(0.32f, -l / 2 + 0.08f, 0.72f, -l / 2 + 0.12f, 0.82f, -l / 2 + 0.44f, 0.42f, -l / 2 + 0.26f), HEAD, 1)
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.6f, -l / 2 + 0.08f, 0.56f, 0.16f, 0.05f)
        b.color(BLACK, 0f, 0, 0.2f)
        b.box(0f, 0.6f, -l / 2 + 0.065f, 0.5f, 0.11f, 0.05f)
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.6f, -l / 2 + 0.04f, 0.5f, 0.02f, 0.02f)
        b.box(0f, 0.6f, -l / 2 + 0.03f, 0.07f, 0.07f, 0.02f)
        grille(b, 0f, 0.36f, -l / 2 + 0.03f, 0.74f, 0.1f, 2, BLACK)
        for (sd in floatArrayOf(-1f, 1f)) { b.color(HEAD, 0f, 1, 1f); b.diskZ(sd * 0.62f, 0.36f, -l / 2 + 0.07f, 0.045f, 12, false) }
        plate(b, 0.46f, -l / 2 + 0.0f, true)
        // rear: wide wrap-round tail lamps joined by a smoked red band across the high boot
        for (sd in floatArrayOf(-1f, 1f)) {
            lampUnit(b, sd * (hw - 0.22f), 0.76f, l / 2 - 0.09f, 0.36f, 0.14f, TAIL, 2, false)
            b.color(TAIL, 0f, 2, 0.8f); b.box(sd * (hw - 0.06f), 0.76f, l / 2 - 0.2f, 0.06f, 0.12f, 0.2f)
        }
        b.color(0xFF5A0A0A.toInt(), 0f, 0, 0.9f)
        b.box(0f, 0.76f, l / 2 - 0.06f, 0.62f, 0.08f, 0.04f)
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.36f, l / 2 - 0.03f, w - 0.2f, 0.1f, 0.08f)
        plate(b, 0.56f, l / 2 - 0.03f, false)
        b.color(CHROME, 0f, 0, 1f)
        b.box(-(hw + 0.004f), 0.56f, 0f, 0.01f, 0.03f, l * 0.5f)
        b.box(hw + 0.004f, 0.56f, 0f, 0.01f, 0.03f, l * 0.5f)
        antenna(b, 0f, 1.46f, l * 0.02f, 0.2f)
        doors(b, sh, floatArrayOf(-0.86f, 0.08f, 1.0f), floatArrayOf(-0.04f, 0.86f), handleColor = CHROME)
        blinkers(b, hw, 0.52f, -l / 2 + 0.06f, 0.6f, l / 2 - 0.05f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(0.5f, 0.28f, l / 2 + 0.02f, 0.035f, 0.12f, 8)
        mirrors(b, hw, 0.95f, zb0 + 0.24f)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.24f), 0.66f, -l / 2 + 0.2f, hw - 0.24f, 0.66f, -l / 2 + 0.2f),
            floatArrayOf(-(hw - 0.22f), 0.76f, l / 2, hw - 0.22f, 0.76f, l / 2),
            floatArrayOf(0.5f, 0.28f, l / 2 + 0.08f))
    }

    /** Pars: crisp wedge saloon, low nose, slim full-width lamp band, full-width red tail band, boot lip. */
    fun pars(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.42f; val w = 1.72f; val hw = w / 2; val r = 0.32f
        val zs = floatArrayOf(-l * 0.31f, l * 0.3f)
        val zb0 = -l * 0.18f
        paint(b, 0.7f)
        val sh = Shell(l - 0.08f, w, zs, r, sill = 0.27f, belt = 0.82f, zCowl = zb0, zDeck = l * 0.26f,
            noseTop = 0.6f, tailTop = 0.87f, noseRound = 0.36f, tailRound = 0.22f, noseMinW = 0.84f, tailMinW = 0.9f,
            tumble = 0.08f, crown = 0.03f, flare = 0.02f)
        shell(b, sh)
        greenhouse(b, hw - 0.07f, zb0, l * 0.26f, 0.82f, hw - 0.2f, zb0 + 0.76f, l * 0.08f, 1.41f,
            yEnd = 0.85f, cSolid = 0.22f, crown = 0.04f, roofArc = 0.012f, spec = 0.7f, hwBody = hw, bWidth = 0.07f)
        // full-width slim lamp band: headlamps + black grille strip with chrome edge
        for (sd in floatArrayOf(-1f, 1f)) lampUnit(b, sd * (hw - 0.3f), 0.56f, -l / 2 + 0.07f, 0.46f, 0.09f, HEAD, 1, true, bowls = 2)
        b.color(BLACK, 0f, 0, 0.3f)
        b.box(0f, 0.56f, -l / 2 + 0.06f, 0.42f, 0.08f, 0.05f)
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.6f, -l / 2 + 0.05f, w - 0.2f, 0.012f, 0.04f)
        b.box(0f, 0.56f, -l / 2 + 0.03f, 0.07f, 0.05f, 0.02f)
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.35f, -l / 2 + 0.01f, w - 0.02f, 0.16f, 0.1f)
        grille(b, 0f, 0.31f, -l / 2 - 0.04f, 0.8f, 0.06f, 2, BLACK, 0.015f)
        plate(b, 0.42f, -l / 2 - 0.045f, true)
        // rear: continuous red band between the lamps, white reversing lamps, boot lid lip
        b.color(0xFF16181C.toInt(), 0f, 0, 0.9f)
        b.box(0f, 0.74f, l / 2 - 0.06f, w - 0.1f, 0.15f, 0.05f)
        b.color(TAIL, 0f, 2, 0.8f)
        b.box(0f, 0.74f, l / 2 - 0.045f, w - 0.14f, 0.12f, 0.05f)
        b.color(0xFFE8E8E8.toInt(), 0f, 0, 0.6f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.5f), 0.74f, l / 2 - 0.015f, 0.12f, 0.1f, 0.02f)
        b.color(0xFF2A0808.toInt(), 0f, 0, 0.8f)
        b.box(0f, 0.74f, l / 2 - 0.012f, 0.42f, 0.1f, 0.02f)
        paint(b, 0.7f)
        b.box(0f, 0.9f, l / 2 - 0.1f, w - 0.3f, 0.035f, 0.12f)
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.4f, l / 2 - 0.02f, w - 0.04f, 0.18f, 0.1f)
        plate(b, 0.56f, l / 2 - 0.02f, false)
        b.color(PLASTIC, 0f, 0, 0.25f)
        b.box(-(hw + 0.005f), 0.48f, 0f, 0.014f, 0.07f, l * 0.6f)
        b.box(hw + 0.005f, 0.48f, 0f, 0.014f, 0.07f, l * 0.6f)
        antenna(b, 0f, 1.43f, l * 0.04f, 0.2f)
        doors(b, sh, floatArrayOf(-0.82f, 0.12f, 1.02f), floatArrayOf(0.0f, 0.88f))
        blinkers(b, hw, 0.5f, -l / 2 + 0.06f, 0.6f, l / 2 - 0.05f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(-0.5f, 0.27f, l / 2 + 0.02f, 0.035f, 0.12f, 8)
        mirrors(b, hw, 0.93f, zb0 + 0.24f)
        archesAndUnder(b, w, l, zs, r, 0.22f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.3f), 0.56f, -l / 2, hw - 0.3f, 0.56f, -l / 2),
            floatArrayOf(-(hw - 0.2f), 0.74f, l / 2, hw - 0.2f, 0.74f, l / 2),
            floatArrayOf(-0.5f, 0.27f, l / 2 + 0.08f))
    }

    /** Zamyad pickup ("vanet Nissan"): flat cab-forward nose, round lamps, long steel bed with rails. */
    fun zamyad(): VehicleModel {
        val b = MeshBuilder()
        val l = 4.72f; val w = 1.7f; val hw = w / 2; val r = 0.36f
        val zs = floatArrayOf(-l * 0.29f, l * 0.27f)
        val zc0 = -l / 2 + 0.75f; val zc1 = zc0 + 1.25f
        paint(b, 0.4f)
        val sh = Shell(l - 0.06f, w, zs, r, sill = 0.5f, belt = 1.06f, zCowl = zc0, zDeck = l / 2 - 0.05f,
            noseTop = 1.0f, tailTop = 1.04f, noseRound = 0.22f, tailRound = 0.1f, noseMinW = 0.92f, tailMinW = 0.97f,
            tumble = 0.04f, crown = 0.015f, flare = 0.02f, lift = 0.05f)
        shell(b, sh)
        greenhouse(b, hw - 0.06f, zc0, zc1 - 0.02f, 1.06f, hw - 0.13f, zc0 + 0.32f, zc1 - 0.1f, 1.76f,
            cSolid = 0.12f, bPillar = false, crown = 0.02f, roofArc = 0.005f, spec = 0.4f, hwBody = hw)
        // cab back wall with its small window
        paint(b, 0.4f)
        b.box(0f, 1.4f, zc1 - 0.03f, w - 0.12f, 0.7f, 0.04f)
        b.color(0xFF0A121C.toInt(), 0f, 0, 0.95f)
        b.box(0f, 1.48f, zc1 - 0.005f, w - 0.5f, 0.26f, 0.01f)
        // steel bed with drop sides, ribbed floor, headboard rail
        val bedLen = l / 2 - zc1
        b.color(0xFF2B2E33.toInt(), 0f, 0, 0.35f)
        b.box(-(hw - 0.03f), 1.22f, zc1 + bedLen / 2, 0.05f, 0.32f, bedLen - 0.02f)
        b.box(hw - 0.03f, 1.22f, zc1 + bedLen / 2, 0.05f, 0.32f, bedLen - 0.02f)
        b.box(0f, 1.22f, l / 2 - 0.04f, w, 0.32f, 0.05f)
        paint(b, 0.4f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.03f), 1.39f, zc1 + bedLen / 2, 0.07f, 0.03f, bedLen)
        b.box(0f, 1.39f, l / 2 - 0.04f, w, 0.03f, 0.07f)
        b.color(0xFF141518.toInt(), 0f, 0, 0.15f)
        b.box(0f, 1.075f, zc1 + bedLen / 2, w - 0.1f, 0.02f, bedLen - 0.06f)
        b.color(0xFF22252A.toInt(), 0f, 0, 0.3f)
        for (i in -3..3) b.box(i * 0.2f, 1.09f, zc1 + bedLen / 2, 0.04f, 0.015f, bedLen - 0.1f)
        b.color(0xFF2B2E33.toInt(), 0f, 0, 0.35f)
        b.box(0f, 1.66f, zc1 + 0.08f, w - 0.2f, 0.04f, 0.04f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.14f), 1.46f, zc1 + 0.08f, 0.04f, 0.38f, 0.04f)
        // flat nose: slatted grille between round chrome-ringed lamps, amber indicators, chrome bumper
        grille(b, 0f, 0.86f, -l / 2 + 0.02f, w - 0.66f, 0.2f, 4, CHROME)
        b.color(HEAD, 0f, 1, 1f)
        for (sd in floatArrayOf(-1f, 1f)) b.diskZ(sd * (hw - 0.2f), 0.86f, -l / 2 - 0.005f, 0.1f, 16, false)
        b.color(CHROME, 0f, 0, 1f)
        for (sd in floatArrayOf(-1f, 1f)) b.cylinderZ(sd * (hw - 0.2f), 0.86f, -l / 2 + 0.03f, 0.125f, 0.05f, 16)
        b.color(AMBER, 0f, 0, 0.6f)
        for (sd in floatArrayOf(-1f, 1f)) b.box(sd * (hw - 0.2f), 0.7f, -l / 2 + 0.01f, 0.16f, 0.06f, 0.04f)
        b.color(CHROME, 0f, 0, 1f)
        b.box(0f, 0.56f, -l / 2 - 0.02f, w + 0.02f, 0.14f, 0.1f)
        b.color(DARK, 0f, 0, 0.3f)
        b.box(0f, 0.58f, l / 2 + 0.0f, w + 0.02f, 0.12f, 0.1f)
        for (sd in floatArrayOf(-1f, 1f)) lampUnit(b, sd * (hw - 0.12f), 0.82f, l / 2 + 0.0f, 0.14f, 0.16f, TAIL, 2, false)
        plate(b, 0.58f, -l / 2 - 0.075f, true); plate(b, 0.82f, l / 2 + 0.03f, false)
        doors(b, sh, floatArrayOf(zc0 + 0.05f, zc1 - 0.06f), floatArrayOf(zc1 - 0.22f), yTop = 1.04f, handleY = 0.98f)
        blinkers(b, hw, 0.7f, -l / 2 + 0.02f, 0.8f, l / 2 - 0.0f)
        b.color(CHROME, 0f, 0, 1f)
        b.cylinderZ(0.55f, 0.42f, l / 2 - 0.1f, 0.035f, 0.16f, 8)
        mirrors(b, hw, 1.28f, zc0 + 0.2f)
        archesAndUnder(b, w, l, zs, r, 0.42f)
        return VehicleModel(b.build(), l, w, hw - 0.1f, zs, r,
            floatArrayOf(-(hw - 0.2f), 0.86f, -l / 2, hw - 0.2f, 0.86f, -l / 2),
            floatArrayOf(-(hw - 0.12f), 0.82f, l / 2, hw - 0.12f, 0.82f, l / 2),
            floatArrayOf(0.55f, 0.42f, l / 2 + 0.0f))
    }
}
