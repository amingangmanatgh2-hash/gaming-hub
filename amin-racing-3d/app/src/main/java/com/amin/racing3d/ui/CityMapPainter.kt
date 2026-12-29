package com.amin.racing3d.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.amin.racing3d.core.Lang
import com.amin.racing3d.game.City
import com.amin.racing3d.game.CitySim
import com.amin.racing3d.game.World
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the open-world city map (v2.1) for the HUD minimap and the phone's Maps app:
 * districts, streets, the river, points of interest, the taxi route and targets, and the player.
 * Allocation free per frame (paths / rects are reused).
 */
class CityMapPainter(private val density: Float) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.bold; textAlign = Paint.Align.CENTER }
    private val route = Path()
    private val arrow = Path()
    private val r = RectF()

    /**
     * @param cx,cy screen centre; [ppm] pixels per metre; [headingUp] rotates the map with the car.
     * @param labels draw POI glyphs and district names (phone map)
     */
    fun draw(cv: Canvas, w: World, cx: Float, cy: Float, ppm: Float, headingUp: Boolean, labels: Boolean,
             panX: Float = 0f, panZ: Float = 0f) {
        val sim = w.city
        val onFoot = sim.onFoot
        val fx = (if (onFoot) sim.footX else sim.x) + panX
        val fz = (if (onFoot) sim.footZ else sim.z) + panZ
        val heading = if (onFoot) sim.footYaw else sim.yaw
        cv.save()
        cv.translate(cx, cy)
        if (headingUp) cv.rotate(Math.toDegrees(heading.toDouble()).toFloat())
        fun sx(x: Float) = (x - fx) * ppm
        fun sy(z: Float) = (z - fz) * ppm
        // countryside, then the whole city footprint as street asphalt
        cv.drawColor(0xFF1B3324.toInt())
        val lo = -City.lineHalf(0); val hi = City.SIZE + City.lineHalf(City.N)
        p.style = Paint.Style.FILL
        p.color = 0xFF4A505C.toInt()
        cv.drawRect(sx(lo), sy(lo), sx(hi), sy(hi), p)
        // blocks coloured by district
        for (b in City.blocks) {
            p.color = DISTRICT_COLORS[b.district.coerceIn(0, DISTRICT_COLORS.size - 1)]
            cv.drawRect(sx(b.x0), sy(b.z0), sx(b.x1), sy(b.z1), p)
            if (b.district == City.D_WATER) continue
            // building footprints (zoomed in only)
            if (ppm > 0.9f) {
                p.color = 0x22000000
                for (s in b.solids) if ((s[2] - s[0]) * (s[3] - s[1]) > 30f) cv.drawRect(sx(s[0]), sy(s[1]), sx(s[2]), sy(s[3]), p)
            }
        }
        // the river continues under the bridges
        p.color = DISTRICT_COLORS[City.D_WATER]
        val rx0 = City.lineCoord(City.RIVER_COL) + City.lineHalf(City.RIVER_COL)
        val rx1 = City.lineCoord(City.RIVER_COL + 1) - City.lineHalf(City.RIVER_COL + 1)
        for (j in 1 until City.N) cv.drawRect(sx(rx0), sy(City.lineCoord(j) - City.lineHalf(j)), sx(rx1), sy(City.lineCoord(j) - City.lineHalf(j) + 1.2f), p)
        // ring highway and the avenue stand out
        p.color = 0xFFC9A04A.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = max(2f, 2.2f * ppm)
        cv.drawRect(sx(0f), sy(0f), sx(City.SIZE), sy(City.SIZE), p)
        p.color = 0xFF8A93A6.toInt()
        p.strokeWidth = max(1.5f, 1.6f * ppm)
        val a = City.lineCoord(City.AVENUE)
        cv.drawLine(sx(a), sy(0f), sx(a), sy(City.SIZE), p)
        cv.drawLine(sx(0f), sy(a), sx(City.SIZE), sy(a), p)
        // tunnel
        p.color = 0xAA101216.toInt()
        p.strokeWidth = max(3f, 4f * ppm)
        cv.drawLine(sx(City.TUNNEL_X0), sy(0f), sx(City.TUNNEL_X1), sy(0f), p)
        p.style = Paint.Style.FILL

        // taxi route + targets
        val ts = sim.taxiState
        val riding = ts == CitySim.TAXI_RIDING
        val hasTarget = ts == CitySim.TAXI_PICKUP || ts == CitySim.TAXI_BOARDING || riding || ts == CitySim.TAXI_OFFER
        if (hasTarget) {
            val tx = if (riding) sim.drop[3] else sim.pick[3]
            val tz = if (riding) sim.drop[4] else sim.pick[4]
            val col = if (riding) Ui.GREEN else Ui.YELLOW
            if (ts != CitySim.TAXI_OFFER) {
                route.rewind()
                route.moveTo(sx(sim.x), sy(sim.z))
                for (k in 0 until sim.routeLen) route.lineTo(sx(City.nodeX(sim.route[k])), sy(City.nodeZ(sim.route[k])))
                route.lineTo(sx(tx), sy(tz))
                p.style = Paint.Style.STROKE
                p.strokeJoin = Paint.Join.ROUND
                p.strokeCap = Paint.Cap.ROUND
                p.strokeWidth = max(4f * density, 3.2f * ppm)
                p.color = 0xAA000000.toInt()
                cv.drawPath(route, p)
                p.strokeWidth = max(2.4f * density, 2f * ppm)
                p.color = col
                cv.drawPath(route, p)
                p.style = Paint.Style.FILL
            }
            pin(cv, sx(tx), sy(tz), col, headingUp, heading)
            if (ts == CitySim.TAXI_OFFER || ts == CitySim.TAXI_PICKUP) pin(cv, sx(sim.drop[3]), sy(sim.drop[4]), Ui.withAlpha(Ui.GREEN, 0x88), headingUp, heading)
        }
        // City Run: the route to the current checkpoint, the next one dimmed
        if (sim.runOn && !sim.runDone) {
            val i = sim.runIndex
            val tx = sim.runTargetX(); val tz = sim.runTargetZ()
            route.rewind()
            route.moveTo(sx(sim.x), sy(sim.z))
            for (k in 0 until sim.routeLen) route.lineTo(sx(City.nodeX(sim.route[k])), sy(City.nodeZ(sim.route[k])))
            route.lineTo(sx(tx), sy(tz))
            p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = max(4f * density, 3.2f * ppm); p.color = 0xAA000000.toInt(); cv.drawPath(route, p)
            p.strokeWidth = max(2.4f * density, 2f * ppm); p.color = Ui.CYAN; cv.drawPath(route, p)
            p.style = Paint.Style.FILL
            if (i + 1 < sim.runCount) pin(cv, sx(sim.runPts[(i + 1) * 5 + 3]), sy(sim.runPts[(i + 1) * 5 + 4]), Ui.withAlpha(Ui.CYAN, 0x66), headingUp, heading)
            pin(cv, sx(tx), sy(tz), Ui.CYAN, headingUp, heading)
        }
        // local multiplayer: next checkpoints and the other players
        val mpm = w.mp
        if (mpm != null) {
            val c = mpm.course
            for (k in mpm.lprogress until minOf(c.count, mpm.lprogress + 2)) {
                val col = if (k == c.count - 1) Ui.YELLOW else if (k == mpm.lprogress) Ui.CYAN else Ui.withAlpha(Ui.CYAN, 0x77)
                pin(cv, sx(c.x[k]), sy(c.z[k]), col, headingUp, heading)
            }
            for (r in mpm.remotes) {
                if (!r.present || !r.visible) continue
                val qx = sx(r.x); val qz = sy(r.z)
                p.color = 0xFF000000.toInt(); cv.drawCircle(qx, qz, 6f * density, p)
                p.color = if (r.connected) MP_COLORS[r.id % MP_COLORS.size] else 0xFF777777.toInt()
                cv.drawCircle(qx, qz, 4.6f * density, p)
            }
        }
        // v3.3 speed cameras (Free Roam): a small orange camera badge on the road
        if (w.speedCamsOn) {
            for (c in City.speedCams) {
                val vertical = c[2] < 0.5f
                val qx = sx(if (vertical) c[3] else c[5]); val qz = sy(if (vertical) c[5] else c[3])
                val rr = (if (labels) 8f else 4.2f) * density
                p.color = 0xEE0B0F1C.toInt(); cv.drawCircle(qx, qz, rr + 1.6f * density, p)
                p.color = 0xFFFF9F1C.toInt(); cv.drawCircle(qx, qz, rr, p)
                if (labels) {
                    tp.textSize = 10f * density; tp.color = 0xFF0B0F1C.toInt()
                    cv.save(); cv.translate(qx, qz)
                    if (headingUp) cv.rotate(-Math.toDegrees(heading.toDouble()).toFloat())
                    cv.drawText("📸", 0f, 3.6f * density, tp)
                    cv.restore()
                }
            }
        }
        // points of interest
        if (labels) {
            for (poi in City.pois) {
                val px = sx(poi[0]); val pz = sy(poi[1])
                p.color = 0xEE0B0F1C.toInt()
                cv.drawCircle(px, pz, 11f * density, p)
                tp.textSize = 12f * density
                tp.color = Ui.TEXT
                cv.save(); cv.translate(px, pz)
                if (headingUp) cv.rotate(-Math.toDegrees(heading.toDouble()).toFloat())
                cv.drawText(poiGlyph(poi[2].toInt()), 0f, 4.5f * density, tp)
                cv.restore()
            }
        }
        cv.restore()

        // the player (at the centre unless the phone map is panned)
        val ang = if (headingUp) 0f else Math.toDegrees(heading.toDouble()).toFloat()
        cv.save()
        cv.translate(cx - panX * ppm, cy - panZ * ppm)
        cv.rotate(ang)
        if (onFoot) {
            p.color = 0xFF000000.toInt(); cv.drawCircle(0f, 0f, 6.5f * density, p)
            p.color = Ui.CYAN; cv.drawCircle(0f, 0f, 5f * density, p)
        } else {
            val s = 8f * density
            arrow.rewind()
            arrow.moveTo(0f, -s); arrow.lineTo(s * 0.7f, s * 0.75f); arrow.lineTo(0f, s * 0.35f); arrow.lineTo(-s * 0.7f, s * 0.75f); arrow.close()
            p.color = 0xFF000000.toInt()
            p.style = Paint.Style.STROKE; p.strokeWidth = 3f * density; p.strokeJoin = Paint.Join.ROUND
            cv.drawPath(arrow, p)
            p.style = Paint.Style.FILL
            p.color = Ui.CYAN
            cv.drawPath(arrow, p)
        }
        cv.restore()
        // the parked car while walking
        if (onFoot) {
            val dx = (sim.x - fx) * ppm; val dz = (sim.z - fz) * ppm
            val c = if (headingUp) Math.cos(heading.toDouble()).toFloat() else 1f
            val s = if (headingUp) Math.sin(heading.toDouble()).toFloat() else 0f
            // rotate (dx, dz) clockwise by heading
            val qx = dx * c - dz * s; val qz = dx * s + dz * c
            r.set(cx + qx - 4f * density, cy + qz - 4f * density, cx + qx + 4f * density, cy + qz + 4f * density)
            p.color = Ui.PINK
            cv.drawRoundRect(r, 2f * density, 2f * density, p)
        }
    }

    private fun pin(cv: Canvas, x: Float, y: Float, color: Int, headingUp: Boolean, heading: Float) {
        cv.save(); cv.translate(x, y)
        if (headingUp) cv.rotate(-Math.toDegrees(heading.toDouble()).toFloat())
        p.color = 0xFF000000.toInt(); cv.drawCircle(0f, -9f * density, 7.5f * density, p)
        p.color = color; cv.drawCircle(0f, -9f * density, 6f * density, p)
        p.color = 0xFF000000.toInt(); cv.drawCircle(0f, -9f * density, 2.2f * density, p)
        p.color = color
        p.strokeWidth = 2f * density
        cv.drawLine(0f, -3f * density, 0f, 0f, p)
        cv.restore()
    }

    /** heading-relative direction (radians, 0 = straight ahead, + = right) to the next route point */
    fun routeTurn(sim: CitySim): Float? {
        if (sim.nav() == 0) return null
        var tx = sim.navX; var tz = sim.navZ
        if (sim.routeLen > 0) {
            var k = 0
            // skip a node we are already standing on
            while (k < sim.routeLen - 1 && abs(City.nodeX(sim.route[k]) - sim.x) + abs(City.nodeZ(sim.route[k]) - sim.z) < 14f) k++
            val nx = City.nodeX(sim.route[k]); val nz = City.nodeZ(sim.route[k])
            // past the last junction (or the target is nearer than it): point at the target itself
            val lastDone = k == sim.routeLen - 1 && abs(nx - sim.x) + abs(nz - sim.z) < 14f
            if (!lastDone && abs(tx - sim.x) + abs(tz - sim.z) > abs(nx - sim.x) + abs(nz - sim.z)) { tx = nx; tz = nz }
        }
        val dx = tx - sim.x; val dz = tz - sim.z
        val want = Math.atan2(-dx.toDouble(), -dz.toDouble()).toFloat()   // same convention as yaw
        var d = sim.yaw - want
        while (d > Math.PI) d -= (2 * Math.PI).toFloat()
        while (d < -Math.PI) d += (2 * Math.PI).toFloat()
        return d
    }

    companion object {
        /** player colours (id 0..3) shared by the minimap, name tags and the lobby */
        val MP_COLORS = intArrayOf(0xFFFF4FA3.toInt(), 0xFF3DDC84.toInt(), 0xFFFFB020.toInt(), 0xFF9B7BFF.toInt())
        val DISTRICT_COLORS = intArrayOf(
            0xFF5E6C86.toInt(),   // downtown
            0xFF7A6A86.toInt(),   // commercial
            0xFF5E7A62.toInt(),   // residential
            0xFF7A7060.toInt(),   // industrial
            0xFF55805C.toInt(),   // suburb
            0xFF3E8A4E.toInt(),   // park
            0xFF2F6E9E.toInt(),   // water
            0xFF9A7A3A.toInt(),   // gas
            0xFF9A4A7A.toInt(),   // dealer
            0xFF4A6A9A.toInt(),   // garage
            0xFF6A6E78.toInt()    // parking
        )
        fun poiGlyph(type: Int) = when (type) { City.D_GAS -> "⛽"; City.D_DEALER -> "🚘"; City.D_GARAGE -> "🔧"; City.D_PARKING -> "P"; else -> "•" }
        fun poiName(type: Int): String = when (type) {
            City.D_GAS -> if (Lang.isFa) "پمپ بنزین" else "Gas station"
            City.D_DEALER -> if (Lang.isFa) "نمایشگاه خودرو" else "Car dealer"
            City.D_GARAGE -> if (Lang.isFa) "تعمیرگاه" else "Garage"
            City.D_PARKING -> if (Lang.isFa) "پارکینگ" else "Parking"
            else -> ""
        }
        @Suppress("unused") private fun clamp(v: Float, a: Float, b: Float) = min(b, max(a, v))
    }
}
