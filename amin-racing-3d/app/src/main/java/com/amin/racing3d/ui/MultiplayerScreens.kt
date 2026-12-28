package com.amin.racing3d.ui

import android.content.Intent
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.amin.racing3d.BuildConfig
import com.amin.racing3d.R
import com.amin.racing3d.audio.AudioEngine
import com.amin.racing3d.core.Lang
import com.amin.racing3d.game.GameData
import com.amin.racing3d.net.LobbyState
import com.amin.racing3d.net.MpCourse
import com.amin.racing3d.net.MpDiscovery
import com.amin.racing3d.net.MpEvent
import com.amin.racing3d.net.MpNet
import com.amin.racing3d.net.MpProto
import com.amin.racing3d.net.MpResults
import com.amin.racing3d.net.MpSession
import com.amin.racing3d.net.RoomInfo
import com.amin.racing3d.net.RoomSettings

/*
 * "چندنفره" – local multiplayer over the same Wi-Fi or the host's hotspot (no internet).
 * Native views, RTL in Persian, built for landscape (two columns on wide screens).
 */

private fun tx(fa: String, en: String) = if (Lang.isFa) fa else en

internal fun mpModeName(mode: Int): String = when (mode) {
    MpProto.M_RACE -> tx("مسابقه خیابانی", "Street race")
    MpProto.M_TRIAL -> tx("تایم تریل", "Time trial")
    MpProto.M_DRIFT -> tx("دریفت", "Drift")
    MpProto.M_TAXI -> tx("تاکسی", "Taxi")
    MpProto.M_CRUISE -> tx("کروز (کاروان)", "Cruise (convoy)")
    else -> tx("گشت آزاد", "Free roam")
}

internal fun mpModeRule(mode: Int): String = when (mode) {
    MpProto.M_RACE -> tx("همه از یک خط شروع می‌کنند؛ ایست‌ها را به ترتیب رد کنید. اولین نفری که به خط پایان برسد برنده است. برخورد با ماشین‌ها فعال.",
        "Same grid, pass the checkpoints in order, first across the finish line wins. Car contact on.")
    MpProto.M_TRIAL -> tx("همان مسیر ایست‌ها، ولی ماشین‌ها از هم رد می‌شوند (روح). فقط زمان مهم است.",
        "Same checkpoint course, but cars pass through each other (ghosts). Only the time counts.")
    MpProto.M_DRIFT -> tx("در زمان مشخص بیشترین امتیاز دریفت را جمع کنید.", "Score the most drift points before the time runs out.")
    MpProto.M_TAXI -> tx("در زمان مشخص بیشترین کرایه را از مسافرها بگیرید.", "Earn the most taxi fares before the time runs out.")
    MpProto.M_CRUISE -> tx("کنار هم رانندگی کنید: فقط مسافتی که نزدیک (۴۰ متر) دیگران می‌رانید حساب می‌شود.",
        "Drive together: only the distance driven within 40 m of another player counts.")
    else -> tx("شهر گلرخ را با هم بگردید. امتیاز = مسافت طی‌شده. میزبان هر وقت بخواهد بازی را تمام می‌کند.",
        "Explore Golrokh together. Score = distance driven. The host ends the session whenever they like.")
}

internal fun mpStartName(i: Int): String = when (i) {
    1 -> tx("کمربندی غربی", "West ring road")
    2 -> tx("کمربندی شرقی", "East ring road")
    3 -> tx("خیابان اصلی (شرق)", "Main avenue (east)")
    else -> tx("بلوار مرکزی", "Central Boulevard")
}

internal fun mpReasonText(reason: Int): String = when (reason) {
    MpProto.CLOSE_HOST_LEFT -> tx("میزبان اتاق را بست یا از بازی خارج شد.", "The host closed the room or left the game.")
    MpProto.CLOSE_LOST -> if (MpHub.lastOnline) tx("اتصال اینترنت با میزبان قطع شد و دوباره برقرار نشد. اینترنت را بررسی کنید و دوباره وارد شوید.",
            "The internet connection to the host dropped and did not come back. Check your connection and join again.")
        else tx("اتصال به میزبان قطع شد (بیش از ۱۲ ثانیه بدون پاسخ). مطمئن شوید هر دو گوشی به همان وای‌فای یا هات‌اسپات وصل‌اند.",
        "Lost the connection to the host (no answer for 12 s). Make sure both phones are on the same Wi-Fi or hotspot.")
    MpProto.CLOSE_KICKED -> tx("میزبان شما را از اتاق بیرون کرد.", "The host removed you from the room.")
    MpProto.CLOSE_SOCKET -> tx("خطای شبکه روی این گوشی. وای‌فای را بررسی و دوباره امتحان کنید.", "Network error on this phone. Check Wi-Fi and try again.")
    else -> tx("از اتاق خارج شدید.", "You left the room.")
}

internal fun mpJoinError(code: Int): String = when (code) {
    MpProto.J_BAD_PASS -> tx("رمز اتاق اشتباه است.", "Wrong room password.")
    MpProto.J_FULL -> tx("اتاق پر است.", "The room is full.")
    MpProto.J_STARTED -> tx("بازی در این اتاق شروع شده؛ صبر کنید تا به لابی برگردند.", "This room is already playing – wait until they are back in the lobby.")
    MpProto.J_VERSION -> tx("نسخه بازی شما با میزبان یکی نیست. هر دو گوشی باید آخرین نسخه را داشته باشند.", "Your game version differs from the host's. Both phones need the same version.")
    MpProto.J_KICKED -> tx("میزبان اجازه ورود دوباره به شما نمی‌دهد.", "The host does not allow you back in.")
    MpProto.J_NEED_PASS -> tx("این اتاق رمز دارد.", "This room has a password.")
    MpProto.J_TIMEOUT -> if (MpHub.lastOnline) tx("میزبان پاسخ نداد؛ شاید اینترنت او قطع است. دوباره امتحان کنید.", "The host did not answer; their internet may be down. Try again.")
        else tx("میزبان پاسخ نداد. شاید اتاق بسته شده یا شبکه بسته‌ها را مسدود می‌کند.", "The host did not answer. The room may be closed or the network blocks the packets.")
    else -> tx("اتصال ناموفق بود.", "Could not connect.")
}

/** Keeps the session alive between screens and routes its events (UI thread). */
object MpHub {
    var session: MpSession? = null
        private set
    var lobby: LobbyState? = null
        private set
    var onLobby: ((LobbyState) -> Unit)? = null
    var onJoinFailed: ((Int) -> Unit)? = null
    private var host: GameHost? = null

    /** the last session was online (messages about lost connections differ) */
    var lastOnline = false
        private set

    fun attach(h: GameHost, s: MpSession) {
        session?.let { if (it !== s) it.close() }
        lastOnline = s.online
        host = h
        session = s
        lobby = null
        if (!s.online) MpNet.acquireLock(h.activity)
        s.listener = { e -> handle(s, e) }
    }

    private fun handle(s: MpSession, e: MpEvent) {
        if (s !== session) return
        val h = host ?: return
        when (e) {
            is MpEvent.Lobby -> { lobby = e.state; onLobby?.invoke(e.state) }
            is MpEvent.JoinFailed -> { detach(); onJoinFailed?.invoke(e.reason) }
            is MpEvent.Started -> h.startMultiplayerMatch(e.match)
            is MpEvent.Results -> h.finishMultiplayerMatch(e.results)
            is MpEvent.Closed -> { detach(); h.multiplayerClosed(e.reason) }
            is MpEvent.PlayerJoined -> h.toast("📶 " + e.name + tx(" وارد شد", " joined"), Ui.GREEN)
            is MpEvent.PlayerLeft -> h.toast("📶 " + e.name + tx(" خارج شد", " left"), Ui.YELLOW)
            is MpEvent.Reconnecting -> h.toast(tx("اتصال ضعیف شد… در حال تلاش دوباره", "Connection weak… retrying"), Ui.YELLOW)
            is MpEvent.Reconnected -> h.toast(tx("اتصال برقرار شد", "Reconnected"), Ui.GREEN)
            is MpEvent.Chat -> {
                val mine = e.fromId == (session?.lobby?.localId ?: -1) || (session?.isHost == true && e.fromId == 0)
                h.toast("💬 " + (if (mine) tx("شما", "You") else e.name) + ":  " + MpChat.text(e.msg), if (mine) Ui.CYAN else Ui.YELLOW)
                MpChat.heard(e.fromId, e.msg)
                if (!mine) h.sfx(AudioEngine.SFX_CLICK)
            }
        }
    }

    private fun detach() {
        if (session != null && session?.online != true) MpNet.releaseLock()
        session = null
        lobby = null
    }

    /** this player leaves (host: closes the room for everyone) */
    fun leave() {
        val s = session ?: return
        detach()
        s.close(MpProto.CLOSE_LOCAL)
    }

    fun playerName(save: com.amin.racing3d.core.SaveManager): String {
        var n = save.prefString("mp_name")
        if (n.isBlank()) {
            n = tx("راننده ", "Driver ") + Lang.digits((100 + (System.nanoTime() % 900).toInt().let { if (it < 0) -it else it }).toString())
            save.putPrefString("mp_name", n)
        }
        return MpSession.cleanName(n)
    }

    fun ownedCar(save: com.amin.racing3d.core.SaveManager): Int = save.selectedCar.let { if (save.isCarOwned(it)) it else 0 }
}

private fun Screen.mpInput(ctx: android.content.Context, hint: String, value: String, max: Int, password: Boolean = false, ltr: Boolean = false): EditText {
    val e = EditText(ctx)
    e.hint = hint
    e.setText(value)
    e.setHintTextColor(Ui.withAlpha(Ui.DIM, 0xAA))
    e.setTextColor(Ui.TEXT)
    e.textSize = 16f
    e.isSingleLine = true
    e.filters = arrayOf(InputFilter.LengthFilter(max))
    e.inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        else if (ltr) InputType.TYPE_CLASS_PHONE else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    e.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
    if (ltr || password) { e.layoutDirection = View.LAYOUT_DIRECTION_LTR; e.textDirection = View.TEXT_DIRECTION_LTR }
    e.background = Ui.bg(0xFF0A1020.toInt(), Ui.withAlpha(Ui.CYAN, 0x88), 12f, 1.3f)
    e.setPadding(Ui.dp(12f), Ui.dp(9f), Ui.dp(12f), Ui.dp(9f))
    return e
}

private fun twoCols(ctx: android.content.Context, wide: Boolean, left: View, right: View): LinearLayout {
    val row = if (wide) Ui.hbox(ctx, Gravity.TOP) else Ui.vbox(ctx)
    if (wide) {
        row.addView(left, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        row.addView(right, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(14f) })
    } else {
        row.addView(left, Ui.lp())
        row.addView(right, Ui.lp(topDp = 10f))
    }
    return row
}

// =====================================================================================
/** Multiplayer home (v3): name, ONLINE (quick match / rooms / code / create) and LOCAL (Wi-Fi / hotspot). */
class MultiplayerScreen(host: GameHost) : Screen(host) {
    override val dim = 0.5f
    private lateinit var nameIn: EditText

    override fun build(): View = page(str(R.string.menu_multiplayer), 900f) { col ->
        val wide = screenWidthDp >= 640f
        // ---- name strip
        val top = Ui.hbox(ctx)
        top.background = Ui.gradient(Ui.withAlpha(Ui.CYAN, 0x22), Ui.withAlpha(Ui.PINK, 0x22), Ui.withAlpha(Ui.CYAN, 0x66), 16f, android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT)
        top.setPadding(Ui.dp(14f), Ui.dp(8f), Ui.dp(14f), Ui.dp(8f))
        top.addView(Ui.text(ctx, "🪪  " + tx("نام شما", "Your name"), 13f, Ui.TEXT, Ui.bold))
        nameIn = mpInput(ctx, tx("نام نمایشی", "Display name"), MpHub.playerName(save), MpSession.NAME_MAX)
        top.addView(nameIn, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(12f) })
        top.addView(Ui.text(ctx, tx("تا ۴ نفر · هر کس با ماشین خودش", "Up to 4 · everyone in their own car"), 11.5f, Ui.DIM), LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginStart = Ui.dp(12f) })
        col.addView(top, Ui.lp())

        // ---- online (internet)
        val on = Ui.panel(ctx, true, Ui.withAlpha(Ui.PINK, 0xAA))
        on.background = Ui.gradient(0xFF2A0F3A.toInt(), 0xFF0D1424.toInt(), Ui.withAlpha(Ui.PINK, 0xAA), 20f)
        val onHead = Ui.hbox(ctx)
        onHead.addView(Ui.text(ctx, "🌐", 26f, Ui.PINK))
        val onT = Ui.vbox(ctx, Gravity.START)
        onT.addView(Ui.text(ctx, tx("آنلاین — با هر کسی", "Online — with anyone"), 17f, Ui.PINK, Ui.black), Ui.lp())
        onT.addView(Ui.text(ctx, tx("از هر جای ایران و دنیا، با اینترنت (وای‌فای یا داده)", "From anywhere, over the internet (Wi-Fi or mobile data)"), 11.5f, Ui.DIM), Ui.lp())
        onHead.addView(onT, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(10f) })
        val newChip = Ui.text(ctx, tx("جدید", "NEW"), 10f, Ui.BG, Ui.black)
        newChip.setPadding(Ui.dp(8f), Ui.dp(1f), Ui.dp(8f), Ui.dp(2f))
        newChip.background = Ui.gradient(Ui.PINK, Ui.YELLOW, 0, 9f, android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT)
        onHead.addView(newChip)
        on.addView(onHead, Ui.lp())
        on.addView(Ui.button(ctx, "⚡  " + tx("بازی سریع", "Quick match"), Ui.PINK, true, 18f) { saveName(); host.push(MpOnlineJoinScreen(host, null, quick = true)) }, Ui.lp(topDp = 12f))
        val r1 = Ui.hbox(ctx)
        r1.addView(Ui.button(ctx, "🌍  " + tx("اتاق‌ها", "Rooms"), Ui.CYAN, false, 14.5f) { saveName(); host.push(MpOnlineBrowserScreen(host)) }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        r1.addView(Ui.button(ctx, "🔑  " + tx("ورود با کد", "Join code"), Ui.YELLOW, false, 14.5f) { saveName(); host.push(MpCodePromptScreen(host)) }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(8f) })
        on.addView(r1, Ui.lp(topDp = 8f))
        on.addView(Ui.button(ctx, "➕  " + tx("ساخت اتاق آنلاین (برای دوستان)", "Create an online room (for friends)"), Ui.GREEN, false, 14.5f) { saveName(); host.push(MpCreateScreen(host, false, online = true)) }, Ui.lp(topDp = 8f))
        on.addView(Ui.text(ctx, tx("کد اتاق را برای دوستانتان بفرستید تا وارد شوند. مصرف اینترنت کم است (حدود ۱ مگابایت در ۵ دقیقه).",
            "Send the room code to friends so they can join. Low data use (about 1 MB per 5 minutes)."), 11.5f, Ui.DIM), Ui.lp(topDp = 8f))

        // ---- local (same Wi-Fi / hotspot)
        val lan = Ui.panel(ctx, true, Ui.withAlpha(Ui.CYAN, 0x88))
        val lanHead = Ui.hbox(ctx)
        lanHead.addView(Ui.text(ctx, "📶", 24f, Ui.CYAN))
        val lanT = Ui.vbox(ctx, Gravity.START)
        lanT.addView(Ui.text(ctx, tx("محلی — بدون اینترنت", "Local — no internet"), 16f, Ui.CYAN, Ui.black), Ui.lp())
        lanT.addView(Ui.text(ctx, tx("روی یک وای‌فای یا هات‌اسپات گوشی، بدون مصرف اینترنت", "Same Wi-Fi or phone hotspot, no data used"), 11.5f, Ui.DIM), Ui.lp())
        lanHead.addView(lanT, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(10f) })
        lan.addView(lanHead, Ui.lp())
        val r2 = Ui.hbox(ctx)
        r2.addView(Ui.button(ctx, "➕  " + tx("ساخت اتاق", "Create room"), Ui.CYAN, false, 14.5f) { saveName(); host.push(MpCreateScreen(host, false)) }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        r2.addView(Ui.button(ctx, "🔎  " + tx("پیدا کردن", "Find rooms"), Ui.CYAN, false, 14.5f) { saveName(); host.push(MpBrowserScreen(host)) }, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(8f) })
        lan.addView(r2, Ui.lp(topDp = 12f))
        val ips = MpNet.localIpv4s()
        val net = Ui.text(ctx, if (ips.isEmpty()) "⚠ " + tx("به شبکه محلی وصل نیستید.", "Not on a local network.")
            else "✓ " + tx("شبکه محلی: ", "Local network: ") + ips.joinToString("  ") { mpIp(it) }, 11.5f, if (ips.isEmpty()) 0xFFFF8A3D.toInt() else Ui.GREEN)
        lan.addView(net, Ui.lp(topDp = 8f))
        lan.addView(Ui.button(ctx, "📖  " + tx("راهنمای اتصال بدون اینترنت", "How to connect without internet"), Ui.YELLOW, false, 13f) { host.push(MpLanHelpScreen(host)) }, Ui.lp(topDp = 8f))
        col.addView(twoCols(ctx, wide, on, lan).also { r -> if (wide) (r.getChildAt(0).layoutParams as LinearLayout.LayoutParams).weight = 1.15f }, Ui.lp(topDp = 10f))
        staggerIn(col, 0L, 16f)
    }

    private fun saveName() {
        val n = MpSession.cleanName(nameIn.text.toString())
        save.putPrefString("mp_name", n)
    }

    override fun onHidden() { if (::nameIn.isInitialized) saveName() }
}

/** Wi-Fi / hotspot instructions (moved off the multiplayer home in v3). */
class MpLanHelpScreen(host: GameHost) : Screen(host) {
    override val dim = 0.55f
    override fun build(): View = page(tx("راهنمای اتصال محلی", "Local connection guide"), 640f) { col ->
        val g = Ui.panel(ctx, true, Ui.withAlpha(Ui.YELLOW, 0x66))
        val steps = listOf(
            tx("روش ۱ — یک وای‌فای: همه گوشی‌ها به یک مودم وصل شوند (اینترنت لازم نیست).", "Option 1 — same Wi-Fi: all phones join one router (internet not needed)."),
            tx("روش ۲ — هات‌اسپات: میزبان از تنظیمات گوشی «هات‌اسپات» را روشن کند، بقیه به آن وصل شوند. داده موبایل لازم نیست؛ بازی حجمی مصرف نمی‌کند.",
                "Option 2 — hotspot: the host turns on the phone's hotspot in Settings, the others join it. Mobile data is not needed and not used."),
            tx("میزبان «ساخت اتاق» را بزند؛ بقیه «پیدا کردن اتاق‌ها». اگر اتاق دیده نشد، IP نمایش‌داده‌شده در لابی میزبان را وارد کنید.",
                "The host taps “Create a room”, the others “Find rooms”. If the room doesn't show up, type the IP shown in the host's lobby."),
            tx("بعضی مودم‌ها «جداسازی کلاینت» (AP isolation) دارند و اجازه ارتباط گوشی‌ها را نمی‌دهند؛ در این حالت از هات‌اسپات استفاده کنید.",
                "Some routers use client/AP isolation and block phone-to-phone traffic; use the hotspot instead."),
            tx("دوستتان دور است؟ از بخش «آنلاین» استفاده کنید.", "Friend far away? Use the Online section."))
        for ((i, s) in steps.withIndex()) g.addView(Ui.text(ctx, Lang.digits((i + 1).toString()) + ". " + s, 12.5f, Ui.TEXT), Ui.lp(topDp = if (i == 0) 0f else 6f))
        g.addView(Ui.button(ctx, "⚙  " + tx("تنظیمات هات‌اسپات گوشی", "Phone hotspot settings"), Ui.YELLOW, false, 14f) { openHotspotSettings() }, Ui.lp(topDp = 12f))
        col.addView(g, Ui.lp())
    }

    private fun openHotspotSettings() {
        // there is no public intent for the tethering page; try it, then fall back to the wireless settings
        val tries = listOf(Intent("android.settings.TETHER_SETTINGS"), Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        for (i in tries) {
            try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
        }
        host.toast(tx("تنظیمات باز نشد؛ از تنظیمات گوشی هات‌اسپات را روشن کنید.", "Could not open Settings; turn on the hotspot from the phone's settings."), Ui.YELLOW)
    }
}

// =====================================================================================
/** Host: room settings (create, or edit from the lobby). */
class MpCreateScreen(host: GameHost, private val edit: Boolean, private val online: Boolean = MpHub.session?.online == true) : Screen(host) {
    override val dim = 0.5f
    private var s: RoomSettings = MpHub.session?.settings?.takeIf { edit } ?: RoomSettings(
        name = save.prefString("mp_room_name").ifBlank { MpHub.playerName(save) + tx(" — اتاق", "'s room") },
        maxPlayers = save.prefInt("mp_max", 4).coerceIn(2, 4), mode = save.prefInt("mp_mode", 0).coerceIn(0, MpProto.NUM_MODES - 1),
        timeLimit = save.prefInt("mp_time", 180), checkpoints = save.prefInt("mp_cps", 6), startPoint = save.prefInt("mp_start", 0).coerceIn(0, MpCourse.NUM_STARTS - 1),
        collisions = save.prefInt("mp_col", 1) == 1, traffic = save.prefInt("mp_traffic", 1).coerceIn(0, 2), tod = save.prefInt("mp_tod", 0).coerceIn(0, 2))
    private lateinit var nameIn: EditText
    private lateinit var passIn: EditText
    private lateinit var ruleText: TextView
    private lateinit var cpRow: View
    private val times = intArrayOf(0, 120, 180, 300, 480)
    private val cps = intArrayOf(4, 6, 8, 10)

    private var public = save.prefInt("mp_public", 1) == 1
    private var busy = false

    override fun build(): View = page(tx(if (edit) "تنظیمات اتاق" else if (online) "ساخت اتاق آنلاین" else "ساخت اتاق", if (edit) "Room settings" else if (online) "Create an online room" else "Create a room"), 860f) { col ->
        val wide = screenWidthDp >= 640f
        val left = Ui.vbox(ctx, Gravity.START)
        val right = Ui.vbox(ctx, Gravity.START)
        val a = Ui.panel(ctx, true)
        a.addView(label(tx("نام اتاق", "Room name")), Ui.lp())
        nameIn = mpInput(ctx, tx("نام اتاق", "Room name"), s.name, 24)
        a.addView(nameIn, Ui.lp(topDp = 4f))
        if (!edit) {
            a.addView(label(tx("رمز (اختیاری)", "Password (optional)")), Ui.lp(topDp = 10f))
            passIn = mpInput(ctx, tx("بدون رمز", "No password"), "", 16, password = true)
            a.addView(passIn, Ui.lp(topDp = 4f))
            if (online) {
                a.addView(label(tx("چه کسانی ببینند؟", "Who can see it?")), Ui.lp(topDp = 10f))
                a.addView(Ui.segmented(ctx, listOf("🌍 " + tx("همه (عمومی)", "Everyone (public)"), "🔑 " + tx("فقط با کد", "Code only")), if (public) 0 else 1) { public = it == 0 }, Ui.lp(topDp = 4f))
            }
        }
        a.addView(label(tx("حداکثر بازیکن", "Max players")), Ui.lp(topDp = 10f))
        a.addView(Ui.segmented(ctx, listOf(Lang.digits("2"), Lang.digits("3"), Lang.digits("4")), s.maxPlayers - 2) { s = s.copy(maxPlayers = it + 2) }, Ui.lp(topDp = 4f))
        a.addView(label(tx("محل شروع", "Start location")), Ui.lp(topDp = 10f))
        a.addView(scrollSeg((0 until MpCourse.NUM_STARTS).map { mpStartName(it) }, s.startPoint) { s = s.copy(startPoint = it) }, Ui.lp(topDp = 4f))
        a.addView(label(tx("زمان روز", "Time of day")), Ui.lp(topDp = 10f))
        a.addView(Ui.segmented(ctx, listOf(str(R.string.tod_day), str(R.string.tod_sunset), str(R.string.tod_night)), s.tod) { s = s.copy(tod = it) }, Ui.lp(topDp = 4f))
        left.addView(a, Ui.lp())

        val b = Ui.panel(ctx, true, Ui.withAlpha(Ui.PINK, 0x66))
        b.addView(label(tx("حالت بازی", "Game mode")), Ui.lp())
        val modes = listOf(MpProto.M_FREE, MpProto.M_RACE, MpProto.M_TRIAL, MpProto.M_DRIFT, MpProto.M_TAXI, MpProto.M_CRUISE)
        b.addView(scrollSeg(modes.map { mpModeName(it) }, modes.indexOf(s.mode).coerceAtLeast(0)) { s = s.copy(mode = modes[it]); refreshRule() }, Ui.lp(topDp = 4f))
        ruleText = Ui.text(ctx, "", 12f, Ui.DIM)
        b.addView(ruleText, Ui.lp(topDp = 6f))
        b.addView(label(tx("محدودیت زمان", "Time limit")), Ui.lp(topDp = 10f))
        val tLabels = times.map { if (it == 0) tx("بدون", "None") else Lang.digits((it / 60).toString()) + tx(" دقیقه", " min") }
        b.addView(Ui.segmented(ctx, tLabels, times.indexOf(s.timeLimit).let { if (it < 0) 2 else it }) { s = s.copy(timeLimit = times[it]) }, Ui.lp(topDp = 4f))
        val cpBox = Ui.vbox(ctx, Gravity.START)
        cpBox.addView(label(tx("تعداد ایست‌ها", "Checkpoints")), Ui.lp(topDp = 10f))
        cpBox.addView(Ui.segmented(ctx, cps.map { Lang.digits(it.toString()) }, cps.indexOf(s.checkpoints).let { if (it < 0) 1 else it }) { s = s.copy(checkpoints = cps[it]) }, Ui.lp(topDp = 4f))
        cpRow = cpBox
        b.addView(cpBox, Ui.lp())
        b.addView(label(tx("ترافیک شهر", "City traffic")), Ui.lp(topDp = 10f))
        b.addView(Ui.segmented(ctx, listOf(tx("خاموش", "Off"), tx("کم", "Light"), tx("عادی", "Normal")), s.traffic) { s = s.copy(traffic = it) }, Ui.lp(topDp = 4f))
        val colRow = Ui.hbox(ctx)
        colRow.addView(Ui.text(ctx, tx("برخورد بین ماشین بازیکن‌ها", "Player car collisions"), 13f, Ui.TEXT, Ui.bold), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        colRow.addView(Ui.toggle(ctx, s.collisions) { s = s.copy(collisions = it) })
        b.addView(colRow, Ui.lp(topDp = 10f))
        b.addView(Ui.text(ctx, tx("ترافیک روی هر گوشی جداگانه شبیه‌سازی می‌شود (همگام نیست)؛ برای مسابقه جدی «خاموش» را انتخاب کنید.",
            "Traffic is simulated on each phone separately (not synced); pick “Off” for serious races."), 11f, Ui.DIM), Ui.lp(topDp = 8f))
        right.addView(b, Ui.lp())
        col.addView(twoCols(ctx, wide, left, right), Ui.lp())
        col.addView(Ui.button(ctx, if (edit) "✓  " + tx("ذخیره", "Save") else "📶  " + tx("ساخت اتاق", "Create room"), Ui.PINK, true, 18f) { submit() }, Ui.lp(topDp = 14f))
        refreshRule()
    }

    private fun label(t: String) = Ui.text(ctx, t, 12.5f, Ui.CYAN, Ui.bold)

    private fun scrollSeg(options: List<String>, sel: Int, onSel: (Int) -> Unit): View {
        val seg = Ui.segmented(ctx, options, sel, Ui.CYAN, onSel)
        for (i in 0 until seg.childCount) (seg.getChildAt(i) as? TextView)?.let { it.textSize = 12.5f; it.layoutParams = LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP) }
        val hs = HorizontalScrollView(ctx)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(seg)
        return hs
    }

    private fun refreshRule() {
        ruleText.text = mpModeRule(s.mode)
        val racing = s.mode == MpProto.M_RACE || s.mode == MpProto.M_TRIAL
        cpRow.visibility = if (racing) View.VISIBLE else View.GONE
    }

    private fun submit() {
        var st = s.copy(name = nameIn.text.toString().trim().take(24))
        // timed modes need a limit; races get a 10-minute safety limit so they always end
        if ((st.mode == MpProto.M_DRIFT || st.mode == MpProto.M_TAXI) && st.timeLimit == 0) st = st.copy(timeLimit = 180)
        if ((st.mode == MpProto.M_RACE || st.mode == MpProto.M_TRIAL) && st.timeLimit == 0) st = st.copy(timeLimit = 600)
        save.putPrefString("mp_room_name", st.name); save.putPrefInt("mp_max", st.maxPlayers); save.putPrefInt("mp_mode", st.mode)
        save.putPrefInt("mp_time", st.timeLimit); save.putPrefInt("mp_cps", st.checkpoints); save.putPrefInt("mp_start", st.startPoint)
        save.putPrefInt("mp_col", if (st.collisions) 1 else 0); save.putPrefInt("mp_traffic", st.traffic); save.putPrefInt("mp_tod", st.tod)
        if (edit) {
            MpHub.session?.updateSettings(st)
            host.back()
            return
        }
        if (online) {
            if (busy) return
            busy = true
            save.putPrefInt("mp_public", if (public) 1 else 0)
            host.toast(tx("در حال ساخت اتاق روی سرور…", "Creating the room on the server…"), Ui.CYAN)
            OnlineHub.hostRoom(host, st, if (::passIn.isInitialized) passIn.text.toString() else "", public) { err -> busy = false; host.toast(err, Ui.RED) }
            return
        }
        if (!MpNet.hasLan()) host.toast(tx("هشدار: شبکه محلی پیدا نشد؛ دیگران تا وقتی وای‌فای/هات‌اسپات روشن نشود اتاق را نمی‌بینند.",
            "Warning: no local network – others can't see the room until Wi-Fi / hotspot is on."), Ui.YELLOW)
        val car = MpHub.ownedCar(save)
        try {
            val sess = MpSession.host(BuildConfig.VERSION_CODE, MpHub.playerName(save), car, save.paintColor(car), GameData.cars.size, st,
                if (::passIn.isInitialized) passIn.text.toString() else "")
            MpHub.attach(host, sess)
            host.sfx(AudioEngine.SFX_CHECKPOINT)
            host.replaceTop(MpLobbyScreen(host))
        } catch (e: Exception) {
            host.toast(tx("ساخت اتاق ناموفق بود: ", "Could not create the room: ") + (e.message ?: "?"), Ui.RED)
        }
    }
}

// =====================================================================================
/** Room browser: rooms on this network, refresh, join by IP, password. */
class MpBrowserScreen(host: GameHost) : Screen(host) {
    override val dim = 0.5f
    private var disc: MpDiscovery? = null
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private var shown: List<RoomInfo> = emptyList()

    override fun build(): View {
        val v = page(tx("اتاق‌های این شبکه", "Rooms on this network"), 760f) { col ->
            val bar = Ui.hbox(ctx)
            status = Ui.text(ctx, "", 12.5f, Ui.DIM)
            bar.addView(status, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val ip = Ui.button(ctx, "⌨ IP", Ui.YELLOW, false, 13f) { askIp() }
            ip.setPadding(Ui.dp(14f), Ui.dp(6f), Ui.dp(14f), Ui.dp(6f))
            bar.addView(ip)
            val rf = Ui.button(ctx, "⟳ " + tx("تازه‌سازی", "Refresh"), Ui.CYAN, false, 13f) { disc?.refresh(); render(emptyList()) }
            rf.setPadding(Ui.dp(14f), Ui.dp(6f), Ui.dp(14f), Ui.dp(6f))
            bar.addView(rf, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginStart = Ui.dp(8f) })
            col.addView(bar, Ui.lp())
            list = Ui.vbox(ctx, Gravity.START)
            col.addView(list, Ui.lp(topDp = 8f))
            render(emptyList())
        }
        startDiscovery()
        return v
    }

    private fun startDiscovery() {
        if (disc != null) return
        MpNet.acquireLock(ctx)
        disc = MpDiscovery(BuildConfig.VERSION_CODE) { rooms -> render(rooms) }.also { it.start() }
    }

    override fun onHidden() {
        disc?.stop(); if (disc != null) MpNet.releaseLock(); disc = null
    }

    private fun render(rooms: List<RoomInfo>) {
        if (!::list.isInitialized) return
        if (rooms.map { it.roomId to it.players * 10 + (if (it.inGame) 1 else 0) } == shown.map { it.roomId to it.players * 10 + (if (it.inGame) 1 else 0) } && list.childCount > 0) return
        shown = rooms
        list.removeAllViews()
        val ips = MpNet.localIpv4s()
        status.text = if (ips.isEmpty()) "⚠ " + tx("به شبکه محلی وصل نیستید", "Not on a local network") else tx("در حال جستجو… ", "Searching… ") + "(" + ips.joinToString(" ") { mpIp(it) } + ")"
        if (rooms.isEmpty()) {
            val e = Ui.panel(ctx, true, Ui.withAlpha(Ui.DIM, 0x55))
            val pb = ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall)
            pb.isIndeterminate = true
            e.addView(pb, LinearLayout.LayoutParams(Ui.dp(26f), Ui.dp(26f)).also { it.gravity = Gravity.CENTER_HORIZONTAL })
            e.addView(Ui.text(ctx, tx("هنوز اتاقی پیدا نشد. میزبان باید اتاق را ساخته باشد و هر دو گوشی روی یک وای‌فای یا هات‌اسپات باشند.",
                "No rooms yet. The host must have created a room and both phones must be on the same Wi-Fi or hotspot."), 13f, Ui.DIM).also { it.gravity = Gravity.CENTER }, Ui.lp(topDp = 8f))
            e.addView(Ui.text(ctx, tx("اتاق دیده نمی‌شود؟ «IP» را بزنید و آدرسی را که در لابی میزبان نوشته شده وارد کنید.",
                "Room not showing? Tap “IP” and type the address shown in the host's lobby."), 12f, Ui.YELLOW).also { it.gravity = Gravity.CENTER }, Ui.lp(topDp = 6f))
            list.addView(e, Ui.lp())
            return
        }
        for (r in rooms) list.addView(roomRow(r), Ui.lp(topDp = 6f))
    }

    private fun roomRow(r: RoomInfo): View {
        val row = Ui.hbox(ctx)
        row.background = Ui.bg(Ui.PANEL, Ui.withAlpha(if (r.inGame) Ui.DIM else Ui.CYAN, 0x77), 16f, 1.2f)
        row.setPadding(Ui.dp(14f), Ui.dp(10f), Ui.dp(14f), Ui.dp(10f))
        val info = Ui.vbox(ctx, Gravity.START)
        info.addView(Ui.text(ctx, (if (r.hasPassword) "🔒 " else "") + r.name, 15f, Ui.TEXT, Ui.bold).uiDir(), Ui.lp())
        val sub = tx("میزبان: ", "Host: ") + r.host + "  •  " + mpModeName(r.mode) + "  •  " +
            (if (r.inGame) tx("در حال بازی", "playing") else tx("در لابی", "in lobby"))
        info.addView(Ui.text(ctx, sub, 12f, Ui.DIM), Ui.lp(topDp = 2f))
        if (r.versionCode != BuildConfig.VERSION_CODE) info.addView(Ui.text(ctx, "⚠ " + tx("نسخه متفاوت", "Different version"), 11.5f, 0xFFFF8A3D.toInt()), Ui.lp())
        row.addView(info, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        row.addView(Ui.text(ctx, Lang.digits("${r.players}/${r.max}"), 16f, if (r.players >= r.max) Ui.RED else Ui.GREEN, Ui.bold),
            LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginEnd = Ui.dp(12f); it.marginStart = Ui.dp(8f) })
        val canJoin = !r.inGame && r.players < r.max && r.versionCode == BuildConfig.VERSION_CODE
        val join = Ui.button(ctx, tx("ورود", "Join"), Ui.PINK, canJoin, 14f) {
            when {
                r.versionCode != BuildConfig.VERSION_CODE -> host.toast(mpJoinError(MpProto.J_VERSION), Ui.RED)
                r.inGame -> host.toast(mpJoinError(MpProto.J_STARTED), Ui.YELLOW)
                r.players >= r.max -> host.toast(mpJoinError(MpProto.J_FULL), Ui.YELLOW)
                r.hasPassword -> askPassword(r)
                else -> host.push(MpConnectingScreen(host, r, ""))
            }
        }
        join.setPadding(Ui.dp(18f), Ui.dp(8f), Ui.dp(18f), Ui.dp(8f))
        row.addView(join)
        return row
    }

    private fun askPassword(r: RoomInfo) = host.push(MpTextPromptScreen(host, "🔒 " + r.name, tx("رمز اتاق", "Room password"), true) { pw ->
        host.replaceTop(MpConnectingScreen(host, r, pw))
    })

    private fun askIp() = host.push(MpTextPromptScreen(host, tx("اتصال با IP", "Join by IP"), "192.168.43.1", false) { ip ->
        val t = mpAsciiDigits(ip.trim())
        val valid = t.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))
        val addr = if (valid) try { java.net.InetAddress.getByName(t) } catch (_: Exception) { null } else null
        if (addr == null) host.toast(tx("آدرس نامعتبر است (مثال: 192.168.43.1)", "Invalid address (e.g. 192.168.43.1)"), Ui.RED)
        else {
            host.back()
            startDiscovery()
            disc?.probeIp(addr)
            host.toast(tx("در حال جستجوی ", "Looking for ") + Lang.digits(t) + "…", Ui.CYAN)
        }
    })
}

// =====================================================================================
/** One-line input (password / IP). */
class MpTextPromptScreen(host: GameHost, private val title: String, private val hint: String, private val password: Boolean,
                         private val onOk: (String) -> Unit) : Screen(host) {
    override val dim = 0.6f
    override fun build(): View = page(title, 460f) { col ->
        val p = Ui.panel(ctx, true)
        val e = mpInput(ctx, hint, "", if (password) 16 else 40, password = password, ltr = !password)
        p.addView(e, Ui.lp())
        p.addView(Ui.button(ctx, tx("تأیید", "OK"), Ui.PINK, true, 17f) { onOk(e.text.toString()) }, Ui.lp(topDp = 12f))
        col.addView(p, Ui.lp(topDp = 10f))
        e.requestFocus()
    }
}

// =====================================================================================
/** Waiting for the host's answer; errors with retry. */
class MpConnectingScreen(host: GameHost, private val room: RoomInfo, private val password: String) : Screen(host) {
    override val dim = 0.6f
    private lateinit var msg: TextView
    private lateinit var spinner: ProgressBar
    private lateinit var retry: TextView

    override fun build(): View {
        val root = FrameLayout(ctx)
        val p = Ui.panel(ctx, true)
        p.gravity = Gravity.CENTER_HORIZONTAL
        p.addView(Ui.glowTitle(ctx, "📶 " + room.name, 22f), Ui.lp(Ui.WRAP))
        spinner = ProgressBar(ctx)
        spinner.isIndeterminate = true
        p.addView(spinner, LinearLayout.LayoutParams(Ui.dp(44f), Ui.dp(44f)).also { it.topMargin = Ui.dp(14f); it.gravity = Gravity.CENTER_HORIZONTAL })
        msg = Ui.text(ctx, "", 14f, Ui.TEXT)
        msg.gravity = Gravity.CENTER
        p.addView(msg, Ui.lp(topDp = 10f))
        retry = Ui.button(ctx, "⟳ " + tx("تلاش دوباره", "Retry"), Ui.CYAN, false, 15f) { connect() }
        p.addView(retry, Ui.lp(topDp = 12f))
        p.addView(Ui.button(ctx, tx("انصراف", "Cancel"), Ui.RED, false, 15f) { onBack() }, Ui.lp(topDp = 8f))
        root.addView(p, FrameLayout.LayoutParams(minOf(Ui.dp(420f), ctx.resources.displayMetrics.widthPixels - Ui.dp(32f)), Ui.WRAP, Gravity.CENTER))
        connect()
        return root
    }

    private fun connect() {
        msg.text = tx("در حال اتصال به ", "Connecting to ") + room.host + "…"
        msg.setTextColor(Ui.TEXT)
        spinner.visibility = View.VISIBLE
        retry.visibility = View.GONE
        MpHub.onLobby = { _ -> MpHub.onLobby = null; MpHub.onJoinFailed = null; host.replaceTop(MpLobbyScreen(host)) }
        MpHub.onJoinFailed = { code -> fail(mpJoinError(code), code != MpProto.J_KICKED && code != MpProto.J_VERSION) }
        val car = MpHub.ownedCar(save)
        try {
            val s = MpSession.join(BuildConfig.VERSION_CODE, MpHub.playerName(save), car, save.paintColor(car), GameData.cars.size, room, password)
            MpHub.attach(host, s)
        } catch (e: Exception) {
            fail(tx("خطای شبکه: ", "Network error: ") + (e.message ?: "?"), true)
        }
    }

    private fun fail(text: String, canRetry: Boolean) {
        msg.text = "⚠ $text"
        msg.setTextColor(0xFFFF8A3D.toInt())
        spinner.visibility = View.GONE
        retry.visibility = if (canRetry) View.VISIBLE else View.GONE
    }

    override fun onBack() { MpHub.onLobby = null; MpHub.onJoinFailed = null; MpHub.leave(); host.back() }
}

// =====================================================================================
/** Lobby: players (ready, ping, car), own car, ready / start, kick, settings, leave. */
class MpLobbyScreen(host: GameHost) : Screen(host) {
    override val dim = 0.5f
    private lateinit var players: LinearLayout
    private lateinit var info: TextView
    private lateinit var action: TextView
    private lateinit var hint: TextView
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val refresher = object : Runnable { override fun run() { MpHub.lobby?.let { update(it) }; handler.postDelayed(this, 1000) } }

    override fun build(): View {
        val sess = MpHub.session
        val v = page(sess?.settings?.name?.ifEmpty { null } ?: tx("لابی", "Lobby"), 900f) { col ->
            val wide = screenWidthDp >= 640f
            val left = Ui.vbox(ctx, Gravity.START)
            val right = Ui.vbox(ctx, Gravity.START)
            val pp = Ui.panel(ctx, true)
            pp.addView(Ui.text(ctx, "👥  " + tx("بازیکن‌ها", "Players"), 14f, Ui.CYAN, Ui.bold), Ui.lp())
            players = Ui.vbox(ctx, Gravity.START)
            pp.addView(players, Ui.lp(topDp = 6f))
            left.addView(pp, Ui.lp())

            val ip = Ui.panel(ctx, true, Ui.withAlpha(Ui.PINK, 0x66))
            info = Ui.text(ctx, "", 12.5f, Ui.TEXT)
            ip.addView(info, Ui.lp())
            if (sess?.online == true) {
                val code = sess.roomCode
                val cc = Ui.hbox(ctx)
                cc.background = Ui.gradient(Ui.withAlpha(Ui.YELLOW, 0x30), Ui.withAlpha(Ui.PINK, 0x22), Ui.withAlpha(Ui.YELLOW, 0x99), 14f, android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT)
                cc.setPadding(Ui.dp(12f), Ui.dp(8f), Ui.dp(12f), Ui.dp(8f))
                val cl = Ui.vbox(ctx, Gravity.START)
                cl.addView(Ui.text(ctx, "🌐 " + tx("کد اتاق آنلاین", "Online room code") + (if (sess.isHost && !sess.publicRoom) tx(" (خصوصی)", " (private)") else ""), 11.5f, Ui.DIM), Ui.lp())
                val big = Ui.text(ctx, codeLabel(code), 24f, Ui.YELLOW, Ui.black)
                big.letterSpacing = 0.12f
                cl.addView(big, Ui.lp())
                cc.addView(cl, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
                val sh = Ui.button(ctx, "📤", Ui.YELLOW, true, 16f) { OnlineHub.shareCode(host, code) }
                sh.setPadding(Ui.dp(14f), Ui.dp(6f), Ui.dp(14f), Ui.dp(6f)); sh.contentDescription = tx("ارسال کد", "Share code")
                cc.addView(sh)
                val cp = Ui.button(ctx, "📋", Ui.CYAN, false, 16f) { OnlineHub.copyCode(host, code) }
                cp.setPadding(Ui.dp(14f), Ui.dp(6f), Ui.dp(14f), Ui.dp(6f)); cp.contentDescription = tx("کپی کد", "Copy code")
                cc.addView(cp, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginStart = Ui.dp(6f) })
                ip.addView(cc, Ui.lp(topDp = 8f))
                if (sess.isHost) ip.addView(Ui.button(ctx, "⚙  " + tx("تنظیمات اتاق", "Room settings"), Ui.CYAN, false, 14f) { host.push(MpCreateScreen(host, true)) }, Ui.lp(topDp = 10f))
            } else if (sess?.isHost == true) {
                val ips = MpNet.localIpv4s()
                ip.addView(Ui.text(ctx, "📡 " + tx("IP این گوشی (برای ورود دستی): ", "This phone's IP (manual join): ") +
                    (if (ips.isEmpty()) tx("شبکه‌ای نیست", "no network") else ips.joinToString("  ") { mpIp(it) }), 12f, Ui.YELLOW).uiDir(), Ui.lp(topDp = 6f))
                ip.addView(Ui.button(ctx, "⚙  " + tx("تنظیمات اتاق", "Room settings"), Ui.CYAN, false, 14f) { host.push(MpCreateScreen(host, true)) }, Ui.lp(topDp = 10f))
            }
            right.addView(ip, Ui.lp())

            val cp = Ui.panel(ctx, true, Ui.withAlpha(Ui.YELLOW, 0x55))
            cp.addView(Ui.text(ctx, "🏎  " + tx("ماشین شما", "Your car"), 14f, Ui.YELLOW, Ui.bold), Ui.lp())
            cp.addView(carPicker(), Ui.lp(topDp = 6f))
            right.addView(cp, Ui.lp(topDp = 10f))
            val chat = Ui.panel(ctx, true, Ui.withAlpha(Ui.GREEN, 0x55))
            chat.addView(Ui.text(ctx, "💬  " + tx("پیام سریع", "Quick chat"), 14f, Ui.GREEN, Ui.bold), Ui.lp())
            chat.addView(MpChat.chips(ctx, host), Ui.lp(topDp = 6f))
            left.addView(chat, Ui.lp(topDp = 10f))

            col.addView(twoCols(ctx, wide, left, right), Ui.lp())
            hint = Ui.text(ctx, "", 12.5f, Ui.DIM)
            hint.gravity = Gravity.CENTER
            col.addView(hint, Ui.lp(topDp = 10f))
            val row = Ui.hbox(ctx)
            action = Ui.button(ctx, "", Ui.GREEN, true, 18f) { onAction() }
            row.addView(action, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            row.addView(Ui.button(ctx, tx("خروج", "Leave"), Ui.RED, false, 16f) { onBack() }, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginStart = Ui.dp(10f) })
            col.addView(row, Ui.lp(topDp = 8f))
        }
        MpHub.onLobby = { update(it) }
        MpHub.lobby?.let { update(it) } ?: run { info.text = tx("در حال دریافت اطلاعات اتاق…", "Loading the room…") }
        handler.post(refresher)
        return v
    }

    override fun onHidden() { handler.removeCallbacks(refresher); if (MpHub.onLobby != null) MpHub.onLobby = null }

    private fun carPicker(): View {
        val sess = MpHub.session
        val row = Ui.hbox(ctx)
        val owned = GameData.cars.indices.filter { save.isCarOwned(it) }
        val sel = sess?.localCar ?: MpHub.ownedCar(save)
        val views = ArrayList<TextView>()
        for (c in owned) {
            val b = Ui.button(ctx, str(GameData.cars[c].nameRes), if (c == sel) Ui.PINK else Ui.CYAN, c == sel, 12f) {}
            b.setOnClickListener {
                host.sfx(AudioEngine.SFX_CLICK)
                val s = MpHub.session ?: return@setOnClickListener
                s.setCar(c, save.paintColor(c))
                save.selectedCar = c
                for ((i, v) in views.withIndex()) {
                    val on = owned[i] == c
                    v.background = if (on) Ui.gradient(Ui.PINK, Ui.PINK, 0, 16f) else Ui.bg(Ui.withAlpha(Ui.CYAN, 0x22), Ui.CYAN, 16f, 1.6f)
                    v.setTextColor(if (on) Ui.BG else Ui.TEXT)
                }
            }
            b.setPadding(Ui.dp(12f), Ui.dp(7f), Ui.dp(12f), Ui.dp(7f))
            views.add(b)
            row.addView(b, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginEnd = Ui.dp(6f) })
        }
        val hs = HorizontalScrollView(ctx)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        return hs
    }

    fun update(st: LobbyState) {
        if (!::players.isInitialized) return
        val sess = MpHub.session ?: return
        val s = st.settings
        val time = if (s.timeLimit > 0) Lang.digits((s.timeLimit / 60).toString()) + tx(" دقیقه", " min") else tx("بدون محدودیت", "no limit")
        var t = "🎮 " + mpModeName(s.mode) + "   ⏱ " + time + "   👥 " + Lang.digits("${st.players.size}/${s.maxPlayers}") + "\n" +
            "📍 " + mpStartName(s.startPoint) + "   🚦 " + listOf(tx("بدون ترافیک", "no traffic"), tx("ترافیک کم", "light traffic"), tx("ترافیک عادی", "normal traffic"))[s.traffic] +
            "   " + (if (s.collisions && s.mode != MpProto.M_TRIAL) tx("💥 برخورد روشن", "💥 contact on") else tx("👻 بدون برخورد", "👻 no contact"))
        if (s.mode == MpProto.M_RACE || s.mode == MpProto.M_TRIAL) t += "   🏁 " + Lang.digits(s.checkpoints.toString()) + tx(" ایست", " checkpoints")
        t += "\n" + mpModeRule(s.mode)
        info.text = t
        players.removeAllViews()
        for (p in st.players.sortedBy { it.id }) {
            val row = Ui.hbox(ctx)
            row.setPadding(Ui.dp(6f), Ui.dp(6f), Ui.dp(6f), Ui.dp(6f))
            if (p.id == st.localId) row.background = Ui.bg(Ui.withAlpha(Ui.CYAN, 0x22), 0, 10f)
            val dot = View(ctx)
            dot.background = Ui.bg(if (p.connected) CityMapPainter.MP_COLORS[p.id % 4] else 0xFF777777.toInt(), 0, 6f)
            row.addView(dot, LinearLayout.LayoutParams(Ui.dp(12f), Ui.dp(12f)).also { it.marginEnd = Ui.dp(8f) })
            val col = Ui.vbox(ctx, Gravity.START)
            col.addView(Ui.text(ctx, (if (p.isHost) "👑 " else "") + p.name + (if (p.id == st.localId) tx(" (شما)", " (you)") else ""), 14f, Ui.TEXT, Ui.bold).uiDir(), Ui.lp())
            col.addView(Ui.text(ctx, str(GameData.cars[p.car.coerceIn(0, GameData.cars.size - 1)].nameRes) +
                (if (!p.isHost) "  •  " + Lang.digits(p.pingMs.toString()) + " ms" else ""), 11.5f, Ui.DIM), Ui.lp())
            row.addView(col, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val ready = p.isHost || p.ready
            row.addView(Ui.text(ctx, if (!p.connected) tx("قطع", "lost") else if (p.isHost) tx("میزبان", "host") else if (ready) "✓ " + tx("آماده", "ready") else tx("منتظر…", "not ready"),
                12.5f, if (!p.connected) Ui.DIM else if (ready) Ui.GREEN else Ui.YELLOW, Ui.bold))
            if (st.isHost && !p.isHost) {
                val k = Ui.button(ctx, "✕", Ui.RED, false, 12f) { host.confirm(tx("«${p.name}» از اتاق بیرون شود؟", "Remove “${p.name}” from the room?")) { MpHub.session?.kick(p.id) } }
                k.setPadding(Ui.dp(10f), Ui.dp(4f), Ui.dp(10f), Ui.dp(4f))
                k.contentDescription = tx("بیرون کردن", "Kick")
                row.addView(k, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginStart = Ui.dp(8f) })
            }
            players.addView(row, Ui.lp(topDp = 3f))
        }
        for (i in st.players.size until s.maxPlayers) players.addView(Ui.text(ctx, "○  " + tx("جای خالی", "open slot"), 12.5f, Ui.withAlpha(Ui.DIM, 0xAA)).also { it.setPadding(Ui.dp(8f), Ui.dp(6f), 0, Ui.dp(6f)) }, Ui.lp())
        // action button
        if (st.isHost) {
            val can = sess.canStart()
            action.text = "▶  " + tx("شروع بازی", "Start match")
            action.alpha = if (can) 1f else 0.45f
            hint.text = when {
                st.players.size < 2 -> tx("منتظر بازیکن دیگر… (حداقل ۲ نفر)", "Waiting for another player… (at least 2)")
                !can -> tx("منتظر آماده شدن همه…", "Waiting for everyone to be ready…")
                else -> tx("همه آماده‌اند!", "Everyone is ready!")
            }
        } else {
            val me = st.players.firstOrNull { it.id == st.localId }
            val ready = me?.ready == true
            action.text = if (ready) "✓  " + tx("آماده‌ام (لغو)", "Ready (cancel)") else "✋  " + tx("آماده‌ام", "I'm ready")
            action.alpha = 1f
            hint.text = if (st.inGame) tx("بازی در جریان است…", "A match is running…") else tx("وقتی همه آماده باشند میزبان بازی را شروع می‌کند.", "The host starts when everyone is ready.")
        }
    }

    private fun onAction() {
        val s = MpHub.session ?: return
        val st = MpHub.lobby ?: return
        if (s.isHost) {
            if (!s.startMatch()) host.toast(hint.text.toString(), Ui.YELLOW)
        } else {
            val me = st.players.firstOrNull { it.id == st.localId }
            s.setReady(me?.ready != true)
        }
    }

    override fun onBack() {
        val s = MpHub.session
        val msg = if (s?.isHost == true) tx("اتاق بسته شود؟ همه بازیکن‌ها خارج می‌شوند.", "Close the room? Everyone will be disconnected.") else tx("از اتاق خارج می‌شوید؟", "Leave the room?")
        host.confirm(msg) { host.leaveMultiplayer() }
    }
}

// =====================================================================================
/** In-match menu: the game keeps running (other players), so this never pauses the simulation. */
class MpPauseScreen(host: GameHost) : Screen(host) {
    override val dim = 0.4f
    override fun build(): View {
        val root = FrameLayout(ctx)
        val p = Ui.panel(ctx, true, Ui.withAlpha(Ui.CYAN, 0x88))
        p.gravity = Gravity.CENTER_HORIZONTAL
        p.addView(Ui.glowTitle(ctx, "📶 " + str(R.string.menu_multiplayer), 24f), Ui.lp(Ui.WRAP))
        p.addView(Ui.text(ctx, tx("بازی متوقف نمی‌شود؛ ماشین شما ترمز می‌کند.", "The match keeps running; your car brakes."), 12f, Ui.DIM).also { it.gravity = Gravity.CENTER }, Ui.lp(topDp = 4f))
        val m = host.gameWorld.mp
        if (m != null) {
            for ((i, s) in m.standings().withIndex()) {
                p.addView(Ui.text(ctx, Lang.digits((i + 1).toString()) + ".  " + s.name + (if (s.local) tx(" (شما)", " (you)") else "") +
                    (if (!s.connected) tx("  — قطع", "  — lost") else "  —  " + Lang.digits(s.ping.toString()) + " ms"), 13f, if (s.local) Ui.CYAN else Ui.TEXT).uiDir(), Ui.lp(topDp = 4f))
            }
        }
        p.addView(MpChat.chips(ctx, host), Ui.lp(topDp = 10f))
        p.addView(Ui.button(ctx, str(R.string.resume), Ui.GREEN, true, 18f) { host.resumeRace() }, Ui.lp(topDp = 12f))
        val sess = MpHub.session
        if (sess?.isHost == true) p.addView(Ui.button(ctx, "🏁  " + tx("پایان بازی و نمایش نتایج", "End match & show results"), Ui.YELLOW, false, 15f) {
            host.confirm(tx("بازی برای همه تمام شود؟", "End the match for everyone?")) { sess.endMatchNow() }
        }, Ui.lp(topDp = 10f))
        p.addView(Ui.button(ctx, str(R.string.menu_settings), Ui.CYAN, false, 15f) { host.push(SettingsScreen(host)) }, Ui.lp(topDp = 10f))
        p.addView(Ui.button(ctx, if (sess?.isHost == true) tx("بستن اتاق", "Close room") else tx("خروج از اتاق", "Leave room"), Ui.RED, false, 15f) {
            host.confirm(if (sess?.isHost == true) tx("اتاق بسته شود؟ همه بازیکن‌ها به منو برمی‌گردند.", "Close the room? Everyone returns to the menu.") else tx("از بازی خارج می‌شوید؟", "Leave the match?")) { host.leaveMultiplayer() }
        }, Ui.lp(topDp = 10f))
        val scroll = ScrollView(ctx)
        scroll.isFillViewport = true
        val holder = FrameLayout(ctx)
        holder.addView(p, FrameLayout.LayoutParams(minOf(Ui.dp(360f), ctx.resources.displayMetrics.widthPixels - Ui.dp(32f)), Ui.WRAP, Gravity.CENTER))
        scroll.addView(holder, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        root.addView(scroll, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        return root
    }

    override fun onBack() = host.resumeRace()
}

// =====================================================================================
/** Final ranking sent by the host. */
class MpResultsScreen(host: GameHost, private val r: MpResults, private val coins: Int) : Screen(host) {
    override val dim = 0.55f
    override fun build(): View = page("🏁 " + tx("نتایج", "Results") + " — " + mpModeName(r.mode), 620f) { col ->
        val myId = MpHub.session?.localId ?: -1
        val p = Ui.panel(ctx, true, Ui.withAlpha(Ui.YELLOW, 0x88))
        val racing = r.mode == MpProto.M_RACE || r.mode == MpProto.M_TRIAL
        for (e in r.entries.sortedBy { it.rank }) {
            val row = Ui.hbox(ctx)
            row.setPadding(Ui.dp(8f), Ui.dp(8f), Ui.dp(8f), Ui.dp(8f))
            if (e.id == myId) row.background = Ui.bg(Ui.withAlpha(Ui.CYAN, 0x26), 0, 10f)
            val medal = when (e.rank) { 1 -> "🥇"; 2 -> "🥈"; 3 -> "🥉"; else -> Lang.digits(e.rank.toString()) + "." }
            row.addView(Ui.text(ctx, medal, 20f), LinearLayout.LayoutParams(Ui.dp(40f), Ui.WRAP))
            val c = Ui.vbox(ctx, Gravity.START)
            c.addView(Ui.text(ctx, e.name + (if (e.id == myId) tx(" (شما)", " (you)") else ""), 15f, Ui.TEXT, Ui.bold).uiDir(), Ui.lp())
            c.addView(Ui.text(ctx, str(GameData.cars[e.car.coerceIn(0, GameData.cars.size - 1)].nameRes) + (if (!e.connected) tx("  •  قطع شد", "  •  disconnected") else ""), 11.5f, Ui.DIM), Ui.lp())
            row.addView(c, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            val v = when {
                racing -> if (e.finished) { val t = e.finishMs; Lang.digits("${t / 60000}:" + "%02d".format((t / 1000) % 60) + "." + (t % 1000) / 100) } else tx("نرسید", "DNF")
                r.mode == MpProto.M_TAXI -> Lang.num(e.score.toInt()) + " 🪙"
                r.mode == MpProto.M_DRIFT -> Lang.num(e.score.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) + tx(" امتیاز", " pts")
                else -> Lang.digits(((e.score / 100) / 10f).toString()) + tx(" کیلومتر", " km")
            }
            row.addView(Ui.text(ctx, v, 15f, if (e.rank == 1) Ui.YELLOW else Ui.TEXT, Ui.bold))
            p.addView(row, Ui.lp(topDp = 3f))
        }
        col.addView(p, Ui.lp())
        val note = if (coins > 0) "●  +" + Lang.num(coins) + tx(" سکه (فقط در ذخیره همین گوشی)", " coins (saved on this phone only)")
            else tx("جایزه سکه فقط برای بازی‌های بیش از ۴۵ ثانیه با حداقل ۲ نفر.", "Coins are only paid for matches over 45 s with at least 2 players.")
        col.addView(Ui.text(ctx, note, 13f, if (coins > 0) Ui.YELLOW else Ui.DIM).also { it.gravity = Gravity.CENTER }, Ui.lp(topDp = 10f))
        if (coins > 0) refreshCoins()
        val open = MpHub.session?.closed == false
        col.addView(Ui.button(ctx, if (open) "↩  " + tx("بازگشت به لابی", "Back to lobby") else tx("ادامه", "Continue"), Ui.GREEN, true, 17f) { host.back() }, Ui.lp(topDp = 12f))
        staggerIn(col, 0L, 16f)
    }
}

// =====================================================================================
/** Why the session ended. */
class MpMessageScreen(host: GameHost, private val reason: Int) : Screen(host) {
    override val dim = 0.6f
    override fun build(): View {
        val root = FrameLayout(ctx)
        val p = Ui.panel(ctx, true, Ui.withAlpha(Ui.RED, 0x88))
        p.gravity = Gravity.CENTER_HORIZONTAL
        p.addView(Ui.glowTitle(ctx, "📶", 34f), Ui.lp(Ui.WRAP))
        p.addView(Ui.text(ctx, mpReasonText(reason), 15f, Ui.TEXT).also { it.gravity = Gravity.CENTER }, Ui.lp(topDp = 8f))
        p.addView(Ui.text(ctx, tx("پیشرفت و سکه‌های شما دست‌نخورده باقی مانده است.", "Your progress and coins are untouched."), 12f, Ui.DIM).also { it.gravity = Gravity.CENTER }, Ui.lp(topDp = 6f))
        p.addView(Ui.button(ctx, tx("باشه", "OK"), Ui.CYAN, true, 17f) { host.back() }, Ui.lp(topDp = 14f))
        root.addView(p, FrameLayout.LayoutParams(minOf(Ui.dp(440f), ctx.resources.displayMetrics.widthPixels - Ui.dp(32f)), Ui.WRAP, Gravity.CENTER))
        host.sfx(AudioEngine.SFX_HIT)
        return root
    }
}

/** text follows the UI direction (RTL in Persian) even when it starts with a Latin name */
internal fun TextView.uiDir(): TextView = apply {
    textDirection = if (Lang.isFa) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
}

/** an IPv4 address shown as an isolated left-to-right run with Latin digits */
internal fun mpIp(ip: String): String = "\u2066" + ip + "\u2069"

/** Persian / Arabic-Indic digits and separators typed on a Persian keyboard → ASCII */
internal fun mpAsciiDigits(s: String): String = buildString(s.length) {
    for (c in s) append(when (c) {
        in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
        in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
        '\u066B', '\u066C', '\u060C', ',' -> '.'
        else -> c
    })
}

// =====================================================================================
/** v3 quick chat: eight predefined messages (no free text — nothing to moderate, works in any language). */
object MpChat {
    private val FA = arrayOf("👋 سلام!", "🔥 بزن بریم!", "👍 آماده‌ام", "⏳ صبر کن", "😂 هاها", "😎 دمت گرم", "🏁 دوباره؟", "💥 ای بابا!")
    private val EN = arrayOf("👋 Hi!", "🔥 Let's go!", "👍 Ready", "⏳ Wait", "😂 Haha", "😎 GG", "🏁 Again?", "💥 Oops!")
    fun text(i: Int): String = (if (Lang.isFa) FA else EN).getOrElse(i) { "?" }

    /** v3.1: last message per player id, shown as a bubble above that player's car for a few seconds */
    private val lastMsg = IntArray(16) { -1 }
    private val lastAt = LongArray(16)
    const val BUBBLE_MS = 4000L
    fun heard(id: Int, msg: Int) { if (id in lastMsg.indices) { lastMsg[id] = msg; lastAt[id] = android.os.SystemClock.uptimeMillis() } }
    /** message index of a live bubble for player [id], or -1 */
    fun bubble(id: Int, now: Long): Int = if (id in lastMsg.indices && lastMsg[id] >= 0 && now - lastAt[id] < BUBBLE_MS) lastMsg[id] else -1
    fun bubbleAge(id: Int, now: Long): Long = if (id in lastAt.indices) now - lastAt[id] else Long.MAX_VALUE
    fun clearBubbles() { lastMsg.fill(-1) }

    /** wrapping rows of chat chips; each tap sends the message to the room */
    fun chips(ctx: android.content.Context, host: GameHost): View {
        val col = Ui.vbox(ctx, Gravity.START)
        var row: LinearLayout? = null
        for (i in 0 until MpProto.CHAT_COUNT) {
            if (i % 4 == 0) { row = Ui.hbox(ctx); col.addView(row, Ui.lp(topDp = if (i == 0) 0f else 6f)) }
            val b = Ui.text(ctx, text(i), 11f, Ui.TEXT, Ui.bold)
            b.gravity = Gravity.CENTER
            b.isSingleLine = true
            b.ellipsize = android.text.TextUtils.TruncateAt.END
            b.setPadding(Ui.dp(4f), Ui.dp(7f), Ui.dp(4f), Ui.dp(7f))
            b.background = Ui.gradient(Ui.withAlpha(Ui.GREEN, 0x26), Ui.withAlpha(0xFF0D1424.toInt(), 0xD0), Ui.withAlpha(Ui.GREEN, 0x77), 14f)
            b.isClickable = true
            b.setOnClickListener { Ui.onClickSound?.invoke(); MpHub.session?.sendChat(i) }
            Ui.pressable(b)
            row!!.addView(b, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { if (i % 4 > 0) it.marginStart = Ui.dp(5f) })
        }
        return col
    }
}
