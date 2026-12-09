package com.amin.racing3d.ui

import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.amin.racing3d.R
import com.amin.racing3d.audio.AudioEngine
import com.amin.racing3d.core.Lang
import com.amin.racing3d.core.gift.GiftClient
import com.amin.racing3d.core.gift.GiftRewards

/**
 * "کد هدیه": enter a code, the server validates it, the returned rewards are applied to the save.
 * Native views only, RTL in Persian, landscape-friendly two-column layout on wide screens.
 */
private fun tx(fa: String, en: String) = if (Lang.isFa) fa else en

class GiftCodeScreen(host: GameHost) : Screen(host) {
    override val dim = 0.5f
    private val client = GiftClient(save)
    private lateinit var input: EditText
    private lateinit var redeemBtn: TextView
    private lateinit var spinner: ProgressBar
    private lateinit var status: TextView
    private lateinit var result: LinearLayout
    private lateinit var historyBox: LinearLayout
    private lateinit var historyNote: TextView
    private var busy = false
    private var lastTried = ""

    override fun build(): View = page(str(R.string.gift_title), 760f) { col ->
        val wide = screenWidthDp >= 640f
        val row = if (wide) Ui.hbox(ctx, Gravity.TOP) else Ui.vbox(ctx)
        val left = Ui.vbox(ctx, Gravity.START)
        val right = Ui.vbox(ctx, Gravity.START)

        // ---------------------------------------------------------------- entry card
        val card = Ui.panel(ctx, true, Ui.withAlpha(Ui.PINK, 0x77))
        card.setPadding(Ui.dp(16f), Ui.dp(14f), Ui.dp(16f), Ui.dp(14f))
        val gift = Ui.text(ctx, "🎁", 34f)
        gift.gravity = Gravity.CENTER
        card.addView(gift, Ui.lp())
        card.addView(Ui.text(ctx, str(R.string.gift_intro), 12.5f, Ui.DIM), Ui.lp(topDp = 4f))

        input = EditText(ctx)
        input.hint = str(R.string.gift_hint)
        input.setHintTextColor(Ui.withAlpha(Ui.DIM, 0xAA))
        input.setTextColor(Ui.TEXT)
        input.textSize = 19f
        input.typeface = android.graphics.Typeface.MONOSPACE
        input.isSingleLine = true
        input.gravity = Gravity.CENTER
        // codes are Latin: always left-to-right, even in the Persian UI
        input.layoutDirection = View.LAYOUT_DIRECTION_LTR
        input.textDirection = View.TEXT_DIRECTION_LTR
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        input.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        input.filters = arrayOf(InputFilter.LengthFilter(40))
        input.background = Ui.bg(0xFF0A1020.toInt(), Ui.withAlpha(Ui.CYAN, 0x88), 14f, 1.4f)
        input.setPadding(Ui.dp(12f), Ui.dp(10f), Ui.dp(12f), Ui.dp(10f))
        input.contentDescription = str(R.string.gift_title)
        input.setOnEditorActionListener { _, action, ev ->
            if (action == EditorInfo.IME_ACTION_DONE || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_UP)) { submit(); true } else false
        }
        card.addView(input, Ui.lp(topDp = 12f))

        redeemBtn = Ui.button(ctx, str(R.string.gift_redeem), Ui.PINK, true, 18f) { submit() }
        card.addView(redeemBtn, Ui.lp(topDp = 10f))

        val stRow = Ui.hbox(ctx, Gravity.CENTER)
        spinner = ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall)
        spinner.isIndeterminate = true
        spinner.visibility = View.GONE
        stRow.addView(spinner, LinearLayout.LayoutParams(Ui.dp(22f), Ui.dp(22f)).also { it.marginEnd = Ui.dp(8f) })
        status = Ui.text(ctx, "", 13f, Ui.DIM, Ui.bold)
        status.gravity = Gravity.CENTER
        stRow.addView(status, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        card.addView(stRow, Ui.lp(topDp = 10f))
        client.appCtx = ctx.applicationContext
        if (!client.configured) {
            // the server may have been set up after this build: ask the update manifest first
            status.text = str(R.string.gift_checking)
            client.resolve(ctx) { ok ->
                if (ok) { status.text = ""; syncHistory(false) }
                else { status.text = str(R.string.gift_not_configured); status.setTextColor(0xFFFF8A3D.toInt()) }
            }
        }
        left.addView(card, Ui.lp())

        result = Ui.vbox(ctx, Gravity.START)
        result.visibility = View.GONE
        left.addView(result, Ui.lp(topDp = 10f))

        // ---------------------------------------------------------------- history
        val hHead = Ui.hbox(ctx)
        hHead.addView(sectionTitle(str(R.string.gift_history)), LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val refresh = Ui.button(ctx, "⟳ " + str(R.string.gift_refresh), Ui.CYAN, false, 12.5f) { syncHistory(true) }
        refresh.setPadding(Ui.dp(12f), Ui.dp(5f), Ui.dp(12f), Ui.dp(5f))
        hHead.addView(refresh)
        right.addView(hHead, Ui.lp())
        historyNote = Ui.text(ctx, "", 11f, Ui.DIM)
        right.addView(historyNote, Ui.lp())
        historyBox = Ui.vbox(ctx, Gravity.START)
        right.addView(historyBox, Ui.lp(topDp = 4f))
        fillHistory(GiftRewards.history(save))

        // player id: needed when the admin issues a code to one player ("player restriction")
        val idLine = Ui.text(ctx, "", 11.5f, Ui.DIM)
        fun showId(id: String?) {
            idLine.text = if (id != null) tx("شناسهٔ بازیکن شما: ", "Your player id: ") + "\u2066" + id + "\u2069" + tx("  (برای کپی لمس کنید)", "  (tap to copy)")
                else tx("🆔 دریافت شناسهٔ بازیکن (برای کدهای اختصاصی)", "🆔 Get my player id (for personal codes)")
            idLine.setTextColor(if (id != null) Ui.DIM else Ui.CYAN)
        }
        showId(client.playerId)
        idLine.setPadding(0, Ui.dp(12f), 0, Ui.dp(4f))
        idLine.setOnClickListener {
            val id = client.playerId
            if (id != null) {
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("player id", id))
                host.toast(tx("شناسه کپی شد", "Player id copied"), Ui.GREEN)
            } else {
                idLine.text = str(R.string.gift_checking)
                client.obtainPlayerId { got ->
                    showId(got)
                    if (got == null) host.toast(if (client.configured) str(R.string.gift_err_network) else str(R.string.gift_not_configured), Ui.RED)
                }
            }
        }
        right.addView(idLine, Ui.lp())

        if (wide) {
            row.addView(left, LinearLayout.LayoutParams(0, Ui.WRAP, 1.05f))
            row.addView(right, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).also { it.marginStart = Ui.dp(14f) })
        } else {
            row.addView(left, Ui.lp())
            row.addView(right, Ui.lp(topDp = 8f))
        }
        col.addView(row, Ui.lp())
        staggerIn(col, 0L, 16f)
        syncHistory(false)
    }

    private fun setBusy(b: Boolean) {
        busy = b
        spinner.visibility = if (b) View.VISIBLE else View.GONE
        redeemBtn.isEnabled = !b
        redeemBtn.alpha = if (b) 0.5f else 1f
        input.isEnabled = !b
    }

    private fun hideKeyboard() {
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun submit() {
        if (busy) return
        val code = GiftClient.normalize(input.text.toString())
        if (code.length < 4) {
            showError(str(R.string.gift_empty_input))
            shake(input)
            return
        }
        hideKeyboard()
        lastTried = code
        setBusy(true)
        result.visibility = View.GONE
        status.text = str(R.string.gift_checking)
        status.setTextColor(Ui.CYAN)
        client.redeem(code) { out -> onOutcome(out) }
    }

    private fun onOutcome(out: GiftClient.Outcome) {
        setBusy(false)
        when (out) {
            is GiftClient.Outcome.Success -> {
                host.sfx(AudioEngine.SFX_BUY)
                status.text = ""
                input.setText("")
                showSuccess(out)
                refreshCoins()
                announceUnlocks()
                fillHistory(GiftRewards.history(save))
            }
            is GiftClient.Outcome.Refused -> {
                host.sfx(AudioEngine.SFX_CLICK)
                showError(refusalText(out), retry = out.error == "RATE_LIMITED" || out.error == "AUTH" || out.error == "SERVER")
                shake(input)
            }
            is GiftClient.Outcome.NetworkError -> showError(networkText(out.kind), retry = true)
            GiftClient.Outcome.NotConfigured -> showError(str(R.string.gift_not_configured))
        }
    }

    private fun refusalText(r: GiftClient.Outcome.Refused): String {
        val local = when (r.error) {
            "INVALID" -> R.string.gift_err_invalid
            "EXPIRED" -> R.string.gift_err_expired
            "NOT_STARTED" -> R.string.gift_err_not_started
            "ALREADY_REDEEMED" -> R.string.gift_err_already
            "DISABLED" -> R.string.gift_err_disabled
            "MAX_USES" -> R.string.gift_err_max
            "NOT_ALLOWED" -> R.string.gift_err_not_allowed
            "RATE_LIMITED" -> R.string.gift_err_rate
            "BANNED" -> R.string.gift_err_banned
            "AUTH" -> R.string.gift_err_auth
            else -> 0
        }
        // our own translation first; the server text covers reasons this build does not know yet
        return when {
            local != 0 -> str(local)
            Lang.isFa && !r.messageFa.isNullOrBlank() -> r.messageFa
            !Lang.isFa && !r.messageEn.isNullOrBlank() -> r.messageEn
            else -> str(R.string.gift_err_server)
        }
    }

    private fun networkText(kind: Int): String = when (kind) {
        GiftClient.ERR_OFFLINE -> str(R.string.gift_err_offline)
        GiftClient.ERR_TIMEOUT -> str(R.string.gift_err_timeout)
        GiftClient.ERR_DNS -> if (com.amin.racing3d.core.update.UpdateService.isOnline(ctx)) str(R.string.gift_err_network) else str(R.string.gift_err_offline)
        GiftClient.ERR_TLS -> str(R.string.gift_err_tls)
        GiftClient.ERR_SERVER -> str(R.string.gift_err_server)
        else -> if (com.amin.racing3d.core.update.UpdateService.isOnline(ctx)) str(R.string.gift_err_network) else str(R.string.gift_err_offline)
    }

    private fun showError(msg: String, retry: Boolean = false) {
        status.text = "⚠ $msg"
        status.setTextColor(Ui.RED)
        result.removeAllViews()
        if (retry && lastTried.isNotEmpty()) {
            result.visibility = View.VISIBLE
            result.addView(Ui.button(ctx, str(R.string.gift_retry), Ui.YELLOW, false, 15f) {
                input.setText(lastTried)
                submit()
            }, Ui.lp())
        } else result.visibility = View.GONE
    }

    private fun showSuccess(s: GiftClient.Outcome.Success) {
        result.removeAllViews()
        result.visibility = View.VISIBLE
        val card = Ui.vbox(ctx, Gravity.START)
        card.background = Ui.gradient(Ui.withAlpha(Ui.GREEN, 0x33), 0xE60D1424.toInt(), Ui.withAlpha(Ui.GREEN, 0xCC), 18f)
        card.setPadding(Ui.dp(16f), Ui.dp(12f), Ui.dp(16f), Ui.dp(14f))
        val title = Ui.glowTitle(ctx, "🎉 " + str(R.string.gift_success_title), 20f, Ui.GREEN)
        card.addView(title, Ui.lp(Ui.WRAP))
        val codeV = Ui.text(ctx, s.code, 12f, Ui.DIM, Ui.bold)
        codeV.textDirection = View.TEXT_DIRECTION_LTR
        card.addView(codeV, Ui.lp(Ui.WRAP))
        if (s.replayed) card.addView(Ui.text(ctx, str(R.string.gift_success_replayed), 11.5f, Ui.YELLOW), Ui.lp(topDp = 4f))
        card.addView(Ui.text(ctx, str(R.string.gift_rewards), 13f, Ui.CYAN, Ui.bold), Ui.lp(topDp = 8f))
        for ((i, l) in s.lines.withIndex()) {
            val t = Ui.text(ctx, l.icon + "  " + Lang.digits(if (Lang.isFa) l.fa else l.en), 14f, Ui.TEXT, Ui.bold)
            card.addView(t, Ui.lp(topDp = 4f))
            t.alpha = 0f; t.translationY = Ui.dp(10f).toFloat()
            t.animate().alpha(1f).translationY(0f).setStartDelay(250L + i * 140L).setDuration(260).start()
        }
        result.addView(card, Ui.lp())
        // success animation: pop in with a little overshoot and a glow pulse on the title
        card.scaleX = 0.7f; card.scaleY = 0.7f; card.alpha = 0f
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(360).setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
        title.animate().scaleX(1.12f).scaleY(1.12f).setStartDelay(380).setDuration(180).withEndAction {
            title.animate().scaleX(1f).scaleY(1f).setDuration(220).start()
        }.start()
    }

    private fun shake(v: View) {
        v.animate().translationX(Ui.dp(10f).toFloat()).setDuration(50).withEndAction {
            v.animate().translationX(-Ui.dp(8f).toFloat()).setDuration(60).withEndAction {
                v.animate().translationX(Ui.dp(4f).toFloat()).setDuration(50).withEndAction { v.animate().translationX(0f).setDuration(50).start() }.start()
            }.start()
        }.start()
    }

    private fun syncHistory(manual: Boolean) {
        if (!client.configured) { historyNote.text = str(R.string.gift_history_offline); return }
        if (manual) historyNote.text = str(R.string.gift_checking)
        client.syncHistory { h ->
            if (!historyBox.isAttachedToWindow && !manual) return@syncHistory
            fillHistory(h.items)
            historyNote.text = when {
                h.recovered > 0 -> str(R.string.gift_recovered, Lang.num(h.recovered))
                h.ok -> if (manual) str(R.string.gift_history_synced) else ""
                else -> str(R.string.gift_history_offline)
            }
            if (h.recovered > 0) { refreshCoins(); announceUnlocks() }
        }
    }

    private fun fillHistory(items: List<GiftRewards.HistoryItem>) {
        historyBox.removeAllViews()
        if (items.isEmpty()) {
            historyBox.addView(Ui.text(ctx, str(R.string.gift_history_empty), 12.5f, Ui.DIM), Ui.lp(topDp = 4f))
            return
        }
        val fmt = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, if (Lang.isFa) java.util.Locale("fa") else java.util.Locale.US)
        for (it in items.take(50)) {
            val c = Ui.vbox(ctx, Gravity.START)
            c.background = Ui.bg(0xCC121A2E.toInt(), 0x22FFFFFF, 14f, 1f)
            c.setPadding(Ui.dp(12f), Ui.dp(8f), Ui.dp(12f), Ui.dp(9f))
            val top = Ui.hbox(ctx)
            val code = Ui.text(ctx, it.code, 13f, Ui.PINK, Ui.bold)
            code.textDirection = View.TEXT_DIRECTION_LTR
            top.addView(code, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
            top.addView(Ui.text(ctx, Lang.digits(fmt.format(java.util.Date(it.at))), 10.5f, Ui.DIM))
            c.addView(top, Ui.lp())
            for (l in it.lines) c.addView(Ui.text(ctx, l.icon + " " + Lang.digits(if (Lang.isFa) l.fa else l.en), 12f, Ui.TEXT), Ui.lp(topDp = 2f))
            historyBox.addView(c, Ui.lp(topDp = 6f))
        }
    }
}
