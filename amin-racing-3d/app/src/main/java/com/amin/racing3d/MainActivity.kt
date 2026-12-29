package com.amin.racing3d

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.amin.racing3d.audio.AudioEngine
import com.amin.racing3d.core.Lang
import com.amin.racing3d.core.Progression
import com.amin.racing3d.core.SaveManager
import com.amin.racing3d.core.ScoreEntry
import com.amin.racing3d.game.GameData
import com.amin.racing3d.game.GameListener
import com.amin.racing3d.game.RaceConfig
import com.amin.racing3d.game.StoryData
import com.amin.racing3d.game.World
import com.amin.racing3d.input.InputState
import com.amin.racing3d.input.TiltController
import com.amin.racing3d.render.GameRenderer
import com.amin.racing3d.render.RendererCallbacks
import com.amin.racing3d.ui.GameHost
import com.amin.racing3d.ui.GameOverScreen
import com.amin.racing3d.ui.HudView
import com.amin.racing3d.ui.MainMenuScreen
import com.amin.racing3d.ui.PauseScreen
import com.amin.racing3d.ui.RunResult
import kotlin.math.max
import kotlin.math.min
import com.amin.racing3d.ui.Screen
import com.amin.racing3d.ui.SettingsScreen
import com.amin.racing3d.ui.Ui
import com.amin.racing3d.ui.UpdateUi

/**
 * Single activity hosting the OpenGL ES 3.0 view, the Canvas HUD and the view-based menus.
 */
class MainActivity : Activity(), GameHost, GameListener, RendererCallbacks, HudView.Listener {

    override lateinit var save: SaveManager
    override val progression: Progression by lazy { Progression(save) }
    override val messages: com.amin.racing3d.core.Messages by lazy { com.amin.racing3d.core.Messages(save) }
    override val gameWorld: World get() = world
    override val activity: Activity get() = this
    override val tiltAvailable: Boolean get() = tilt.available
    override val tiltSensor: String get() = tilt.sensorName
    override val ultraSupported: Boolean get() = renderer.ultraSupported

    private val input = InputState()
    private lateinit var world: World
    private lateinit var audio: AudioEngine
    private lateinit var renderer: GameRenderer
    private lateinit var glView: GLSurfaceView
    private lateinit var hud: HudView
    private lateinit var tilt: TiltController
    private lateinit var root: FrameLayout
    private lateinit var dimView: View
    private lateinit var screenLayer: FrameLayout
    private lateinit var toastView: TextView
    private var loadingView: View? = null
    private var confirmView: View? = null

    private val handler = Handler(Looper.getMainLooper())

    // ---------------------------------------------------------------- debug drift test driver
    private var botDir = 1
    private var botFlipT = 0L
    private val driftBot = object : Runnable {
        override fun run() {
            val now = android.os.SystemClock.uptimeMillis()
            if (world.state == World.STATE_RACING) {
                val x = world.px
                // flip towards the road centre once the slide has carried the car far enough sideways
                if ((botDir > 0 && x > 3.2f) || (botDir < 0 && x < -3.2f)) { botDir = -botDir; botFlipT = now }
                input.left = botDir < 0
                input.right = botDir > 0
                input.handbrake = now - botFlipT < 380L
                input.gas = true
            }
            handler.postDelayed(this, 33L)
        }
    }
    private fun startDriftBot() { handler.removeCallbacks(driftBot); botFlipT = android.os.SystemClock.uptimeMillis(); handler.postDelayed(driftBot, 4500L) }
    private fun stopDriftBot() { handler.removeCallbacks(driftBot) }
    private val eglChooser = com.amin.racing3d.render.EglChooser()
    private var renderSizeKey = 0L
    private val stack = ArrayList<Screen>()
    private var glReady = false
    private var inRace = false
    private var racePaused = false
    private var useTilt = false
    private var reopenSettings = false
    private var activityResumed = false

    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager?)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?
        }
    }

    // ================================================================= lifecycle
    override fun attachBaseContext(newBase: Context) {
        save = SaveManager(newBase)
        super.attachBaseContext(Lang.wrap(newBase, save.language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_AminRacing)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.also {
                it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        reopenSettings = savedInstanceState?.getBoolean(KEY_SETTINGS, false) ?: false
        Ui.init(this)

        audio = AudioEngine()
        tilt = TiltController(this, input)
        if (!tilt.available && save.controlMode == SaveManager.CONTROL_TILT) save.controlMode = SaveManager.CONTROL_TOUCH
        world = World(input)
        world.audio = audio
        world.listener = this
        renderer = GameRenderer(this, world, this)
        // the loading scene shows the player's own car in its paint
        renderer.showroomCar = selectedOwnedCar()
        renderer.showroomColor = save.paintColor(renderer.showroomCar)
        renderer.showroomCustom = save.customs(renderer.showroomCar)
        renderer.qualityLevel = save.graphics

        Ui.onClickSound = { audio.trigger(AudioEngine.SFX_CLICK) }
        Ui.onHaptic = { v -> v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }

        buildLayout()
        applySettings()
        tilt.displayRotation = currentRotation()
        startUpdateCheck(manual = false)

        val car = selectedOwnedCar()
        val color = save.paintColor(car)
        glView.queueEvent {
            world.configureCar(car, color, 0, 0, 0, 0)
            world.startAttract()
        }
        audio.start()
        root.setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }
        hideSystemUi()
    }

    private fun buildLayout() {
        root = FrameLayout(this)
        root.layoutDirection = Lang.layoutDirection
        root.setBackgroundColor(Ui.BG)

        glView = GLSurfaceView(this)
        glView.setEGLContextClientVersion(3)
        glView.setEGLConfigChooser(eglChooser)
        glView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateRenderSize() }
        glView.preserveEGLContextOnPause = true
        glView.setRenderer(renderer)
        glView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        root.addView(glView, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))

        hud = HudView(this, world, input)
        hud.listener = this
        hud.visibility = View.GONE
        root.addView(hud, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))

        dimView = View(this)
        dimView.setBackgroundColor(0xFF04060D.toInt())
        dimView.alpha = 0.45f
        root.addView(dimView, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))

        screenLayer = FrameLayout(this)
        root.addView(screenLayer, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))

        toastView = Ui.text(this, "", 14f, Ui.TEXT, Ui.bold)
        toastView.gravity = Gravity.CENTER
        toastView.setPadding(Ui.dp(18f), Ui.dp(10f), Ui.dp(18f), Ui.dp(10f))
        toastView.alpha = 0f
        toastView.visibility = View.GONE
        val tlp = FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        tlp.bottomMargin = Ui.dp(48f)
        tlp.leftMargin = Ui.dp(24f); tlp.rightMargin = Ui.dp(24f)
        root.addView(toastView, tlp)

        loadingView = buildLoading()
        root.addView(loadingView, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        setContentView(root)
    }

    // ================================================================= loading screen
    private var loadShown = 0f
    private var loadTip = 0
    private var loadTipTime = 0L
    private val tipIds = intArrayOf(R.string.tip_1, R.string.tip_2, R.string.tip_3, R.string.tip_4,
        R.string.tip_5, R.string.tip_6, R.string.tip_7, R.string.tip_8)

    /**
     * Loading overlay drawn over the live 3D loading scene (the renderer shows the selected car
     * as soon as it is built). The bar follows [GameRenderer.loadProgress], the fraction of
     * initialisation steps actually completed — it never runs ahead of the real progress.
     */
    private fun buildLoading(): View {
        val f = FrameLayout(this)
        f.isClickable = true
        f.setBackgroundColor(0x00000000)
        val shade = View(this)
        shade.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x99050812.toInt(), 0x00050812, 0x00050812, 0xDD050812.toInt()))
        f.addView(shade, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))

        val logo = Ui.vbox(this, Gravity.CENTER)
        val t1 = Ui.glowTitle(this, "AMIN RACING", 40f, Ui.CYAN)
        t1.letterSpacing = 0.1f
        logo.addView(t1, Ui.lp(Ui.WRAP))
        val t2 = Ui.glowTitle(this, "3D", 28f, Ui.PINK)
        t2.letterSpacing = 0.5f
        logo.addView(t2, Ui.lp(Ui.WRAP, topDp = -8f))
        val llp = FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        llp.topMargin = Ui.dp(22f)
        f.addView(logo, llp)
        logo.alpha = 0f; logo.scaleX = 1.15f; logo.scaleY = 1.15f
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(900).start()

        val bottom = Ui.vbox(this, Gravity.CENTER)
        bottom.setPadding(Ui.dp(40f), 0, Ui.dp(40f), Ui.dp(18f))
        val tip = Ui.text(this, getString(tipIds[0]), 13f, Ui.TEXT)
        tip.gravity = Gravity.CENTER
        tip.tag = "tip"
        bottom.addView(tip, Ui.lp(Ui.MATCH))
        val row = Ui.hbox(this)
        val label = Ui.text(this, getString(R.string.loading_title), 12f, Ui.DIM, Ui.bold)
        label.tag = "msg"
        row.addView(label, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val pct = Ui.text(this, Lang.num(0) + "٪", 14f, Ui.CYAN, Ui.bold)
        pct.tag = "pct"
        row.addView(pct)
        bottom.addView(row, Ui.lp(Ui.MATCH, topDp = 12f))
        val bar = LoadingBar(this)
        bar.tag = "bar"
        bottom.addView(bar, LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(8f)).also { it.topMargin = Ui.dp(6f) })
        // GitHub update check status (filled in by startUpdateCheck)
        val upd = Ui.text(this, "", 11.5f, Ui.DIM, Ui.bold)
        upd.gravity = Gravity.CENTER
        upd.tag = "upd"
        bottom.addView(upd, Ui.lp(Ui.MATCH, topDp = 6f))
        f.addView(bottom, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP, Gravity.BOTTOM))
        loadTipTime = SystemClock.uptimeMillis()
        handler.post(loadTicker)
        return f
    }

    private val loadTicker = object : Runnable {
        override fun run() {
            val lv = loadingView ?: return
            val target = if (glReady) 1f else renderer.loadProgress
            // ease towards the real value, never past it
            loadShown = min(target, loadShown + max(0.004f, (target - loadShown) * 0.22f))
            lv.findViewWithTag<LoadingBar>("bar")?.setProgress(loadShown)
            lv.findViewWithTag<TextView>("pct")?.text = Lang.num((loadShown * 100f).toInt()) + (if (Lang.isFa) "٪" else "%")
            val now = SystemClock.uptimeMillis()
            if (now - loadTipTime > 3200) {
                loadTipTime = now
                loadTip = (loadTip + 1) % tipIds.size
                val tip = lv.findViewWithTag<TextView>("tip")
                tip?.animate()?.alpha(0f)?.setDuration(220)?.withEndAction {
                    tip.text = getString(tipIds[loadTip])
                    tip.animate().alpha(1f).setDuration(260).start()
                }?.start()
            }
            handler.postDelayed(this, 33)
        }
    }

    /** Rounded neon progress bar with a moving highlight. */
    private class LoadingBar(ctx: Context) : View(ctx) {
        private var p = 0f
        private val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
        private val fg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val glow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt() }
        private val rect = android.graphics.RectF()
        fun setProgress(v: Float) { p = v; invalidate() }
        override fun onDraw(c: android.graphics.Canvas) {
            val r = height / 2f
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            c.drawRoundRect(rect, r, r, bgPaint)
            val w = width * p
            if (w < 1f) return
            val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            if (rtl) rect.set(width - w, 0f, width.toFloat(), height.toFloat()) else rect.set(0f, 0f, w, height.toFloat())
            fg.shader = android.graphics.LinearGradient(rect.left, 0f, rect.right, 0f, Ui.CYAN, Ui.PINK, android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, r, r, fg)
            val t = (SystemClock.uptimeMillis() % 1400L) / 1400f
            val hx = rect.left + (rect.width()) * t
            c.drawCircle(hx, height / 2f, r * 0.9f, glow)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (glReady) handleDemoIntent(intent)
    }

    private fun isDebuggable(): Boolean = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /**
     * Debug builds only: lets automated tests (CI emulator) open a screen or start a race directly, e.g.
     * `adb shell am start -n com.amin.racing3d.debug/com.amin.racing3d.MainActivity --es demo race --ei mode 1`.
     */
    private fun handleDemoIntent(i: Intent?) {
        if (i == null || !isDebuggable()) return
        val demo = i.getStringExtra(EXTRA_DEMO) ?: return
        val lang = i.getStringExtra(EXTRA_LANG)
        if (lang != null && lang != save.language) {
            save.language = lang
            recreate()
            return
        }
        i.removeExtra(EXTRA_DEMO)
        // v2.3 multiplayer test steps that act on the running session (must not quit the match first)
        when (demo) {
            "mpstart" -> { com.amin.racing3d.ui.MpHub.session?.startMatch(); return }
            "mpend" -> { com.amin.racing3d.ui.MpHub.session?.endMatchNow(); return }
            "mppause" -> { pauseRace(); return }
            "fightkick" -> { glView.queueEvent { world.debugKick() }; return }
            "mpresume" -> { resumeRace(); return }
        }
        if (i.hasExtra("gfx")) {
            save.graphics = i.getIntExtra("gfx", save.graphics)
            save.autoQuality = false
        }
        if (i.hasExtra("control")) save.controlMode = i.getIntExtra("control", save.controlMode)
        if (i.hasExtra("car")) {
            val c = i.getIntExtra("car", 0).coerceIn(0, GameData.cars.size - 1)
            save.setCarOwned(c)
            save.selectedCar = c
        }
        if (i.hasExtra("mode")) save.selectedMode = i.getIntExtra("mode", save.selectedMode).coerceIn(0, GameData.NUM_MODES - 1)
        if (i.hasExtra("weather")) save.selectedWeather = i.getIntExtra("weather", 0).coerceIn(0, GameData.weatherNames.size - 1)
        if (i.hasExtra("env")) {
            val e = i.getIntExtra("env", 0).coerceIn(0, GameData.envs.size - 1)
            save.unlockEnv(e)
            save.selectedEnv = e
        }
        if (i.hasExtra("tod")) save.selectedTod = i.getIntExtra("tod", 0).coerceIn(0, 3)
        if (i.hasExtra("autogas")) save.autoGas = i.getBooleanExtra("autogas", true)
        if (i.hasExtra("fps")) save.showFps = i.getBooleanExtra("fps", false)
        // debug: scripted test driver for the automated emulator run — presses the real steering /
        // handbrake inputs, so the drift physics and scoring run exactly as for a player
        if (i.getBooleanExtra("driftbot", false)) startDriftBot() else stopDriftBot()
        if (i.hasExtra("coins")) save.coins = i.getIntExtra("coins", save.coins)
        // debug: "custom" = comma list of Garage 2.0 options for the selected car (granted + equipped)
        i.getStringExtra("custom")?.split(',')?.forEachIndexed { cat, v ->
            val opt = v.trim().toIntOrNull() ?: return@forEachIndexed
            if (cat < GameData.NUM_CUS && opt in GameData.customOptions[cat].indices) {
                save.setOwnsCustom(save.selectedCar, cat, opt); save.setCustom(save.selectedCar, cat, opt)
            }
        }
        dismissConfirm()
        dismissUpdateDialog()
        com.amin.racing3d.core.update.UpdateService.dialogShown = true   // automated demo runs: never cover screenshots with the update dialog
        if (inRace) quitToMenu()
        applySettings()
        when (demo) {
            "race" -> startRace()
            "garage" -> {
                if (i.hasExtra("sort")) save.shopSort = i.getIntExtra("sort", 0)
                replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.GarageScreen(this, i.getIntExtra("view", -1)))
            }
            // v2.1: control settings and the HUD layout editor
            "controls" -> { replaceAll(MainMenuScreen(this)); push(SettingsScreen(this)); push(com.amin.racing3d.ui.ControlsScreen(this)) }
            "hudlayout" -> { replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.ControlsScreen(this)); push(com.amin.racing3d.ui.HudLayoutScreen(this)) }
            "modes" -> { replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.ModeSelectScreen(this)) }
            "settings" -> { replaceAll(MainMenuScreen(this)); push(SettingsScreen(this)) }
            "scores" -> { replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.ScoresScreen(this)) }
            "upgrades" -> { replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.GarageScreen(this)); push(com.amin.racing3d.ui.UpgradeScreen(this, save.selectedCar)) }
            "pause" -> { startRace(); handler.postDelayed({ pauseRace() }, 5000) }
            "story" -> { replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.StoryScreen(this)) }
            "progress" -> { replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.ProgressScreen(this, i.getIntExtra("tab", 0))) }
            "customize" -> {
                replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.GarageScreen(this))
                push(com.amin.racing3d.ui.CustomizeScreen(this, save.selectedCar))
            }
            "dialogue" -> {
                replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.StoryScreen(this))
                push(com.amin.racing3d.ui.DialogueScreen(this, intent.getIntExtra("mission", 0).coerceIn(0, StoryData.missions.size - 1)))
            }
            "mission" -> startMission(intent.getIntExtra("mission", 0).coerceIn(0, StoryData.missions.size - 1))
            // v2.0: taxi job (stage 1 = passenger waiting ahead, 2 = ride in progress), walking, phone, photo mode
            "taxi" -> {
                val stage = i.getIntExtra("stage", 1)
                startRace()
                whenRacing(i.getIntExtra("after", 1000).toLong()) { glView.queueEvent { world.debugTaxi(stage) } }
            }
            "fight" -> {
                startRace()
                whenRacing(900) { glView.queueEvent { world.debugExitCar() } }
                whenRacing(1500) { glView.queueEvent { world.debugFight() } }
            }
            "onfoot" -> {
                startRace()
                whenRacing(i.getIntExtra("after", 1000).toLong()) { glView.queueEvent { world.debugExitCar() } }
            }
            "phone" -> {
                val app = i.getIntExtra("app", 0)
                val stage = i.getIntExtra("stage", 0)
                startRace()
                if (stage > 0) whenRacing(800) { glView.queueEvent { world.debugTaxi(stage) } }
                whenRacing(i.getIntExtra("after", 3500).toLong()) { openPhone(app) }
            }
            "speedcam" -> {
                startRace()
                val after = i.getIntExtra("after", 3000).toLong()
                for (k in 0 until 4) whenRacing(after + k * 15000L) { glView.queueEvent { world.debugSpeedCam() } }
            }
            "photo" -> {
                startRace()
                whenRacing(i.getIntExtra("after", 800).toLong()) { glView.queueEvent { world.debugExitCar() } }
                whenRacing(i.getIntExtra("after", 800) + 2500L) {
                    openPhone(com.amin.racing3d.ui.PhoneScreen.APP_CAMERA)
                    replaceTop(com.amin.racing3d.ui.PhotoModeScreen(this, 2.55f, 0.18f, 6.5f))
                }
            }
            // v2.3 local multiplayer: screens, and a room with a scripted loopback second player
            "gift" -> { replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.GiftCodeScreen(this)) }
            "account" -> { replaceAll(MainMenuScreen(this)); push(com.amin.racing3d.ui.AccountScreen(this)) }
            "mp" -> { leaveMultiplayer() }
            "mpbrowse" -> { leaveMultiplayer(); push(com.amin.racing3d.ui.MpBrowserScreen(this)) }
            "mponline" -> { leaveMultiplayer(); push(com.amin.racing3d.ui.MpOnlineBrowserScreen(this)) }
            "mpcode" -> { leaveMultiplayer(); push(com.amin.racing3d.ui.MpCodePromptScreen(this)) }
            "mponlinehost" -> { leaveMultiplayer(); push(com.amin.racing3d.ui.MpCreateScreen(this, false, online = true)) }
            "mphost" -> debugMpHost(i)
            else -> replaceAll(MainMenuScreen(this))
        }
    }

    private var mpBot: com.amin.racing3d.net.MpDebugBot? = null

    /** debug: opens a room with the given settings; "bot" adds a scripted player over 127.0.0.1 */
    private fun debugMpHost(i: Intent) {
        mpBot?.stop(); mpBot = null
        com.amin.racing3d.ui.MpHub.leave()
        val st = com.amin.racing3d.net.RoomSettings(
            name = i.getStringExtra("room") ?: "CI room", maxPlayers = 4,
            mode = i.getIntExtra("mpmode", 0).coerceIn(0, com.amin.racing3d.net.MpProto.NUM_MODES - 1),
            timeLimit = i.getIntExtra("mptime", 0), checkpoints = i.getIntExtra("mpcps", 6), startPoint = i.getIntExtra("mpstartpt", 0),
            collisions = true, traffic = i.getIntExtra("mptraffic", 1), tod = i.getIntExtra("mptod", 0))
        val car = selectedOwnedCar()
        try {
            val sess = com.amin.racing3d.net.MpSession.host(BuildConfig.VERSION_CODE, com.amin.racing3d.ui.MpHub.playerName(save), car, save.paintColor(car),
                GameData.cars.size, st, i.getStringExtra("pass") ?: "")
            com.amin.racing3d.ui.MpHub.attach(this, sess)
            replaceAll(MainMenuScreen(this))
            push(com.amin.racing3d.ui.MultiplayerScreen(this))
            push(com.amin.racing3d.ui.MpLobbyScreen(this))
            if (i.getBooleanExtra("bot", false)) mpBot = com.amin.racing3d.net.MpDebugBot(BuildConfig.VERSION_CODE, sess, GameData.cars.size)
        } catch (e: Exception) {
            toast("MP host failed: " + e.message, Ui.RED)
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        glView.onResume()
        glView.queueEvent { renderer.resetTiming() }
        audio.resume()
        tilt.displayRotation = currentRotation()
        updateTiltListening()
        hideSystemUi()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        if (::root.isInitialized) updateUi.onResume()
        if (::root.isInitialized && !inRace) handler.postDelayed({ if (activityResumed && !inRace) cloudTick() }, 1500)
    }

    override fun onPause() {
        activityResumed = false
        if (inRace && !racePaused) pauseRace()
        glView.onPause()
        audio.pause()
        tilt.stop()
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing) com.amin.racing3d.ui.MpHub.leave()
        handler.removeCallbacksAndMessages(null)
        world.listener = null
        audio.release()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SETTINGS, stack.lastOrNull() is SettingsScreen)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        tilt.displayRotation = currentRotation()
        root.layoutDirection = Lang.layoutDirection
        // rebuild the visible page for the new orientation
        handler.post {
            val top = stack.lastOrNull()
            if (top != null) display(top, false)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (confirmView != null) { dismissConfirm(); return }
        if (loadingView != null) return
        if (updateUi.onBack()) return
        if (inRace && !racePaused) {
            if (world.hudState == World.STATE_COUNTDOWN || world.hudState == World.STATE_RACING) pauseRace()
            return
        }
        val top = stack.lastOrNull()
        if (top != null) top.onBack() else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // ================================================================= system UI
    private fun hideSystemUi() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        }
    }

    private fun applyInsets(insets: WindowInsets) {
        var l = 0; var t = 0; var r = 0; var b = 0
        if (Build.VERSION.SDK_INT >= 28) {
            insets.displayCutout?.let {
                l = it.safeInsetLeft; t = it.safeInsetTop; r = it.safeInsetRight; b = it.safeInsetBottom
            }
        }
        hud.setPadding(l, t, r, b)
        screenLayer.setPadding(l, t, r, b)
    }

    @Suppress("DEPRECATION")
    private fun currentRotation(): Int =
        if (Build.VERSION.SDK_INT >= 30) display?.rotation ?: 0 else windowManager.defaultDisplay.rotation

    // ================================================================= periodic UI-thread tick
    private val ticker = object : Runnable {
        override fun run() {
            val st = world.hudState
            val active = st == World.STATE_COUNTDOWN || st == World.STATE_RACING || st == World.STATE_CRASHED
            audio.engineAudible = inRace && !racePaused && active
            audio.racing = inRace
            if (racePaused || !inRace) {
                audio.engineOn = false
                audio.nitroOn = false
                audio.hornOn = false
            }
            tickCount++
            if (tickCount % 10 == 0) updateRenderSize()   // follows automatic quality drops
            hud.devInfo = if (save.showFps) devInfoText() else null
            handler.postDelayed(this, 100)
        }
    }
    private var tickCount = 0

    /**
     * Render resolution. The 3D view is rendered into a smaller buffer and stretched by the display
     * hardware scaler (free on every phone); the HUD and menus stay at native resolution. "Auto" caps
     * the buffer's short side per preset: Low 540 px, Medium 720 px, High 1080 px, Ultra native.
     */
    private fun renderScaleFactor(vw: Int, vh: Int): Float {
        val q = renderer.qualityLevel.coerceIn(0, 3)
        val manual = RENDER_SCALES.getOrElse(save.renderScale) { 0f }
        if (manual > 0f) return manual
        val short = min(vw, vh).toFloat()
        val cap = AUTO_SHORT_SIDE[q]
        var f = if (cap <= 0f) 1f else min(1f, cap / short)
        if (q == 0) f = min(f, 0.7f)
        return f.coerceIn(0.4f, 1f)
    }

    private fun updateRenderSize() {
        if (!::glView.isInitialized) return
        val vw = glView.width; val vh = glView.height
        if (vw <= 0 || vh <= 0) return
        val f = renderScaleFactor(vw, vh)
        val bw = if (f >= 0.999f) vw else ((vw * f).toInt() and 1.inv()).coerceAtLeast(2)
        val bh = if (f >= 0.999f) vh else ((vh * f).toInt() and 1.inv()).coerceAtLeast(2)
        val key = (bw.toLong() shl 32) or bh.toLong()
        if (key == renderSizeKey) return
        renderSizeKey = key
        if (bw == vw && bh == vh) glView.holder.setSizeFromLayout() else glView.holder.setFixedSize(bw, bh)
    }

    private fun devInfoText(): String {
        val sz = renderSizeKey
        val res = if (sz == 0L) "${glView.width}×${glView.height}" else "${sz ushr 32}×${sz and 0xFFFFFFFFL}"
        val q = arrayOf("Low", "Med", "High", "Ultra")[renderer.qualityLevel.coerceIn(0, 3)]
        return "$res · $q · D${eglChooser.depthBits} · ${renderer.lastFrameMs}ms · ${renderer.drawCalls} dc"
    }

    // ================================================================= navigation
    private fun display(screen: Screen, animate: Boolean) {
        val old = if (screenLayer.childCount > 0) screenLayer.getChildAt(0) else null
        val v = screen.build()
        v.isClickable = true
        v.layoutDirection = Lang.layoutDirection
        screenLayer.removeAllViews()
        screenLayer.addView(v, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        if (animate) {
            v.alpha = 0f
            v.animate().alpha(1f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        }
        dimView.animate().alpha(screen.dim).setDuration(300).start()
        old?.animate()?.cancel()
    }

    override fun push(screen: Screen) {
        stack.lastOrNull()?.onHidden()
        stack.add(screen)
        display(screen, true)
    }

    override fun replaceAll(screen: Screen) {
        for (s in stack) s.onHidden()
        stack.clear()
        stack.add(screen)
        display(screen, true)
    }

    override fun replaceTop(screen: Screen) {
        if (stack.isNotEmpty()) stack.removeAt(stack.size - 1).onHidden()
        stack.add(screen)
        display(screen, true)
    }

    // ================================================================= v2.0 phone
    private fun openPhone(app: Int = com.amin.racing3d.ui.PhoneScreen.APP_HOME) {
        if (!inRace || racePaused) return
        // the phone pauses the simulation – not possible while other players keep driving
        if (mpMatch != null) { toast(getString(R.string.mp_no_phone), Ui.YELLOW); return }
        if (world.hudState != World.STATE_RACING && world.hudState != World.STATE_CRASHED) return
        racePaused = true
        input.reset()
        glView.queueEvent { world.paused = true }
        updateTiltListening()
        push(com.amin.racing3d.ui.PhoneScreen(this, app))
    }

    /** debug demos: runs [action] [delayMs] after the race has left loading/countdown */
    private fun whenRacing(delayMs: Long, action: () -> Unit) {
        val start = SystemClock.uptimeMillis()
        val poll = object : Runnable {
            override fun run() {
                if (!inRace) return
                if (world.hudState == World.STATE_RACING) handler.postDelayed({ if (inRace) action() }, delayMs)
                else if (SystemClock.uptimeMillis() - start < 90_000) handler.postDelayed(this, 250)
            }
        }
        handler.postDelayed(poll, 400)
    }

    override fun setTaxiShift(on: Boolean) {
        glView.queueEvent {
            if (world.mode == GameData.MODE_ENDLESS) world.taxiInEndless = on
            if (world.isCity) world.citySetTaxi(on) else world.setTaxiShift(on)
        }
    }

    override fun setRadio(station: Int) {
        audio.station = station.coerceIn(0, AudioEngine.NUM_STATIONS - 1)
    }

    override fun photoMode(on: Boolean) {
        renderer.photoMode = on
        hud.visibility = if (on || !inRace) View.GONE else View.VISIBLE
    }

    override fun photoOrbit(yaw: Float, pitch: Float, dist: Float) {
        renderer.photoYaw = yaw; renderer.photoPitch = pitch; renderer.photoDist = dist
    }

    private fun photoDir(): java.io.File = java.io.File(filesDir, "photos").also { it.mkdirs() }

    override fun photos(): List<java.io.File> =
        (photoDir().listFiles { f -> f.name.endsWith(".jpg") } ?: emptyArray()).sortedByDescending { it.lastModified() }

    override fun takePhoto(done: (java.io.File?) -> Unit) {
        val w = glView.width; val h = glView.height
        if (w <= 0 || h <= 0) { done(null); return }
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            android.view.PixelCopy.request(glView, bmp, { result ->
                if (result != android.view.PixelCopy.SUCCESS) { done(null); return@request }
                Thread {
                    var out: java.io.File? = null
                    try {
                        val name = "amin_racing_" + System.currentTimeMillis() + ".jpg"
                        val f = java.io.File(photoDir(), name)
                        java.io.FileOutputStream(f).use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
                        out = f
                        // keep the newest 24 in the app; also export to the gallery (Android 10+ needs no permission)
                        photos().drop(24).forEach { it.delete() }
                        if (Build.VERSION.SDK_INT >= 29) {
                            val cv = android.content.ContentValues()
                            cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                            cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Amin Racing")
                            val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                            if (uri != null) contentResolver.openOutputStream(uri)?.use { os -> f.inputStream().use { it.copyTo(os) } }
                        }
                    } catch (_: Throwable) {}
                    val res = out
                    handler.post { done(res) }
                }.start()
            }, handler)
        } catch (_: Throwable) { done(null) }
    }

    override fun back() {
        if (stack.isNotEmpty()) stack.removeAt(stack.size - 1).onHidden()
        val top = stack.lastOrNull()
        if (top != null) display(top, true)
        else if (inRace && racePaused) resumeRace()
        else replaceAll(MainMenuScreen(this))
    }

    private fun clearScreens() {
        for (s in stack) s.onHidden()
        stack.clear()
        screenLayer.removeAllViews()
    }

    // ================================================================= race control
    private fun selectedOwnedCar(): Int {
        val c = save.selectedCar
        return if (save.isCarOwned(c)) c else 0
    }

    /** story mission being played (-1 = quick play); restart replays the same mission */
    private var currentMission = -1

    override fun startMission(index: Int) {
        val m = StoryData.missions.getOrNull(index) ?: return
        currentMission = index
        launchRace(m.config)
        val goal = com.amin.racing3d.ui.StoryScreen.objectiveText(this, m)
        handler.postDelayed({ if (inRace && currentMission == index) toast(goal, Ui.YELLOW) }, 3400)
    }

    override fun startRace() {
        currentMission = -1
        val mode = save.selectedMode.coerceIn(0, GameData.NUM_MODES - 1)
        val env = if (save.selectedEnv in GameData.envs.indices && save.isEnvUnlocked(save.selectedEnv)) save.selectedEnv else GameData.ENV_CITY
        launchRace(GameData.defaultConfig(mode, env, save.selectedTod, save.selectedWeather))
    }

    private fun launchRace(cfg: RaceConfig, mp: com.amin.racing3d.net.MpMatch? = null, carOverride: Int = -1) {
        val mode = cfg.mode
        val car = if (carOverride >= 0 && save.isCarOwned(carOverride)) carOverride else selectedOwnedCar()
        mpMatch = mp
        world.mpHold = false
        val color = save.paintColor(car)
        val lv = save.upgradeLevels(car)
        val cus = save.customs(car)
        renderer.playerCustom = cus
        inRace = true
        racePaused = false
        clearScreens()
        dimView.animate().alpha(0f).setDuration(250).start()
        input.reset()
        hud.bestScore = save.highScore(mode)
        hud.resetEffects()
        hud.visibility = View.VISIBLE
        applySettings()
        glView.queueEvent {
            world.paused = false
            world.configureCar(car, color, lv)
            world.flameStyle = cus[GameData.CUS_FLAME]
            world.taxiInEndless = save.prefInt("taxi_endless", 1) == 1
            world.taxiCareerRides = save.prefInt("stat_taxi_rides")
            world.camBest = IntArray(8) { save.prefInt("cam_best_$it") }
            world.mp = mp
            world.startRace(cfg)
            renderer.resetTiming()
        }
    }

    // ================================================================= v2.3 local multiplayer
    /** running multiplayer match (null in single player) */
    private var mpMatch: com.amin.racing3d.net.MpMatch? = null
    override val inMultiplayerMatch: Boolean get() = mpMatch != null && inRace

    override fun startMultiplayerMatch(m: com.amin.racing3d.net.MpMatch) {
        if (!glReady) return
        currentMission = -1
        val s = m.cfg.settings
        val mode = if (s.mode == com.amin.racing3d.net.MpProto.M_TAXI) GameData.MODE_TAXI else GameData.MODE_FREE
        val tod = when (s.tod) { 1 -> GameData.TOD_SUNSET; 2 -> GameData.TOD_NIGHT; else -> GameData.TOD_DAY }
        dismissConfirm()
        launchRace(RaceConfig(mode, GameData.ENV_CITY, tod, GameData.W_CLEAR), m, m.session.localCar)
    }

    override fun finishMultiplayerMatch(r: com.amin.racing3d.net.MpResults) {
        val m = mpMatch
        val played = m != null && m.cfg.matchId == r.matchId
        val elapsed = m?.elapsedMs() ?: 0L
        if (played) leaveMpRace()
        // coins for this player's own save only (nothing is written for the other players)
        var coins = 0
        val me = r.entries.firstOrNull { it.id == (com.amin.racing3d.ui.MpHub.session?.localId ?: -1) }
        if (played && me != null && r.entries.size >= 2 && elapsed >= 45_000) {
            coins = when (me.rank) { 1 -> 400; 2 -> 250; 3 -> 150; else -> 100 }
            if (me.rank == 1 && r.entries.size >= 3) coins += 100
            save.addCoins(coins)
        }
        replaceAll(MainMenuScreen(this))
        val sess = com.amin.racing3d.ui.MpHub.session
        if (sess != null && !sess.closed) push(com.amin.racing3d.ui.MpLobbyScreen(this))
        push(com.amin.racing3d.ui.MpResultsScreen(this, r, coins))
    }

    override fun multiplayerClosed(reason: Int) {
        if (mpMatch != null && inRace) leaveMpRace()
        mpMatch = null
        replaceAll(MainMenuScreen(this))
        push(com.amin.racing3d.ui.MultiplayerScreen(this))
        push(com.amin.racing3d.ui.MpMessageScreen(this, reason))
    }

    /** leaves the 3D match without ending the session (results / host closed / player left) */
    private fun leaveMpRace() {
        mpMatch = null
        inRace = false
        racePaused = false
        world.mpHold = false
        input.reset()
        hud.visibility = View.GONE
        updateTiltListening()
        val car = selectedOwnedCar()
        val color = save.paintColor(car)
        glView.queueEvent {
            world.mp = null
            world.paused = false
            world.configureCar(car, color, 0, 0, 0, 0)
            world.startAttract()
        }
    }

    override fun leaveMultiplayer() {
        mpBot?.stop(); mpBot = null
        com.amin.racing3d.ui.MpHub.leave()
        if (mpMatch != null && inRace) leaveMpRace()
        mpMatch = null
        replaceAll(MainMenuScreen(this))
        push(com.amin.racing3d.ui.MultiplayerScreen(this))
    }

    private fun pauseRace() {
        if (!inRace || racePaused) return
        racePaused = true
        input.reset()
        if (mpMatch != null) {
            // multiplayer: the others keep driving, so the simulation never stops (the car just brakes)
            world.mpHold = true
            updateTiltListening()
            push(com.amin.racing3d.ui.MpPauseScreen(this))
            return
        }
        glView.queueEvent { world.paused = true }
        updateTiltListening()
        push(PauseScreen(this))
    }

    override fun resumeRace() {
        if (!inRace) return
        racePaused = false
        input.reset()
        world.mpHold = false
        clearScreens()
        dimView.animate().alpha(0f).setDuration(200).start()
        applySettings()
        glView.queueEvent {
            renderer.resetTiming()
            world.paused = false
        }
    }

    override fun restartRace() = if (currentMission >= 0) startMission(currentMission) else startRace()

    override fun quitToMenu() {
        if (mpMatch != null) { leaveMultiplayer(); return }
        inRace = false
        racePaused = false
        input.reset()
        hud.visibility = View.GONE
        updateTiltListening()
        val car = selectedOwnedCar()
        val color = save.paintColor(car)
        glView.queueEvent {
            world.paused = false
            world.configureCar(car, color, 0, 0, 0, 0)
            world.startAttract()
        }
        replaceAll(MainMenuScreen(this))
        cloudTick(force = true)
    }

    override fun endFreeRoam() {
        if (!inRace) return
        glView.queueEvent { world.endFreeRoam() }
    }

    override fun swapCar(car: Int) {
        if (!inRace || !save.isCarOwned(car) || mpMatch != null) return
        save.selectedCar = car
        val color = save.paintColor(car)
        val lv = save.upgradeLevels(car)
        val cus = save.customs(car)
        renderer.playerCustom = cus
        glView.queueEvent { world.swapCar(car, color, lv); world.flameStyle = cus[GameData.CUS_FLAME] }
        resumeRace()
    }

    private fun finishRun(mode: Int, score: Int, distance: Float, topSpeed: Int, near: Int, combo: Int,
                          earned: Int, timeUp: Boolean, car: Int, env: Int, extra: RunResult? = null) {
        if (!inRace) return
        inRace = false
        racePaused = false
        input.reset()
        hud.visibility = View.GONE
        updateTiltListening()
        save.addCoins(earned)
        val levelBefore = save.level()
        save.recordRun(score, distance, near, topSpeed)
        // street races / time trials only count on the leaderboard when they were finished
        val counts = extra == null || (GameData.isOpenWorld(mode) && mode != GameData.MODE_CITY_RUN) ||
            !((mode == GameData.MODE_STREET || mode == GameData.MODE_TIME_TRIAL || mode == GameData.MODE_CITY_RUN) && !extra.success)
        val record = counts && score > 0 && save.submitScore(mode, ScoreEntry(score, car, env, distance.toInt(), System.currentTimeMillis()))
        if (extra != null && currentMission < 0) save.submitMedal(mode, extra.medal)
        // story: pass/fail, one-time reward and car unlock
        var mPassed = false
        var mReward = 0
        var mCar = -1
        val mission = if (currentMission >= 0) StoryData.missions.getOrNull(currentMission) else null
        if (mission != null && extra != null) {
            mPassed = StoryData.passed(mission, extra.success, extra.medal, extra.position)
            if (mPassed && save.completeStoryMission(currentMission)) {
                mReward = mission.reward
                save.addCoins(mReward)
                if (mission.unlockCar >= 0 && !save.isCarOwned(mission.unlockCar)) {
                    save.setCarOwned(mission.unlockCar)
                    mCar = mission.unlockCar
                }
            }
        }
        if (mPassed) save.xp += 150
        val rewards = progression.onRun(Progression.RunInfo(mode, score, distance, topSpeed, near, combo,
            extra?.success ?: false, extra?.medal ?: 0, extra?.position ?: 0, extra?.escapes ?: 0, extra?.takedowns ?: 0,
            mPassed, car, world.drift.runBest, world.drift.runLongest, world.drift.runMaxMult, world.drift.runLegendary, world.drift.runTotal), levelBefore)
        val d = world.drift
        val result = if (extra == null) RunResult(mode, score, distance, topSpeed, near, combo, earned, timeUp, record, save.highScore(mode), rewards = rewards,
            driftBest = d.runBest, driftLongest = d.runLongest, driftMaxMult = d.runMaxMult, driftBanked = d.runBanked, driftLegendary = d.runLegendary)
        else RunResult(mode, score, distance, topSpeed, near, combo, earned, timeUp, record, save.highScore(mode),
            extra.reason, extra.success, extra.medal, extra.position, extra.racers, extra.raceTime, extra.escapes, extra.takedowns,
            currentMission, mPassed, mReward, mCar, rewards,
            d.runBest, d.runLongest, d.runMaxMult, d.runBanked, d.runLegendary)
        replaceAll(GameOverScreen(this, result))
        if (record) audio.trigger(AudioEngine.SFX_CHECKPOINT)
    }

    // ================================================================= showroom
    override fun showroom(car: Int, color: Int, custom: IntArray?) {
        renderer.showroomCar = car
        renderer.showroomColor = color
        renderer.showroomCustom = custom ?: IntArray(GameData.NUM_CUS)
        glView.queueEvent {
            if (world.state != World.STATE_SHOWROOM) world.startShowroom()
        }
    }

    override fun rotateShowroom(deltaRadians: Float, dragging: Boolean) {
        renderer.showroomDragging = dragging
        renderer.showroomYaw = renderer.showroomYaw + deltaRadians
    }

    override fun showroomCamera(zoom: Float, elevation: Float) {
        renderer.showroomZoom = zoom.coerceIn(0.42f, 1.45f)
        renderer.showroomElev = elevation.coerceIn(0.02f, 1.15f)
    }

    override fun leaveShowroom() {
        renderer.showroomDragging = false
        renderer.showroomZoom = 1f
        renderer.showroomElev = 0.18f
        val car = selectedOwnedCar()
        val color = save.paintColor(car)
        glView.queueEvent {
            world.configureCar(car, color, 0, 0, 0, 0)
            world.startAttract()
        }
    }

    // ================================================================= settings
    override fun applySettings() {
        renderer.qualityLevel = save.graphics
        renderSizeKey = 0L
        handler.post { updateRenderSize() }
        renderer.autoQuality = save.autoQuality
        renderer.cameraShakeEnabled = save.cameraShake
        audio.sfxEnabled = save.sfxOn
        audio.musicEnabled = save.musicOn
        audio.station = save.prefInt("radio_station").coerceIn(0, AudioEngine.NUM_STATIONS - 1)
        audio.muted = save.muted
        hud.showFps = save.showFps
        tilt.sensitivity = save.sensitivity
        tilt.offset = save.tiltOffset
        tilt.deadZone = save.deadZone
        tilt.curve = save.steerCurve
        useTilt = tilt.available && save.controlMode == SaveManager.CONTROL_TILT
        input.useTilt = useTilt
        input.useWheel = save.controlMode == SaveManager.CONTROL_WHEEL
        input.autoGas = save.autoGas
        input.steerSens = save.steerSens
        input.gasSens = save.gasSens
        input.brakeSens = save.brakeSens
        input.deadZone = save.deadZone
        input.smoothing = save.steerSmoothing
        input.curve = save.steerCurve
        applyHudLayout(hud)
        if (hud.touchSteering == useTilt) hud.touchSteering = !useTilt
        updateTiltListening()
    }

    /** steering mode, button size/opacity/side and custom group positions from the save */
    override fun applyHudLayout(h: HudView) {
        h.steerMode = if (useTilt) SaveManager.CONTROL_TILT else if (save.controlMode == SaveManager.CONTROL_WHEEL) SaveManager.CONTROL_WHEEL else SaveManager.CONTROL_TOUCH
        h.hudAlpha = save.hudAlpha
        h.hudScale = save.hudScale
        h.mirror = save.hudMirror
        h.setOffsets { save.hudOffset(it) }
    }

    private fun updateTiltListening() {
        if (activityResumed && inRace && !racePaused && useTilt) tilt.start() else tilt.stop()
    }

    override fun changeLanguage(lang: String) {
        save.language = lang
        reopenSettings = true
        recreate()
    }

    override fun calibrateTilt() {
        if (!tilt.available) {
            toast(getString(R.string.no_tilt_sensor), Ui.YELLOW)
            return
        }
        tilt.start()
        handler.postDelayed({
            save.tiltOffset = tilt.calibrate()
            toast(getString(R.string.calibrated), Ui.GREEN)
            updateTiltListening()
        }, 400)
    }

    // ================================================================= feedback
    override fun sfx(id: Int) = audio.trigger(id)

    override fun toast(msg: String, color: Int) {
        toastView.text = msg
        toastView.setTextColor(color)
        toastView.background = Ui.bg(0xEE070A14.toInt(), Ui.withAlpha(color, 0xAA), 16f, 1.4f)
        toastView.visibility = View.VISIBLE
        toastView.animate().cancel()
        toastView.translationY = Ui.dp(20f).toFloat()
        toastView.animate().alpha(1f).translationY(0f).setDuration(200).start()
        handler.removeCallbacks(hideToast)
        handler.postDelayed(hideToast, 2200)
    }

    private val hideToast = Runnable {
        toastView.animate().alpha(0f).setDuration(300).withEndAction { toastView.visibility = View.GONE }.start()
    }

    override fun confirm(msg: String, onYes: () -> Unit) {
        dismissConfirm()
        val overlay = FrameLayout(this)
        overlay.setBackgroundColor(0xB0000000.toInt())
        overlay.isClickable = true
        overlay.layoutDirection = Lang.layoutDirection
        val p = Ui.panel(this, true, Ui.withAlpha(Ui.PINK, 0x99))
        p.gravity = Gravity.CENTER_HORIZONTAL
        val t = Ui.text(this, msg, 16f, Ui.TEXT, Ui.bold)
        t.gravity = Gravity.CENTER
        p.addView(t, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        val row = Ui.hbox(this)
        val lp1 = LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginEnd = Ui.dp(6f) }
        val lp2 = LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(6f) }
        row.addView(Ui.button(this, getString(R.string.yes), Ui.GREEN, true, 16f) {
            dismissConfirm()
            onYes()
        }, lp1)
        row.addView(Ui.button(this, getString(R.string.no), Ui.RED, false, 16f) { dismissConfirm() }, lp2)
        p.addView(row, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).also { it.topMargin = Ui.dp(16f) })
        overlay.addView(p, FrameLayout.LayoutParams(minOf(Ui.dp(360f), resources.displayMetrics.widthPixels - Ui.dp(40f)), Ui.WRAP, Gravity.CENTER))
        overlay.setOnClickListener { dismissConfirm() }
        p.isClickable = true
        root.addView(overlay, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(160).start()
        p.scaleX = 0.88f; p.scaleY = 0.88f
        p.animate().scaleX(1f).scaleY(1f).setDuration(220).start()
        confirmView = overlay
    }

    /** one-button information dialog (server announcement, "please update") */
    private fun showInfo(title: String, msg: String) {
        dismissConfirm()
        val overlay = FrameLayout(this)
        overlay.setBackgroundColor(0xB0000000.toInt())
        overlay.isClickable = true
        overlay.layoutDirection = Lang.layoutDirection
        val p = Ui.panel(this, true, Ui.withAlpha(Ui.CYAN, 0x99))
        p.gravity = Gravity.CENTER_HORIZONTAL
        val t = Ui.text(this, title, 17f, Ui.CYAN, Ui.black)
        t.gravity = Gravity.CENTER
        p.addView(t, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        val m = Ui.text(this, msg, 14f, Ui.TEXT)
        m.gravity = Gravity.CENTER
        m.setLineSpacing(0f, 1.15f)
        val sc = android.widget.ScrollView(this)
        sc.addView(m)
        p.addView(sc, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).also { it.topMargin = Ui.dp(10f) })
        p.addView(Ui.button(this, if (Lang.isFa) "باشه" else "OK", Ui.GREEN, true, 16f) { dismissConfirm() },
            LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).also { it.topMargin = Ui.dp(14f) })
        overlay.addView(p, FrameLayout.LayoutParams(minOf(Ui.dp(440f), resources.displayMetrics.widthPixels - Ui.dp(40f)),
            minOf(Ui.WRAP, resources.displayMetrics.heightPixels - Ui.dp(40f)), Gravity.CENTER))
        p.isClickable = true
        root.addView(overlay, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(160).start()
        confirmView = overlay
    }

    // ------------------------------------------------------------------ accounts / cloud save
    private val account by lazy { com.amin.racing3d.core.account.AccountClient(save).also { it.appCtx = applicationContext } }
    private var lastCloud = 0L
    private var maintenanceShown = false
    private var updateAsked = false
    private var banToastShown = false

    /** server config (announcement / maintenance / minimum version) and, when logged in, cloud save + inbox */
    private fun cloudTick(force: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && lastCloud != 0L && now - lastCloud < 180_000L) return
        lastCloud = now
        account.config { r ->
            val d = r.data
            if (!r.ok || d == null || isFinishing) return@config
            val isFa = Lang.isFa
            val mv = d.optInt("minVersion", 0)
            val maint = d.optJSONObject("maintenance")
            val ann = d.optJSONObject("announcement")
            if (mv > BuildConfig.VERSION_CODE && !updateAsked) {
                updateAsked = true
                showInfo(if (isFa) "⬆ نسخهٔ جدید" else "⬆ New version",
                    if (isFa) "نسخهٔ جدید بازی منتشر شده است. برای کد هدیه و ذخیرهٔ ابری، بازی را به‌روزرسانی کن (تنظیمات ← به‌روزرسانی یا مایکت)."
                    else "A new version is out. Update the game to keep gift codes and cloud save working (Settings → Update, or your store).")
            } else if (maint != null && maint.optBoolean("on") && !maintenanceShown) {
                maintenanceShown = true
                toast("🛠 " + if (isFa) maint.optString("fa") else maint.optString("en"), Ui.YELLOW)
            } else if (ann != null && !inRace) {
                val id = ann.optLong("id", 0L)
                val text = (if (isFa) ann.optString("fa") else ann.optString("en")).ifBlank { ann.optString("fa").ifBlank { ann.optString("en") } }
                if (text.isNotBlank() && !account.announcementSeen(id)) {
                    account.markAnnouncementSeen(id)
                    showInfo(if (isFa) "📢 اطلاعیه" else "📢 Announcement", text)
                }
            }
        }
        if (!account.loggedIn) return
        account.sync { r ->
            if (isFinishing) return@sync
            val applied = r.data?.optJSONArray("applied")
            if (applied != null && applied.length() > 0) {
                val sb = StringBuilder()
                for (i in 0 until applied.length()) {
                    val o = applied.optJSONObject(i) ?: continue
                    sb.append(o.optString("i")).append(' ').append(if (Lang.isFa) o.optString("fa") else o.optString("en")).append('\n')
                }
                toast(sb.toString().trim(), Ui.YELLOW)
                sfx(AudioEngine.SFX_COIN)
            }
            if (r.error == "BANNED" && !banToastShown) { banToastShown = true; toast("⛔ " + r.message(Lang.isFa), Ui.RED) }
            if (r.error == "SAVE_CONFLICT") toast(if (Lang.isFa) "☁ ذخیرهٔ ابری با گوشی دیگری فرق دارد؛ «حساب کاربری» را باز کن" else "☁ Cloud save differs from another phone; open Account", Ui.YELLOW)
            applyCloudReload()
        }
    }

    /** the save was replaced (cloud download / admin reset): rebuild the menu and the showroom car */
    private fun applyCloudReload() {
        if (!account.reloaded || inRace) return
        account.reloaded = false
        val car = selectedOwnedCar()
        val color = save.paintColor(car)
        glView.queueEvent { world.configureCar(car, color, 0, 0, 0, 0); world.startAttract() }
        replaceAll(MainMenuScreen(this))
        toast(if (Lang.isFa) "☁ پیشرفت بازی از حساب به‌روز شد" else "☁ Progress updated from your account", Ui.GREEN)
    }

    private fun dismissConfirm() {
        val v = confirmView ?: return
        confirmView = null
        root.removeView(v)
    }

    private fun vibrate(ms: Long, amplitude: Int) {
        if (!save.vibration) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        try {
            v.vibrate(VibrationEffect.createOneShot(ms, if (v.hasAmplitudeControl()) amplitude else VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }

    override fun exitGame() {
        finishAffinity()
    }

    // ================================================================= HudView.Listener
    override fun onPausePressed() = pauseRace()
    override fun onPhonePressed() = openPhone()
    override fun onHudFrame(state: Int) {}
    override fun onButtonHaptic() {
        if (save.vibration) hud.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    // ================================================================= GameListener (GL thread)
    override fun onNearMiss(points: Int, combo: Int, oncoming: Boolean) {
        handler.post { vibrate(18, 70) }
    }

    override fun onSpeedCamRecord(cam: Int, kmh: Int) {
        handler.post { if (kmh > save.prefInt("cam_best_$cam")) save.putPrefInt("cam_best_$cam", kmh) }
    }

    override fun onTaxiFare(coins: Int, stars: Int) {
        handler.post {
            save.putPrefInt("stat_taxi_rides", save.prefInt("stat_taxi_rides") + 1)
            save.putPrefLong("stat_taxi_coins", save.prefLong("stat_taxi_coins") + coins)
            save.putPrefInt("stat_taxi_stars", save.prefInt("stat_taxi_stars") + stars)
            val i = (System.nanoTime() % com.amin.racing3d.core.Messages.PASSENGERS_FA.size).toInt().let { if (it < 0) -it else it }
            val q = (System.nanoTime() / 7 % 2).toInt().let { if (it < 0) -it else it }
            val st = stars.coerceIn(1, 5)
            val starsTxt = "★".repeat(st) + "☆".repeat(5 - st)
            messages.add("🚕", com.amin.racing3d.core.Messages.PASSENGERS_FA[i], com.amin.racing3d.core.Messages.PASSENGERS_EN[i],
                starsTxt + "  " + com.amin.racing3d.core.Messages.REVIEWS_FA[st - 1][q] + "  (+" + Lang.num(coins) + ")",
                starsTxt + "  " + com.amin.racing3d.core.Messages.REVIEWS_EN[st - 1][q] + "  (+" + Lang.num(coins) + ")")
            vibrate(40, 120)
        }
    }

    override fun onHardBrake(strength: Float) {
        handler.post { vibrate((14 + 22 * strength).toLong(), (60 + 120 * strength).toInt()) }
    }

    override fun onCrash() {
        handler.post { vibrate(260, 255) }
    }

    override fun onCheckpoint(bonusSeconds: Int) {
        hud.checkpointBonus = bonusSeconds
        handler.post { vibrate(40, 120) }
    }

    override fun onGameOver() {
        val mode = world.mode
        val score = world.score.toInt()
        val distance = world.distance
        val top = world.topSpeedKmh.toInt()
        val near = world.nearMisses
        val combo = world.bestCombo
        val earned = world.coinsEarned()
        val timeUp = world.crashedReason == World.REASON_TIME
        val car = world.carId
        val env = world.env
        var racers = 0
        for (r in world.rivals) if (r.active && !r.cop) racers++
        val extra = RunResult(mode, score, distance, top, near, combo, earned, timeUp, false, 0,
            world.crashedReason, world.success, world.medal, world.position, racers + 1, world.raceTime, world.escapes, world.takedowns)
        handler.post { finishRun(mode, score, distance, top, near, combo, earned, timeUp, car, env, extra) }
    }

    // ================================================================= RendererCallbacks (GL thread)
    override fun onGlReady() {
        handler.post {
            if (glReady) return@post
            glReady = true
            val lv = loadingView
            if (lv != null) {
                // 100 %: engine start-up, then a smooth cross-fade into the main menu
                audio.trigger(AudioEngine.SFX_ENGINE_START)
                lv.findViewWithTag<TextView>("msg")?.text = getString(R.string.load_done)
                lv.animate().alpha(0f).setStartDelay(700).setDuration(600).withEndAction {
                    root.removeView(lv)
                }.start()
                loadingView = null
                handler.postDelayed({ showMenuAfterLoad() }, 750)
            } else showMenuAfterLoad()
        }
    }

    // ================================================================= updates (HTTPS manifest, see UpdateUi)
    private var menuReady = false
    private val updateUi: UpdateUi by lazy {
        UpdateUi(this, root, save,
            toast = { m, c -> toast(m, c) },
            canShowDialog = { menuReady && !inRace },
            setLoadingStatus = { m, c -> setUpdateStatus(m, c) },
            sfx = { audio.trigger(AudioEngine.SFX_CHECKPOINT) })
    }

    private fun startUpdateCheck(manual: Boolean) = updateUi.startCheck(manual)

    private fun setUpdateStatus(msg: String, color: Int) {
        val t = loadingView?.findViewWithTag<TextView>("upd") ?: return
        t.text = msg
        t.setTextColor(color)
    }

    override fun checkUpdatesNow() = startUpdateCheck(manual = true)
    override val installedVersionLabel: String get() = updateUi.installedLabel
    override fun openStorePage() = updateUi.openStore(false)

    private fun maybeShowUpdateDialog() = updateUi.onMenuReady()

    private fun dismissUpdateDialog() = updateUi.dismiss()

    private fun showMenuAfterLoad() {
        menuReady = true
        replaceAll(MainMenuScreen(this))
        if (reopenSettings) {
            reopenSettings = false
            push(SettingsScreen(this))
        }
        handleDemoIntent(intent)
        maybeShowUpdateDialog()
    }

    override fun onFps(fps: Int) {
        hud.fps = fps
    }

    override fun onAutoQualityDrop(newLevel: Int) {
        handler.post {
            save.graphics = newLevel
            hud.showMessage(getString(R.string.hud_gfx_lowered))
        }
    }

    override fun onGlError(message: String) {
        handler.post {
            val lv = loadingView ?: return@post
            lv.findViewWithTag<View>("tip")?.visibility = View.GONE
            val msg = lv.findViewWithTag<TextView>("msg") ?: return@post
            msg.animate().cancel()
            msg.alpha = 1f
            msg.setTextColor(Ui.RED)
            msg.text = "OpenGL ES 3.0 error:\n$message"
        }
    }

    companion object {
        private const val KEY_SETTINGS = "reopen_settings"
        private const val EXTRA_DEMO = "demo"
        /** settings index -> render scale (0 = automatic per preset) */
        val RENDER_SCALES = floatArrayOf(0f, 1f, 0.85f, 0.7f, 0.55f)
        private val AUTO_SHORT_SIDE = floatArrayOf(540f, 720f, 1080f, 0f)
        private const val EXTRA_LANG = "lang"
    }
}
