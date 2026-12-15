package com.amin.racing3d.ui

import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.amin.racing3d.core.Lang
import com.amin.racing3d.core.account.AccountClient

private fun tx(fa: String, en: String) = if (Lang.isFa) fa else en

/**
 * "حساب کاربری": create an account (username, name, e-mail, optional phone, password), log in on
 * any phone, cloud save, messages from the game admin. Native views, RTL in Persian.
 */
class AccountScreen(host: GameHost) : Screen(host) {
    override val dim = 0.8f
    private val acc = AccountClient(save)
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private lateinit var spinner: ProgressBar
    private var busy = false
    private var tab = 0          // logged out: 0 create, 1 login, 2 forgot password
    private var emailEnabled = false
    /** login waiting for "which save do you keep?" */
    private var pendingLogin: Pair<String, String>? = null

    override fun build(): View = page(tx("حساب کاربری", "Account"), 640f) { col ->
        acc.appCtx = ctx.applicationContext
        val stRow = Ui.hbox(ctx, Gravity.CENTER)
        spinner = ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall)
        spinner.isIndeterminate = true; spinner.visibility = View.GONE
        stRow.addView(spinner, LinearLayout.LayoutParams(Ui.dp(22f), Ui.dp(22f)).also { it.marginEnd = Ui.dp(8f) })
        status = Ui.text(ctx, "", 13f, Ui.DIM, Ui.bold)
        status.gravity = Gravity.CENTER
        stRow.addView(status, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        body = Ui.vbox(ctx, Gravity.START)
        col.addView(body, Ui.lp())
        col.addView(stRow, Ui.lp(topDp = 10f))
        render()
        acc.config { r -> if (r.ok) { emailEnabled = r.data!!.optBoolean("email"); if (!acc.loggedIn && tab != 2) render() } }
        if (acc.loggedIn) doSync(false)
    }

    // ------------------------------------------------------------------ helpers
    private fun field(hint: String, type: Int, ltr: Boolean = true, max: Int = 60): EditText {
        val e = EditText(ctx)
        e.hint = hint
        e.setHintTextColor(Ui.withAlpha(Ui.DIM, 0xAA))
        e.setTextColor(Ui.TEXT)
        e.textSize = 15f
        e.isSingleLine = true
        e.inputType = type
        e.imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        e.filters = arrayOf(InputFilter.LengthFilter(max))
        if (ltr) { e.layoutDirection = View.LAYOUT_DIRECTION_LTR; e.textDirection = View.TEXT_DIRECTION_LTR }
        e.background = Ui.bg(0xFF0A1020.toInt(), Ui.withAlpha(Ui.CYAN, 0x66), 12f, 1.2f)
        e.setPadding(Ui.dp(12f), Ui.dp(9f), Ui.dp(12f), Ui.dp(9f))
        e.contentDescription = hint
        return e
    }
    private val tText = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    private val tName = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
    private val tEmail = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
    private val tPhone = InputType.TYPE_CLASS_PHONE
    private val tPass = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    private val tCode = InputType.TYPE_CLASS_NUMBER

    private fun label(s: String) = Ui.text(ctx, s, 11.5f, Ui.DIM, Ui.bold).also { it.setPadding(Ui.dp(4f), Ui.dp(8f), Ui.dp(4f), Ui.dp(3f)) }

    private fun setBusy(b: Boolean, msg: String = "") {
        busy = b
        spinner.visibility = if (b) View.VISIBLE else View.GONE
        status.text = msg; status.setTextColor(Ui.DIM)
    }
    private fun fail(r: AccountClient.Result) {
        setBusy(false)
        status.text = "⚠ " + r.message(Lang.isFa); status.setTextColor(Ui.RED)
        host.sfx(com.amin.racing3d.audio.AudioEngine.SFX_HIT)
    }
    private fun ok(msg: String) {
        setBusy(false)
        status.text = "✓ $msg"; status.setTextColor(Ui.GREEN)
    }
    /** the save was replaced (cloud / admin reset): everything on screen and in the 3D scene must reload */
    private fun afterReload() {
        if (acc.reloaded) {
            acc.reloaded = false
            host.toast(tx("☁ پیشرفت بازی از حساب بارگذاری شد", "☁ Progress loaded from your account"), Ui.GREEN)
            host.replaceAll(MainMenuScreen(host)); host.push(AccountScreen(host))
        }
    }

    // ------------------------------------------------------------------ pages
    private fun render() {
        body.removeAllViews()
        if (acc.banned) {
            val until = if (acc.banUntil > 0) tx(" تا ", " until ") + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(acc.banUntil)) else tx(" (دائمی)", " (permanent)")
            val b = Ui.panel(ctx, true, Ui.withAlpha(Ui.RED, 0xAA))
            b.addView(Ui.text(ctx, "⛔ " + tx("این حساب مسدود شده است", "This account is blocked") + until, 14f, Ui.RED, Ui.bold), Ui.lp())
            if (acc.banReason.isNotBlank()) b.addView(Ui.text(ctx, tx("دلیل: ", "Reason: ") + acc.banReason, 12.5f, Ui.TEXT), Ui.lp(topDp = 4f))
            b.addView(Ui.text(ctx, tx("بازی آفلاین کار می‌کند، اما کد هدیه و ذخیرهٔ ابری تا رفع مسدودیت بسته است.", "Offline play still works; gift codes and cloud save are closed until the block ends."), 11.5f, Ui.DIM), Ui.lp(topDp = 4f))
            body.addView(b, Ui.lp(bottomDp = 10f))
        }
        if (acc.loggedOutRemotely && !acc.loggedIn) {
            body.addView(Ui.text(ctx, "🔑 " + tx("رمز حساب تغییر کرد یا از همهٔ دستگاه‌ها خارج شدی؛ دوباره وارد شو.", "Your password changed or you were logged out everywhere; log in again."), 12.5f, Ui.YELLOW, Ui.bold), Ui.lp(bottomDp = 8f))
        }
        if (pendingLogin != null) { renderChoose(); return }
        if (acc.loggedIn) renderProfile() else renderLoggedOut()
    }

    private fun renderLoggedOut() {
        val intro = Ui.panel(ctx, true, Ui.withAlpha(Ui.CYAN, 0x66))
        intro.addView(Ui.text(ctx, "👤 " + tx("با حساب کاربری، پیشرفتت (سکه، ماشین‌ها، ارتقاها، داستان) روی سرور ذخیره می‌شود و با نصب دوباره، گوشی جدید یا آپدیت‌های بزرگ از بین نمی‌رود.",
            "With an account your progress (coins, cars, upgrades, story) is saved on the server and survives a reinstall, a new phone or big updates."), 12.5f, Ui.TEXT), Ui.lp())
        body.addView(intro, Ui.lp())
        val tabs = Ui.segmented(ctx, listOf(tx("ساخت حساب", "Create account"), tx("ورود", "Log in"), tx("فراموشی رمز", "Forgot password")), tab, Ui.PINK) { tab = it; render() }
        body.addView(tabs, Ui.lp(topDp = 10f))
        when (tab) {
            0 -> renderCreate()
            1 -> renderLogin()
            else -> renderForgot()
        }
    }

    private fun renderCreate() {
        val user = field(tx("نام کاربری (انگلیسی، مثل amin_1405)", "Username (e.g. amin_1405)"), tText, max = 20)
        val name = field(tx("نام شما", "Your name"), tName, ltr = false, max = 40)
        val email = field("email@example.com", tEmail, max = 120)
        val phone = field(tx("شمارهٔ موبایل (اختیاری)", "Phone number (optional)"), tPhone, max = 16)
        val pass = field(tx("رمز عبور (حداقل ۸ حرف)", "Password (min. 8 characters)"), tPass, max = 64)
        val pass2 = field(tx("تکرار رمز عبور", "Repeat password"), tPass, max = 64)
        body.addView(label(tx("نام کاربری", "Username")), Ui.lp()); body.addView(user, Ui.lp())
        body.addView(label(tx("نام", "Name")), Ui.lp()); body.addView(name, Ui.lp())
        body.addView(label(tx("ایمیل", "E-mail")), Ui.lp()); body.addView(email, Ui.lp())
        body.addView(label(tx("موبایل (اختیاری)", "Phone (optional)")), Ui.lp()); body.addView(phone, Ui.lp())
        body.addView(label(tx("رمز عبور", "Password")), Ui.lp()); body.addView(pass, Ui.lp()); body.addView(pass2, Ui.lp(topDp = 6f))
        body.addView(Ui.text(ctx, tx("🔒 رمز فقط به‌صورت رمزنگاری‌شدهٔ یک‌طرفه ذخیره می‌شود. ایمیل و شماره رمزگذاری‌شده نگه داشته می‌شود و فقط برای بازیابی حساب است.",
            "🔒 Your password is stored only as a one-way hash. E-mail and phone are stored encrypted and only used to recover the account."), 10.5f, Ui.DIM), Ui.lp(topDp = 8f))
        body.addView(Ui.button(ctx, tx("ساخت حساب و ذخیرهٔ پیشرفت", "Create account & save progress"), Ui.PINK, true, 16f) {
            if (busy) return@button
            val u = user.text.toString().trim().lowercase()
            when {
                !Regex("^[a-z0-9_]{3,20}$").matches(u) -> { status.text = tx("نام کاربری: ۳ تا ۲۰ حرف انگلیسی، عدد یا _", "Username: 3-20 letters, digits or _"); status.setTextColor(Ui.RED); return@button }
                name.text.isBlank() -> { status.text = tx("نام را وارد کن", "Enter your name"); status.setTextColor(Ui.RED); return@button }
                !email.text.contains('@') -> { status.text = tx("ایمیل معتبر نیست", "Invalid e-mail"); status.setTextColor(Ui.RED); return@button }
                pass.text.length < 8 -> { status.text = tx("رمز باید حداقل ۸ حرف باشد", "Password: at least 8 characters"); status.setTextColor(Ui.RED); return@button }
                pass.text.toString() != pass2.text.toString() -> { status.text = tx("تکرار رمز یکی نیست", "Passwords do not match"); status.setTextColor(Ui.RED); return@button }
            }
            setBusy(true, tx("در حال ساخت حساب…", "Creating account…"))
            acc.register(u, name.text.toString().trim(), email.text.toString().trim(), phone.text.toString().trim(), pass.text.toString()) { r ->
                if (r.ok) { acc.clearLoggedOutRemotely(); host.sfx(com.amin.racing3d.audio.AudioEngine.SFX_COIN); ok(tx("حساب ساخته شد و پیشرفتت ذخیره شد", "Account created and progress saved")); render() } else fail(r)
            }
        }, Ui.lp(topDp = 12f))
    }

    private fun renderLogin() {
        val login = field(tx("نام کاربری یا ایمیل", "Username or e-mail"), tEmail, max = 120)
        val pass = field(tx("رمز عبور", "Password"), tPass, max = 64)
        body.addView(label(tx("نام کاربری یا ایمیل", "Username or e-mail")), Ui.lp()); body.addView(login, Ui.lp())
        body.addView(label(tx("رمز عبور", "Password")), Ui.lp()); body.addView(pass, Ui.lp())
        body.addView(Ui.button(ctx, tx("ورود", "Log in"), Ui.CYAN, true, 16f) {
            if (busy) return@button
            doLogin(login.text.toString().trim(), pass.text.toString(), null)
        }, Ui.lp(topDp = 12f))
    }

    private fun doLogin(l: String, pw: String, keepLocal: Boolean?) {
        if (l.isEmpty() || pw.isEmpty()) { status.text = tx("نام کاربری و رمز را وارد کن", "Enter username and password"); status.setTextColor(Ui.RED); return }
        setBusy(true, tx("در حال ورود…", "Logging in…"))
        acc.login(l, pw, keepLocal) { r ->
            when {
                r.ok -> { pendingLogin = null; acc.clearLoggedOutRemotely(); ok(tx("وارد شدی", "Logged in")); render(); afterReload() }
                r.error == "CHOOSE" -> { setBusy(false); pendingLogin = l to pw; render() }
                else -> fail(r)
            }
        }
    }

    private fun renderChoose() {
        val (l, pw) = pendingLogin!!
        val p = Ui.panel(ctx, true, Ui.withAlpha(Ui.YELLOW, 0xAA))
        p.addView(Ui.text(ctx, "☁ " + tx("هم روی این گوشی پیشرفت داری و هم در حساب. کدام را نگه داریم؟", "You have progress on this phone AND in your account. Which one do you keep?"), 14f, Ui.TEXT, Ui.bold), Ui.lp())
        p.addView(Ui.text(ctx, tx("گزینه‌ای که انتخاب نکنی جایگزین می‌شود (نسخهٔ قبلی ذخیرهٔ ابری ۲۰ نسخه نگه داشته می‌شود و مدیر می‌تواند برگرداند).",
            "The other one is replaced (the server keeps the last 20 cloud versions; the admin can restore them)."), 11.5f, Ui.DIM), Ui.lp(topDp = 4f))
        p.addView(Ui.button(ctx, tx("☁ پیشرفت حساب (سرور)", "☁ Account progress (server)"), Ui.CYAN, true, 15f) { doLogin(l, pw, false) }, Ui.lp(topDp = 10f))
        p.addView(Ui.button(ctx, tx("📱 پیشرفت همین گوشی", "📱 This phone's progress"), Ui.PINK, false, 15f) { doLogin(l, pw, true) }, Ui.lp(topDp = 8f))
        p.addView(Ui.button(ctx, tx("انصراف", "Cancel"), Ui.DIM, false, 13f) { pendingLogin = null; render() }, Ui.lp(topDp = 8f))
        body.addView(p, Ui.lp(topDp = 6f))
    }

    private var resetStep = 0
    private var resetEmail = ""
    private fun renderForgot() {
        if (!emailEnabled) {
            body.addView(Ui.text(ctx, tx("بازیابی با ایمیل هنوز روی سرور فعال نشده است. به پشتیبانی بازی پیام بده؛ مدیر می‌تواند از پنل برایت رمز جدید بگذارد.",
                "E-mail recovery is not enabled on the server yet. Contact the game support; the admin can set a new password for you."), 12.5f, Ui.YELLOW), Ui.lp(topDp = 10f))
            return
        }
        val email = field("email@example.com", tEmail, max = 120)
        if (resetStep == 0) {
            body.addView(label(tx("ایمیل حساب", "Account e-mail")), Ui.lp()); body.addView(email, Ui.lp())
            body.addView(Ui.button(ctx, tx("ارسال کد بازیابی", "Send recovery code"), Ui.CYAN, true, 15f) {
                if (busy) return@button
                resetEmail = email.text.toString().trim()
                setBusy(true, tx("در حال ارسال…", "Sending…"))
                acc.requestReset(resetEmail) { r -> if (r.ok) { resetStep = 1; ok(tx("اگر این ایمیل حساب داشته باشد، کد ۶ رقمی فرستاده شد", "If this e-mail has an account, a 6-digit code was sent")); render() } else fail(r) }
            }, Ui.lp(topDp = 10f))
        } else {
            val code = field(tx("کد ۶ رقمی", "6-digit code"), tCode, max = 6)
            val pass = field(tx("رمز جدید (حداقل ۸ حرف)", "New password (min. 8)"), tPass, max = 64)
            body.addView(Ui.text(ctx, resetEmail, 12f, Ui.DIM), Ui.lp(topDp = 8f))
            body.addView(label(tx("کد", "Code")), Ui.lp()); body.addView(code, Ui.lp())
            body.addView(label(tx("رمز جدید", "New password")), Ui.lp()); body.addView(pass, Ui.lp())
            body.addView(Ui.button(ctx, tx("تغییر رمز", "Change password"), Ui.PINK, true, 15f) {
                if (busy) return@button
                setBusy(true)
                acc.resetPassword(resetEmail, code.text.toString(), pass.text.toString()) { r -> if (r.ok) { resetStep = 0; tab = 1; ok(tx("رمز عوض شد؛ حالا وارد شو", "Password changed; now log in")); render() } else fail(r) }
            }, Ui.lp(topDp = 10f))
        }
    }

    private fun renderProfile() {
        val card = Ui.panel(ctx, true, Ui.withAlpha(Ui.CYAN, 0x88))
        val head = Ui.hbox(ctx)
        val av = Ui.text(ctx, (acc.displayName.firstOrNull() ?: acc.username?.firstOrNull() ?: '?').uppercase(), 24f, Ui.BG, Ui.black)
        av.gravity = Gravity.CENTER
        av.background = Ui.gradient(Ui.CYAN, Ui.PINK, 0, 30f)
        head.addView(av, LinearLayout.LayoutParams(Ui.dp(52f), Ui.dp(52f)))
        val names = Ui.vbox(ctx, Gravity.START)
        names.setPaddingRelative(Ui.dp(12f), 0, 0, 0)
        names.addView(Ui.text(ctx, acc.displayName.ifBlank { acc.username ?: "" }, 18f, Ui.TEXT, Ui.black))
        names.addView(Ui.text(ctx, "@" + acc.username + "   " + if (acc.emailVerified) tx("✅ ایمیل تأیید شده", "✅ e-mail verified") else tx("ایمیل تأیید نشده", "e-mail not verified"), 11.5f, Ui.DIM))
        head.addView(names, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        card.addView(head, Ui.lp())
        val sync = if (acc.lastSync > 0) java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(acc.lastSync)) else "—"
        card.addView(Ui.text(ctx, "☁ " + tx("آخرین ذخیرهٔ ابری: ", "Last cloud save: ") + sync + tx("   ·   نسخهٔ ", "   ·   version ") + Lang.num(acc.saveVersion), 12f, Ui.TEXT), Ui.lp(topDp = 10f))
        card.addView(Ui.button(ctx, "⟳ " + tx("همگام‌سازی الان", "Sync now"), Ui.CYAN, true, 15f) { doSync(true) }, Ui.lp(topDp = 10f))
        body.addView(card, Ui.lp())

        if (acc.conflict) {
            val c = Ui.panel(ctx, true, Ui.withAlpha(Ui.YELLOW, 0xAA))
            c.addView(Ui.text(ctx, "⚠ " + tx("روی گوشی دیگری با همین حساب بازی کرده‌ای و ذخیرهٔ سرور جدیدتر است. کدام را نگه داریم؟", "You played on another phone with this account and the server save is newer. Which one do you keep?"), 13f, Ui.TEXT, Ui.bold), Ui.lp())
            c.addView(Ui.button(ctx, tx("☁ نسخهٔ سرور (گوشی دیگر)", "☁ Server version (other phone)"), Ui.CYAN, true, 14f) { resolve(false) }, Ui.lp(topDp = 8f))
            c.addView(Ui.button(ctx, tx("📱 نسخهٔ همین گوشی", "📱 This phone's version"), Ui.PINK, false, 14f) { resolve(true) }, Ui.lp(topDp = 6f))
            body.addView(c, Ui.lp(topDp = 10f))
        }

        // messages from the game
        val msgs = acc.messages()
        if (msgs.isNotEmpty()) {
            body.addView(sectionTitle("💬 " + tx("پیام‌های بازی", "Messages from the game")), Ui.lp())
            for (m in msgs.take(10)) {
                val mp = Ui.panel(ctx, true, Ui.withAlpha(Ui.PINK, 0x55))
                if (m.title.isNotBlank()) mp.addView(Ui.text(ctx, m.title, 13.5f, Ui.TEXT, Ui.bold), Ui.lp())
                if (m.body.isNotBlank()) mp.addView(Ui.text(ctx, m.body, 12.5f, Ui.TEXT), Ui.lp(topDp = 2f))
                mp.addView(Ui.text(ctx, java.text.DateFormat.getDateInstance().format(java.util.Date(m.at)), 10f, Ui.DIM), Ui.lp(topDp = 2f))
                body.addView(mp, Ui.lp(bottomDp = 6f))
            }
            acc.markMessagesRead()
        }

        // profile actions
        body.addView(sectionTitle(tx("تنظیمات حساب", "Account settings")), Ui.lp())
        val nm = field(tx("نام جدید", "New name"), tName, ltr = false, max = 40)
        nm.setText(acc.displayName)
        val nameRow = Ui.hbox(ctx)
        nameRow.addView(nm, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        nameRow.addView(Ui.button(ctx, tx("ذخیره", "Save"), Ui.CYAN, false, 13f) {
            if (busy) return@button
            setBusy(true); acc.updateName(nm.text.toString().trim()) { r -> if (r.ok) { ok(tx("نام ذخیره شد", "Name saved")); render() } else fail(r) }
        }, LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP).also { it.marginStart = Ui.dp(8f) })
        body.addView(nameRow, Ui.lp())

        val old = field(tx("رمز فعلی", "Current password"), tPass, max = 64)
        val nw = field(tx("رمز جدید (حداقل ۸ حرف)", "New password (min. 8)"), tPass, max = 64)
        body.addView(old, Ui.lp(topDp = 10f)); body.addView(nw, Ui.lp(topDp = 6f))
        body.addView(Ui.button(ctx, tx("تغییر رمز", "Change password"), Ui.CYAN, false, 13f) {
            if (busy) return@button
            if (nw.text.length < 8) { status.text = tx("رمز جدید حداقل ۸ حرف", "New password: min. 8"); status.setTextColor(Ui.RED); return@button }
            setBusy(true); acc.changePassword(old.text.toString(), nw.text.toString()) { r -> if (r.ok) { old.setText(""); nw.setText(""); ok(tx("رمز عوض شد", "Password changed")) } else fail(r) }
        }, Ui.lp(topDp = 6f))

        if (emailEnabled && !acc.emailVerified) {
            body.addView(sectionTitle(tx("تأیید ایمیل", "Verify e-mail")), Ui.lp())
            val em = field("email@example.com", tEmail, max = 120)
            val code = field(tx("کد ۶ رقمی", "6-digit code"), tCode, max = 6)
            body.addView(em, Ui.lp())
            body.addView(Ui.button(ctx, tx("ارسال کد تأیید", "Send code"), Ui.CYAN, false, 13f) {
                if (busy) return@button
                setBusy(true); acc.sendVerifyEmail(em.text.toString().trim()) { r -> if (r.ok) ok(tx("کد فرستاده شد؛ صندوق ایمیل (و اسپم) را ببین", "Code sent; check your inbox (and spam)")) else fail(r) }
            }, Ui.lp(topDp = 6f))
            body.addView(code, Ui.lp(topDp = 6f))
            body.addView(Ui.button(ctx, tx("تأیید", "Verify"), Ui.GREEN, false, 13f) {
                if (busy) return@button
                setBusy(true); acc.verifyEmail(code.text.toString()) { r -> if (r.ok) { ok(tx("ایمیل تأیید شد", "E-mail verified")); render() } else fail(r) }
            }, Ui.lp(topDp = 6f))
        }

        body.addView(Ui.text(ctx, tx("شناسهٔ بازیکن: ", "Player id: ") + "\u2066" + (acc.playerId ?: "—") + "\u2069", 10.5f, Ui.DIM), Ui.lp(topDp = 14f))
        body.addView(Ui.button(ctx, tx("خروج از حساب", "Log out"), Ui.RED, false, 13f) {
            host.confirm(tx("از حساب خارج شوی؟ پیشرفت روی این گوشی می‌ماند و قبلش در حساب ذخیره می‌شود.", "Log out? Your progress stays on this phone and is saved to the account first.")) {
                setBusy(true); acc.logout { r -> if (r.ok) { ok(tx("خارج شدی", "Logged out")); tab = 1; render() } else fail(r) }
            }
        }, Ui.lp(topDp = 8f))
    }

    private fun resolve(keepLocal: Boolean) {
        if (busy) return
        setBusy(true)
        acc.resolveConflict(keepLocal) { r -> if (r.ok) { ok(tx("انجام شد", "Done")); render(); afterReload() } else fail(r) }
    }

    private fun doSync(manual: Boolean) {
        if (busy) return
        setBusy(true, tx("همگام‌سازی…", "Syncing…"))
        acc.sync { r ->
            val applied = r.data?.optJSONArray("applied")
            if (r.ok) {
                if (applied != null && applied.length() > 0) {
                    val sb = StringBuilder()
                    for (i in 0 until applied.length()) { val o = applied.optJSONObject(i) ?: continue; sb.append(o.optString("i")).append(' ').append(if (Lang.isFa) o.optString("fa") else o.optString("en")).append('\n') }
                    host.toast(sb.toString().trim(), Ui.YELLOW)
                }
                ok(if (manual) tx("ذخیره شد", "Saved") else "")
                if (!manual) status.text = ""
            } else if (r.error == "SAVE_CONFLICT") setBusy(false) else if (manual || r.error == "BANNED") fail(r) else setBusy(false)
            render(); afterReload()
        }
    }
}
