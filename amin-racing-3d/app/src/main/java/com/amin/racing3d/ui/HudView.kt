package com.amin.racing3d.ui

import com.amin.racing3d.core.SaveManager

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.amin.racing3d.R
import com.amin.racing3d.core.Lang
import com.amin.racing3d.game.City
import com.amin.racing3d.game.CitySim
import com.amin.racing3d.game.GameData
import com.amin.racing3d.game.World
import com.amin.racing3d.input.InputState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * In-race heads-up display and multi-touch controls, drawn with Canvas.
 * Reads the world's volatile hud* snapshot; does not allocate while drawing.
 */
class HudView(context: Context, private val world: World, private val input: InputState) : View(context) {

    interface Listener {
        fun onPausePressed()
        fun onHudFrame(state: Int)
        fun onButtonHaptic()
        /** v2.0: the phone button in the top bar */
        fun onPhonePressed() {}
    }

    var listener: Listener? = null

    /** When false (tilt steering) the left/right buttons are hidden. */
    var touchSteering = true
        set(v) { field = v; layoutButtons() }

    // ---------------------------------------------------------------- v2.1 control layout
    /** steering source: SaveManager.CONTROL_TILT / CONTROL_TOUCH / CONTROL_WHEEL */
    var steerMode = 1
        set(v) { if (field != v) { field = v; layoutButtons() } }
    /** button size 0..1 (0.5 = default) */
    var hudScale = 0.5f
        set(v) { field = v; layoutButtons() }
    /** button opacity 0..1 */
    var hudAlpha = 0.85f
    /** pedals on the left, steering on the right */
    var mirror = false
        set(v) { field = v; layoutButtons() }
    /** per-group offsets in screen fractions: [G_STEER, G_GAS, G_BRAKE] × (x, y) */
    val groupOffset = FloatArray(NUM_GROUPS * 2)
    /** layout editor: all controls are shown and dragging moves a whole group */
    var editMode = false
        set(v) { field = v; layoutButtons(); invalidate() }
    /** called when the user finished dragging a group in the editor */
    var onGroupMoved: ((group: Int, x: Float, y: Float) -> Unit)? = null
    fun setOffsets(src: (Int) -> FloatArray) {
        for (g in 0 until NUM_GROUPS) { val o = src(g); groupOffset[g * 2] = o[0]; groupOffset[g * 2 + 1] = o[1] }
        layoutButtons()
    }
    private val useWheel: Boolean get() = steerMode == 2
    // virtual wheel state (UI thread)
    private var wheelPointer = -1
    private var wheelAngle = 0f          // degrees, + = right
    private var wheelLastTouch = 0f
    private var wheelLastFrame = 0L
    private var dragGroup = -1
    private var dragPointer = -1
    private var dragX = 0f
    private var dragY = 0f
    var showFps = false
    /** developer overlay line: render size, preset, depth bits, frame time, draw calls */
    @Volatile var devInfo: String? = null
    @Volatile var fps = 60

    // ---------------------------------------------------------------- strings (prefetched)
    private val sScore = context.getString(R.string.score)
    private val sKm = context.getString(R.string.km)
    private val sKmh = context.getString(R.string.kmh)
    private val sNear = context.getString(R.string.hud_near_miss)
    private val sCombo = context.getString(R.string.hud_combo)
    private val sX2 = context.getString(R.string.hud_x2)
    private val sCheckpoint = context.getString(R.string.hud_checkpoint)
    private val sTime = context.getString(R.string.hud_time)
    private val sNitro = context.getString(R.string.hud_nitro)
    private val sGas = context.getString(R.string.btn_gas)
    private val sBrake = context.getString(R.string.btn_brake)
    private val sBtnNitro = context.getString(R.string.btn_nitro)
    private val sHorn = context.getString(R.string.btn_horn)
    private val sGo = context.getString(R.string.countdown_go)
    private val sHintTilt = context.getString(R.string.hint_tilt)
    private val sHintTouch = context.getString(R.string.hint_touch)
    private val sHintWheel = context.getString(R.string.hint_wheel)
    private val sBest = context.getString(R.string.best_score_short)
    private val sFps = "FPS"
    private val sPos = context.getString(R.string.hud_pos)
    private val sToGo = context.getString(R.string.hud_to_go)
    private val sDrift = context.getString(R.string.hud_drift)
    private val sBust = context.getString(R.string.hud_bust)
    private val sEscape = context.getString(R.string.hud_escape)
    private val sHeat = context.getString(R.string.hud_heat)
    private val sNearGoal = context.getString(R.string.hud_near_goal)
    private val sCoinRushGoal = context.getString(R.string.hud_coinrush_goal)
    private val sTarget = context.getString(R.string.hud_target)
    private val sEvEscape = context.getString(R.string.ev_escape)
    private val sEvTakedown = context.getString(R.string.ev_takedown)
    private val sEvWave = context.getString(R.string.ev_wave)
    private val sEvRegion = context.getString(R.string.ev_region)
    private val sDriftLost = context.getString(R.string.drift_lost)
    // v2.0 on foot / taxi
    private val sWalk = context.getString(R.string.btn_walk)
    private val sRun = context.getString(R.string.btn_run)
    private val sPunch = context.getString(R.string.btn_punch)
    private val sKick = context.getString(R.string.btn_kick)
    private val sBack = context.getString(R.string.btn_back)
    private val sDoorExit = context.getString(R.string.door_exit)
    private val sDoorEnter = context.getString(R.string.door_enter)
    private val sEvExit = context.getString(R.string.ev_exit)
    private val sEvOuch = context.getString(R.string.ev_ouch)
    private val sTaxi = context.getString(R.string.taxi_title)
    private val sTaxiWaiting = context.getString(R.string.taxi_waiting)
    private val sTaxiBoarding = context.getString(R.string.taxi_boarding)
    private val sTaxiStop = context.getString(R.string.taxi_stop_hint)
    private val sTaxiNew = context.getString(R.string.taxi_new)
    private val sTaxiAboard = context.getString(R.string.taxi_aboard)
    private val sTaxiPaid = context.getString(R.string.taxi_paid)
    private val sTaxiMissed = context.getString(R.string.taxi_missed)
    private val sTaxiReroute = context.getString(R.string.taxi_reroute)
    private val sTaxiCancel = context.getString(R.string.taxi_cancel)
    private val sTaxiLate = context.getString(R.string.taxi_late)
    private val sKerbL = context.getString(R.string.taxi_kerb_left)
    private val sKerbR = context.getString(R.string.taxi_kerb_right)
    private val sM = context.getString(R.string.unit_m)
    private val sDest = Array(World.NUM_DESTS) { context.getString(DESTS[it]) }
    private var lastTaxiSeq = -1
    // v2.1 open city
    private val mapPainter = CityMapPainter(context.resources.displayMetrics.density)
    private val mapClip = android.graphics.Path()
    private val path = Path()
    private val acceptRect = RectF()
    private val declineRect = RectF()
    @Volatile private var offerShown = false
    private var lastSubSeq = -1
    private var subStart = 0L
    private var lastPaySeq = -1
    private var lastDistrictSeq = -1
    private var lastCamSeq = -1
    private var camFlashUntil = 0L
    private var lastCityTaxiState = -1
    private val pCard = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sWeather = Array(GameData.weatherNames.size) { context.getString(GameData.weatherNames[it]) }
    private val sEnvNames = Array(GameData.envs.size) { context.getString(GameData.envs[it].nameRes) }
    private var lastEventSeq = -1
    private var lastDriftSeq = -1
    private var lastDriftLostSeq = -1
    private var driftBankStart = 0L
    private var driftBankPts = 0
    // v2.1 drift panel state
    private var bankRaw = 0
    private var bankMultX100 = 100
    private var bankQuality = 0
    private var bankBonus = 0
    private var driftLostStart = 0L
    private var driftLostPts = 0
    private var lastMultUpSeq = -1
    private var multPopStart = 0L
    private val sQuality = arrayOf(R.string.dq_good, R.string.dq_great, R.string.dq_awesome, R.string.dq_insane, R.string.dq_legendary).map { context.getString(it) }.toTypedArray()
    private val qualityColor = intArrayOf(0xFF8FD3FF.toInt(), 0xFF2BE07A.toInt(), 0xFFFFC21A.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF4FD8.toInt())
    private val sDriftHelp1 = context.getString(R.string.drift_help_1)
    private val sDriftHelp2 = context.getString(R.string.drift_help_2)
    private val sDriftHelp3 = context.getString(R.string.drift_help_3)
    private val sDriftLink = context.getString(R.string.drift_link)
    private val sDriftMultLabel = context.getString(R.string.drift_mult_label)
    private val sPerSec = context.getString(R.string.drift_per_sec)
    private val sSec = context.getString(R.string.unit_s)
    private val pRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private var message: String? = null
    private var messageUntil = 0L

    var bestScore = 0

    // ---------------------------------------------------------------- paints
    private val d = resources.displayMetrics.density
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.bold; color = Ui.TEXT }
    private val pBig = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.black; color = Ui.TEXT; textAlign = Paint.Align.CENTER }
    private val pSmall = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.regular; color = Ui.DIM }
    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val pVignette = Paint()
    private val pFlash = Paint()

    private val chars = CharArray(96)
    private val rect = RectF()

    // ---------------------------------------------------------------- buttons
    private class Button(val id: Int) {
        val r = RectF()
        var visible = true
        var label: String = ""
    }

    private val buttons = Array(11) { Button(it) }
    private val arrowLeft = Path()
    private val arrowRight = Path()
    private val pointerButton = IntArray(12) { -1 }

    // ---------------------------------------------------------------- layout
    private var portrait = false
    private var gaugeX = 0f
    private var gaugeY = 0f
    private var gaugeR = 0f
    private var margin = 0f

    // ---------------------------------------------------------------- animation state
    private var lastNearSeq = -1
    private var nearStart = 0L
    private var nearPts = 0
    private var lastCheckSeq = -1
    private var checkStart = 0L
    @Volatile var checkpointBonus = 0
    private var goStart = 0L
    private var lastState = -1
    private var raceStart = 0L
    private var nitroGlow = 0f
    private var displaySpeed = 0f

    init {
        isClickable = true
        buttons[B_GAS].label = sGas
        buttons[B_BRAKE].label = sBrake
        buttons[B_NITRO].label = sBtnNitro
        buttons[B_HORN].label = sHorn
        buttons[B_HAND].label = context.getString(R.string.btn_handbrake)
        setWillNotDraw(false)
    }

    fun showMessage(msg: String, durationMs: Long = 2600) {
        message = msg
        messageUntil = SystemClock.uptimeMillis() + durationMs
        invalidate()
    }

    fun resetEffects() {
        lastNearSeq = world.hudNearSeq
        lastCheckSeq = world.hudCheckSeq
        lastEventSeq = world.hudEventSeq
        lastDriftSeq = world.hudDriftSeq
        lastDriftLostSeq = world.hudDriftLostSeq
        lastTaxiSeq = world.hudTaxiSeq
        driftBankStart = 0L
        driftLostStart = 0L; multPopStart = 0L; lastMultUpSeq = world.hudDriftMultUpSeq
        nearStart = 0L; checkStart = 0L; goStart = 0L
        lastState = -1
        displaySpeed = 0f
        nitroGlow = 0f
        for (i in pointerButton.indices) pointerButton[i] = -1
        wheelPointer = -1; wheelAngle = 0f
        input.reset()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutButtons()
        val r = max(w, h) * 0.75f
        pVignette.shader = RadialGradient(w / 2f, h / 2f, r,
            intArrayOf(0x00000000, 0x0000E5FF, 0x8800C8FF.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        pFlash.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(0x66FF2D95, 0x00000000, 0x00000000, 0x66FF2D95), floatArrayOf(0f, 0.18f, 0.82f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed) layoutButtons()
    }

    private fun layoutButtons() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        portrait = h > w
        val minDim = min(w, h)
        margin = 14f * d
        val padL = paddingLeft + margin
        val padR = paddingRight + margin
        val padB = paddingBottom + margin
        val padT = paddingTop + margin
        val b = (minDim * 0.2f).coerceIn(62f * d, 104f * d) * (0.75f + 0.5f * hudScale)
        val gap = 10f * d
        val steerButtons = steerMode == 1

        // pause button, phone next to it
        buttons[B_PAUSE].r.set(padL, padT, padL + 46f * d, padT + 46f * d)
        buttons[B_PHONE].r.set(padL + 56f * d, padT, padL + 102f * d, padT + 46f * d)

        val gas = buttons[B_GAS].r
        gas.set(w - padR - b, h - padB - b * 1.35f, w - padR, h - padB)
        val nitro = buttons[B_NITRO].r
        nitro.set(gas.left, gas.top - gap - b * 0.82f, gas.right, gas.top - gap)
        buttons[B_DOOR].r.set(nitro.left - b * 0.15f, nitro.top - gap - b * 0.62f, nitro.right, nitro.top - gap)

        buttons[B_LEFT].visible = steerButtons
        buttons[B_RIGHT].visible = steerButtons
        buttons[B_WHEEL].visible = useWheel
        if (steerMode != 0) {
            buttons[B_LEFT].r.set(padL, h - padB - b, padL + b, h - padB)
            buttons[B_RIGHT].r.set(padL + b + gap, h - padB - b, padL + 2 * b + gap, h - padB)
            val ws = min(b * 2.15f, h * 0.48f)
            buttons[B_WHEEL].r.set(padL, h - padB - ws, padL + ws, h - padB)
            val brake = buttons[B_BRAKE].r
            brake.set(gas.left - gap - b, h - padB - b, gas.left - gap, h - padB)
            buttons[B_HAND].r.set(brake.left, brake.top - gap - b * 0.62f, brake.right, brake.top - gap)
            val hand = buttons[B_HAND].r
            buttons[B_HORN].r.set(brake.left, hand.top - gap - b * 0.5f, brake.right, hand.top - gap)
        } else {
            val brake = buttons[B_BRAKE].r
            brake.set(padL, h - padB - b * 1.2f, padL + b, h - padB)
            buttons[B_HAND].r.set(padL, brake.top - gap - b * 0.62f, padL + b, brake.top - gap)
            val hand = buttons[B_HAND].r
            buttons[B_HORN].r.set(padL, hand.top - gap - b * 0.5f, padL + b, hand.top - gap)
        }
        // user layout: move groups, then mirror
        for (bt in buttons) {
            val g = groupOf(bt.id)
            if (g < 0) continue
            val r = bt.r
            r.offset(groupOffset[g * 2] * w, groupOffset[g * 2 + 1] * h)
        }
        clampGroups(w, h)
        if (mirror) for (bt in buttons) {
            if (groupOf(bt.id) < 0) continue
            val r = bt.r
            r.set(w - r.right, r.top, w - r.left, r.bottom)
        }
        buildArrow(arrowLeft, buttons[B_LEFT].r, -1f)
        buildArrow(arrowRight, buttons[B_RIGHT].r, 1f)

        if (portrait) {
            gaugeR = (w * 0.115f).coerceIn(40f * d, 70f * d)
            gaugeX = w - padR - gaugeR
            gaugeY = padT + 78f * d + gaugeR
        } else {
            // landscape: keep the centre (the car) clear – the gauge sits on the left side
            gaugeR = (h * 0.12f).coerceIn(40f * d, 76f * d)
            val below = gaugeR + 36f * d   // nitro bar + label under the dial
            if (steerMode != 0) {
                val arrowsTop = if (useWheel) buttons[B_WHEEL].r.top else buttons[B_LEFT].r.top
                gaugeX = if (useWheel) buttons[B_WHEEL].r.centerX() else padL + b + gap / 2f
                gaugeY = arrowsTop - 8f * d - below
                if (gaugeY - gaugeR < padT + 56f * d) gaugeY = padT + 56f * d + gaugeR
            } else {
                gaugeX = padL + b + gap + gaugeR + 18f * d
                gaugeY = h - padB - below
            }
            if (mirror) gaugeX = w - gaugeX
        }
    }

    /** control group of a button (only these can be moved by the user), -1 = fixed */
    private fun groupOf(id: Int): Int = when (id) {
        B_LEFT, B_RIGHT, B_WHEEL -> G_STEER
        B_GAS, B_NITRO, B_DOOR -> G_GAS
        B_BRAKE, B_HAND, B_HORN -> G_BRAKE
        else -> -1
    }

    /** keep every moved group fully on screen */
    private fun clampGroups(w: Float, h: Float) {
        val m = 4f * d
        for (g in 0 until NUM_GROUPS) {
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var bt = -Float.MAX_VALUE
            for (b in buttons) if (groupOf(b.id) == g && b.visible) {
                l = min(l, b.r.left); t = min(t, b.r.top); r = max(r, b.r.right); bt = max(bt, b.r.bottom)
            }
            if (l == Float.MAX_VALUE) continue
            var dx = 0f; var dy = 0f
            if (l < m) dx = m - l else if (r > w - m) dx = w - m - r
            if (t < 60f * d) dy = 60f * d - t else if (bt > h - m) dy = h - m - bt
            if (dx != 0f || dy != 0f) for (b in buttons) if (groupOf(b.id) == g) b.r.offset(dx, dy)
        }
    }

    private fun buildArrow(p: Path, r: RectF, dir: Float) {
        p.reset()
        val cx = r.centerX()
        val cy = r.centerY()
        val s = r.width() * 0.2f
        p.moveTo(cx + dir * s * 1.1f, cy)
        p.lineTo(cx - dir * s * 0.7f, cy - s)
        p.lineTo(cx - dir * s * 0.7f, cy + s)
        p.close()
    }

    // ================================================================= touch
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val action = ev.actionMasked
        val idx = ev.actionIndex
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val id = ev.getPointerId(idx)
                val hit = hitTest(ev.getX(idx), ev.getY(idx))
                if (editMode) {
                    val g = if (hit >= 0) groupOf(hit) else -1
                    if (g >= 0) { dragGroup = g; dragPointer = id; dragX = ev.getX(idx); dragY = ev.getY(idx) }
                    return true
                }
                if (hit == B_WHEEL && wheelPointer < 0) {
                    wheelPointer = id
                    wheelLastTouch = touchAngle(ev.getX(idx), ev.getY(idx))
                    listener?.onButtonHaptic()
                    return true
                }
                if (world.isCity && offerShown && !editMode) {
                    val x = ev.getX(idx); val y = ev.getY(idx)
                    if (acceptRect.contains(x, y)) { listener?.onButtonHaptic(); world.answerTaxi(true); offerShown = false; return true }
                    if (declineRect.contains(x, y)) { listener?.onButtonHaptic(); world.answerTaxi(false); offerShown = false; return true }
                }
                if (hit == B_PAUSE) {
                    listener?.onPausePressed()
                    return true
                }
                if (hit == B_PHONE) {
                    listener?.onButtonHaptic()
                    listener?.onPhonePressed()
                    return true
                }
                if (hit == B_DOOR) {
                    listener?.onButtonHaptic()
                    input.doorRequest = true
                    return true
                }
                if (id < pointerButton.size) pointerButton[id] = hit
                if (hit >= 0) listener?.onButtonHaptic()
            }
            MotionEvent.ACTION_MOVE -> {
                if (editMode) {
                    val pi = ev.findPointerIndex(dragPointer)
                    if (dragGroup >= 0 && pi >= 0) {
                        val w = width.toFloat(); val h = height.toFloat()
                        val dx = (ev.getX(pi) - dragX) * (if (mirror) -1f else 1f)
                        groupOffset[dragGroup * 2] += dx / w
                        groupOffset[dragGroup * 2 + 1] += (ev.getY(pi) - dragY) / h
                        dragX = ev.getX(pi); dragY = ev.getY(pi)
                        layoutButtons(); invalidate()
                    }
                    return true
                }
                for (i in 0 until ev.pointerCount) {
                    val id = ev.getPointerId(i)
                    if (id == wheelPointer) { updateWheel(ev.getX(i), ev.getY(i)); continue }
                    if (id >= pointerButton.size) continue
                    val hit = hitTest(ev.getX(i), ev.getY(i))
                    // allow sliding between steering buttons and between gas/brake
                    if (hit != B_PAUSE && hit != B_PHONE && hit != B_DOOR) pointerButton[id] = hit
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val id = ev.getPointerId(idx)
                if (id == wheelPointer) wheelPointer = -1
                if (editMode && id == dragPointer) endDrag()
                if (id < pointerButton.size) pointerButton[id] = -1
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                for (i in pointerButton.indices) pointerButton[i] = -1
                wheelPointer = -1
                if (editMode) endDrag()
            }
        }
        applyButtons()
        return true
    }

    private fun endDrag() {
        val g = dragGroup
        dragGroup = -1; dragPointer = -1
        if (g >= 0) onGroupMoved?.invoke(g, groupOffset[g * 2], groupOffset[g * 2 + 1])
    }

    /** angle (deg) of a touch around the wheel centre */
    private fun touchAngle(x: Float, y: Float): Float {
        val r = buttons[B_WHEEL].r
        return Math.toDegrees(kotlin.math.atan2((y - r.centerY()).toDouble(), (x - r.centerX()).toDouble())).toFloat()
    }

    /** rotate the wheel by how far the finger moved around its centre (like a real rim) */
    private fun updateWheel(x: Float, y: Float) {
        val r = buttons[B_WHEEL].r
        val dx = x - r.centerX(); val dy = y - r.centerY()
        val dist = kotlin.math.sqrt(dx * dx + dy * dy)
        val a = touchAngle(x, y)
        if (dist > r.width() * 0.12f) {
            var delta = a - wheelLastTouch
            if (delta > 180f) delta -= 360f
            if (delta < -180f) delta += 360f
            wheelAngle = (wheelAngle + delta).coerceIn(-WHEEL_MAX, WHEEL_MAX)
        }
        wheelLastTouch = a
        input.wheel = wheelAngle / WHEEL_MAX
    }

    private fun hitTest(x: Float, y: Float): Int {
        val slop = 10f * d
        for (b in buttons) {
            if (!shown(b)) continue
            val r = b.r
            if (b.id == B_WHEEL) {
                val dx = x - r.centerX(); val dy = y - r.centerY(); val rr = r.width() * 0.5f + slop
                if (dx * dx + dy * dy <= rr * rr) return b.id
                continue
            }
            if (x >= r.left - slop && x <= r.right + slop && y >= r.top - slop && y <= r.bottom + slop) return b.id
        }
        return -1
    }

    private fun phoneAvailable(): Boolean {
        val st = world.hudState
        return (world.mode == GameData.MODE_ENDLESS || GameData.isOpenWorld(world.mode)) && world.cfg.missionId < 0 &&
            world.mode != GameData.MODE_CITY_RUN &&
            (st == World.STATE_RACING || st == World.STATE_CRASHED)
    }

    /** dynamic visibility: horn hides on foot, door/phone only when usable */
    private fun shown(b: Button): Boolean = if (editMode) b.visible && b.id != B_PAUSE && b.id != B_PHONE else when (b.id) {
        B_DOOR -> world.hudDoor != World.DOOR_NONE && world.hudState == World.STATE_RACING
        B_PHONE -> phoneAvailable()
        B_HORN -> b.visible && !world.onFoot
        B_HAND -> (world.driftEnabled && !world.onFoot) || (world.onFoot && world.fightOn)
        // on foot the wheel is replaced by the steer buttons' job (turning) – keep the wheel visible
        else -> b.visible
    }

    private fun applyButtons() {
        var l = false; var r = false; var g = false; var br = false; var n = false; var h = false; var hb = false
        for (p in pointerButton) {
            when (p) {
                B_LEFT -> l = true
                B_RIGHT -> r = true
                B_GAS -> g = true
                B_BRAKE -> br = true
                B_NITRO -> n = true
                B_HORN -> h = true
                B_HAND -> hb = true
            }
        }
        input.left = l; input.right = r; input.gas = g; input.brake = br; input.nitro = n; input.horn = h; input.handbrake = hb
    }

    // ================================================================= drawing
    override fun onDraw(canvas: Canvas) {
        val state = world.hudState
        listener?.onHudFrame(state)
        val now = SystemClock.uptimeMillis()
        if (state != lastState) {
            if (state == World.STATE_RACING && lastState == World.STATE_COUNTDOWN) goStart = now
            if (state == World.STATE_COUNTDOWN || (state == World.STATE_RACING && lastState != World.STATE_COUNTDOWN)) raceStart = now
            lastState = state
        }
        val w = width.toFloat()
        val h = height.toFloat()

        // nitro screen glow
        val nitroTarget = if (world.hudNitroOn) 1f else 0f
        nitroGlow += (nitroTarget - nitroGlow) * 0.12f
        if (nitroGlow > 0.02f) {
            pVignette.alpha = (nitroGlow * 255).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, w, h, pVignette)
        }
        if (world.hudX2 && state == World.STATE_RACING) {
            pFlash.alpha = (140 + 100 * sin(now / 160.0)).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, w, h, pFlash)
        }

        drawTopBar(canvas, w, now)
        drawModePanel(canvas, w, now)
        if (world.driftEnabled && !world.onFoot) drawDriftPanel(canvas, w, h, now)
        if (world.isCity) drawCity(canvas, w, h, now) else drawTaxi(canvas, w, now)
        if (world.onFoot && world.fightOn && state == World.STATE_RACING && (world.hudGoonHp >= 0f || world.hudFootHp < 99.5f)) drawFightBars(canvas, w)
        world.mp?.let { drawMp(canvas, it, w, h, now) }
        if (!world.onFoot) drawGauge(canvas)
        drawCombo(canvas, w, h, now)
        drawPopups(canvas, w, h, now, state)
        drawButtons(canvas)

        if (showFps) {
            pSmall.textAlign = Paint.Align.LEFT
            pSmall.textSize = 11f * d
            pSmall.color = Ui.GREEN
            val n = Lang.writeInt(fps, chars, 0, false)
            val r = buttons[B_PAUSE].r
            canvas.drawText(sFps, r.left, r.bottom + 16f * d, pSmall)
            canvas.drawText(chars, 0, n, r.left + 30f * d, r.bottom + 16f * d, pSmall)
            val info = devInfo
            if (info != null) {
                pSmall.textSize = 9.5f * d
                pSmall.color = Ui.withAlpha(Ui.GREEN, 0xCC)
                canvas.drawText(info, r.left, r.bottom + 29f * d, pSmall)
            }
        }

        val msg = message
        if (msg != null) {
            if (now > messageUntil) message = null
            else {
                val a = min(1f, (messageUntil - now) / 400f)
                pText.textAlign = Paint.Align.CENTER
                pText.textSize = 14f * d
                val tw = pText.measureText(msg)
                val y = h * 0.62f
                rect.set(w / 2 - tw / 2 - 16f * d, y - 24f * d, w / 2 + tw / 2 + 16f * d, y + 10f * d)
                pFill.color = Ui.withAlpha(0xFF000000.toInt(), (170 * a).toInt())
                canvas.drawRoundRect(rect, 12f * d, 12f * d, pFill)
                pText.color = Ui.withAlpha(Ui.YELLOW, (255 * a).toInt())
                canvas.drawText(msg, w / 2, y, pText)
                pText.color = Ui.TEXT
            }
        }
        if (visibility == VISIBLE) postInvalidateOnAnimation()
    }

    private fun scoreHidden(): Boolean {
        val m = world.mode
        return m == GameData.MODE_STREET || m == GameData.MODE_TIME_TRIAL || m == GameData.MODE_POLICE || m == GameData.MODE_FREE ||
            m == GameData.MODE_TAXI || m == GameData.MODE_COIN_RUSH || m == GameData.MODE_CITY_RUN || world.mp != null
    }

    /** writes m:ss.t into [chars] at [start]; returns the new length */
    private fun writeClock(t: Float, start: Int): Int {
        val tenths = (t * 10f).toInt().coerceAtLeast(0)
        var k = start
        k += Lang.writeInt(tenths / 600, chars, k, false)
        chars[k++] = ':'
        val sec = (tenths / 10) % 60
        if (sec < 10) k += Lang.writeInt(0, chars, k, false)
        k += Lang.writeInt(sec, chars, k, false)
        chars[k++] = if (Lang.isFa) '\u066B' else '.'
        k += Lang.writeInt(tenths % 10, chars, k, false)
        return k
    }

    private fun drawBar(canvas: Canvas, cx: Float, y: Float, bw: Float, v: Float, color: Int, label: String) {
        rect.set(cx - bw / 2, y, cx + bw / 2, y + 9f * d)
        pFill.color = 0xAA070A14.toInt()
        canvas.drawRoundRect(rect, 5f * d, 5f * d, pFill)
        val fill = v.coerceIn(0f, 1f)
        if (fill > 0.01f) {
            if (Lang.isFa) rect.set(cx + bw / 2 - bw * fill, y, cx + bw / 2, y + 9f * d)
            else rect.set(cx - bw / 2, y, cx - bw / 2 + bw * fill, y + 9f * d)
            pFill.color = color
            canvas.drawRoundRect(rect, 5f * d, 5f * d, pFill)
        }
        pSmall.textAlign = Paint.Align.CENTER
        pSmall.textSize = 10.5f * d
        pSmall.color = Ui.withAlpha(color, 0xEE)
        canvas.drawText(label, cx, y - 3f * d, pSmall)
    }

    /** Objective read-outs for the v2 modes plus event banners. */
    private fun drawModePanel(canvas: Canvas, w: Float, now: Long) {
        val top = paddingTop + margin
        val m = world.mode
        // event banners
        val es = world.hudEventSeq
        if (es != lastEventSeq) {
            if (lastEventSeq != -1) {
                when (world.hudEvent) {
                    World.EV_ESCAPE -> showMessage(sEvEscape)
                    World.EV_TAKEDOWN -> showMessage(sEvTakedown, 1600)
                    World.EV_WAVE -> showMessage(sEvWave, 1800)
                    World.EV_EXIT -> showMessage(sEvExit, 3000)
                    World.EV_OUCH -> showMessage(sEvOuch, 1800)
                    World.EV_REGION -> showMessage(sEvRegion + " " + sEnvNames[world.hudEnv.coerceIn(0, sEnvNames.size - 1)] +
                        "  •  " + sWeather[world.hudWeather.coerceIn(0, sWeather.size - 1)], 3200)
                }
            }
            lastEventSeq = es
        }
        if (world.hudDriftSeq != lastDriftSeq) {
            if (lastDriftSeq != -1) {
                driftBankStart = now; driftBankPts = world.hudDriftBank
                bankRaw = world.hudDriftLastRaw; bankMultX100 = world.hudDriftLastMultX100
                bankQuality = world.hudDriftLastQuality; bankBonus = world.hudDriftLastBonus
            }
            lastDriftSeq = world.hudDriftSeq
        }
        if (world.hudDriftLostSeq != lastDriftLostSeq) {
            if (lastDriftLostSeq != -1) { driftLostStart = now; driftLostPts = world.hudDriftLost }
            lastDriftLostSeq = world.hudDriftLostSeq
        }
        if (world.hudDriftMultUpSeq != lastMultUpSeq) {
            if (lastMultUpSeq != -1) multPopStart = now
            lastMultUpSeq = world.hudDriftMultUpSeq
        }
        if (world.hudState != World.STATE_RACING && world.hudState != World.STATE_CRASHED && world.hudState != World.STATE_COUNTDOWN) return
        val cx = w / 2
        pText.textAlign = Paint.Align.CENTER
        when (m) {
            GameData.MODE_STREET -> {
                pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 12f * d; pSmall.color = Ui.DIM
                canvas.drawText(sPos, cx, top + 12f * d, pSmall)
                var k = Lang.writeInt(world.hudPosition, chars, 0, false)
                chars[k++] = '/'
                k += Lang.writeInt(world.hudRacers + 1, chars, k, false)
                pBig.textSize = 36f * d
                pBig.color = if (world.hudPosition == 1) Ui.YELLOW else Ui.TEXT
                pBig.setShadowLayer(10f * d, 0f, 0f, Ui.PINK)
                canvas.drawText(chars, 0, k, cx, top + 48f * d, pBig)
                pBig.clearShadowLayer()
                drawToGo(canvas, cx, top + 68f * d)
            }
            GameData.MODE_TIME_TRIAL -> {
                pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 12f * d; pSmall.color = Ui.DIM
                canvas.drawText(sTime, cx, top + 12f * d, pSmall)
                val k = writeClock(world.hudRaceTime, 0)
                pBig.textSize = 32f * d
                val gold = world.cfg.gold
                pBig.color = if (world.hudRaceTime <= gold) Ui.YELLOW else if (world.hudRaceTime <= world.cfg.bronze) Ui.TEXT else Ui.RED
                canvas.drawText(chars, 0, k, cx, top + 46f * d, pBig)
                pSmall.color = Ui.withAlpha(Ui.YELLOW, 0xCC)
                val k2 = writeClock(gold, 0)
                val label = sTarget + " "
                val lw = pSmall.measureText(label); val nw = pSmall.measureText(chars, 0, k2)
                pSmall.textAlign = Paint.Align.LEFT
                if (Lang.isFa) { canvas.drawText(chars, 0, k2, cx - (lw + nw) / 2, top + 62f * d, pSmall); canvas.drawText(label, cx - (lw + nw) / 2 + nw, top + 62f * d, pSmall) }
                else { canvas.drawText(label, cx - (lw + nw) / 2, top + 62f * d, pSmall); canvas.drawText(chars, 0, k2, cx - (lw + nw) / 2 + lw, top + 62f * d, pSmall) }
                drawToGo(canvas, cx, top + 80f * d)
            }
            GameData.MODE_DRIFT -> {
                drawTimeLeft(canvas, cx, top + 96f * d, now)
            }
            GameData.MODE_COIN_RUSH -> {
                drawTimeLeft(canvas, cx, top + 96f * d, now)
                val got = world.hudCoins
                val cfg = world.cfg
                val target: Int; val tc: Int
                if (got < cfg.bronze) { target = cfg.bronze.toInt(); tc = 0xFFD08A4E.toInt() }
                else if (got < cfg.silver) { target = cfg.silver.toInt(); tc = 0xFFD7DCE4.toInt() }
                else { target = cfg.gold.toInt(); tc = 0xFFFFD34D.toInt() }
                pText.textSize = 18f * d; pText.color = tc
                var k = 0
                chars[k++] = '●'; chars[k++] = ' '
                k += Lang.writeInt(got, chars, k, false)
                chars[k++] = ' '; chars[k++] = '/'; chars[k++] = ' '
                k += Lang.writeInt(target, chars, k, false)
                canvas.drawText(chars, 0, k, cx, top + 130f * d, pText)
                pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 11f * d; pSmall.color = Ui.DIM
                canvas.drawText(sCoinRushGoal, cx, top + 146f * d, pSmall)
            }
            GameData.MODE_SPEED_TRAP -> {
                drawTimeLeft(canvas, cx, top + 96f * d, now)
                if (world.hudTrapSeq != trapSeen) { trapSeen = world.hudTrapSeq; trapAt = now }
                val age = now - trapAt
                if (trapSeen > 0 && age < 2600L) {
                    val a = if (age > 2000L) ((2600L - age) / 600f) else 1f
                    val pts = world.hudTrapPts
                    pText.textSize = 20f * d
                    pText.color = Ui.withAlpha(if (pts == 0) Ui.DIM else if (world.hudTrapKmh >= 250) Ui.PINK else Ui.YELLOW, (255 * a).toInt())
                    var k = 0
                    chars[k++] = '◉'; chars[k++] = ' '
                    k += Lang.writeInt(world.hudTrapKmh, chars, k, false)
                    canvas.drawText(chars, 0, k, cx, top + 132f * d, pText)
                    pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 11.5f * d
                    pSmall.color = Ui.withAlpha(Ui.TEXT, (230 * a).toInt())
                    k = 0; chars[k++] = '+'; k += Lang.writeInt(pts, chars, k, false)
                    canvas.drawText(sKmh, cx, top + 148f * d, pSmall)
                    canvas.drawText(chars, 0, k, cx, top + 164f * d, pSmall)
                }
            }
            GameData.MODE_CHALLENGE -> {
                drawTimeLeft(canvas, cx, top + 96f * d, now)
                // count towards the next medal: bronze (passes) → silver → gold
                val near = world.hudNear
                val cfg = world.cfg
                val target: Int
                val tc: Int
                if (cfg.bronze > 0f && near < cfg.bronze) { target = cfg.bronze.toInt(); tc = 0xFFD08A4E.toInt() }
                else if (cfg.silver > 0f && near < cfg.silver) { target = cfg.silver.toInt(); tc = 0xFFD7DCE4.toInt() }
                else { target = cfg.gold.toInt(); tc = 0xFFFFD34D.toInt() }
                pText.textSize = 18f * d
                pText.color = tc
                var k = Lang.writeInt(near, chars, 0, false)
                chars[k++] = ' '; chars[k++] = '/'; chars[k++] = ' '
                k += Lang.writeInt(target, chars, k, false)
                canvas.drawText(chars, 0, k, cx, top + 130f * d, pText)
                pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 11f * d; pSmall.color = Ui.DIM
                canvas.drawText(sNearGoal, cx, top + 146f * d, pSmall)
            }
            GameData.MODE_POLICE -> {
                val bw = 170f * d
                drawBar(canvas, cx, top + 22f * d, bw, world.hudBust, Ui.RED, sBust)
                drawBar(canvas, cx, top + 50f * d, bw, world.hudEscape, Ui.GREEN, sEscape)
                // heat stars
                pText.textSize = 14f * d
                val heat = world.hudHeat
                val sw = 16f * d
                for (i in 0 until 5) {
                    pText.color = if (i < heat) Ui.YELLOW else Ui.withAlpha(Ui.DIM, 0x66)
                    canvas.drawText("★", cx + (i - 2) * sw, top + 80f * d, pText)
                }
                if (world.hudBust > 0.6f && (now / 150) % 2 == 0L) {
                    pFill.color = Ui.withAlpha(Ui.RED, 0x30)
                    canvas.drawRect(0f, 0f, w, height.toFloat(), pFill)
                }
            }
            else -> {}
        }
    }

    private fun drawToGo(canvas: Canvas, cx: Float, y: Float) {
        val dist = world.hudToGo
        val tenths = (dist / 100f).toInt()
        var k = Lang.writeInt(tenths / 10, chars, 0, false)
        chars[k++] = if (Lang.isFa) '\u066B' else '.'
        k += Lang.writeInt(tenths % 10, chars, k, false)
        chars[k++] = ' '
        for (ch in sKm) chars[k++] = ch
        pSmall.textSize = 12f * d; pSmall.color = Ui.CYAN
        val lw = pSmall.measureText(sToGo) + 8f * d
        val nw = pSmall.measureText(chars, 0, k)
        val x0 = cx - (lw + nw) / 2
        pSmall.textAlign = Paint.Align.LEFT
        if (Lang.isFa) { canvas.drawText(chars, 0, k, x0, y, pSmall); canvas.drawText(sToGo, x0 + nw + 8f * d, y, pSmall) }
        else { canvas.drawText(sToGo, x0, y, pSmall); canvas.drawText(chars, 0, k, x0 + lw, y, pSmall) }
    }

    private fun drawTimeLeft(canvas: Canvas, cx: Float, y: Float, now: Long) {
        val t = world.hudTime
        val secs = ceil(t.toDouble()).toInt()
        val low = t < 10f
        pText.textAlign = Paint.Align.CENTER
        pText.textSize = 12f * d
        pText.color = Ui.DIM
        canvas.drawText(sTime, cx, y - 24f * d, pText)
        pBig.textSize = 26f * d
        val pulse = if (low) (0.5f + 0.5f * sin(now / 90.0).toFloat()) else 0f
        pBig.color = if (low) Ui.withAlpha(Ui.RED, (180 + 75 * pulse).toInt()) else Ui.YELLOW
        val k = Lang.writeInt(secs, chars, 0, false)
        canvas.drawText(chars, 0, k, cx, y + 2f * d, pBig)
        pBig.color = Ui.TEXT
    }

    private fun drawTopBar(canvas: Canvas, w: Float, now: Long) {
        val top = paddingTop + margin
        // ---- score (centre)
        if (!scoreHidden()) drawScore(canvas, w, top)
        drawTopRest(canvas, w, now, top)
    }

    private fun drawScore(canvas: Canvas, w: Float, top: Float) {
        pSmall.textAlign = Paint.Align.CENTER
        pSmall.textSize = 12f * d
        pSmall.color = Ui.DIM
        canvas.drawText(sScore, w / 2, top + 12f * d, pSmall)
        pBig.textSize = 34f * d
        pBig.color = Ui.TEXT
        pBig.setShadowLayer(10f * d, 0f, 0f, Ui.CYAN)
        val n = Lang.writeInt(world.hudScore, chars, 0, true)
        canvas.drawText(chars, 0, n, w / 2, top + 48f * d, pBig)
        pBig.clearShadowLayer()
        if (bestScore > 0) {
            pSmall.textSize = 11f * d
            val m = Lang.writeInt(bestScore, chars, 0, true)
            val y = top + 64f * d
            val bw = pSmall.measureText(sBest)
            val nw = pSmall.measureText(chars, 0, m)
            pSmall.color = Ui.withAlpha(Ui.YELLOW, 0xBB)
            val total = bw + nw + 6f * d
            if (Lang.isFa) {
                pSmall.textAlign = Paint.Align.RIGHT
                canvas.drawText(sBest, w / 2 + total / 2, y, pSmall)
                pSmall.textAlign = Paint.Align.LEFT
                canvas.drawText(chars, 0, m, w / 2 - total / 2, y, pSmall)
            } else {
                pSmall.textAlign = Paint.Align.LEFT
                canvas.drawText(sBest, w / 2 - total / 2, y, pSmall)
                pSmall.textAlign = Paint.Align.RIGHT
                canvas.drawText(chars, 0, m, w / 2 + total / 2, y, pSmall)
            }
        }
    }

    private fun drawTopRest(canvas: Canvas, w: Float, now: Long, top: Float) {
        // ---- time attack clock
        if (world.mode == GameData.MODE_TIME_ATTACK) {
            val t = world.hudTime
            val secs = ceil(t.toDouble()).toInt()
            val low = t < 10f
            val y = top + 100f * d
            pText.textAlign = Paint.Align.CENTER
            pText.textSize = 13f * d
            pText.color = Ui.DIM
            canvas.drawText(sTime, w / 2, y - 26f * d, pText)
            pBig.textSize = 30f * d
            val pulse = if (low) (0.5f + 0.5f * sin(now / 90.0).toFloat()) else 0f
            pBig.color = if (low) Ui.withAlpha(Ui.RED, (180 + 75 * pulse).toInt()) else Ui.YELLOW
            val k = Lang.writeInt(secs, chars, 0, false)
            canvas.drawText(chars, 0, k, w / 2, y + 4f * d, pBig)
            pBig.color = Ui.TEXT
        }

        // ---- distance + coins panel
        val panelW = 128f * d
        val panelH = 54f * d
        val px: Float
        val py: Float
        if (portrait) {
            px = paddingLeft + margin
            py = top + 72f * d
        } else {
            px = w - paddingRight - margin - panelW
            py = top
        }
        rect.set(px, py, px + panelW, py + panelH)
        pFill.color = 0x99070A14.toInt()
        canvas.drawRoundRect(rect, 14f * d, 14f * d, pFill)
        pStroke.color = Ui.withAlpha(Ui.CYAN, 0x44)
        pStroke.strokeWidth = 1.2f * d
        canvas.drawRoundRect(rect, 14f * d, 14f * d, pStroke)

        // coins row
        val rowStart = px + 12f * d
        pFill.color = Ui.YELLOW
        canvas.drawCircle(rowStart + 7f * d, py + 18f * d, 7f * d, pFill)
        pFill.color = 0xFFB88A00.toInt()
        canvas.drawCircle(rowStart + 7f * d, py + 18f * d, 3.5f * d, pFill)
        pText.textAlign = Paint.Align.LEFT
        pText.textSize = 15f * d
        pText.color = Ui.YELLOW
        val c = Lang.writeInt(world.hudCoins, chars, 0, true)
        canvas.drawText(chars, 0, c, rowStart + 20f * d, py + 23.5f * d, pText)

        // distance row
        pText.color = Ui.TEXT
        pText.textSize = 14f * d
        val dist = world.hudDistance
        val tenths = (dist / 100f).toInt()
        var k = Lang.writeInt(tenths / 10, chars, 0, false)
        chars[k++] = if (Lang.isFa) '\u066B' else '.'
        k += Lang.writeInt(tenths % 10, chars, k, false)
        canvas.drawText(chars, 0, k, rowStart, py + 44f * d, pText)
        val numW = pText.measureText(chars, 0, k)
        pSmall.textAlign = Paint.Align.LEFT
        pSmall.textSize = 11f * d
        pSmall.color = Ui.DIM
        canvas.drawText(sKm, rowStart + numW + 5f * d, py + 44f * d, pSmall)

        // ---- pause button
        val pr = buttons[B_PAUSE].r
        pFill.color = 0x99070A14.toInt()
        canvas.drawRoundRect(pr, 12f * d, 12f * d, pFill)
        pStroke.color = Ui.withAlpha(Ui.CYAN, 0x88)
        canvas.drawRoundRect(pr, 12f * d, 12f * d, pStroke)
        pFill.color = Ui.TEXT
        val bw = pr.width() * 0.12f
        val bh = pr.height() * 0.38f
        val cx = pr.centerX()
        val cy = pr.centerY()
        rect.set(cx - bw * 2f, cy - bh / 2, cx - bw, cy + bh / 2)
        canvas.drawRoundRect(rect, 2f * d, 2f * d, pFill)
        rect.set(cx + bw, cy - bh / 2, cx + bw * 2f, cy + bh / 2)
        canvas.drawRoundRect(rect, 2f * d, 2f * d, pFill)
    }

    private fun drawGauge(canvas: Canvas) {
        val r = gaugeR
        val cx = gaugeX
        val cy = gaugeY
        displaySpeed += (world.hudSpeed - displaySpeed) * 0.25f
        // dial background
        pFill.color = 0xAA070A14.toInt()
        canvas.drawCircle(cx, cy, r + 6f * d, pFill)
        rect.set(cx - r, cy - r, cx + r, cy + r)
        pStroke.strokeWidth = r * 0.13f
        pStroke.color = 0x33FFFFFF
        canvas.drawArc(rect, 135f, 270f, false, pStroke)
        val maxKmh = 340f
        val frac = (displaySpeed / maxKmh).coerceIn(0f, 1f)
        val col = when {
            world.hudNitroOn -> Ui.PINK
            frac > 0.75f -> Ui.YELLOW
            else -> Ui.CYAN
        }
        pStroke.color = col
        canvas.drawArc(rect, 135f, 270f * frac, false, pStroke)
        // ticks
        pStroke.strokeWidth = 1.5f * d
        pStroke.color = 0x88FFFFFF.toInt()
        for (i in 0..8) {
            val a = Math.toRadians(135.0 + 270.0 * i / 8.0)
            val ca = kotlin.math.cos(a).toFloat()
            val sa = kotlin.math.sin(a).toFloat()
            canvas.drawLine(cx + ca * r * 0.72f, cy + sa * r * 0.72f, cx + ca * r * 0.8f, cy + sa * r * 0.8f, pStroke)
        }
        // number
        pBig.textSize = r * 0.55f
        pBig.color = Ui.TEXT
        val n = Lang.writeInt(displaySpeed.toInt(), chars, 0, false)
        canvas.drawText(chars, 0, n, cx, cy + r * 0.18f, pBig)
        pSmall.textAlign = Paint.Align.CENTER
        pSmall.textSize = r * 0.2f
        pSmall.color = Ui.DIM
        if (world.hudReverse) {
            pSmall.color = Ui.YELLOW
            pSmall.textSize = r * 0.26f
            canvas.drawText("R", cx, cy + r * 0.5f, pSmall)
        } else canvas.drawText(sKmh, cx, cy + r * 0.48f, pSmall)

        // nitro bar
        val barW = r * 2.1f
        val barH = 9f * d
        val top = cy + r + 12f * d
        rect.set(cx - barW / 2, top, cx + barW / 2, top + barH)
        pFill.color = 0x55FFFFFF
        canvas.drawRoundRect(rect, barH / 2, barH / 2, pFill)
        val nv = world.hudNitro.coerceIn(0f, 1f)
        if (nv > 0.01f) {
            if (Lang.isFa) rect.left = rect.right - barW * nv else rect.right = rect.left + barW * nv
            pFill.color = if (world.hudNitroOn) Ui.PINK else Ui.CYAN
            canvas.drawRoundRect(rect, barH / 2, barH / 2, pFill)
        }
        pSmall.textSize = 10f * d
        pSmall.color = Ui.withAlpha(Ui.CYAN, 0xCC)
        canvas.drawText(sNitro, cx, top + barH + 12f * d, pSmall)
    }

    /** writes v/100 with two decimals ("2.75" / "۲٫۷۵") */
    private fun writeX100(v: Int, out: CharArray, off: Int): Int {
        var k = off
        k += Lang.writeInt(v / 100, out, k, false)
        out[k++] = if (Lang.isFa) '\u066B' else '.'
        val frac = v % 100
        if (frac < 10) k += Lang.writeInt(0, out, k, false)
        k += Lang.writeInt(frac, out, k, false)
        return k
    }

    /**
     * v2.1 drift HUD: multiplier badge with progress ring (the most prominent element), live chain
     * points, the running calculation (points × multiplier = total), angle / speed / time / rate,
     * the link window after straightening, and the banked result with its quality rating.
     */
    private fun drawDriftPanel(canvas: Canvas, w: Float, h: Float, now: Long) {
        val st = world.hudState
        if (st != World.STATE_RACING && st != World.STATE_CRASHED) return
        val active = world.hudDriftActive
        val cx = w / 2f
        val baseY = h * (if (portrait) 0.3f else 0.27f)
        val m100 = world.hudDriftMultX100
        val tierCol = when { m100 >= 400 -> Ui.PINK; m100 >= 200 -> Ui.YELLOW; else -> Ui.CYAN }

        // first seconds of a Drift run: how the score works
        if (!active && world.mode == GameData.MODE_DRIFT && raceStart > 0L && now - raceStart in 2500L..11000L && driftBankStart == 0L) {
            val a = (min(1f, (now - raceStart - 2500L) / 400f) * min(1f, (11000L - (now - raceStart)) / 500f)).coerceIn(0f, 1f)
            pText.textAlign = Paint.Align.CENTER
            pText.textSize = 12.5f * d
            val tw = max(pText.measureText(sDriftHelp1), max(pText.measureText(sDriftHelp2), pText.measureText(sDriftHelp3)))
            rect.set(cx - tw / 2 - 14f * d, baseY - 22f * d, cx + tw / 2 + 14f * d, baseY + 42f * d)
            pFill.color = Ui.withAlpha(0xFF070A14.toInt(), (190 * a).toInt())
            canvas.drawRoundRect(rect, 12f * d, 12f * d, pFill)
            pText.color = Ui.withAlpha(Ui.YELLOW, (255 * a).toInt())
            canvas.drawText(sDriftHelp1, cx, baseY - 4f * d, pText)
            pText.color = Ui.withAlpha(Ui.TEXT, (255 * a).toInt())
            canvas.drawText(sDriftHelp2, cx, baseY + 14f * d, pText)
            canvas.drawText(sDriftHelp3, cx, baseY + 32f * d, pText)
            pText.color = Ui.TEXT
        }

        if (active) {
            // ---- multiplier badge (left of centre) with ring = progress to the next +0.25
            val r = 30f * d
            val bx = cx - 92f * d
            val pop = if (multPopStart > 0L && now - multPopStart < 350L) 1f + 0.3f * (1f - (now - multPopStart) / 350f) else 1f
            pFill.color = 0xCC070A14.toInt()
            canvas.drawCircle(bx, baseY, r * pop + 4f * d, pFill)
            pRing.strokeWidth = 4f * d
            pRing.color = 0x44FFFFFF
            canvas.drawCircle(bx, baseY, r * pop, pRing)
            pRing.color = tierCol
            rect.set(bx - r * pop, baseY - r * pop, bx + r * pop, baseY + r * pop)
            canvas.drawArc(rect, -90f, 360f * world.hudDriftProgress.coerceIn(0f, 1f), false, pRing)
            pBig.textSize = 19f * d * pop
            pBig.color = tierCol
            var k = 0
            chars[k++] = '×'
            k = writeX100(m100, chars, k)
            canvas.drawText(chars, 0, k, bx, baseY + 7f * d, pBig)
            pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 9.5f * d; pSmall.color = Ui.withAlpha(tierCol, 0xCC)
            canvas.drawText(sDriftMultLabel, bx, baseY + r + 16f * d, pSmall)

            // ---- chain points + live calculation
            val tx = cx + 30f * d
            val chain = world.hudDriftChain
            pText.textAlign = Paint.Align.CENTER
            pText.textSize = 24f * d
            pText.color = Ui.TEXT
            pText.setShadowLayer(8f * d, 0f, 0f, tierCol)
            k = Lang.writeInt(chain, chars, 0, true)
            canvas.drawText(chars, 0, k, tx, baseY - 2f * d, pText)
            pText.clearShadowLayer()
            // "12,450 × 2.75 = 34,237"
            val total = (chain.toLong() * m100 / 100L).toInt()
            k = Lang.writeInt(chain, chars, 0, true)
            chars[k++] = ' '; chars[k++] = '×'; chars[k++] = ' '
            k = writeX100(m100, chars, k)
            chars[k++] = ' '; chars[k++] = '='; chars[k++] = ' '
            k += Lang.writeInt(total, chars, k, true)
            pSmall.textSize = 12f * d; pSmall.color = tierCol
            canvas.drawText(chars, 0, k, tx, baseY + 16f * d, pSmall)
            // angle · time · rate
            k = Lang.writeInt(world.hudDriftAngle, chars, 0, false)
            chars[k++] = '°'; chars[k++] = ' '; chars[k++] = '·'; chars[k++] = ' '
            val t10 = (world.hudDriftTime * 10f).toInt()
            k += Lang.writeInt(t10 / 10, chars, k, false)
            chars[k++] = if (Lang.isFa) '\u066B' else '.'
            k += Lang.writeInt(t10 % 10, chars, k, false)
            for (c in sSec) chars[k++] = c
            val rate = world.hudDriftRate
            if (rate > 0 && k < chars.size - 16) {
                chars[k++] = ' '; chars[k++] = '·'; chars[k++] = ' '; chars[k++] = '+'
                k += Lang.writeInt(rate, chars, k, true)
                for (c in sPerSec) { if (k < chars.size) chars[k++] = c }
            }
            pSmall.textSize = 11f * d; pSmall.color = Ui.DIM
            canvas.drawText(chars, 0, k, tx, baseY + 31f * d, pSmall)

            // link window after the car straightened: keep the chain alive
            val g = world.hudDriftGrace
            if (g > 0f) {
                val bw = 150f * d
                val y = baseY + 42f * d
                rect.set(tx - bw / 2, y, tx + bw / 2, y + 5f * d)
                pFill.color = 0x44FFFFFF
                canvas.drawRoundRect(rect, 3f * d, 3f * d, pFill)
                rect.right = rect.left + bw * g.coerceIn(0f, 1f)
                pFill.color = Ui.YELLOW
                canvas.drawRoundRect(rect, 3f * d, 3f * d, pFill)
                pSmall.textSize = 10.5f * d; pSmall.color = Ui.YELLOW
                canvas.drawText(sDriftLink, tx, y + 18f * d, pSmall)
            }
        }

        // ---- banked: quality + full calculation
        val age = now - driftBankStart
        if (driftBankStart > 0L && age < 2600L && !active) {
            val a = (1f - ((age - 1800L).coerceAtLeast(0L) / 800f)).coerceIn(0f, 1f)
            val q = bankQuality.coerceIn(0, 4)
            val qc = qualityColor[q]
            val y = baseY - age / 2600f * 16f * d
            pBig.textSize = 22f * d
            pBig.color = Ui.withAlpha(qc, (255 * a).toInt())
            pBig.setShadowLayer(10f * d, 0f, 0f, qc)
            canvas.drawText(sQuality[q], cx, y - 8f * d, pBig)
            pBig.clearShadowLayer()
            // "12,450 × 2.75 + 20% = 41,085"
            var k = Lang.writeInt(bankRaw, chars, 0, true)
            chars[k++] = ' '; chars[k++] = '×'; chars[k++] = ' '
            k = writeX100(bankMultX100, chars, k)
            if (bankBonus > 0) {
                chars[k++] = ' '; chars[k++] = '+'; chars[k++] = ' '
                k += Lang.writeInt(bankBonus, chars, k, false)
                chars[k++] = if (Lang.isFa) '٪' else '%'
            }
            chars[k++] = ' '; chars[k++] = '='
            pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 12f * d; pSmall.color = Ui.withAlpha(Ui.TEXT, (230 * a).toInt())
            canvas.drawText(chars, 0, k, cx, y + 12f * d, pSmall)
            pText.textAlign = Paint.Align.CENTER; pText.textSize = 22f * d
            pText.color = Ui.withAlpha(Ui.GREEN, (255 * a).toInt())
            k = 0; chars[k++] = '+'
            k += Lang.writeInt(driftBankPts, chars, k, true)
            canvas.drawText(chars, 0, k, cx, y + 36f * d, pText)
            pText.color = Ui.TEXT
        }
        // ---- lost
        val la = now - driftLostStart
        if (driftLostStart > 0L && la < 1600L && !active) {
            val a = (1f - la / 1600f).coerceIn(0f, 1f)
            pBig.textSize = 20f * d
            pBig.color = Ui.withAlpha(Ui.RED, (255 * a).toInt())
            canvas.drawText(sDriftLost, cx, baseY + 4f * d, pBig)
            if (driftLostPts > 0) {
                var k = 0; chars[k++] = '−'
                k += Lang.writeInt(driftLostPts, chars, k, true)
                pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 13f * d; pSmall.color = Ui.withAlpha(Ui.RED, (220 * a).toInt())
                canvas.drawText(chars, 0, k, cx, baseY + 24f * d, pSmall)
            }
        }
    }

    private fun drawCombo(canvas: Canvas, w: Float, h: Float, now: Long) {
        val combo = world.hudCombo
        if (combo < 2) return
        val t = (world.hudComboTimer / 3.5f).coerceIn(0f, 1f)
        val x = if (portrait) w / 2 else (if (Lang.isFa) w - paddingRight - margin - 70f * d else paddingLeft + margin + 70f * d)
        val y = if (portrait) h * 0.36f else h * 0.42f
        val pulse = 1f + 0.06f * sin(now / 70.0).toFloat() * t
        pText.textAlign = Paint.Align.CENTER
        pText.textSize = 13f * d
        pText.color = Ui.YELLOW
        canvas.drawText(sCombo, x, y - 30f * d, pText)
        pBig.textSize = 36f * d * pulse
        pBig.color = Ui.YELLOW
        pBig.setShadowLayer(12f * d, 0f, 0f, Ui.PINK)
        var k = 0
        chars[k++] = '×'
        k += Lang.writeInt(combo, chars, k, false)
        canvas.drawText(chars, 0, k, x, y + 6f * d, pBig)
        pBig.clearShadowLayer()
        rect.set(x - 44f * d, y + 16f * d, x + 44f * d, y + 21f * d)
        pFill.color = 0x44FFFFFF
        canvas.drawRoundRect(rect, 3f * d, 3f * d, pFill)
        rect.right = rect.left + 88f * d * t
        pFill.color = Ui.YELLOW
        canvas.drawRoundRect(rect, 3f * d, 3f * d, pFill)
    }

    private fun drawPopups(canvas: Canvas, w: Float, h: Float, now: Long, state: Int) {
        // near miss
        val seq = world.hudNearSeq
        if (lastNearSeq < 0) lastNearSeq = seq
        if (seq != lastNearSeq) {
            lastNearSeq = seq
            nearStart = now
            nearPts = world.hudNearPts
        }
        if (nearStart != 0L) {
            val t = (now - nearStart) / 1000f
            if (t > 1.1f) nearStart = 0L
            else {
                val a = if (t < 0.75f) 1f else 1f - (t - 0.75f) / 0.35f
                val scale = if (t < 0.12f) 0.6f + t / 0.12f * 0.55f else 1.15f - min(0.15f, (t - 0.12f) * 0.6f)
                val y = h * 0.3f - t * 30f * d
                pText.textAlign = Paint.Align.CENTER
                pText.textSize = 20f * d * scale
                pText.color = Ui.withAlpha(Ui.CYAN, (255 * a).toInt())
                pText.setShadowLayer(8f * d, 0f, 0f, Ui.withAlpha(Ui.CYAN, (200 * a).toInt()))
                canvas.drawText(sNear, w / 2, y, pText)
                pText.clearShadowLayer()
                var k = 0
                chars[k++] = '+'
                k += Lang.writeInt(nearPts, chars, k, true)
                pBig.textSize = 26f * d * scale
                pBig.color = Ui.withAlpha(Ui.TEXT, (255 * a).toInt())
                canvas.drawText(chars, 0, k, w / 2, y + 30f * d, pBig)
                pBig.color = Ui.TEXT
            }
        }

        // x2 banner
        if (world.hudX2 && state == World.STATE_RACING) {
            pText.textAlign = Paint.Align.CENTER
            pText.textSize = 15f * d
            val y = paddingTop + margin + (if (world.mode == GameData.MODE_TIME_ATTACK) 140f else 90f) * d
            val tw = pText.measureText(sX2)
            rect.set(w / 2 - tw / 2 - 14f * d, y - 20f * d, w / 2 + tw / 2 + 14f * d, y + 8f * d)
            pFill.color = Ui.withAlpha(Ui.PINK, 0xCC)
            canvas.drawRoundRect(rect, 14f * d, 14f * d, pFill)
            pText.color = Ui.TEXT
            canvas.drawText(sX2, w / 2, y, pText)
        }

        // checkpoint
        val cs = world.hudCheckSeq
        if (lastCheckSeq < 0) lastCheckSeq = cs
        if (cs != lastCheckSeq) {
            lastCheckSeq = cs
            checkStart = now
        }
        if (checkStart != 0L) {
            val t = (now - checkStart) / 1000f
            if (t > 1.8f) checkStart = 0L
            else {
                val a = if (t < 1.4f) 1f else 1f - (t - 1.4f) / 0.4f
                pText.textAlign = Paint.Align.CENTER
                pText.textSize = 24f * d
                pText.color = Ui.withAlpha(Ui.GREEN, (255 * a).toInt())
                pText.setShadowLayer(10f * d, 0f, 0f, Ui.withAlpha(Ui.GREEN, (200 * a).toInt()))
                canvas.drawText(sCheckpoint, w / 2, h * 0.22f, pText)
                pText.clearShadowLayer()
                var k = 0
                chars[k++] = '+'
                k += Lang.writeInt(checkpointBonus, chars, k, false)
                pBig.textSize = 28f * d
                pBig.color = Ui.withAlpha(Ui.GREEN, (255 * a).toInt())
                canvas.drawText(chars, 0, k, w / 2, h * 0.22f + 34f * d, pBig)
                pBig.color = Ui.TEXT
            }
        }

        // countdown
        if (state == World.STATE_COUNTDOWN) {
            val c = world.hudCountdown
            val num = ceil(c.toDouble()).toInt().coerceAtLeast(1)
            val frac = c - (num - 1)
            val scale = 0.8f + frac * 0.6f
            pBig.textSize = 96f * d * scale
            pBig.color = Ui.withAlpha(Ui.YELLOW, (255 * min(1f, frac * 1.6f)).toInt())
            pBig.setShadowLayer(18f * d, 0f, 0f, Ui.PINK)
            val k = Lang.writeInt(num, chars, 0, false)
            canvas.drawText(chars, 0, k, w / 2, h * 0.45f, pBig)
            pBig.clearShadowLayer()
            pBig.color = Ui.TEXT
        } else if (goStart != 0L) {
            val t = (now - goStart) / 1000f
            if (t > 0.9f) goStart = 0L
            else {
                pBig.textSize = 84f * d * (1f + t * 0.5f)
                pBig.color = Ui.withAlpha(Ui.GREEN, (255 * (1f - t / 0.9f)).toInt())
                pBig.setShadowLayer(18f * d, 0f, 0f, Ui.GREEN)
                canvas.drawText(sGo, w / 2, h * 0.45f, pBig)
                pBig.clearShadowLayer()
                pBig.color = Ui.TEXT
            }
        }

        // control hint at race start
        if ((state == World.STATE_COUNTDOWN || state == World.STATE_RACING) && raceStart != 0L) {
            val t = (now - raceStart) / 1000f
            if (t < 6f) {
                val a = if (t < 5f) 1f else 6f - t
                pText.textAlign = Paint.Align.CENTER
                pText.textSize = 14f * d
                pText.color = Ui.withAlpha(Ui.TEXT, (220 * a).toInt())
                canvas.drawText(when { steerMode == SaveManager.CONTROL_WHEEL -> sHintWheel; touchSteering -> sHintTouch; else -> sHintTilt }, w / 2, h * 0.56f, pText)
                pText.color = Ui.TEXT
            }
        }
    }

    private fun drawButtons(canvas: Canvas) {
        val state = world.hudState
        if (!editMode && state != World.STATE_RACING && state != World.STATE_COUNTDOWN) return
        val foot = world.onFoot && !editMode
        // self-centring wheel when released
        val nowMs = SystemClock.uptimeMillis()
        val fdt = ((nowMs - wheelLastFrame) / 1000f).coerceIn(0f, 0.1f)
        wheelLastFrame = nowMs
        if (wheelPointer < 0 && wheelAngle != 0f) {
            val back = 720f * fdt
            wheelAngle = if (kotlin.math.abs(wheelAngle) <= back) 0f else wheelAngle - back * kotlin.math.sign(wheelAngle)
            input.wheel = wheelAngle / WHEEL_MAX
        }
        alphaK = hudAlpha.coerceIn(0.2f, 1f)
        for (b in buttons) {
            if (!shown(b) || b.id == B_PAUSE) continue
            if (b.id == B_PHONE) { drawPhoneButton(canvas, b.r); continue }
            if (b.id == B_WHEEL) { drawWheel(canvas, b.r); continue }
            if (b.id == B_DOOR) {
                val enter = world.hudDoor == World.DOOR_ENTER
                val acc = if (enter) Ui.GREEN else Ui.YELLOW
                val pulse = 0.5f + 0.5f * sin(SystemClock.uptimeMillis() / 220.0).toFloat()
                pFill.color = Ui.withAlpha(acc, (0x33 + 0x33 * pulse).toInt())
                canvas.drawRoundRect(b.r, 16f * d, 16f * d, pFill)
                pStroke.strokeWidth = 2f * d
                pStroke.color = acc
                canvas.drawRoundRect(b.r, 16f * d, 16f * d, pStroke)
                drawLabel(canvas, if (enter) sDoorEnter else sDoorExit, b.r, acc, false, 13f)
                continue
            }
            val pressed = when (b.id) {
                B_LEFT -> input.left
                B_RIGHT -> input.right
                B_GAS -> input.gas
                B_BRAKE -> input.brake
                B_NITRO -> input.nitro
                B_HAND -> input.handbrake
                else -> input.horn
            }
            val accent = when (b.id) {
                B_GAS -> Ui.GREEN
                B_BRAKE -> Ui.RED
                B_NITRO -> Ui.PINK
                B_HORN -> Ui.YELLOW
                B_HAND -> 0xFFFF8A3D.toInt()
                else -> Ui.CYAN
            }
            val r = b.r
            val rad = 18f * d
            pFill.color = if (pressed) Ui.withAlpha(accent, 0x88) else 0x55070A14
            fa(pFill)
            canvas.drawRoundRect(r, rad, rad, pFill)
            pStroke.strokeWidth = (if (pressed) 2.5f else 1.6f) * d
            pStroke.color = Ui.withAlpha(accent, if (pressed) 0xFF else 0x99)
            if (editMode) pStroke.color = Ui.withAlpha(accent, if (groupOf(b.id) == dragGroup) 0xFF else 0xCC)
            fa(pStroke)
            canvas.drawRoundRect(r, rad, rad, pStroke)
            when (b.id) {
                B_LEFT, B_RIGHT -> {
                    pFill.color = Ui.withAlpha(Ui.TEXT, if (pressed) 0xFF else 0xCC)
                    fa(pFill)
                    canvas.drawPath(if (b.id == B_LEFT) arrowLeft else arrowRight, pFill)
                }
                B_NITRO -> {
                    if (foot) { drawLabel(canvas, if (world.fightOn) sPunch else sRun, r, accent, pressed); continue }
                    // flame glyph + fill level
                    val lvl = world.hudNitro.coerceIn(0f, 1f)
                    rect.set(r.left + 6f * d, r.bottom - 6f * d - (r.height() - 12f * d) * lvl, r.right - 6f * d, r.bottom - 6f * d)
                    pFill.color = Ui.withAlpha(Ui.PINK, 0x33)
                    canvas.drawRoundRect(rect, 12f * d, 12f * d, pFill)
                    drawLabel(canvas, b.label, r, accent, pressed)
                }
                B_HAND -> drawLabel(canvas, if (foot) sKick else b.label, r, accent, pressed)
                B_GAS -> drawLabel(canvas, if (foot) sWalk else b.label, r, accent, pressed)
                B_BRAKE -> drawLabel(canvas, if (foot) sBack else b.label, r, accent, pressed)
                else -> drawLabel(canvas, b.label, r, accent, pressed)
            }
        }
    }

    private val sYouFa = "تو"; private val sYouEn = "You"
    private val sThugFa = "آدم تاج شب"; private val sThugEn = "Crown thug"
    private val sBossFa = "سرکردهٔ تاج شب"; private val sBossEn = "Crown enforcer"

    /** street fight: the player's health and the nearest thug's health, top centre */
    private fun drawFightBars(canvas: Canvas, w: Float) {
        val bw = minOf(170f * d, w * 0.26f); val bh = 9f * d
        val y = 60f * d
        val gap = 18f * d
        fun bar(x0: Float, frac: Float, col: Int, label: String, alignRight: Boolean) {
            rect.set(x0, y, x0 + bw, y + bh)
            pFill.color = 0x99070A14.toInt(); canvas.drawRoundRect(rect, bh / 2, bh / 2, pFill)
            val f = frac.coerceIn(0f, 1f)
            if (alignRight) rect.set(x0 + bw * (1f - f), y, x0 + bw, y + bh) else rect.set(x0, y, x0 + bw * f, y + bh)
            pFill.color = col; canvas.drawRoundRect(rect, bh / 2, bh / 2, pFill)
            pStroke.strokeWidth = 1.2f * d; pStroke.color = Ui.withAlpha(Ui.TEXT, 0x88)
            rect.set(x0, y, x0 + bw, y + bh); canvas.drawRoundRect(rect, bh / 2, bh / 2, pStroke)
            pSmall.textSize = 11f * d; pSmall.color = Ui.TEXT
            pSmall.textAlign = if (alignRight) Paint.Align.RIGHT else Paint.Align.LEFT
            canvas.drawText(label, if (alignRight) x0 + bw else x0, y - 4f * d, pSmall)
        }
        val fa = Lang.isFa
        val hp = world.hudFootHp / 100f
        val youCol = if (hp > 0.5f) Ui.GREEN else if (hp > 0.25f) Ui.YELLOW else Ui.RED
        // the player's bar sits on the reading-start side
        val leftX = w / 2f - gap / 2f - bw; val rightX = w / 2f + gap / 2f
        val youX = if (fa) rightX else leftX; val thugX = if (fa) leftX else rightX
        bar(youX, hp, youCol, if (fa) sYouFa else sYouEn, !fa)
        if (world.hudGoonHp >= 0f) bar(thugX, world.hudGoonHp, if (world.hudGoonBoss) 0xFFFF2D2D.toInt() else Ui.PINK,
            if (world.hudGoonBoss) (if (fa) sBossFa else sBossEn) else (if (fa) sThugFa else sThugEn), fa)
    }

    private var trapSeen = 0
    private var trapAt = 0L
    private var alphaK = 1f
    private fun fa(p: Paint) { if (alphaK < 0.999f) p.alpha = (p.alpha * alphaK).toInt() }

    /** virtual steering wheel: rim, spokes and a top marker that turn with [wheelAngle] */
    private fun drawWheel(canvas: Canvas, r: RectF) {
        val cx = r.centerX(); val cy = r.centerY(); val rad = r.width() * 0.5f
        val held = wheelPointer >= 0
        pFill.color = 0x44070A14; fa(pFill)
        canvas.drawCircle(cx, cy, rad, pFill)
        pStroke.strokeWidth = rad * 0.16f
        pStroke.color = Ui.withAlpha(if (held) Ui.CYAN else Ui.TEXT, if (held) 0xEE else 0x99); fa(pStroke)
        canvas.drawCircle(cx, cy, rad * 0.82f, pStroke)
        canvas.save()
        canvas.rotate(wheelAngle, cx, cy)
        pStroke.strokeWidth = rad * 0.1f
        canvas.drawLine(cx - rad * 0.78f, cy, cx - rad * 0.22f, cy, pStroke)
        canvas.drawLine(cx + rad * 0.22f, cy, cx + rad * 0.78f, cy, pStroke)
        canvas.drawLine(cx, cy + rad * 0.22f, cx, cy + rad * 0.78f, pStroke)
        pFill.color = Ui.withAlpha(Ui.TEXT, 0xAA); fa(pFill)
        canvas.drawCircle(cx, cy, rad * 0.24f, pFill)
        pStroke.color = Ui.YELLOW; fa(pStroke)
        pStroke.strokeWidth = rad * 0.17f
        canvas.drawLine(cx, cy - rad * 0.9f, cx, cy - rad * 0.74f, pStroke)
        canvas.restore()
    }

    /** rounded phone glyph with a notification dot while a taxi job is waiting */
    private fun drawPhoneButton(canvas: Canvas, r: RectF) {
        pFill.color = 0x99070A14.toInt()
        canvas.drawRoundRect(r, 12f * d, 12f * d, pFill)
        pStroke.strokeWidth = 1.6f * d
        pStroke.color = Ui.withAlpha(Ui.PINK, 0xAA)
        canvas.drawRoundRect(r, 12f * d, 12f * d, pStroke)
        val cx = r.centerX(); val cy = r.centerY()
        rect.set(cx - 7.5f * d, cy - 13f * d, cx + 7.5f * d, cy + 13f * d)
        pStroke.color = Ui.TEXT
        pStroke.strokeWidth = 2f * d
        canvas.drawRoundRect(rect, 3.5f * d, 3.5f * d, pStroke)
        pFill.color = Ui.TEXT
        canvas.drawCircle(cx, cy + 9f * d, 1.6f * d, pFill)
        rect.set(cx - 3f * d, cy - 10.5f * d, cx + 3f * d, cy - 9f * d)
        canvas.drawRect(rect, pFill)
        if (world.hudTaxiState == World.TAXI_WAITING) {
            pFill.color = Ui.YELLOW
            canvas.drawCircle(r.right - 7f * d, r.top + 7f * d, 5f * d, pFill)
        }
    }

    // ================================================================= v2.3 local multiplayer HUD
    private var mpStandAt = 0L
    private var mpStand: List<com.amin.racing3d.net.MpMatch.Standing> = emptyList()
    private val mpArrow = Path()

    private fun mpClock(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        return Lang.digits("" + (t / 60) + ":" + (if (t % 60 < 10) "0" else "") + (t % 60))
    }

    private fun mpValue(m: com.amin.racing3d.net.MpMatch, s: com.amin.racing3d.net.MpMatch.Standing): String = when {
        m.course.count > 0 -> if (s.finishMs > 0) "🏁 " + mpClock(s.finishMs.toLong()) + Lang.digits("." + (s.finishMs % 1000) / 100)
            else Lang.digits("" + s.progress + "/" + m.course.count)
        m.mode == com.amin.racing3d.net.MpProto.M_TAXI -> Lang.num(s.score.toInt()) + " 🪙"
        m.mode == com.amin.racing3d.net.MpProto.M_DRIFT -> Lang.num(s.score.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        else -> cityDist(s.score.toFloat())
    }

    private val bubbleTail = android.graphics.Path()

    /** countdown, timer, standings with ping, checkpoint guidance, name tags and connection warnings */
    private fun drawMp(canvas: Canvas, m: com.amin.racing3d.net.MpMatch, w: Float, h: Float, now: Long) {
        val fa = Lang.isFa
        val top = paddingTop + margin
        val el = m.elapsedMs()
        // ---- name tags above the other cars
        pSmall.textAlign = Paint.Align.CENTER
        for (r in m.remotes) {
            if (!r.present || !r.tagOn) continue
            val x = r.tagX * w; val y = r.tagY * h
            if (x < -40f || x > w + 40f || y < 0f || y > h) continue
            val far = r.tagDist > 60f
            pSmall.textSize = (if (far) 10.5f else 12f) * d
            val honk = (r.flags and com.amin.racing3d.net.MpProto.F_HORN) != 0
            val label = (if (honk) "📯 " else "") + r.name + (if (!r.connected) t2("  (قطع)", "  (lost)") else if (far) "  " + cityDist(r.tagDist) else "")
            val tw = pSmall.measureText(label)
            rect.set(x - tw / 2 - 7f * d, y - 15f * d, x + tw / 2 + 7f * d, y + 4f * d)
            pFill.color = 0xB0070A14.toInt(); canvas.drawRoundRect(rect, 8f * d, 8f * d, pFill)
            val col = if (r.connected) CityMapPainter.MP_COLORS[r.id % 4] else 0xFF888888.toInt()
            pFill.color = col; canvas.drawRect(rect.left + 6f * d, rect.bottom - 2.5f * d, rect.right - 6f * d, rect.bottom - 1f * d, pFill)
            pSmall.color = Ui.TEXT
            canvas.drawText(label, x, y - 1.5f * d, pSmall)
            // v3.1: quick-chat bubble above the sender's tag (pops in, fades out)
            val msg = com.amin.racing3d.ui.MpChat.bubble(r.id, now)
            if (msg >= 0) {
                val age = com.amin.racing3d.ui.MpChat.bubbleAge(r.id, now)
                val pop = (age / 160f).coerceIn(0f, 1f)
                val fade = ((com.amin.racing3d.ui.MpChat.BUBBLE_MS - age) / 500f).coerceIn(0f, 1f)
                val txt = com.amin.racing3d.ui.MpChat.text(msg)
                pSmall.textSize = 13f * d * (0.7f + 0.3f * pop)
                val bw = pSmall.measureText(txt)
                val by = rect.top - 6f * d
                rect.set(x - bw / 2 - 9f * d, by - 22f * d, x + bw / 2 + 9f * d, by)
                pFill.color = Ui.withAlpha(0xFFF4F7FF.toInt(), (235 * fade).toInt())
                canvas.drawRoundRect(rect, 11f * d, 11f * d, pFill)
                bubbleTail.reset()
                bubbleTail.moveTo(x - 5f * d, by - 0.5f); bubbleTail.lineTo(x + 5f * d, by - 0.5f); bubbleTail.lineTo(x, by + 6f * d); bubbleTail.close()
                canvas.drawPath(bubbleTail, pFill)
                pSmall.color = Ui.withAlpha(0xFF0B1220.toInt(), (255 * fade).toInt())
                canvas.drawText(txt, x, by - 6.5f * d, pSmall)
            }
        }

        // ---- countdown / GO
        if (el < 0) {
            val sec = ((-el + 999) / 1000).toInt()
            pBig.textAlign = Paint.Align.CENTER
            pBig.textSize = 84f * d
            pBig.color = if (sec <= 1) Ui.YELLOW else Ui.TEXT
            pBig.setShadowLayer(18f * d, 0f, 0f, Ui.CYAN)
            canvas.drawText(Lang.digits(if (sec > 3) "…" else sec.toString()), w / 2, h * 0.42f, pBig)
            pBig.clearShadowLayer()
            pText.textAlign = Paint.Align.CENTER; pText.textSize = 14f * d; pText.color = Ui.DIM
            canvas.drawText(t2("همه آماده‌اند — منتظر شروع…", "Everyone is on the grid…"), w / 2, h * 0.42f + 30f * d, pText)
        } else if (el < 900) {
            val a = (1f - el / 900f).coerceIn(0f, 1f)
            pBig.textAlign = Paint.Align.CENTER; pBig.textSize = (70f + 30f * (1f - a)) * d
            pBig.color = Ui.withAlpha(Ui.GREEN, (255 * a).toInt())
            canvas.drawText(t2("حرکت!", "GO!"), w / 2, h * 0.42f, pBig)
        }

        // ---- timer + mode (top centre)
        val modeName = when (m.mode) {
            com.amin.racing3d.net.MpProto.M_RACE -> t2("مسابقه خیابانی", "Street race")
            com.amin.racing3d.net.MpProto.M_TRIAL -> t2("تایم تریل", "Time trial")
            com.amin.racing3d.net.MpProto.M_DRIFT -> t2("دریفت", "Drift")
            com.amin.racing3d.net.MpProto.M_TAXI -> t2("تاکسی", "Taxi")
            com.amin.racing3d.net.MpProto.M_CRUISE -> t2("کروز (کاروان)", "Cruise (convoy)")
            else -> t2("گشت آزاد", "Free roam")
        }
        val left = m.timeLeftMs()
        val clock = if (left >= 0) mpClock(left) else mpClock(el.coerceAtLeast(0))
        pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 11f * d; pSmall.color = Ui.CYAN
        canvas.drawText("📶 " + modeName, w / 2, top + 12f * d, pSmall)
        pBig.textAlign = Paint.Align.CENTER; pBig.textSize = 24f * d
        pBig.color = if (left in 0..9999) Ui.withAlpha(Ui.RED, (180 + 75 * sin(now / 90.0)).toInt().coerceIn(0, 255)) else Ui.TEXT
        canvas.drawText(clock, w / 2, top + 38f * d, pBig)

        // ---- checkpoint guidance (race / time trial)
        val cpD = m.nextCpDist()
        if (cpD >= 0f && el >= 0) {
            val k = m.lprogress
            val tx = m.course.x[k]; val tz = m.course.z[k]
            val dx = tx - m.lx; val dz = tz - m.lz
            val want = kotlin.math.atan2(-dx.toDouble(), -dz.toDouble()).toFloat()
            var turn = m.lyaw - want
            while (turn > Math.PI) turn -= (2 * Math.PI).toFloat()
            while (turn < -Math.PI) turn += (2 * Math.PI).toFloat()
            val acx = w / 2; val acy = top + 64f * d
            canvas.save(); canvas.translate(acx, acy); canvas.rotate(Math.toDegrees(-turn.toDouble()).toFloat())
            val s = 15f * d
            mpArrow.rewind(); mpArrow.moveTo(0f, -s); mpArrow.lineTo(s * 0.75f, s * 0.7f); mpArrow.lineTo(0f, s * 0.3f); mpArrow.lineTo(-s * 0.75f, s * 0.7f); mpArrow.close()
            pFill.color = 0xCC000000.toInt(); canvas.drawCircle(0f, 0f, s * 1.35f, pFill)
            pFill.color = if (k == m.course.count - 1) Ui.YELLOW else Ui.CYAN; canvas.drawPath(mpArrow, pFill)
            canvas.restore()
            pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 11.5f * d; pSmall.color = Ui.TEXT
            val lbl = (if (k == m.course.count - 1) t2("خط پایان ", "Finish ") else t2("نشانهٔ ", "Checkpoint ") + Lang.digits("" + (k + 1) + "/" + m.course.count) + "  ") + cityDist(cpD)
            canvas.drawText(lbl, acx, acy + 30f * d, pSmall)
        }

        // ---- standings (left column under the pause button)
        if (now - mpStandAt > 200) { mpStandAt = now; mpStand = m.standings() }
        val pr = buttons[B_PAUSE].r
        val pw = 196f * d
        val x0 = paddingLeft + margin
        var y = pr.bottom + (if (showFps) 34f else 10f) * d
        val rowH = 19f * d
        rect.set(x0, y, x0 + pw, y + 8f * d + rowH * mpStand.size)
        pFill.color = 0x99070A14.toInt(); canvas.drawRoundRect(rect, 12f * d, 12f * d, pFill)
        y += 4f * d
        for ((i, st) in mpStand.withIndex()) {
            val cy = y + rowH * i + rowH * 0.68f
            if (st.local) { rect.set(x0 + 3f * d, y + rowH * i, x0 + pw - 3f * d, y + rowH * (i + 1)); pFill.color = Ui.withAlpha(Ui.CYAN, 0x30); canvas.drawRoundRect(rect, 7f * d, 7f * d, pFill) }
            val col = if (st.connected) CityMapPainter.MP_COLORS[st.id % 4] else 0xFF777777.toInt()
            val rankX = if (fa) x0 + pw - 12f * d else x0 + 12f * d
            pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 11.5f * d; pSmall.color = Ui.YELLOW
            canvas.drawText(Lang.digits((i + 1).toString()), rankX, cy, pSmall)
            pFill.color = col; canvas.drawCircle(if (fa) rankX - 13f * d else rankX + 13f * d, cy - 4f * d, 4f * d, pFill)
            pSmall.textAlign = if (fa) Paint.Align.RIGHT else Paint.Align.LEFT
            pSmall.color = if (st.connected) Ui.TEXT else Ui.DIM
            val nameX = if (fa) rankX - 22f * d else rankX + 22f * d
            val nm = if (st.name.length > 11) st.name.take(10) + "…" else st.name
            canvas.drawText(nm, nameX, cy, pSmall)
            // value + ping on the opposite side
            pSmall.textAlign = if (fa) Paint.Align.LEFT else Paint.Align.RIGHT
            val valX = if (fa) x0 + 26f * d else x0 + pw - 26f * d
            pSmall.color = Ui.TEXT
            canvas.drawText(if (st.connected) mpValue(m, st) else t2("قطع", "lost"), valX, cy, pSmall)
            val pingCol = when { !st.connected -> 0xFF777777.toInt(); st.local && m.session.isHost -> Ui.GREEN; st.ping < 60 -> Ui.GREEN; st.ping < 150 -> Ui.YELLOW; else -> Ui.RED }
            pFill.color = pingCol
            val bxp = if (fa) x0 + 12f * d else x0 + pw - 12f * d
            for (b in 0 until 3) {
                val bh = (3f + b * 2.5f) * d
                val bl = bxp - 5f * d + b * 3.5f * d
                val on = when { !st.connected -> false; st.local && m.session.isHost -> true; st.ping < 60 -> true; st.ping < 150 -> b < 2; else -> b < 1 }
                pFill.color = if (on) pingCol else 0x55FFFFFF
                canvas.drawRect(bl, cy - bh, bl + 2.4f * d, cy, pFill)
            }
        }

        // ---- finished / connection banners
        if (m.lfinishMs > 0) {
            val rank = mpStand.indexOfFirst { it.local } + 1
            val msg = t2("🏁 رسیدی! رتبه ", "🏁 Finished! Place ") + Lang.digits(rank.toString()) + t2(" — منتظر بقیه…", " — waiting for the others…")
            pText.textAlign = Paint.Align.CENTER; pText.textSize = 14f * d
            val tw = pText.measureText(msg)
            rect.set(w / 2 - tw / 2 - 14f * d, h * 0.2f - 18f * d, w / 2 + tw / 2 + 14f * d, h * 0.2f + 10f * d)
            pFill.color = 0xCC0B0F1C.toInt(); canvas.drawRoundRect(rect, 12f * d, 12f * d, pFill)
            pText.color = Ui.YELLOW; canvas.drawText(msg, w / 2, h * 0.2f + 1f * d, pText)
        } else if (left == 0L) {
            pText.textAlign = Paint.Align.CENTER; pText.textSize = 15f * d; pText.color = Ui.YELLOW
            canvas.drawText(t2("⏱ وقت تمام شد — نتایج…", "⏱ Time's up — results…"), w / 2, h * 0.2f, pText)
        }
        val silence = m.session.hostSilenceMs
        if (!m.session.isHost && silence > 2500) {
            val msg = t2("⚠ اتصال به میزبان قطع شده… تلاش دوباره (", "⚠ Lost the host… retrying (") + Lang.digits(((12000 - silence).coerceAtLeast(0) / 1000).toString()) + ")"
            pText.textAlign = Paint.Align.CENTER; pText.textSize = 14f * d
            val tw = pText.measureText(msg)
            rect.set(w / 2 - tw / 2 - 14f * d, h * 0.3f - 18f * d, w / 2 + tw / 2 + 14f * d, h * 0.3f + 10f * d)
            pFill.color = 0xE0400A12.toInt(); canvas.drawRoundRect(rect, 12f * d, 12f * d, pFill)
            pText.color = Ui.TEXT; canvas.drawText(msg, w / 2, h * 0.3f + 1f * d, pText)
        }
    }

    // ================================================================= v2.1 open city HUD
    private fun t2(fa: String, en: String) = if (Lang.isFa) fa else en

    private fun cityDist(m: Float): String {
        val a = abs(m)
        return if (a >= 1000f) Lang.digits(((a / 100f).toInt() / 10f).toString()) + " " + sKm else Lang.num((a / 10f).toInt() * 10) + " " + sM
    }

    /** Minimap, taxi request / job card with accept–decline, route arrow, district banner, passenger subtitles. */
    /** route arrow (top centre) towards the next junction of the planned route */
    private fun drawRouteArrow(canvas: Canvas, sim: CitySim, w: Float, top: Float, acc: Int) {
        val turn = mapPainter.routeTurn(sim)
        if (turn != null && !sim.onFoot) {
            val acx = w / 2; val acy = top + (if (scoreHidden() && world.mp == null) 34f else 92f) * d
            canvas.save(); canvas.translate(acx, acy); canvas.rotate(Math.toDegrees(-turn.toDouble()).toFloat())
            val s = 16f * d
            path.rewind()
            path.moveTo(0f, -s); path.lineTo(s * 0.8f, s * 0.2f); path.lineTo(s * 0.3f, s * 0.2f); path.lineTo(s * 0.3f, s)
            path.lineTo(-s * 0.3f, s); path.lineTo(-s * 0.3f, s * 0.2f); path.lineTo(-s * 0.8f, s * 0.2f); path.close()
            pFill.color = 0xAA000000.toInt(); canvas.drawCircle(0f, 0f, s * 1.35f, pFill)
            pFill.color = acc; canvas.drawPath(path, pFill)
            canvas.restore()
        }
    }

    private var runSeqSeen = -1
    private var runFlashAt = 0L

    /** City Run card: checkpoint n of N, where it is, distance by road, the clock; flash on each checkpoint */
    private fun drawRunCard(canvas: Canvas, sim: CitySim, cx0: Float, cy0: Float, cw: Float, tx: Float, al: Paint.Align,
                            ax: Float, alOpp: Paint.Align, w: Float, h: Float, top: Float, now: Long) {
        val fa = Lang.isFa
        val acc = Ui.CYAN
        val ch = 82f * d
        rect.set(cx0, cy0, cx0 + cw, cy0 + ch)
        pFill.color = 0xCC0B0F1C.toInt(); canvas.drawRoundRect(rect, 14f * d, 14f * d, pFill)
        pStroke.strokeWidth = 1.6f * d; pStroke.color = Ui.withAlpha(acc, 0xAA)
        canvas.drawRoundRect(rect, 14f * d, 14f * d, pStroke)
        rect.set(cx0, cy0 + 10f * d, cx0 + 4f * d, cy0 + ch - 10f * d)
        pFill.color = acc; canvas.drawRoundRect(rect, 2f * d, 2f * d, pFill)
        pText.textAlign = al; pText.textSize = 13f * d; pText.color = acc
        val n = sim.runIndex + 1
        canvas.drawText("🏁 " + t2("نشانهٔ ", "Checkpoint ") + Lang.num(n) + t2(" از ", " of ") + Lang.num(sim.runCount), tx, cy0 + 20f * d, pText)
        pSmall.textAlign = alOpp; pSmall.textSize = 11f * d; pSmall.color = Ui.DIM
        val ti = sim.runIndex.coerceAtMost(sim.runCount - 1) * 5
        canvas.drawText(City.placeName(sim.runPts[ti], sim.runPts[ti + 1], fa), ax, cy0 + 20f * d, pSmall)
        pBig.textAlign = al; pBig.textSize = 19f * d; pBig.color = Ui.TEXT
        canvas.drawText(cityDist(sim.routeDist), tx, cy0 + 44f * d, pBig)
        val left = world.hudTime
        val kk = writeClock(left, 0)
        pText.textAlign = al; pText.textSize = 15f * d
        pText.color = if (left < 15f) Ui.withAlpha(Ui.RED, (170 + 85 * sin(now / 120.0)).toInt().coerceIn(0, 255)) else Ui.YELLOW
        canvas.drawText(chars, 0, kk, tx, cy0 + 70f * d, pText)
        // progress dots
        val dotR = 3.2f * d
        for (i in 0 until sim.runCount) {
            val k = if (fa) i else sim.runCount - 1 - i
            val x = ax + (if (fa) 1f else -1f) * (dotR + k * dotR * 3f)
            pFill.color = if (i < sim.runIndex) Ui.GREEN else if (i == sim.runIndex) acc else Ui.withAlpha(Ui.TEXT, 0x44)
            canvas.drawCircle(x, cy0 + 66f * d, dotR, pFill)
        }
        drawRouteArrow(canvas, sim, w, top, acc)
        // checkpoint flash
        if (runSeqSeen < 0) runSeqSeen = sim.runSeq
        if (sim.runSeq != runSeqSeen) { runSeqSeen = sim.runSeq; runFlashAt = now }
        val age = now - runFlashAt
        if (runFlashAt != 0L && age < 1600L) {
            val a = if (age < 1100L) 1f else (1600L - age) / 500f
            pText.textAlign = Paint.Align.CENTER; pText.textSize = 24f * d
            pText.color = Ui.withAlpha(Ui.GREEN, (255 * a).toInt())
            pText.setShadowLayer(10f * d, 0f, 0f, Ui.withAlpha(Ui.GREEN, (200 * a).toInt()))
            canvas.drawText(sCheckpoint, w / 2, h * 0.24f, pText)
            pText.clearShadowLayer()
        }
        if (sim.routeDist < 60f && world.hudSpeed > 8) {
            pText.textAlign = Paint.Align.CENTER; pText.textSize = 14f * d
            pText.color = Ui.withAlpha(acc, (180 + 75 * sin(now / 140.0)).toInt().coerceIn(0, 255))
            pText.setShadowLayer(6f * d, 0f, 0f, 0xFF000000.toInt())
            canvas.drawText(t2("از وسط نشانه رد شو!", "Drive through the marker!"), w / 2, h * 0.31f, pText)
            pText.clearShadowLayer()
        }
    }

    private fun drawCity(canvas: Canvas, w: Float, h: Float, now: Long) {
        val st = world.hudState
        if (st != World.STATE_RACING) { offerShown = false; return }
        val sim = world.city
        val fa = Lang.isFa
        // district banner
        if (world.hudCityDistrictSeq != lastDistrictSeq) {
            if (lastDistrictSeq != -1) {
                val fx = if (sim.onFoot) sim.footX else sim.x; val fz = if (sim.onFoot) sim.footZ else sim.z
                showMessage("📍 " + City.placeName(fx, fz, fa), 2600)
            }
            lastDistrictSeq = world.hudCityDistrictSeq
        }
        // payout
        if (world.hudPayoutSeq != lastPaySeq) {
            if (lastPaySeq != -1) {
                val stars = (sim.lastStars + 0.5f).toInt().coerceIn(1, 5)
                var m = sTaxiPaid + " +" + Lang.num(sim.lastFare)
                if (sim.lastTip > 0) m += t2("  انعام +", "  tip +") + Lang.num(sim.lastTip)
                showMessage(m + "  " + "★".repeat(stars) + "☆".repeat(5 - stars), 3600)
            }
            lastPaySeq = world.hudPayoutSeq
        }
        // v3.3 speed camera
        if (world.hudCamSeq != lastCamSeq) {
            if (lastCamSeq != -1) {
                val kmh = world.hudCamKmh
                var m = t2("📸 دوربین سرعت: ", "📸 Speed camera: ") + Lang.num(kmh) + t2(" کیلومتر", " km/h")
                if (world.hudCamRecord) m += if (world.hudCamPrev > 0) t2("  رکورد جدید! (قبلی " + Lang.num(world.hudCamPrev) + ")", "  New record! (was " + world.hudCamPrev + ")")
                    else t2("  رکورد ثبت شد", "  Record set")
                else m += t2("  رکورد: ", "  Best: ") + Lang.num(world.hudCamPrev)
                if (world.hudCamCoins > 0) m += "  +" + Lang.num(world.hudCamCoins) + " ●"
                val hold = world.hudCamHoldMs
                showMessage(m, hold)
                camFlashUntil = now + (if (hold > 3200L) 1500L else 260L)
            }
            lastCamSeq = world.hudCamSeq
        }
        if (now < camFlashUntil) {
            pFill.color = Ui.withAlpha(0xFFFFFFFF.toInt(), ((camFlashUntil - now) * 150 / 260).toInt().coerceIn(0, 110))
            canvas.drawRect(0f, 0f, w, h, pFill)
            invalidate()
        }
        val ts = sim.taxiState
        if (ts != lastCityTaxiState) {
            if (lastCityTaxiState != -1 && ts == CitySim.TAXI_OFFER) showMessage(sTaxiNew, 2000)
            if (lastCityTaxiState == CitySim.TAXI_OFFER && ts == CitySim.TAXI_SEARCH) showMessage(t2("درخواست از دست رفت", "Request expired"), 1800)
            lastCityTaxiState = ts
        }

        // ---- minimap (heading-up)
        val top = paddingTop + margin
        val ms = (if (portrait) 104f else 118f) * d
        // landscape: the speed dial sits in the left column, so the map goes beside it (not on top of it)
        val mx = when {
            portrait || world.onFoot -> paddingLeft + margin
            gaugeX < w / 2f -> gaugeX + gaugeR + 14f * d
            else -> gaugeX - gaugeR - 14f * d - ms
        }
        val my = when {
            portrait -> top + 132f * d
            world.onFoot -> top + 56f * d + (if (showFps) 30f * d else 0f)
            else -> max(top + 56f * d + (if (showFps) 30f * d else 0f), gaugeY - gaugeR - 6f * d)
        }
        val mcx = mx + ms / 2; val mcy = my + ms / 2
        canvas.save()
        mapClip.rewind()
        mapClip.addCircle(mcx, mcy, ms / 2, android.graphics.Path.Direction.CW)
        canvas.clipPath(mapClip)
        mapPainter.draw(canvas, world, mcx, mcy, 0.42f, true, false)
        canvas.restore()
        pStroke.strokeWidth = 2f * d
        pStroke.color = Ui.withAlpha(Ui.CYAN, 0x99)
        canvas.drawCircle(mcx, mcy, ms / 2, pStroke)
        // north marker on the rim
        val hd = if (sim.onFoot) sim.footYaw else sim.yaw
        val nx = mcx - sin(hd) * (ms / 2 - 7f * d)
        val ny = mcy - kotlin.math.cos(hd) * (ms / 2 - 7f * d)
        pFill.color = 0xDD0B0F1C.toInt(); canvas.drawCircle(nx, ny, 7f * d, pFill)
        pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 9.5f * d; pSmall.color = Ui.RED
        canvas.drawText(if (fa) "ش" else "N", nx, ny + 3.5f * d, pSmall)
        // place name under the map
        pSmall.textSize = 10.5f * d; pSmall.color = Ui.withAlpha(Ui.TEXT, 0xDD)
        pSmall.setShadowLayer(4f * d, 0f, 0f, 0xFF000000.toInt())
        val fx = if (sim.onFoot) sim.footX else sim.x; val fz = if (sim.onFoot) sim.footZ else sim.z
        canvas.drawText(City.districtName(City.districtAt(fx, fz), fa), mcx, my + ms + 14f * d, pSmall)
        pSmall.clearShadowLayer()

        // ---- taxi card
        val cw = 214f * d
        // keep the card clear of the right-hand button column (door / horn) so Accept is never covered
        var cardRight = w - paddingRight - margin
        if (!portrait) for (bid in intArrayOf(B_DOOR, B_HORN, B_NITRO)) {
            val br = buttons[bid].r
            if (buttons[bid].visible && br.left > w / 2f && br.top < top + 62f * d + 130f * d) cardRight = min(cardRight, br.left - 10f * d)
        }
        val cx0 = if (portrait) paddingLeft + margin else cardRight - cw
        val cy0 = if (portrait) my + ms + 24f * d else top + 62f * d
        val tx = if (fa) cx0 + cw - 14f * d else cx0 + 14f * d
        val al = if (fa) Paint.Align.RIGHT else Paint.Align.LEFT
        val ax = if (fa) cx0 + 14f * d else cx0 + cw - 14f * d
        val alOpp = if (fa) Paint.Align.LEFT else Paint.Align.RIGHT
        offerShown = false
        if (sim.runOn && !sim.runDone) drawRunCard(canvas, sim, cx0, cy0, cw, tx, al, ax, alOpp, w, h, top, now)
        else when (ts) {
            CitySim.TAXI_SEARCH -> {
                rect.set(cx0, cy0, cx0 + cw, cy0 + 34f * d)
                pFill.color = 0xAA0B0F1C.toInt(); canvas.drawRoundRect(rect, 12f * d, 12f * d, pFill)
                pText.textAlign = al; pText.textSize = 12.5f * d
                pText.color = Ui.withAlpha(Ui.YELLOW, (150 + 90 * sin(now / 300.0)).toInt().coerceIn(0, 255))
                canvas.drawText("🚕  " + t2("در انتظار درخواست…", "Waiting for a request…"), tx, cy0 + 22f * d, pText)
            }
            CitySim.TAXI_OFFER -> {
                val ch = 118f * d
                rect.set(cx0, cy0, cx0 + cw, cy0 + ch)
                pFill.color = 0xE00B0F1C.toInt(); canvas.drawRoundRect(rect, 14f * d, 14f * d, pFill)
                pStroke.strokeWidth = 1.8f * d; pStroke.color = Ui.YELLOW
                canvas.drawRoundRect(rect, 14f * d, 14f * d, pStroke)
                val name = (if (fa) CitySim.PAX_NAMES_FA else CitySim.PAX_NAMES_EN)[sim.paxName % CitySim.PAX_NAMES_FA.size]
                val type = (if (fa) CitySim.PAX_TYPE_FA else CitySim.PAX_TYPE_EN)[sim.paxType.coerceIn(0, CitySim.PAX_TYPES - 1)]
                pText.textAlign = al; pText.textSize = 14f * d; pText.color = Ui.YELLOW
                canvas.drawText("🚕 " + name, tx, cy0 + 21f * d, pText)
                pSmall.textAlign = alOpp; pSmall.textSize = 11f * d; pSmall.color = Ui.DIM
                canvas.drawText(type, ax, cy0 + 21f * d, pSmall)
                pSmall.textAlign = al; pSmall.textSize = 11.5f * d; pSmall.color = Ui.TEXT
                val pickD = abs(sim.pick[3] - sim.x) + abs(sim.pick[4] - sim.z)
                canvas.drawText(t2("سوارشدن: ", "Pick-up: ") + cityDist(pickD) + "  •  " + City.districtName(City.districtAt(sim.pick[0], sim.pick[1]), fa), tx, cy0 + 40f * d, pSmall)
                canvas.drawText(t2("مقصد: ", "To: ") + City.placeName(sim.drop[0], sim.drop[1], fa), tx, cy0 + 56f * d, pSmall)
                pSmall.color = Ui.YELLOW
                canvas.drawText(t2("کرایه ≈ ", "Fare ≈ ") + Lang.num(sim.fareEstimate) + "  🪙", tx, cy0 + 72f * d, pSmall)
                // expiry bar
                val k = (sim.offerTimer / 18f).coerceIn(0f, 1f)
                rect.set(cx0 + 12f * d, cy0 + 79f * d, cx0 + 12f * d + (cw - 24f * d) * k, cy0 + 82f * d)
                pFill.color = Ui.YELLOW; canvas.drawRect(rect, pFill)
                // buttons
                val bw = (cw - 36f * d) / 2
                val by0 = cy0 + 88f * d; val by1 = cy0 + ch - 8f * d
                val accLeft = !fa
                val aL = if (accLeft) cx0 + 12f * d else cx0 + 24f * d + bw
                val dL = if (accLeft) cx0 + 24f * d + bw else cx0 + 12f * d
                acceptRect.set(aL, by0, aL + bw, by1); declineRect.set(dL, by0, dL + bw, by1)
                pFill.color = Ui.GREEN; canvas.drawRoundRect(acceptRect, 10f * d, 10f * d, pFill)
                pFill.color = 0xFF39404F.toInt(); canvas.drawRoundRect(declineRect, 10f * d, 10f * d, pFill)
                pText.textAlign = Paint.Align.CENTER; pText.textSize = 13f * d
                pText.color = 0xFF06210F.toInt()
                canvas.drawText("✓ " + t2("قبول", "Accept"), acceptRect.centerX(), acceptRect.centerY() + 4.5f * d, pText)
                pText.color = Ui.TEXT
                canvas.drawText("✕ " + t2("رد", "Decline"), declineRect.centerX(), declineRect.centerY() + 4.5f * d, pText)
                // grow the touch targets a little
                acceptRect.inset(-6f * d, -6f * d); declineRect.inset(-6f * d, -6f * d)
                offerShown = true
            }
            CitySim.TAXI_PICKUP, CitySim.TAXI_BOARDING, CitySim.TAXI_RIDING -> {
                val riding = ts == CitySim.TAXI_RIDING
                val ch = if (riding) 82f * d else 62f * d
                rect.set(cx0, cy0, cx0 + cw, cy0 + ch)
                pFill.color = 0xCC0B0F1C.toInt(); canvas.drawRoundRect(rect, 14f * d, 14f * d, pFill)
                val acc = if (riding) Ui.GREEN else Ui.YELLOW
                pStroke.strokeWidth = 1.6f * d; pStroke.color = Ui.withAlpha(acc, 0xAA)
                canvas.drawRoundRect(rect, 14f * d, 14f * d, pStroke)
                rect.set(cx0, cy0 + 10f * d, cx0 + 4f * d, cy0 + ch - 10f * d)
                pFill.color = acc; canvas.drawRoundRect(rect, 2f * d, 2f * d, pFill)
                val name = (if (fa) CitySim.PAX_NAMES_FA else CitySim.PAX_NAMES_EN)[sim.paxName % CitySim.PAX_NAMES_FA.size]
                pText.textAlign = al; pText.textSize = 13f * d; pText.color = acc
                val title = when (ts) {
                    CitySim.TAXI_PICKUP -> t2("سوار کردن ", "Pick up ") + name
                    CitySim.TAXI_BOARDING -> name + t2(" سوار می‌شود…", " is getting in…")
                    else -> "→ " + City.placeName(sim.drop[0], sim.drop[1], fa)
                }
                canvas.drawText(title, tx, cy0 + 20f * d, pText)
                pBig.textAlign = al; pBig.textSize = 19f * d; pBig.color = Ui.TEXT
                canvas.drawText(cityDist(sim.routeDist), tx, cy0 + 44f * d, pBig)
                if (riding) {
                    val left = sim.stateTimer
                    pText.textAlign = al; pText.textSize = 14f * d
                    if (left > 0f) {
                        val kk = writeClock(left, 0)
                        pText.color = if (left < 10f) Ui.withAlpha(Ui.RED, (170 + 85 * sin(now / 120.0)).toInt().coerceIn(0, 255)) else Ui.TEXT
                        canvas.drawText(chars, 0, kk, tx, cy0 + 68f * d, pText)
                    } else { pText.color = Ui.RED; canvas.drawText(sTaxiLate, tx, cy0 + 68f * d, pText) }
                    pText.textAlign = alOpp; pText.color = Ui.YELLOW
                    val stars = sim.rating.coerceIn(1f, 5f)
                    canvas.drawText("★ " + Lang.digits(((stars * 10).toInt() / 10f).toString()), ax, cy0 + 68f * d, pText)
                    pText.textAlign = alOpp; pText.color = Ui.YELLOW
                    canvas.drawText("≈" + Lang.num(sim.fareEstimate), ax, cy0 + 44f * d, pText)
                }
                drawRouteArrow(canvas, sim, w, top, acc)
                if (sim.routeDist < 45f && world.hudSpeed > 8) {
                    pText.textAlign = Paint.Align.CENTER; pText.textSize = 15f * d
                    pText.color = Ui.withAlpha(acc, (180 + 75 * sin(now / 140.0)).toInt().coerceIn(0, 255))
                    pText.setShadowLayer(6f * d, 0f, 0f, 0xFF000000.toInt())
                    canvas.drawText(sTaxiStop, w / 2, h * 0.3f, pText)
                    pText.clearShadowLayer()
                }
            }
            else -> {}
        }

        // ---- passenger subtitles (speaker + line), 5 s
        if (world.hudSubtitleSeq != lastSubSeq) { lastSubSeq = world.hudSubtitleSeq; subStart = if (world.hudSubtitle.isNotEmpty()) now else 0L }
        if (subStart > 0L && now - subStart < 5000L) {
            val a = min(1f, (5000L - (now - subStart)) / 400f)
            val line = world.hudSubtitle
            val who = world.hudSubtitleSpeaker
            pText.textAlign = Paint.Align.CENTER; pText.textSize = 14f * d
            val tw = min(w * 0.7f, pText.measureText(line))
            val y = h * 0.74f
            rect.set(w / 2 - tw / 2 - 18f * d, y - 40f * d, w / 2 + tw / 2 + 18f * d, y + 10f * d)
            pFill.color = Ui.withAlpha(0xFF000000.toInt(), (165 * a).toInt())
            canvas.drawRoundRect(rect, 12f * d, 12f * d, pFill)
            pSmall.textAlign = Paint.Align.CENTER; pSmall.textSize = 11f * d
            pSmall.color = Ui.withAlpha(Ui.YELLOW, (255 * a).toInt())
            canvas.drawText(who, w / 2, y - 22f * d, pSmall)
            pText.color = Ui.withAlpha(Ui.TEXT, (255 * a).toInt())
            canvas.drawText(line, 0, line.length, w / 2, y, pText)
            pText.color = Ui.TEXT
        }
    }

    /** Taxi job card: state, distance + kerb side, and for a ride the timer and the fare. */
    private fun drawTaxi(canvas: Canvas, w: Float, now: Long) {
        val seq = world.hudTaxiSeq
        if (seq != lastTaxiSeq) {
            if (lastTaxiSeq != -1) when (world.hudTaxiEvent) {
                World.TAXI_EV_NEW -> showMessage(sTaxiNew, 2200)
                World.TAXI_EV_ABOARD -> showMessage(sTaxiAboard + " " + sDest[world.hudTaxiDest.coerceIn(0, sDest.size - 1)], 2600)
                World.TAXI_EV_PAID -> {
                    val st = world.taxiStars.coerceIn(1, 5)
                    showMessage(sTaxiPaid + " +" + Lang.num(world.taxiLastPay) + "  " + "★".repeat(st) + "☆".repeat(5 - st), 3400)
                }
                World.TAXI_EV_MISSED -> showMessage(sTaxiMissed, 2000)
                World.TAXI_EV_REROUTE -> showMessage(sTaxiReroute, 2400)
                World.TAXI_EV_CANCEL -> showMessage(sTaxiCancel, 2000)
            }
            lastTaxiSeq = seq
        }
        val ts = world.hudTaxiState
        if (ts != World.TAXI_WAITING && ts != World.TAXI_BOARDING && ts != World.TAXI_RIDING) return
        val st = world.hudState
        if (st != World.STATE_RACING && st != World.STATE_CRASHED) return
        val top = paddingTop + margin
        val cw = 196f * d
        val ch = if (ts == World.TAXI_RIDING) 78f * d else 60f * d
        val x0: Float
        val y0: Float
        if (portrait) { x0 = paddingLeft + margin; y0 = top + 134f * d }
        else { x0 = w - paddingRight - margin - cw; y0 = top + 62f * d }
        rect.set(x0, y0, x0 + cw, y0 + ch)
        pCard.shader = null
        pCard.color = 0xCC0B0F1C.toInt()
        canvas.drawRoundRect(rect, 14f * d, 14f * d, pCard)
        val acc = if (ts == World.TAXI_RIDING) Ui.GREEN else Ui.YELLOW
        pStroke.strokeWidth = 1.6f * d
        pStroke.color = Ui.withAlpha(acc, 0xAA)
        canvas.drawRoundRect(rect, 14f * d, 14f * d, pStroke)
        // accent stripe
        rect.set(x0, y0 + 10f * d, x0 + 4f * d, y0 + ch - 10f * d)
        pFill.color = acc
        canvas.drawRoundRect(rect, 2f * d, 2f * d, pFill)
        val fa = Lang.isFa
        val tx = if (fa) x0 + cw - 14f * d else x0 + 14f * d
        val al = if (fa) Paint.Align.RIGHT else Paint.Align.LEFT
        val ax = if (fa) x0 + 14f * d else x0 + cw - 14f * d
        val alOpp = if (fa) Paint.Align.LEFT else Paint.Align.RIGHT
        // line 1: title / state
        pText.textAlign = al
        pText.textSize = 13f * d
        pText.color = acc
        val title = when (ts) {
            World.TAXI_WAITING -> sTaxiWaiting
            World.TAXI_BOARDING -> sTaxiBoarding
            else -> sDest[world.hudTaxiDest.coerceIn(0, sDest.size - 1)]
        }
        canvas.drawText(title, tx, y0 + 20f * d, pText)
        pSmall.textAlign = alOpp
        pSmall.textSize = 11f * d
        pSmall.color = Ui.DIM
        canvas.drawText(sTaxi, ax, y0 + 20f * d, pSmall)
        // line 2: distance + kerb side
        val dist = world.hudTaxiDist
        val ad = abs(dist).toInt()
        var k: Int
        if (ad >= 1000) {
            val tenths = ad / 100
            k = Lang.writeInt(tenths / 10, chars, 0, false)
            chars[k++] = if (fa) '\u066B' else '.'
            k += Lang.writeInt(tenths % 10, chars, k, false)
        } else k = Lang.writeInt((ad / 10) * 10, chars, 0, false)
        pBig.textAlign = al
        pBig.textSize = 20f * d
        pBig.color = Ui.TEXT
        canvas.drawText(chars, 0, k, tx, y0 + 44f * d, pBig)
        pBig.textAlign = Paint.Align.CENTER
        val nw = pBig.measureText(chars, 0, k)
        pSmall.textAlign = al
        pSmall.color = Ui.DIM
        pSmall.textSize = 11f * d
        val unit = if (ad >= 1000) sKm else sM
        canvas.drawText(unit, if (fa) tx - nw - 5f * d else tx + nw + 5f * d, y0 + 44f * d, pSmall)
        val side = if (ts == World.TAXI_RIDING) world.taxiDropSide else world.taxiPickSide
        pText.textAlign = alOpp
        pText.textSize = 12f * d
        pText.color = acc
        canvas.drawText(if (side > 0) sKerbR else sKerbL, ax, y0 + 43f * d, pText)
        if (ts == World.TAXI_RIDING) {
            // line 3: timer + fare
            val left = world.hudTaxiTime
            pText.textAlign = al
            pText.textSize = 14f * d
            if (left > 0f) {
                val kk = writeClock(left, 0)
                pText.color = if (left < 10f) Ui.withAlpha(Ui.RED, (170 + 85 * sin(now / 120.0)).toInt().coerceIn(0, 255)) else Ui.TEXT
                canvas.drawText(chars, 0, kk, tx, y0 + 66f * d, pText)
            } else {
                pText.color = Ui.RED
                canvas.drawText(sTaxiLate, tx, y0 + 66f * d, pText)
            }
            pText.textAlign = alOpp
            pText.color = Ui.YELLOW
            val fk = Lang.writeInt(world.hudTaxiFare, chars, 0, true)
            canvas.drawText(chars, 0, fk, ax, y0 + 66f * d, pText)
        }
        // stop hint when close
        if (abs(dist) < 70f && world.hudSpeed > 15) {
            pText.textAlign = Paint.Align.CENTER
            pText.textSize = 15f * d
            pText.color = Ui.withAlpha(acc, (180 + 75 * sin(now / 140.0)).toInt().coerceIn(0, 255))
            pText.setShadowLayer(6f * d, 0f, 0f, 0xFF000000.toInt())
            canvas.drawText(sTaxiStop, w / 2, height * 0.3f, pText)
            pText.clearShadowLayer()
        }
        pText.color = Ui.TEXT
    }

    private fun drawLabel(canvas: Canvas, label: String, r: RectF, accent: Int, pressed: Boolean, maxSp: Float = 16f) {
        pText.textAlign = Paint.Align.CENTER
        pText.textSize = min(maxSp * d, r.width() * 0.22f)
        pText.color = if (pressed) Ui.TEXT else Ui.withAlpha(accent, 0xEE)
        canvas.drawText(label, r.centerX(), r.centerY() + pText.textSize * 0.35f, pText)
        pText.color = Ui.TEXT
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) postInvalidateOnAnimation()
    }

    companion object {
        const val B_LEFT = 0
        const val B_RIGHT = 1
        const val B_GAS = 2
        const val B_BRAKE = 3
        const val B_NITRO = 4
        const val B_HORN = 5
        const val B_PAUSE = 6
        const val B_DOOR = 7
        const val B_PHONE = 8
        const val B_HAND = 9
        const val B_WHEEL = 10
        const val G_STEER = 0
        const val G_GAS = 1
        const val G_BRAKE = 2
        const val NUM_GROUPS = 3
        /** wheel rotation for full lock, degrees */
        const val WHEEL_MAX = 120f
        val DESTS = intArrayOf(R.string.dest_0, R.string.dest_1, R.string.dest_2, R.string.dest_3, R.string.dest_4, R.string.dest_5,
            R.string.dest_6, R.string.dest_7, R.string.dest_8, R.string.dest_9, R.string.dest_10, R.string.dest_11)
    }
}
