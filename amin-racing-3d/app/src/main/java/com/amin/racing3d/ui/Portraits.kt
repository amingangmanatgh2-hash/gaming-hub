package com.amin.racing3d.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import com.amin.racing3d.game.StoryData

/**
 * Hand-drawn (vector, no image files) bust portraits of the story characters with expressions,
 * blinking and a talking mouth. Coordinates are in a 100 x 100 box scaled to the view.
 */
class PortraitView(ctx: Context) : View(ctx) {
    var who = StoryData.REZA
        set(v) { field = v; invalidate() }
    var mood = StoryData.MOOD_NEUTRAL
        set(v) { field = v; invalidate() }
    /** mouth moves while the line is being typed */
    var talking = false
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val r = RectF()
    private var nextBlink = SystemClock.uptimeMillis() + 1800

    private class Look(
        val skin: Int, val hair: Int, val shirt: Int, val jacket: Int, val eyes: Int, val bg1: Int, val bg2: Int,
        val style: Int
    )

    private val looks = mapOf(
        // mentor: grey hair, moustache, glasses, old leather jacket
        StoryData.REZA to Look(0xFFD9A57E.toInt(), 0xFFB9B9B9.toInt(), 0xFFE8E2D0.toInt(), 0xFF6B3F22.toInt(), 0xFF3B2A1E.toInt(), 0xFF3A2615.toInt(), 0xFF120B06.toInt(), 0),
        // navigator / mechanic: headscarf, radio headset, work overall
        StoryData.LEILA to Look(0xFFE8B996.toInt(), 0xFF2B1A12.toInt(), 0xFF26C6DA.toInt(), 0xFF1F3A4D.toInt(), 0xFF2E5C3A.toInt(), 0xFF0D3440.toInt(), 0xFF04121A.toInt(), 1),
        // "Shadow": hoodie, cap backwards, young
        StoryData.NIMA to Look(0xFFCF9A73.toInt(), 0xFF15100C.toInt(), 0xFF2A2440.toInt(), 0xFF6A4FB5.toInt(), 0xFF2A1A10.toInt(), 0xFF2A1D4A.toInt(), 0xFF0B0716.toInt(), 2),
        // "Iron": big, shaved head, beard, scar, tank top
        StoryData.KAVEH to Look(0xFFC08560.toInt(), 0xFF1A1310.toInt(), 0xFF3A3A3A.toInt(), 0xFF8E1F1F.toInt(), 0xFF2A1A10.toInt(), 0xFF4A1010.toInt(), 0xFF160404.toInt(), 3),
        // crew leader: slick hair, sunglasses, white suit, gold chain
        StoryData.SHAHIN to Look(0xFFD6A27A.toInt(), 0xFF0E0B09.toInt(), 0xFF111111.toInt(), 0xFFECE6D6.toInt(), 0xFF1A1A1A.toInt(), 0xFF4A3A08.toInt(), 0xFF151002.toInt(), 4),
        // police captain: uniform cap, scarf, badge
        StoryData.MAHTAB to Look(0xFFE2B08C.toInt(), 0xFF1E1410.toInt(), 0xFFD8E2F0.toInt(), 0xFF1D3A6E.toInt(), 0xFF3A2A1A.toInt(), 0xFF0E2350.toInt(), 0xFF040A1A.toInt(), 5),
        // the player: racing jacket, short hair
        StoryData.PLAYER to Look(0xFFD8A47F.toInt(), 0xFF241812.toInt(), 0xFF111111.toInt(), 0xFF00A86B.toInt(), 0xFF3A2414.toInt(), 0xFF0A3A28.toInt(), 0xFF02120C.toInt(), 6)
    )

    override fun onDraw(c: Canvas) {
        val L = looks[who] ?: looks.getValue(StoryData.REZA)
        val s = minOf(width, height) / 100f
        c.save()
        c.translate((width - 100f * s) / 2f, (height - 100f * s) / 2f)
        c.scale(s, s)
        // round frame + backdrop
        path.reset(); path.addCircle(50f, 50f, 50f, Path.Direction.CW)
        c.save(); c.clipPath(path)
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(50f, 38f, 70f, L.bg1, L.bg2, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 100f, 100f, p); p.shader = null

        val now = SystemClock.uptimeMillis()
        val bob = if (talking) (Math.sin(now / 90.0) * 0.6).toFloat() else (Math.sin(now / 900.0) * 0.5).toFloat()
        c.translate(0f, bob)

        drawBody(c, L)
        drawHead(c, L, now)
        c.restore()
        // ring
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f; p.color = 0xFFF2F6FF.toInt()
        c.drawCircle(50f, 50f, 48.6f, p)
        p.style = Paint.Style.FILL
        c.restore()
        postInvalidateDelayed(if (talking) 60L else 120L)
    }

    private fun fill(color: Int) { p.style = Paint.Style.FILL; p.shader = null; p.color = color }
    private fun shade(color: Int, f: Float): Int {
        val a = color ushr 24; val rr = ((color shr 16) and 255) * f; val g = ((color shr 8) and 255) * f; val b = (color and 255) * f
        return (a shl 24) or (rr.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
    }

    private fun drawBody(c: Canvas, L: Look) {
        val big = if (L.style == 3) 6f else 0f
        // neck
        fill(shade(L.skin, 0.82f)); c.drawRect(43f - big / 3, 60f, 57f + big / 3, 76f, p)
        // shoulders / jacket
        path.reset()
        path.moveTo(8f - big, 104f); path.cubicTo(10f - big, 80f, 24f - big, 72f, 40f, 70f)
        path.lineTo(60f, 70f); path.cubicTo(76f + big, 72f, 90f + big, 80f, 92f + big, 104f); path.close()
        p.shader = LinearGradient(0f, 70f, 0f, 104f, L.jacket, shade(L.jacket, 0.55f), Shader.TileMode.CLAMP)
        c.drawPath(path, p); p.shader = null
        when (L.style) {
            0 -> { // leather jacket, collar + shirt
                fill(L.shirt); path.reset(); path.moveTo(42f, 70f); path.lineTo(50f, 86f); path.lineTo(58f, 70f); path.close(); c.drawPath(path, p)
                fill(shade(L.jacket, 1.25f)); path.reset(); path.moveTo(40f, 70f); path.lineTo(35f, 82f); path.lineTo(47f, 80f); path.close(); c.drawPath(path, p)
                path.reset(); path.moveTo(60f, 70f); path.lineTo(65f, 82f); path.lineTo(53f, 80f); path.close(); c.drawPath(path, p)
            }
            1 -> { // overall straps + scarf drape
                fill(L.shirt); c.drawRect(36f, 78f, 41f, 104f, p); c.drawRect(59f, 78f, 64f, 104f, p)
                fill(0xFFFFD23F.toInt()); c.drawCircle(38.5f, 84f, 1.4f, p); c.drawCircle(61.5f, 84f, 1.4f, p)
            }
            2 -> { // hoodie strings + pocket
                fill(shade(L.jacket, 0.8f)); r.set(30f, 66f, 70f, 80f); c.drawOval(r, p)
                fill(0xFFE8E8E8.toInt()); c.drawRect(45f, 78f, 46.2f, 90f, p); c.drawRect(53.8f, 78f, 55f, 90f, p)
            }
            3 -> { // tank top: bare shoulders
                fill(shade(L.skin, 0.9f)); path.reset(); path.moveTo(2f, 104f); path.cubicTo(4f, 82f, 20f, 72f, 36f, 71f); path.lineTo(36f, 104f); path.close(); c.drawPath(path, p)
                path.reset(); path.moveTo(98f, 104f); path.cubicTo(96f, 82f, 80f, 72f, 64f, 71f); path.lineTo(64f, 104f); path.close(); c.drawPath(path, p)
                fill(0xFF222222.toInt()); c.drawRect(36f, 74f, 64f, 104f, p)
            }
            4 -> { // white suit, black shirt, gold chain
                fill(L.shirt); path.reset(); path.moveTo(40f, 70f); path.lineTo(50f, 92f); path.lineTo(60f, 70f); path.close(); c.drawPath(path, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.color = 0xFFFFC94A.toInt()
                r.set(41f, 66f, 59f, 86f); c.drawArc(r, 20f, 140f, false, p); p.style = Paint.Style.FILL
                fill(shade(L.jacket, 0.85f)); path.reset(); path.moveTo(40f, 70f); path.lineTo(44f, 96f); path.lineTo(36f, 84f); path.close(); c.drawPath(path, p)
                path.reset(); path.moveTo(60f, 70f); path.lineTo(56f, 96f); path.lineTo(64f, 84f); path.close(); c.drawPath(path, p)
            }
            5 -> { // uniform: shirt collar, badge, epaulettes
                fill(L.shirt); path.reset(); path.moveTo(42f, 70f); path.lineTo(50f, 82f); path.lineTo(58f, 70f); path.close(); c.drawPath(path, p)
                fill(0xFFFFD23F.toInt()); c.drawCircle(66f, 86f, 3.2f, p)
                fill(shade(L.jacket, 1.4f)); c.drawRect(20f, 76f, 30f, 79f, p); c.drawRect(70f, 76f, 80f, 79f, p)
            }
            6 -> { // racing jacket with stripes
                fill(0xFFF2F6FF.toInt()); c.drawRect(30f, 74f, 34f, 104f, p); c.drawRect(66f, 74f, 70f, 104f, p)
                fill(0xFF111111.toInt()); r.set(40f, 66f, 60f, 76f); c.drawRoundRect(r, 4f, 4f, p)
            }
        }
    }

    private fun drawHead(c: Canvas, L: Look, now: Long) {
        val big = L.style == 3
        val hw = if (big) 19f else 17f
        // back hair / scarf behind the head
        when (L.style) {
            1 -> { fill(0xFF2E7D8C.toInt()); r.set(29f, 14f, 71f, 74f); c.drawOval(r, p) }                       // headscarf
            5 -> { fill(0xFF1D2B44.toInt()); r.set(30f, 18f, 70f, 72f); c.drawOval(r, p) }                       // dark scarf
            0 -> { fill(L.hair); r.set(32f, 22f, 68f, 56f); c.drawOval(r, p) }
            else -> {}
        }
        // ears
        fill(shade(L.skin, 0.9f)); c.drawCircle(50f - hw, 44f, 3.6f, p); c.drawCircle(50f + hw, 44f, 3.6f, p)
        // face
        r.set(50f - hw, 20f, 50f + hw, 66f)
        p.shader = LinearGradient(0f, 20f, 0f, 66f, L.skin, shade(L.skin, 0.84f), Shader.TileMode.CLAMP)
        c.drawOval(r, p); p.shader = null
        // jaw / beard
        if (L.style == 3) { fill(0xCC1A1310.toInt()); path.reset(); path.moveTo(50f - hw + 2f, 46f); path.quadTo(50f, 76f, 50f + hw - 2f, 46f); path.quadTo(50f, 60f, 50f - hw + 2f, 46f); c.drawPath(path, p) }
        // front hair / hats
        when (L.style) {
            0 -> { fill(L.hair); path.reset(); path.moveTo(33f, 36f); path.quadTo(36f, 18f, 50f, 19f); path.quadTo(64f, 18f, 67f, 36f); path.quadTo(60f, 26f, 50f, 27f); path.quadTo(40f, 26f, 33f, 36f); c.drawPath(path, p) }
            1 -> { fill(0xFF38A3B5.toInt()); path.reset(); path.moveTo(30f, 46f); path.quadTo(30f, 12f, 50f, 13f); path.quadTo(70f, 12f, 70f, 46f); path.quadTo(66f, 24f, 50f, 25f); path.quadTo(34f, 24f, 30f, 46f); c.drawPath(path, p)
                fill(L.hair); path.reset(); path.moveTo(37f, 30f); path.quadTo(46f, 22f, 58f, 27f); path.quadTo(48f, 25f, 37f, 33f); c.drawPath(path, p)
                // headset
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f; p.color = 0xFF222831.toInt(); r.set(30f, 14f, 70f, 60f); c.drawArc(r, 200f, 140f, false, p)
                p.strokeWidth = 1.4f; path.reset(); path.moveTo(31f, 47f); path.quadTo(34f, 58f, 43f, 57f); c.drawPath(path, p)
                fill(0xFF222831.toInt()); r.set(27f, 40f, 33f, 50f); c.drawRoundRect(r, 2f, 2f, p); fill(0xFF00E5FF.toInt()); c.drawCircle(43.5f, 57f, 1.3f, p) }
            2 -> { fill(L.hair); r.set(33f, 18f, 67f, 34f); c.drawOval(r, p)
                fill(0xFF6A4FB5.toInt()); r.set(32f, 14f, 68f, 32f); c.drawArc(r, 180f, 180f, true, p); c.drawRect(60f, 22f, 72f, 26f, p) }
            3 -> { fill(0x551A1310); r.set(32f, 19f, 68f, 40f); c.drawArc(r, 180f, 180f, true, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f; p.color = 0xFFE7A98A.toInt(); c.drawLine(60f, 30f, 64f, 42f, p); p.style = Paint.Style.FILL }
            4 -> { fill(L.hair); path.reset(); path.moveTo(33f, 38f); path.quadTo(32f, 16f, 52f, 17f); path.quadTo(70f, 18f, 67f, 36f); path.quadTo(64f, 24f, 46f, 25f); path.quadTo(38f, 27f, 33f, 38f); c.drawPath(path, p) }
            5 -> { fill(0xFF1D3A6E.toInt()); r.set(31f, 14f, 69f, 30f); c.drawArc(r, 180f, 180f, true, p)
                fill(0xFF0E1E3C.toInt()); r.set(29f, 25f, 71f, 31f); c.drawRoundRect(r, 3f, 3f, p)
                fill(0xFFFFD23F.toInt()); c.drawCircle(50f, 21f, 2.6f, p)
                fill(L.hair); path.reset(); path.moveTo(34f, 36f); path.quadTo(40f, 30f, 50f, 31f); path.quadTo(44f, 32f, 35f, 40f); c.drawPath(path, p) }
            6 -> { fill(L.hair); path.reset(); path.moveTo(33f, 34f); path.quadTo(35f, 17f, 50f, 18f); path.quadTo(66f, 17f, 67f, 34f); path.quadTo(58f, 24f, 44f, 27f); path.quadTo(37f, 28f, 33f, 34f); c.drawPath(path, p) }
        }
        drawFace(c, L, now)
    }

    private fun drawFace(c: Canvas, L: Look, now: Long) {
        val m = mood
        if (now > nextBlink + 130) nextBlink = now + 2200 + (now % 1700)
        val blink = now in nextBlink..(nextBlink + 130)
        val ey = 42f
        // eyebrows
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = if (L.style == 3) 2.6f else 1.9f
        p.color = if (L.style == 0) 0xFF8E8E8E.toInt() else shade(L.hair, 0.9f).let { if (L.style == 1 || L.style == 5) 0xFF2B1A12.toInt() else it }
        val (inner, outer) = when (m) { StoryData.MOOD_ANGRY -> 35.5f to 33f; StoryData.MOOD_SURPRISED -> 31.5f to 32f; StoryData.MOOD_SAD -> 33f to 35.5f; else -> 34f to 33.5f }
        c.drawLine(37f, outer, 46f, inner, p); c.drawLine(63f, outer, 54f, inner, p)
        p.style = Paint.Style.FILL
        if (L.style == 4) {
            // sunglasses
            fill(0xFF0B0B0B.toInt()); r.set(36f, 38f, 48f, 46f); c.drawRoundRect(r, 3f, 3f, p); r.set(52f, 38f, 64f, 46f); c.drawRoundRect(r, 3f, 3f, p)
            c.drawRect(47f, 40f, 53f, 41.4f, p)
            fill(0x55FFFFFF); c.drawRect(38f, 39.5f, 42f, 40.8f, p); c.drawRect(54f, 39.5f, 58f, 40.8f, p)
        } else if (blink) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.color = 0xFF2A1A10.toInt()
            c.drawLine(38.5f, ey, 45.5f, ey, p); c.drawLine(54.5f, ey, 61.5f, ey, p); p.style = Paint.Style.FILL
        } else {
            val eh = if (m == StoryData.MOOD_SURPRISED) 3.6f else if (m == StoryData.MOOD_ANGRY) 2.2f else 2.9f
            fill(0xFFF8F4EE.toInt()); r.set(38f, ey - eh, 46f, ey + eh); c.drawOval(r, p); r.set(54f, ey - eh, 62f, ey + eh); c.drawOval(r, p)
            fill(L.eyes); c.drawCircle(42.3f, ey, 2.1f, p); c.drawCircle(58.3f, ey, 2.1f, p)
            fill(0xFF0A0A0A.toInt()); c.drawCircle(42.3f, ey, 1.0f, p); c.drawCircle(58.3f, ey, 1.0f, p)
            fill(0xCCFFFFFF.toInt()); c.drawCircle(43f, ey - 0.8f, 0.55f, p); c.drawCircle(59f, ey - 0.8f, 0.55f, p)
        }
        if (L.style == 0) { // glasses
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.1f; p.color = 0xFF3A2A1A.toInt()
            r.set(36.5f, 38f, 47.5f, 46.5f); c.drawRoundRect(r, 2.5f, 2.5f, p); r.set(52.5f, 38f, 63.5f, 46.5f); c.drawRoundRect(r, 2.5f, 2.5f, p); c.drawLine(47.5f, 41f, 52.5f, 41f, p)
            p.style = Paint.Style.FILL
        }
        // nose
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f; p.color = shade(L.skin, 0.7f)
        path.reset(); path.moveTo(50f, 44f); path.quadTo(48f, 51f, 47.5f, 52f); path.quadTo(50f, 53.5f, 52.5f, 52f); c.drawPath(path, p)
        // moustache
        if (L.style == 0) { fill(0xFF9E9E9E.toInt()); path.reset(); path.moveTo(42f, 56.5f); path.quadTo(50f, 52f, 58f, 56.5f); path.quadTo(50f, 55f, 42f, 56.5f); c.drawPath(path, p) }
        if (L.style == 4) { fill(0xFF141010.toInt()); path.reset(); path.moveTo(45f, 56f); path.quadTo(50f, 54.5f, 55f, 56f); path.quadTo(50f, 55.5f, 45f, 56f); c.drawPath(path, p) }
        // mouth
        val open = if (talking) (0.6f + 2.4f * Math.abs(Math.sin(SystemClock.uptimeMillis() / 75.0)).toFloat()) else 0f
        val my = 59f
        when {
            open > 0.8f -> { fill(0xFF5A1E1E.toInt()); r.set(45.5f, my - 1f, 54.5f, my + open); c.drawOval(r, p) }
            m == StoryData.MOOD_HAPPY -> { p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = 0xFF7A2E2E.toInt(); path.reset(); path.moveTo(44f, my - 1f); path.quadTo(50f, my + 4f, 56f, my - 1f); c.drawPath(path, p) }
            m == StoryData.MOOD_SMIRK -> { p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = 0xFF7A2E2E.toInt(); path.reset(); path.moveTo(45f, my + 0.5f); path.quadTo(51f, my + 1.5f, 56f, my - 2f); c.drawPath(path, p) }
            m == StoryData.MOOD_SURPRISED -> { fill(0xFF5A1E1E.toInt()); r.set(47.5f, my - 1.5f, 52.5f, my + 2.5f); c.drawOval(r, p) }
            m == StoryData.MOOD_ANGRY || m == StoryData.MOOD_SAD -> { p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = 0xFF7A2E2E.toInt(); path.reset(); path.moveTo(45f, my + 1.5f); path.quadTo(50f, my - 1.5f, 55f, my + 1.5f); c.drawPath(path, p) }
            else -> { p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f; p.color = 0xFF7A2E2E.toInt(); c.drawLine(45.5f, my, 54.5f, my, p) }
        }
        p.style = Paint.Style.FILL
        // cheeks
        if (m == StoryData.MOOD_HAPPY) { fill(0x33FF5A5A); c.drawCircle(38f, 52f, 3.2f, p); c.drawCircle(62f, 52f, 3.2f, p) }
    }
}
