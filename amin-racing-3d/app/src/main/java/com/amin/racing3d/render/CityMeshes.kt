package com.amin.racing3d.render

import com.amin.racing3d.game.City
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * v2.1 open-world city: static geometry built once from [City] (streets, sidewalks, lots,
 * kerbs, markings, the river channel and the tunnel facades). Each mesh is in world space and
 * drawn with a single identity instance, so the whole city ground costs five draw calls.
 *
 * Height levels (no two surfaces share a plane, so nothing z-fights):
 *   outside grass -0.06 · streets 0.00 · markings 0.015 · sidewalks / lots / kerb tops 0.16
 *   · river surface -2.4 (its walls hide the gap).
 * Every surface is tiled in world space (UV modes 2, 6, 7), so streets in both directions,
 * bridges and lots use the same texel density with no stretching or seams.
 */
object CityMeshes {
    const val Y_WALK = City.CURB_H
    const val Y_MARK = 0.015f
    const val Y_WATER = -2.4f
    private const val KERB = 0.22f
    private const val PROM = 1.6f   // riverside promenade width inside a water block

    class Set(val asphalt: Mesh, val pave: Mesh, val grass: Mesh, val detail: Mesh, val water: Mesh)

    fun build(): Set {
        val asphalt = MeshBuilder(); val pave = MeshBuilder(); val grass = MeshBuilder()
        val detail = MeshBuilder(); val water = MeshBuilder()
        asphalt.color(0xFFFFFFFF.toInt(), 0f, 0, 0.3f)
        pave.color(0xFFFFFFFF.toInt(), 0f, 0, 0.12f)
        grass.color(0xFFFFFFFF.toInt(), 0f, 0, 0.03f)
        water.color(0xFF1E4C68.toInt(), 0f, 0, 0.95f)
        streets(asphalt)
        markings(detail)
        blocks(asphalt, pave, grass, detail, water)
        outside(grass)
        tunnel(detail)
        return Set(asphalt.build(), pave.build(), grass.build(), detail.build(), water.build())
    }

    /** planeY split into ≤ step chunks (better depth interpolation on mobile GPUs) */
    private fun plane(b: MeshBuilder, x0: Float, z0: Float, x1: Float, z1: Float, y: Float, step: Float = 42f) {
        if (x1 - x0 < 0.01f || z1 - z0 < 0.01f) return
        val nx = max(1, ceil((x1 - x0) / step).toInt()); val nz = max(1, ceil((z1 - z0) / step).toInt())
        val dx = (x1 - x0) / nx; val dz = (z1 - z0) / nz
        for (i in 0 until nx) for (j in 0 until nz)
            b.planeY(x0 + i * dx, z0 + j * dz, x0 + (i + 1) * dx, z0 + (j + 1) * dz, y)
    }

    /** strip along an axis: axis 0 runs along z (lateral = x), axis 1 runs along x (lateral = z) */
    private fun strip(b: MeshBuilder, axis: Int, c: Float, s0: Float, s1: Float, w: Float, y: Float = Y_MARK) {
        if (s1 - s0 < 0.05f) return
        if (axis == 0) plane(b, c - w / 2, s0, c + w / 2, s1, y) else plane(b, s0, c - w / 2, s1, c + w / 2, y)
    }

    private fun dashed(b: MeshBuilder, axis: Int, c: Float, s0: Float, s1: Float, w: Float, dash: Float, gap: Float) {
        var s = s0 + gap * 0.5f
        while (s < s1) { strip(b, axis, c, s, min(s + dash, s1), w); s += dash + gap }
    }

    private fun lo(i: Int) = City.lineCoord(i) - City.lineHalf(i)
    private fun hi(i: Int) = City.lineCoord(i) + City.lineHalf(i)

    // ---------------------------------------------------------------- streets
    private fun streets(b: MeshBuilder) {
        val n = City.N
        // N-S lines run the full height (they own every junction box); E-W lines fill the gaps
        for (i in 0..n) plane(b, lo(i), lo(0), hi(i), hi(n), 0f)
        for (j in 0..n) for (i in 0 until n) plane(b, hi(i), lo(j), lo(i + 1), hi(j), 0f)
    }

    private fun markings(b: MeshBuilder) {
        val n = City.N
        val white = 0xFFE9E9E3.toInt(); val yellow = 0xFFE3B536.toInt()
        for (axis in 0..1) for (line in 0..n) for (k in 0 until n) {
            // segment between junction k and k+1 along this line
            val s0 = hi(k); val s1 = lo(k + 1)
            val c = City.lineCoord(line)
            val h = City.lineHalf(line)
            val lightsA = if (axis == 0) City.hasLights(line, k) else City.hasLights(k, line)
            val lightsB = if (axis == 0) City.hasLights(line, k + 1) else City.hasLights(k + 1, line)
            val a = s0 + (if (lightsA) 4.4f else 0.6f)
            val e = s1 - (if (lightsB) 4.4f else 0.6f)
            b.color(white, 0f, 0, 0.3f)
            strip(b, axis, c - h + 0.35f, a, e, 0.12f)
            strip(b, axis, c + h - 0.35f, a, e, 0.12f)
            if (City.lanesPerDir(line) == 2) {
                val kk = (h / 10f).coerceAtLeast(0.86f)
                val div = 4.15f * kk
                dashed(b, axis, c - div, a + 2f, e - 8f, 0.12f, 3f, 6f)
                dashed(b, axis, c + div, a + 2f, e - 8f, 0.12f, 3f, 6f)
                b.color(yellow, 0f, 0, 0.3f)
                strip(b, axis, c - 0.16f, a, e, 0.11f)
                strip(b, axis, c + 0.16f, a, e, 0.11f)
            } else {
                // dashed centre line, solid on the last 12 m before signalled junctions
                val da = if (lightsA) a + 12f else a
                val de = if (lightsB) e - 12f else e
                dashed(b, axis, c, da, de, 0.12f, 3f, 5f)
                if (lightsA) strip(b, axis, c, a, da, 0.12f)
                if (lightsB) strip(b, axis, c, de, e, 0.12f)
            }
            // stop lines and zebra crossings at signalled junctions
            b.color(white, 0f, 0, 0.3f)
            for (end in 0..1) {
                val lit = if (end == 0) lightsA else lightsB
                if (!lit) continue
                val edge = if (end == 0) s0 else s1
                val sgn = if (end == 0) 1f else -1f      // pointing away from the junction
                // zebra: bars along the travel direction, 0.5 m wide, 1.1 m pitch
                val z0 = edge + sgn * 0.6f; val z1 = edge + sgn * 3.4f
                var t = -h + 0.6f
                while (t < h - 0.4f) {
                    val lc = c + t + 0.25f
                    strip(b, axis, lc, min(z0, z1), max(z0, z1), 0.5f)
                    t += 1.1f
                }
                // stop line over the incoming half (right-hand traffic)
                // axis 0: approaching end 0 (from +s side, heading -s) uses the + side … see CitySim.laneCoord
                val sl = edge + sgn * 4.0f
                val incomingPlus = if (axis == 0) end == 0 else end == 1
                val l0 = if (incomingPlus) c else c - h + 0.3f
                val l1 = if (incomingPlus) c + h - 0.3f else c
                if (axis == 0) plane(b, l0, min(sl, sl + sgn * 0.4f), l1, max(sl, sl + sgn * 0.4f), Y_MARK)
                else plane(b, min(sl, sl + sgn * 0.4f), l0, max(sl, sl + sgn * 0.4f), l1, Y_MARK)
            }
        }
    }

    // ---------------------------------------------------------------- blocks
    private fun blocks(asphalt: MeshBuilder, pave: MeshBuilder, grass: MeshBuilder, detail: MeshBuilder, water: MeshBuilder) {
        val kerbTop = 0xFFC4C1B9.toInt(); val kerbFace = 0xFFA9A69E.toInt()
        for (b in City.blocks) {
            val x0 = b.x0; val z0 = b.z0; val x1 = b.x1; val z1 = b.z1
            // kerb faces (street side) and the stone kerb top
            detail.color(kerbFace, 0f, 0, 0.1f)
            detail.quad(x0, 0f, z0, x1, 0f, z0, x1, Y_WALK, z0, x0, Y_WALK, z0, 0f, 0f, -1f)
            detail.quad(x0, 0f, z1, x1, 0f, z1, x1, Y_WALK, z1, x0, Y_WALK, z1, 0f, 0f, 1f)
            detail.quad(x0, 0f, z0, x0, 0f, z1, x0, Y_WALK, z1, x0, Y_WALK, z0, -1f, 0f, 0f)
            detail.quad(x1, 0f, z0, x1, 0f, z1, x1, Y_WALK, z1, x1, Y_WALK, z0, 1f, 0f, 0f)
            detail.color(kerbTop, 0f, 0, 0.15f)
            plane(detail, x0, z0, x1, z0 + KERB, Y_WALK)
            plane(detail, x0, z1 - KERB, x1, z1, Y_WALK)
            plane(detail, x0, z0 + KERB, x0 + KERB, z1 - KERB, Y_WALK)
            plane(detail, x1 - KERB, z0 + KERB, x1, z1 - KERB, Y_WALK)
            if (b.district == City.D_WATER) { river(b, pave, detail, water); continue }
            // sidewalk ring
            val lx0 = b.lx0; val lz0 = b.lz0; val lx1 = b.lx1; val lz1 = b.lz1
            plane(pave, x0 + KERB, z0 + KERB, x1 - KERB, lz0, Y_WALK)
            plane(pave, x0 + KERB, lz1, x1 - KERB, z1 - KERB, Y_WALK)
            plane(pave, x0 + KERB, lz0, lx0, lz1, Y_WALK)
            plane(pave, lx1, lz0, x1 - KERB, lz1, Y_WALK)
            // the lot itself
            val lot = when (b.district) {
                City.D_RESIDENTIAL, City.D_SUBURB, City.D_PARK -> grass
                City.D_INDUSTRIAL, City.D_PARKING -> asphalt
                else -> pave
            }
            plane(lot, lx0, lz0, lx1, lz1, Y_WALK)
            if (lot === grass) {
                // a low stone edging between the sidewalk and the lawn
                detail.color(0xFF9A978F.toInt(), 0f, 0, 0.1f)
                detail.box((lx0 + lx1) / 2, Y_WALK + 0.04f, lz0 + 0.06f, lx1 - lx0, 0.08f, 0.12f)
                detail.box((lx0 + lx1) / 2, Y_WALK + 0.04f, lz1 - 0.06f, lx1 - lx0, 0.08f, 0.12f)
                detail.box(lx0 + 0.06f, Y_WALK + 0.04f, (lz0 + lz1) / 2, 0.12f, 0.08f, lz1 - lz0 - 0.24f)
                detail.box(lx1 - 0.06f, Y_WALK + 0.04f, (lz0 + lz1) / 2, 0.12f, 0.08f, lz1 - lz0 - 0.24f)
            }
        }
    }

    /** River block: promenades on both banks, stone walls down to the water and railings. */
    private fun river(b: City.Block, pave: MeshBuilder, detail: MeshBuilder, water: MeshBuilder) {
        val x0 = b.x0; val x1 = b.x1
        // the channel runs on under the bridges: extend to the street centre lines between water blocks
        val z0 = if (b.bj == 0) b.z0 else City.lineCoord(b.bj)
        val z1 = if (b.bj == City.N - 1) b.z1 else City.lineCoord(b.bj + 1)
        val wx0 = x0 + PROM; val wx1 = x1 - PROM
        plane(pave, x0 + KERB, b.z0 + KERB, wx0, b.z1 - KERB, Y_WALK)
        plane(pave, wx1, b.z0 + KERB, x1 - KERB, b.z1 - KERB, Y_WALK)
        plane(water, wx0, z0, wx1, z1, Y_WATER, 30f)
        val wall = 0xFF8E8A80.toInt()
        detail.color(wall, 0f, 0, 0.08f)
        detail.quad(wx0, Y_WATER, z0, wx0, Y_WATER, z1, wx0, Y_WALK, z1, wx0, Y_WALK, z0, 1f, 0f, 0f)
        detail.quad(wx1, Y_WATER, z0, wx1, Y_WATER, z1, wx1, Y_WALK, z1, wx1, Y_WALK, z0, -1f, 0f, 0f)
        // under the bridges the street asphalt is the deck; close the channel walls up to road level
        if (b.bj == 0) detail.quad(wx0, Y_WATER, z0, wx1, Y_WATER, z0, wx1, 0f, z0, wx0, 0f, z0, 0f, 0f, 1f)
        if (b.bj == City.N - 1) detail.quad(wx0, Y_WATER, z1, wx1, Y_WATER, z1, wx1, 0f, z1, wx0, 0f, z1, 0f, 0f, -1f)
        // a darker wet band just above the water line
        detail.color(0xFF5E5C55.toInt(), 0f, 0, 0.3f)
        detail.box(wx0 + 0.02f, Y_WATER + 0.25f, (z0 + z1) / 2, 0.04f, 0.5f, z1 - z0)
        detail.box(wx1 - 0.02f, Y_WATER + 0.25f, (z0 + z1) / 2, 0.04f, 0.5f, z1 - z0)
        // railings along the promenades (not across the bridges: those have parapets)
        detail.color(0xFF3B4048.toInt(), 0f, 0, 0.5f)
        for (rx in floatArrayOf(wx0 - 0.08f, wx1 + 0.08f)) {
            val ra = b.z0 + KERB + 0.3f; val rb = b.z1 - KERB - 0.3f
            detail.box(rx, Y_WALK + 1.0f, (ra + rb) / 2, 0.06f, 0.06f, rb - ra)
            detail.box(rx, Y_WALK + 0.55f, (ra + rb) / 2, 0.04f, 0.04f, rb - ra)
            var z = ra
            while (z <= rb + 0.01f) { detail.box(rx, Y_WALK + 0.5f, z, 0.06f, 1.0f, 0.06f); z += 2.4f }
        }
        // railings where the river ends at the ring highway
        if (b.bj == 0 || b.bj == City.N - 1) {
            val rz = if (b.bj == 0) b.z0 + 0.4f else b.z1 - 0.4f
            detail.box((wx0 + wx1) / 2, Y_WALK + 1.0f, rz, wx1 - wx0, 0.06f, 0.06f)
            var x = wx0
            while (x <= wx1) { detail.box(x, Y_WALK + 0.5f, rz, 0.06f, 1.0f, 0.06f); x += 2.4f }
        }
    }

    /** Countryside around the ring highway (the city itself is fully covered by streets and blocks). */
    private fun outside(b: MeshBuilder) {
        val lo = lo(0); val hi = hi(City.N)
        val far = 1400f
        b.planeY(-far, -far, far + City.SIZE, lo, -0.06f)
        b.planeY(-far, hi, far + City.SIZE, far + City.SIZE, -0.06f)
        b.planeY(-far, lo, lo, hi, -0.06f)
        b.planeY(hi, lo, far + City.SIZE, hi, -0.06f)
    }

    /** Portal facades of the north-ring tunnel (the tube itself is instanced tunnel sections). */
    private fun tunnel(b: MeshBuilder) {
        val h = City.lineHalf(0)
        for (end in 0..1) {
            val x = if (end == 0) City.TUNNEL_X0 else City.TUNNEL_X1
            val out = if (end == 0) -1f else 1f
            b.color(0xFF77746D.toInt(), 0f, 0, 0.12f)
            b.box(x + out * 0.8f, 10.0f, 0f, 1.6f, 4.0f, 2f * h + 6f)
            b.box(x + out * 0.8f, 4.0f, -h - 2.2f, 1.6f, 8f, 3.4f)
            b.box(x + out * 0.8f, 4.0f, h + 0.9f, 1.6f, 8f, 1.4f)
            // yellow/black clearance band
            b.color(0xFFF2C230.toInt(), 0f, 0, 0.2f)
            b.box(x + out * 1.62f, 8.3f, 0f, 0.05f, 0.4f, 2f * h)
        }
        // cover over the tube between the portals
        b.color(0xFF4F7440.toInt(), 0f, 0, 0.04f)
        b.taper(City.TUNNEL_X0, City.TUNNEL_X1, -h - 30f, h + 1.6f, 8.7f, City.TUNNEL_X0 + 6f, City.TUNNEL_X1 - 6f, -h - 26f, -2f, 14f, bottom = false)
    }

    /** Signed travel direction is not needed here; kept for callers that need kerb distance. */
    fun distToKerb(x: Float, z: Float, b: City.Block): Float =
        min(min(abs(x - b.x0), abs(x - b.x1)), min(abs(z - b.z0), abs(z - b.z1)))
}
