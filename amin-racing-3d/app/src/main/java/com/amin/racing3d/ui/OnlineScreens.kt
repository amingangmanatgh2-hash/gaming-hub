package com.amin.racing3d.ui

import android.content.Intent
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.amin.racing3d.BuildConfig
import com.amin.racing3d.audio.AudioEngine
import com.amin.racing3d.core.Lang
import com.amin.racing3d.core.gift.GiftClient
import com.amin.racing3d.game.GameData
import com.amin.racing3d.net.MpOnline
import com.amin.racing3d.net.MpProto
import com.amin.racing3d.net.MpSession
import com.amin.racing3d.net.OnlineError
import com.amin.racing3d.net.OnlineRoom
import com.amin.racing3d.net.RelayTransport
import com.amin.racing3d.net.RoomSettings
import java.util.concurrent.Executors

/*
 * v3 "آنلاین" – play with anyone over the internet. The rooms live on the game's Cloudflare server
 * (amin-racing-gift-codes, Durable Objects); the match itself still runs on the host's phone exactly
 * like the Wi-Fi mode, the server only relays the packets.
 */

private fun tx(fa: String, en: String) = if (Lang.isFa) fa else en

/** Background work + server access for the online screens. */
object OnlineHub {
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "mp-online").also { it.isDaemon = true } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** runs [work] with the API (registers this phone with the server on first use); [done] on the UI thread */
    fun <T> run(host: GameHost, work: (MpOnline) -> T, done: (T?, OnlineError?) -> Unit) {
        val save = host.save
        val app = host.activity.applicationContext
        exec.execute {
            var result: T? = null
            var error: OnlineError? = null
            try {
                val gc = GiftClient(save)
                if (!gc.configured) try { com.amin.racing3d.core.update.UpdateService.refreshManifestBlocking(app) } catch (_: Exception) {}
                val base = gc.baseUrl() ?: throw OnlineError("CONFIG", 0, null, null)
                val auth = try { gc.ensurePlayer(base) } catch (e: Exception) { throw OnlineError("NETWORK", 0, null, e.message) }
                result = work(MpOnline(base, auth, BuildConfig.VERSION_CODE))
            } catch (e: OnlineError) { error = e } catch (e: Exception) { error = OnlineError("NETWORK", 0, null, e.message) }
            main.post { done(result, error) }
        }
    }

    /** players online right now (last server answer), -1 = unknown */
    var onlineCount = -1
        private set
    private var countAt = 0L

    /**
     * Refreshes [onlineCount] for the main menu at most once a minute — only on phones that are already
     * registered with the server (opening the menu never creates a server account by itself).
     */
    fun refreshCount(host: GameHost, done: (Int) -> Unit) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (GiftClient(host.save).playerId == null || (countAt != 0L && now - countAt < 60_000L)) return
        countAt = now
        run(host, { it.rooms().second }) { n, _ -> if (n != null) { onlineCount = n; done(n) } }
    }

    fun errorText(e: OnlineError): String {
        val local = when (e.code) {
            "ROOM_NOT_FOUND" -> tx("اتاقی با این کد پیدا نشد. کد را دوباره بررسی کنید.", "No room with this code. Check the code.")
            "ROOM_CLOSED" -> tx("این اتاق بسته شده است.", "This room has closed.")
            "ROOM_FULL" -> tx("اتاق پر است.", "The room is full.")
            "KICKED" -> tx("میزبان اجازه ورود به این اتاق را به شما نمی‌دهد.", "The host does not allow you in this room.")
            "BANNED" -> tx("حساب شما مسدود است.", "Your account is banned.")
            "RATE_LIMITED" -> tx("کمی صبر کنید و دوباره امتحان کنید.", "Please wait a moment and try again.")
            "MP_DISABLED" -> tx("بازی آنلاین هنوز روی سرور فعال نشده است.", "Online play is not enabled on the server yet.")
            "CONFIG" -> tx("آدرس سرور بازی هنوز مشخص نیست؛ اینترنت را روشن کنید و دوباره امتحان کنید.", "The game server address is not known yet; go online and try again.")
            "NETWORK" -> tx("اتصال به سرور بازی برقرار نشد. اینترنت گوشی را بررسی کنید (در بعضی شبکه‌ها ممکن است سرور در دسترس نباشد؛ شبکه دیگری را امتحان کنید).",
                "Could not reach the game server. Check the internet connection (on some networks the server may be blocked; try another network).")
            "BUSY" -> tx("سرور بازی آنلاین الان شلوغ یا در دسترس نیست؛ چند دقیقه بعد امتحان کنید.", "The online server is busy or unavailable; try again in a few minutes.")
            else -> null
        }
        return local ?: (if (Lang.isFa) e.fa else e.en) ?: tx("خطای سرور", "Server error") + " (" + e.code + ")"
    }

    /** online room for a quick match when nobody is waiting: free roam, 4 players, public */
    fun quickSettings(host: GameHost): RoomSettings = RoomSettings(
        name = MpHub.playerName(host.save) + tx(" — آنلاین", " — online"), maxPlayers = 4, mode = MpProto.M_FREE,
        timeLimit = 0, checkpoints = 6, startPoint = 0, collisions = true, traffic = 1, tod = host.save.prefInt("mp_tod", 0).coerceIn(0, 2))

    /** creates the room on the server, connects as its host, opens the lobby */
    fun hostRoom(host: GameHost, s: RoomSettings, password: String, public: Boolean, onFail: (String) -> Unit) {
        val name = MpHub.playerName(host.save)
        run(host, { api ->
            val code = api.create(s, name, password.isNotEmpty(), public)
            code to api.connect(code, true)
        }) { r, e ->
            if (r == null) { onFail(e?.let { errorText(it) } ?: "?"); return@run }
            val (code, tr) = r
            val car = MpHub.ownedCar(host.save)
            val sess = MpSession.hostOnline(BuildConfig.VERSION_CODE, name, car, host.save.paintColor(car), GameData.cars.size, s, password, tr, code, public)
            MpHub.attach(host, sess)
            host.sfx(AudioEngine.SFX_CHECKPOINT)
            host.replaceTop(MpLobbyScreen(host))
        }
    }

    /** share the room code with friends (Telegram, WhatsApp, SMS…) */
    fun shareCode(host: GameHost, code: String) {
        val text = tx("بیا با هم «امین ریسینگ» بازی کنیم! بازی را باز کن ← چندنفره ← آنلاین ← ورود با کد: ", "Let's play AMIN RACING together! Open the game → Multiplayer → Online → Join with code: ") + code
        try {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            host.activity.startActivity(Intent.createChooser(i, tx("ارسال کد اتاق", "Share the room code")))
        } catch (_: Exception) { copyCode(host, code) }
    }

    fun copyCode(host: GameHost, code: String) {
        try {
            val cm = host.activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("room", code))
            host.toast(tx("کد کپی شد: ", "Code copied: ") + code, Ui.GREEN)
        } catch (_: Exception) {}
    }
}

/** room code as large spaced Latin letters, left to right */
internal fun codeLabel(code: String): String = "\u2066" + code.chunked(3).joinToString(" ") + "\u2069"

// =====================================================================================
/** Public online rooms (auto refresh), join, create, quick match, join with a code. */
class MpOnlineBrowserScreen(host: GameHost) : Screen(host) {
    override val dim = 0.5f
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var loading = false
    private var visible = false
    private val refresher = object : Runnable { override fun run() { if (visible) { load(); handler.postDelayed(this, 6000) } } }

    override fun build(): View {
        val v = page(tx("اتاق‌های آنلاین", "Online rooms"), 820f) { col ->
            val bar = Ui.hbox(ctx)
            status = Ui.text(ctx, tx("در حال دریافت…", "Loading…"), 12.5f, Ui.DIM)
            bar.addView(status, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val code = Ui.button(ctx, "🔑 " + tx("کد", "Code"), Ui.YELLOW, false, 13f) { host.push(MpCodePromptScreen(host)) }
            code.setPadding(Ui.dp(14f), Ui.dp(6f), Ui.dp(14f), Ui.dp(6f))
            bar.addView(code)
            val mk = Ui.button(ctx, "➕ " + tx("ساخت", "Create"), Ui.PINK, false, 13f) { host.push(MpCreateScreen(host, false, online = true)) }
            mk.setPadding(Ui.dp(14f), Ui.dp(6f), Ui.dp(14f), Ui.dp(6f))
            bar.addView(mk, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginStart = Ui.dp(8f) })
            val rf = Ui.button(ctx, "⟳", Ui.CYAN, false, 14f) { load() }
            rf.setPadding(Ui.dp(14f), Ui.dp(6f), Ui.dp(14f), Ui.dp(6f))
            bar.addView(rf, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginStart = Ui.dp(8f) })
            col.addView(bar, Ui.lp())
            list = Ui.vbox(ctx, Gravity.START)
            col.addView(list, Ui.lp(topDp = 8f))
            spinnerRow()
        }
        visible = true
        handler.post(refresher)
        return v
    }

    override fun onHidden() { visible = false; handler.removeCallbacks(refresher) }

    private fun spinnerRow() {
        list.removeAllViews()
        val e = Ui.panel(ctx, true, Ui.withAlpha(Ui.DIM, 0x55))
        val pb = ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall)
        pb.isIndeterminate = true
        e.addView(pb, LinearLayout.LayoutParams(Ui.dp(26f), Ui.dp(26f)).also { it.gravity = Gravity.CENTER_HORIZONTAL })
        list.addView(e, Ui.lp())
    }

    private fun load() {
        if (loading) return
        loading = true
        OnlineHub.run(host, { it.rooms() }) { r, e ->
            loading = false
            if (!visible || !::list.isInitialized) return@run
            if (r == null) {
                status.text = "⚠ " + (e?.let { OnlineHub.errorText(it) } ?: "?")
                status.setTextColor(0xFFFF8A3D.toInt())
                list.removeAllViews()
                return@run
            }
            val (rooms, online) = r
            status.setTextColor(Ui.DIM)
            status.text = "🌐 " + tx("بازیکن‌های آنلاین در اتاق‌ها: ", "Players in online rooms: ") + Lang.num(online)
            render(rooms)
        }
    }

    private fun render(rooms: List<OnlineRoom>) {
        list.removeAllViews()
        if (rooms.isEmpty()) {
            val e = Ui.panel(ctx, true, Ui.withAlpha(Ui.CYAN, 0x55))
            e.addView(Ui.text(ctx, "🌙", 30f, Ui.TEXT).also { it.gravity = Gravity.CENTER }, Ui.lp())
            e.addView(Ui.text(ctx, tx("فعلاً اتاق عمومی بازی نیست. یک اتاق بسازید یا «بازی سریع» را بزنید تا دیگران به شما بپیوندند.",
                "No public rooms right now. Create one or use Quick match so others can join you."), 13f, Ui.DIM).also { it.gravity = Gravity.CENTER }, Ui.lp(topDp = 6f))
            e.addView(Ui.button(ctx, "⚡  " + tx("بازی سریع", "Quick match"), Ui.PINK, true, 16f) { host.push(MpOnlineJoinScreen(host, null, quick = true)) }, Ui.lp(topDp = 10f))
            list.addView(e, Ui.lp())
            return
        }
        for (r in rooms) list.addView(roomRow(r), Ui.lp(topDp = 6f))
    }

    private fun roomRow(r: OnlineRoom): View {
        val row = Ui.hbox(ctx)
        val full = r.players >= r.max
        row.background = Ui.gradient(Ui.withAlpha(if (r.inGame || full) Ui.DIM else Ui.CYAN, 0x26), Ui.PANEL, Ui.withAlpha(if (r.inGame) Ui.DIM else Ui.CYAN, 0x77), 16f)
        row.setPadding(Ui.dp(14f), Ui.dp(10f), Ui.dp(14f), Ui.dp(10f))
        val info = Ui.vbox(ctx, Gravity.START)
        info.addView(Ui.text(ctx, (if (r.hasPassword) "🔒 " else "🌐 ") + r.name, 15f, Ui.TEXT, Ui.bold).uiDir(), Ui.lp())
        val sub = tx("میزبان: ", "Host: ") + r.host + "  •  " + mpModeName(r.mode) + "  •  " + (if (r.inGame) tx("در حال بازی", "playing") else tx("در لابی", "in lobby"))
        info.addView(Ui.text(ctx, sub, 12f, Ui.DIM).uiDir(), Ui.lp(topDp = 2f))
        val sameVersion = r.versionCode == BuildConfig.VERSION_CODE
        if (!sameVersion) info.addView(Ui.text(ctx, "⚠ " + tx("نسخه متفاوت — هر دو باید آخرین نسخه را داشته باشید", "Different version — both need the latest update"), 11.5f, 0xFFFF8A3D.toInt()), Ui.lp())
        row.addView(info, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        row.addView(Ui.text(ctx, Lang.digits("${r.players}/${r.max}"), 16f, if (full) Ui.RED else Ui.GREEN, Ui.bold),
            LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginEnd = Ui.dp(12f); it.marginStart = Ui.dp(8f) })
        val canJoin = !r.inGame && !full && sameVersion
        val join = Ui.button(ctx, tx("ورود", "Join"), Ui.PINK, canJoin, 14f) {
            when {
                !sameVersion -> host.toast(mpJoinError(MpProto.J_VERSION), Ui.RED)
                r.inGame -> host.toast(mpJoinError(MpProto.J_STARTED), Ui.YELLOW)
                full -> host.toast(mpJoinError(MpProto.J_FULL), Ui.YELLOW)
                r.hasPassword -> host.push(MpTextPromptScreen(host, "🔒 " + r.name, tx("رمز اتاق", "Room password"), true) { pw -> host.replaceTop(MpOnlineJoinScreen(host, r.code, password = pw)) })
                else -> host.push(MpOnlineJoinScreen(host, r.code))
            }
        }
        join.setPadding(Ui.dp(18f), Ui.dp(8f), Ui.dp(18f), Ui.dp(8f))
        row.addView(join)
        return row
    }
}

// =====================================================================================
/** Type a 6-letter room code (Latin letters; Persian digits are accepted). */
class MpCodePromptScreen(host: GameHost) : Screen(host) {
    override val dim = 0.6f
    override fun build(): View = page(tx("ورود با کد اتاق", "Join with a room code"), 480f) { col ->
        val p = Ui.panel(ctx, true, Ui.withAlpha(Ui.YELLOW, 0x77))
        p.addView(Ui.text(ctx, tx("کد ۶ حرفی را که دوستتان فرستاده وارد کنید (مثلاً KQ7 M2P).", "Type the 6-letter code your friend sent (e.g. KQ7 M2P)."), 13f, Ui.DIM), Ui.lp())
        val e = EditText(ctx)
        e.hint = "ABC 234"
        e.setHintTextColor(Ui.withAlpha(Ui.DIM, 0x88))
        e.setTextColor(Ui.YELLOW)
        e.textSize = 26f
        e.letterSpacing = 0.25f
        e.gravity = Gravity.CENTER
        e.isSingleLine = true
        e.filters = arrayOf(InputFilter.LengthFilter(9), InputFilter.AllCaps())
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        e.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        e.layoutDirection = View.LAYOUT_DIRECTION_LTR; e.textDirection = View.TEXT_DIRECTION_LTR
        e.background = Ui.bg(0xFF0A1020.toInt(), Ui.withAlpha(Ui.YELLOW, 0x99), 14f, 1.5f)
        e.setPadding(Ui.dp(12f), Ui.dp(10f), Ui.dp(12f), Ui.dp(10f))
        p.addView(e, Ui.lp(topDp = 10f))
        val go = {
            val c = MpOnline.normalizeCode(e.text.toString())
            if (!MpOnline.validCode(c)) host.toast(tx("کد باید ۶ حرف یا عدد انگلیسی باشد.", "The code has 6 letters / digits."), Ui.RED)
            else host.replaceTop(MpOnlineJoinScreen(host, c))
        }
        e.setOnEditorActionListener { _, _, _ -> go(); true }
        p.addView(Ui.button(ctx, "🚀  " + tx("ورود", "Join"), Ui.PINK, true, 18f) { go() }, Ui.lp(topDp = 12f))
        col.addView(p, Ui.lp(topDp = 10f))
        e.requestFocus()
    }
}

// =====================================================================================
/**
 * Connects to an online room: by [code], or [quick] = the fullest open public room (a new public
 * room is opened when nobody is waiting). Asks for the password when the room has one.
 */
class MpOnlineJoinScreen(host: GameHost, private var code: String?, private val quick: Boolean = false, private val password: String = "") : Screen(host) {
    override val dim = 0.6f
    private lateinit var msg: TextView
    private lateinit var spinner: ProgressBar
    private lateinit var retry: TextView
    private var cancelled = false

    override fun build(): View {
        val root = FrameLayout(ctx)
        val p = Ui.panel(ctx, true, Ui.withAlpha(Ui.CYAN, 0x88))
        p.gravity = Gravity.CENTER_HORIZONTAL
        p.addView(Ui.glowTitle(ctx, if (quick) "⚡ " + tx("بازی سریع", "Quick match") else "🌐 " + codeLabel(code ?: ""), 22f), Ui.lp(Ui.WRAP))
        spinner = ProgressBar(ctx)
        spinner.isIndeterminate = true
        p.addView(spinner, LinearLayout.LayoutParams(Ui.dp(44f), Ui.dp(44f)).also { it.topMargin = Ui.dp(14f); it.gravity = Gravity.CENTER_HORIZONTAL })
        msg = Ui.text(ctx, "", 14f, Ui.TEXT)
        msg.gravity = Gravity.CENTER
        p.addView(msg, Ui.lp(topDp = 10f))
        retry = Ui.button(ctx, "⟳ " + tx("تلاش دوباره", "Retry"), Ui.CYAN, false, 15f) { connect() }
        p.addView(retry, Ui.lp(topDp = 12f))
        p.addView(Ui.button(ctx, tx("انصراف", "Cancel"), Ui.RED, false, 15f) { onBack() }, Ui.lp(topDp = 8f))
        root.addView(p, FrameLayout.LayoutParams(minOf(Ui.dp(440f), ctx.resources.displayMetrics.widthPixels - Ui.dp(32f)), Ui.WRAP, Gravity.CENTER))
        connect()
        return root
    }

    private fun status(t: String) { msg.text = t; msg.setTextColor(Ui.TEXT) }

    private fun connect() {
        spinner.visibility = View.VISIBLE
        retry.visibility = View.GONE
        status(if (quick && code == null) tx("در حال پیدا کردن بازیکن‌ها…", "Looking for players…") else tx("در حال اتصال به سرور…", "Connecting to the server…"))
        val want = code
        OnlineHub.run(host, { api ->
            val c = want ?: api.quick()
            if (c == null) null else c to api.connect(c, false)
        }) { r, e ->
            if (cancelled) { r?.second?.close(); return@run }
            when {
                r != null -> join(r.first, r.second)
                e != null -> fail(OnlineHub.errorText(e), e.code != "KICKED" && e.code != "BANNED")
                else -> {
                    // nobody waiting: open a public room and wait for others there
                    status(tx("کسی منتظر نبود؛ یک اتاق عمومی برای شما ساخته می‌شود…", "Nobody waiting; opening a public room for you…"))
                    OnlineHub.hostRoom(host, OnlineHub.quickSettings(host), "", true) { err -> fail(err, true) }
                }
            }
        }
    }

    private fun join(c: String, tr: RelayTransport) {
        code = c
        status(tx("وصل شد؛ در حال ورود به اتاق…", "Connected; entering the room…"))
        MpHub.onLobby = { _ -> MpHub.onLobby = null; MpHub.onJoinFailed = null; host.replaceTop(MpLobbyScreen(host)) }
        MpHub.onJoinFailed = { reason ->
            MpHub.onLobby = null; MpHub.onJoinFailed = null
            if (reason == MpProto.J_NEED_PASS || (reason == MpProto.J_BAD_PASS && password.isNotEmpty())) {
                val title = "🔒 " + codeLabel(c)
                host.replaceTop(MpTextPromptScreen(host, title, tx("رمز اتاق", "Room password"), true) { pw -> host.replaceTop(MpOnlineJoinScreen(host, c, password = pw)) })
                if (reason == MpProto.J_BAD_PASS) host.toast(mpJoinError(MpProto.J_BAD_PASS), Ui.RED)
            } else fail(mpJoinError(reason), reason != MpProto.J_KICKED && reason != MpProto.J_VERSION)
        }
        val car = MpHub.ownedCar(save)
        val s = MpSession.joinOnline(BuildConfig.VERSION_CODE, MpHub.playerName(save), car, save.paintColor(car), GameData.cars.size, tr, c, password)
        MpHub.attach(host, s)
    }

    private fun fail(text: String, canRetry: Boolean) {
        if (!::msg.isInitialized) return
        msg.text = "⚠ $text"
        msg.setTextColor(0xFFFF8A3D.toInt())
        spinner.visibility = View.GONE
        retry.visibility = if (canRetry) View.VISIBLE else View.GONE
    }

    override fun onBack() { cancelled = true; MpHub.onLobby = null; MpHub.onJoinFailed = null; MpHub.leave(); host.back() }
}
