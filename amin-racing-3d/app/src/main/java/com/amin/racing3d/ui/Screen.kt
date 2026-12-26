package com.amin.racing3d.ui

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.amin.racing3d.R
import com.amin.racing3d.core.SaveManager

/** Final statistics of a finished run. */
class RunResult(
    val mode: Int,
    val score: Int,
    val distance: Float,
    val topSpeed: Int,
    val nearMisses: Int,
    val bestCombo: Int,
    val coins: Int,
    val timeUp: Boolean,
    val newRecord: Boolean,
    val best: Int,
    /** World.REASON_* */
    val reason: Int = 0,
    val success: Boolean = false,
    val medal: Int = 0,
    val position: Int = 0,
    val racers: Int = 0,
    val raceTime: Float = 0f,
    val escapes: Int = 0,
    val takedowns: Int = 0,
    /** story mission index (-1 quick play) */
    val missionId: Int = -1,
    val missionPassed: Boolean = false,
    /** coins paid for the mission (first completion only) */
    val missionReward: Int = 0,
    /** car unlocked by this mission (-1 none) */
    val unlockedCar: Int = -1,
    /** daily challenges, achievements and level-ups earned by this run */
    val rewards: List<com.amin.racing3d.core.Progression.Reward> = emptyList(),
    /** drift stats of this run (v2.1) */
    val driftBest: Int = 0,
    val driftLongest: Float = 0f,
    val driftMaxMult: Float = 1f,
    val driftBanked: Int = 0,
    val driftLegendary: Int = 0
)

/** Everything a screen needs from the activity. */
interface GameHost {
    val activity: Activity
    val save: SaveManager
    val progression: com.amin.racing3d.core.Progression
    val tiltAvailable: Boolean
    /** sensor used for tilt steering: "gyro", "gravity", "accelerometer" or "none" */
    val tiltSensor: String
    val ultraSupported: Boolean
    fun push(screen: Screen)
    fun replaceAll(screen: Screen)
    fun back()
    fun startRace()
    fun resumeRace()
    fun restartRace()
    fun quitToMenu()
    /** Free roam: end the drive and collect the rewards. */
    fun endFreeRoam()
    /** Starts story mission [index] (StoryData.missions). */
    fun startMission(index: Int)
    /** Manually checks GitHub for a newer release (settings). */
    fun checkUpdatesNow()
    /** "1.0.0 (build N)" of the installed APK */
    val installedVersionLabel: String
    /** opens the store page of this build (Myket build only; no-op for the direct build) */
    fun openStorePage()
    /** Free roam: switch to another owned car without leaving the road. */
    fun swapCar(car: Int)
    /** Shows [car] in the 3D showroom; [custom] = Garage 2.0 options to preview (null = stock). */
    fun showroom(car: Int, color: Int, custom: IntArray? = null)
    /** Garage inspection camera: zoom (0.42..1.45, smaller = closer) and elevation (radians). */
    fun showroomCamera(zoom: Float, elevation: Float)
    fun rotateShowroom(deltaRadians: Float, dragging: Boolean)
    fun leaveShowroom()
    fun sfx(id: Int)
    fun toast(msg: String, color: Int = Ui.CYAN)
    fun confirm(msg: String, onYes: () -> Unit)
    fun applySettings()
    fun changeLanguage(lang: String)
    fun calibrateTilt()
    fun exitGame()

    // ---- v2.0 phone
    val gameWorld: com.amin.racing3d.game.World
    val messages: com.amin.racing3d.core.Messages
    /** replaces the top screen without resuming the race (phone ↔ photo mode) */
    fun replaceTop(screen: Screen)
    fun setTaxiShift(on: Boolean)
    fun setRadio(station: Int)
    fun photoMode(on: Boolean)
    fun photoOrbit(yaw: Float, pitch: Float, dist: Float)
    /** captures the game view; [done] gets the saved file (null on failure) on the UI thread */
    fun takePhoto(done: (java.io.File?) -> Unit)
    /** photos taken in photo mode, newest first */
    fun photos(): List<java.io.File>

    // ---- v2.1
    /** applies the saved steering mode / button size, opacity, side and positions to a HUD */
    fun applyHudLayout(h: HudView)

    // ---- v2.3 local multiplayer
    val inMultiplayerMatch: Boolean
    /** loads the city and drives the match (host and clients) */
    fun startMultiplayerMatch(m: com.amin.racing3d.net.MpMatch)
    /** host sent the final ranking: back to the lobby with the results */
    fun finishMultiplayerMatch(r: com.amin.racing3d.net.MpResults)
    /** session ended (host left, connection lost, kicked): message + back to the multiplayer menu */
    fun multiplayerClosed(reason: Int)
    /** this player leaves the room (host: closes it for everyone) */
    fun leaveMultiplayer()
}

/** A full-screen UI page built from views. */
abstract class Screen(protected val host: GameHost) {
    protected val ctx get() = host.activity
    protected val save get() = host.save
    protected fun str(id: Int): String = ctx.getString(id)
    protected fun str(id: Int, vararg args: Any): String = ctx.getString(id, *args)

    /** Whether the 3D attract scene is dimmed behind this screen. */
    open val dim: Float = 0.45f

    abstract fun build(): View
    open fun onBack() = host.back()
    open fun onHidden() {}

    /**
     * Unlocks achievements earned outside a run (purchases, upgrades, customization) and
     * announces each one after the purchase toast. Returns true when coins were awarded.
     */
    protected fun announceUnlocks(): Boolean {
        val fresh = ArrayList<com.amin.racing3d.core.Progression.Reward>()
        host.progression.checkAchievements(fresh)
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        for ((i, r) in fresh.withIndex()) {
            h.postDelayed({
                host.sfx(com.amin.racing3d.audio.AudioEngine.SFX_COIN)
                host.toast(str(R.string.ach_unlocked_toast, r.title(), com.amin.racing3d.core.Lang.num(r.coins)), Ui.YELLOW)
            }, 1300L + i * 2400L)
        }
        return fresh.isNotEmpty()
    }

    protected val portrait: Boolean
        get() {
            val m = ctx.resources.displayMetrics
            return m.heightPixels > m.widthPixels
        }

    protected val screenWidthDp: Float
        get() = ctx.resources.displayMetrics.widthPixels / ctx.resources.displayMetrics.density

    /** Standard header: back button, title, coin balance. */
    protected fun header(title: String, showBack: Boolean = true): LinearLayout {
        // v3 header: round back button, start-aligned title with an accent bar, gradient hairline under it
        val outer = Ui.vbox(ctx)
        val row = Ui.hbox(ctx)
        row.setPadding(Ui.dp(14f), Ui.dp(10f), Ui.dp(14f), Ui.dp(6f))
        if (showBack) {
            val back = Ui.text(ctx, if (com.amin.racing3d.core.Lang.isFa) "→" else "←", 19f, Ui.TEXT, Ui.black)
            back.gravity = Gravity.CENTER
            back.background = Ui.gradient(Ui.withAlpha(Ui.CYAN, 0x40), Ui.withAlpha(0xFF0D1424.toInt(), 0xD0), Ui.withAlpha(Ui.CYAN, 0xAA), 21f)
            back.contentDescription = str(R.string.back)
            back.isClickable = true
            back.setOnClickListener { Ui.onClickSound?.invoke(); Ui.onHaptic?.invoke(it); onBack() }
            Ui.pressable(back)
            row.addView(back, LinearLayout.LayoutParams(Ui.dp(42f), Ui.dp(42f)))
        }
        val bar = View(ctx)
        bar.background = Ui.gradient(Ui.CYAN, Ui.PINK, 0, 2f, GradientDrawable.Orientation.TOP_BOTTOM)
        row.addView(bar, LinearLayout.LayoutParams(Ui.dp(4f), Ui.dp(24f)).also { it.marginStart = Ui.dp(if (showBack) 14f else 2f) })
        val t = Ui.text(ctx, title, 21f, Ui.TEXT, Ui.black)
        t.setShadowLayer(Ui.dp(8f).toFloat(), 0f, 0f, Ui.withAlpha(Ui.CYAN, 0x99))
        t.isSingleLine = true
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        t.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        // follow the layout direction, not the text: a Latin room name must not jump to the far side in Persian
        t.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        t.textDirection = View.TEXT_DIRECTION_LOCALE
        row.addView(t, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(10f) })
        coinView = Ui.coinPill(ctx, save.coins)
        row.addView(coinView, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
        outer.addView(row, Ui.lp())
        val line = View(ctx)
        line.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Ui.withAlpha(Ui.CYAN, 0), Ui.withAlpha(Ui.CYAN, 0x99), Ui.withAlpha(Ui.PINK, 0x99), Ui.withAlpha(Ui.PINK, 0)))
        outer.addView(line, LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(1.2f)).also { it.marginStart = Ui.dp(14f); it.marginEnd = Ui.dp(14f); it.bottomMargin = Ui.dp(6f) })
        return outer
    }

    protected var coinView: TextView? = null

    protected fun refreshCoins() {
        coinView?.text = "●  " + com.amin.racing3d.core.Lang.num(save.coins)
        coinView?.animate()?.scaleX(1.15f)?.scaleY(1.15f)?.setDuration(120)?.withEndAction {
            coinView?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(180)?.start()
        }?.start()
    }

    /** Header + scrollable centred column limited to [maxWidthDp]. */
    protected fun page(title: String, maxWidthDp: Float = 560f, content: (LinearLayout) -> Unit): View {
        val root = LinearLayout(ctx)
        root.orientation = LinearLayout.VERTICAL
        root.addView(header(title), LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        val scroll = ScrollView(ctx)
        scroll.isFillViewport = true
        scroll.isVerticalScrollBarEnabled = false
        val holder = FrameLayout(ctx)
        val col = Ui.vbox(ctx)
        col.setPadding(Ui.dp(14f), Ui.dp(4f), Ui.dp(14f), Ui.dp(24f))
        content(col)
        val w = minOf(Ui.dp(maxWidthDp), ctx.resources.displayMetrics.widthPixels)
        holder.addView(col, FrameLayout.LayoutParams(w, Ui.WRAP, Gravity.CENTER_HORIZONTAL))
        scroll.addView(holder, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        root.addView(scroll, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        return root
    }

    /**
     * Header + tabbed body. Wide screens: a vertical tab rail on the start side and the content
     * on the end side; narrow screens: a segmented tab bar above the content. [content] fills the
     * column for the given tab and is called again on every tab switch.
     */
    protected fun tabbedPage(title: String, tabs: List<Pair<String, String>>, selected: Int, onTab: (Int) -> Unit,
                             content: (Int, LinearLayout) -> Unit): View {
        val root = LinearLayout(ctx)
        root.orientation = LinearLayout.VERTICAL
        root.addView(header(title), LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        val col = Ui.vbox(ctx)
        col.setPadding(Ui.dp(4f), Ui.dp(2f), Ui.dp(4f), Ui.dp(24f))
        val scroll = ScrollView(ctx)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(col, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        var cur = selected
        val tabViews = ArrayList<TextView>()
        fun paint() {
            for ((i, t) in tabViews.withIndex()) {
                val sel = i == cur
                t.background = if (sel) Ui.gradient(Ui.withAlpha(Ui.CYAN, 0x55), Ui.withAlpha(Ui.CYAN, 0x22), Ui.withAlpha(Ui.CYAN, 0xCC), 12f, GradientDrawable.Orientation.LEFT_RIGHT)
                               else Ui.bg(Ui.withAlpha(0xFF0D1424.toInt(), 0xB0), Ui.withAlpha(Ui.TEXT, 0x22), 12f, 1f)
                t.setTextColor(if (sel) Ui.TEXT else Ui.withAlpha(Ui.TEXT, 0xB0))
            }
        }
        fun show(i: Int) {
            cur = i; paint(); onTab(i)
            col.removeAllViews(); content(i, col); scroll.scrollTo(0, 0)
        }
        val wide = screenWidthDp >= 600f
        val rail = if (wide) Ui.vbox(ctx, Gravity.TOP) else Ui.hbox(ctx)
        for ((i, tab) in tabs.withIndex()) {
            val t = Ui.text(ctx, tab.first + "   " + tab.second, if (wide) 13.5f else 12f, Ui.TEXT, Ui.bold)
            t.isSingleLine = true
            t.ellipsize = android.text.TextUtils.TruncateAt.END
            t.gravity = if (wide) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER
            t.setPadding(Ui.dp(14f), Ui.dp(if (wide) 11f else 8f), Ui.dp(12f), Ui.dp(if (wide) 11f else 8f))
            t.isClickable = true
            t.setOnClickListener { if (cur != i) { Ui.onClickSound?.invoke(); show(i) } }
            Ui.pressable(t)
            tabViews.add(t)
            if (wide) rail.addView(t, Ui.lp(topDp = if (i == 0) 0f else 6f))
            else rail.addView(t, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { if (i > 0) it.marginStart = Ui.dp(4f) })
        }
        val body: LinearLayout
        if (wide) {
            body = Ui.hbox(ctx, Gravity.TOP)
            body.setPadding(Ui.dp(14f), Ui.dp(4f), Ui.dp(14f), 0)
            val railScroll = ScrollView(ctx)
            railScroll.isVerticalScrollBarEnabled = false
            railScroll.addView(rail, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
            body.addView(railScroll, LinearLayout.LayoutParams(Ui.dp(if (screenWidthDp > 760f) 200f else 176f), Ui.MATCH))
            body.addView(scroll, LinearLayout.LayoutParams(0, Ui.MATCH, 1f).also { it.marginStart = Ui.dp(14f) })
        } else {
            body = Ui.vbox(ctx, Gravity.TOP)
            body.setPadding(Ui.dp(12f), 0, Ui.dp(12f), 0)
            val hs = android.widget.HorizontalScrollView(ctx)
            hs.isHorizontalScrollBarEnabled = false
            hs.isFillViewport = true
            hs.addView(rail, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
            body.addView(hs, Ui.lp(bottomDp = 8f))
            body.addView(scroll, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        }
        root.addView(body, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
        paint(); content(cur, col)
        return root
    }

    /** Rounded content card with an icon + title row; returns the inner column to fill. */
    protected fun card(parent: LinearLayout, icon: String, title: String, accent: Int = Ui.CYAN): LinearLayout {
        val c = Ui.vbox(ctx, Gravity.START)
        c.setPadding(Ui.dp(14f), Ui.dp(12f), Ui.dp(14f), Ui.dp(12f))
        c.background = Ui.gradient(Ui.withAlpha(accent, 0x1C), 0xE60D1424.toInt(), Ui.withAlpha(accent, 0x55), 16f)
        val head = Ui.hbox(ctx)
        val ic = Ui.text(ctx, icon, 15f, accent, Ui.bold)
        ic.gravity = Gravity.CENTER
        ic.background = Ui.bg(Ui.withAlpha(accent, 0x26), Ui.withAlpha(accent, 0x66), 14f, 1f)
        head.addView(ic, LinearLayout.LayoutParams(Ui.dp(28f), Ui.dp(28f)))
        head.addView(Ui.text(ctx, title, 15f, Ui.TEXT, Ui.black), LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(10f) })
        c.addView(head, Ui.lp(bottomDp = 8f))
        parent.addView(c, Ui.lp(topDp = if (parent.childCount == 0) 0f else 10f))
        return c
    }

    protected fun sectionTitle(text: String): TextView {
        val t = Ui.text(ctx, text, 15f, Ui.CYAN, Ui.bold)
        t.setPadding(Ui.dp(4f), Ui.dp(14f), Ui.dp(4f), Ui.dp(6f))
        return t
    }
}
