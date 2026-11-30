package com.amin.racing3d.ui

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.amin.racing3d.BuildConfig
import com.amin.racing3d.R
import com.amin.racing3d.core.Lang
import com.amin.racing3d.core.SaveManager
import com.amin.racing3d.core.update.ApkUpdateEngine
import com.amin.racing3d.core.update.StoreChannel
import com.amin.racing3d.core.update.UpdateOffer
import com.amin.racing3d.core.update.UpdateService

/**
 * Update flow UI (loading-screen status line, offer dialog, download panel with real progress,
 * install-permission explanation, errors). The network/installer work lives in [UpdateService]
 * and the flavor's [StoreChannel] / [ApkUpdateEngine].
 */
class UpdateUi(
    private val a: Activity,
    private val root: FrameLayout,
    private val save: SaveManager,
    private val toast: (String, Int) -> Unit,
    /** true while the main menu is shown (never interrupts a race) */
    private val canShowDialog: () -> Boolean,
    /** loading-screen status line (no-op once loading has finished) */
    private val setLoadingStatus: (String, Int) -> Unit,
    private val sfx: () -> Unit
) {
    private var result: UpdateService.Result? = null
    private var checking = false
    private var overlay: FrameLayout? = null
    private var panel: LinearLayout? = null
    private val engine: ApkUpdateEngine? by lazy { StoreChannel.engine(a) }
    /** waiting for the player to come back from the "install unknown apps" settings screen */
    private var awaitingPermission = false
    private var activeOffer: UpdateOffer? = null

    val isShowing: Boolean get() = overlay != null
    /** a mandatory update is pending: the menu stays covered */
    val blocking: Boolean get() = isShowing && activeOffer?.mandatory == true

    private fun s(id: Int, vararg args: Any): String = a.getString(id, *args)

    fun buildLabel(name: String, code: Long): String = s(R.string.upd_build, Lang.digits(name), Lang.digits(code.toString()))
    val installedLabel: String get() = buildLabel(BuildConfig.VERSION_NAME.substringBefore('-'), UpdateService.installedVersionCode(a))

    // ------------------------------------------------------------------ check
    fun startCheck(manual: Boolean) {
        if (!manual && !save.autoUpdateCheck) {
            setLoadingStatus(s(R.string.upd_disabled), Ui.DIM)
            return
        }
        if (checking) return
        checking = true
        setLoadingStatus(s(R.string.upd_checking), Ui.DIM)
        UpdateService.check(a) { r ->
            checking = false
            result = r
            setLoadingStatus(statusText(r), statusColor(r))
            if (manual) {
                when (r.state) {
                    UpdateService.AVAILABLE -> showOffer(r.offer!!)
                    UpdateService.NOT_CONFIGURED, UpdateService.UP_TO_DATE ->
                        if (!StoreChannel.canDownload) openStore(true) else toast(statusText(r), statusColor(r))
                    else -> toast(statusText(r), statusColor(r))
                }
            } else onMenuReady()
        }
    }

    private fun statusText(r: UpdateService.Result): String = when (r.state) {
        UpdateService.OFFLINE -> s(R.string.upd_offline)
        UpdateService.UP_TO_DATE -> s(R.string.upd_latest, installedLabel)
        UpdateService.AVAILABLE -> s(R.string.upd_available, buildLabel(r.offer!!.versionName, r.offer.versionCode))
        UpdateService.UNSUPPORTED -> s(R.string.upd_unsupported, Lang.digits(sdkName(r.requiredSdk)))
        UpdateService.NOT_CONFIGURED -> s(R.string.upd_not_configured)
        else -> s(R.string.upd_failed_detail, errorName(r))
    }

    private fun statusColor(r: UpdateService.Result): Int = when (r.state) {
        UpdateService.UP_TO_DATE -> Ui.GREEN
        UpdateService.AVAILABLE, UpdateService.FAILED, UpdateService.UNSUPPORTED -> Ui.YELLOW
        else -> Ui.DIM
    }

    private fun errorName(r: UpdateService.Result): String = when (r.error) {
        UpdateService.ERR_TIMEOUT -> s(R.string.upd_err_timeout)
        UpdateService.ERR_DNS -> s(R.string.upd_err_dns)
        UpdateService.ERR_TLS -> s(R.string.upd_err_tls)
        UpdateService.ERR_HTTP -> "HTTP " + Lang.digits(r.httpCode.toString())
        UpdateService.ERR_FORMAT -> s(R.string.upd_err_format)
        else -> s(R.string.upd_err_io)
    }

    private fun sdkName(sdk: Int): String = when {
        sdk >= 35 -> "15"; sdk == 34 -> "14"; sdk == 33 -> "13"; sdk == 32 -> "12L"; sdk == 31 -> "12"
        sdk == 30 -> "11"; sdk == 29 -> "10"; sdk == 28 -> "9"; sdk == 27 -> "8.1"; else -> "8"
    }

    /** After loading, on the menu: once per process; optional updates respect "skip this version". */
    fun onMenuReady() {
        val r = result ?: return
        if (r.state != UpdateService.AVAILABLE || isShowing) return
        val o = r.offer ?: return
        if (!o.mandatory && (UpdateService.dialogShown || save.skippedUpdate == o.versionCode.toString())) return
        root.postDelayed({ if (canShowDialog() && !isShowing) showOffer(o) }, 700)
    }

    fun onResume() {
        if (!awaitingPermission) return
        awaitingPermission = false
        val o = activeOffer ?: return
        val e = engine ?: return
        if (e.canInstall(a)) doInstall(o) else showPermission(o)
    }

    // ------------------------------------------------------------------ panels
    private fun newPanel(accent: Int, dismissable: Boolean): LinearLayout {
        dismiss()
        val ov = FrameLayout(a)
        ov.setBackgroundColor(0xC0000000.toInt())
        ov.isClickable = true
        ov.layoutDirection = Lang.layoutDirection
        val p = Ui.panel(a, true, Ui.withAlpha(accent, 0xAA))
        p.gravity = Gravity.CENTER_HORIZONTAL
        p.isClickable = true
        val sv = ScrollView(a)
        sv.isFillViewport = false
        sv.addView(p)
        val w = minOf(Ui.dp(440f), a.resources.displayMetrics.widthPixels - Ui.dp(40f))
        ov.addView(sv, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        if (dismissable) ov.setOnClickListener { dismiss() }
        root.addView(ov, FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        ov.alpha = 0f
        ov.animate().alpha(1f).setDuration(180).start()
        overlay = ov
        panel = p
        return p
    }

    /** back key: true when consumed. Mandatory updates stay; a running download is cancelled (kept for resume). */
    fun onBack(): Boolean {
        if (!isShowing) return false
        if (engine?.running == true) { engine?.cancel(); return true }
        if (activeOffer?.mandatory != true) dismiss()
        return true
    }

    fun dismiss() {
        overlay?.let { root.removeView(it) }
        overlay = null
        panel = null
    }

    private fun title(p: LinearLayout, text: String, color: Int) {
        p.addView(Ui.glowTitle(a, text, 21f, color), LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP))
    }

    private fun line(p: LinearLayout, text: String, size: Float, color: Int, bold: Boolean = false, top: Float = 8f): TextView {
        val t = Ui.text(a, text, size, color, if (bold) Ui.bold else Ui.regular)
        t.gravity = Gravity.CENTER
        t.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        p.addView(t, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).also { it.topMargin = Ui.dp(top) })
        return t
    }

    private fun buttons(p: LinearLayout, vararg b: TextView) {
        val row = Ui.hbox(a)
        b.forEachIndexed { i, v ->
            val lp = LinearLayout.LayoutParams(0, Ui.WRAP, 1f)
            if (i > 0) lp.marginStart = Ui.dp(10f)
            row.addView(v, lp)
        }
        p.addView(row, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).also { it.topMargin = Ui.dp(14f) })
    }

    fun mb(bytes: Long): String {
        val v = bytes / 1048576.0
        return Lang.digits(if (v >= 100) "%.0f".format(java.util.Locale.US, v) else "%.1f".format(java.util.Locale.US, v)) + " " + s(R.string.upd_mb)
    }

    fun showOffer(o: UpdateOffer) {
        UpdateService.dialogShown = true
        activeOffer = o
        val p = newPanel(Ui.GREEN, !o.mandatory)
        title(p, s(if (o.mandatory) R.string.upd_dialog_title_mandatory else R.string.upd_dialog_title), if (o.mandatory) Ui.YELLOW else Ui.GREEN)
        line(p, s(R.string.upd_versions, installedLabel, buildLabel(o.versionName, o.versionCode)), 14f, Ui.TEXT, true)
        if (o.mandatory) line(p, s(R.string.upd_mandatory), 12.5f, Ui.YELLOW, true)
        if (o.notes.isNotBlank()) {
            val sv = ScrollView(a)
            val nt = Ui.text(a, o.notes, 12f, Ui.DIM)
            nt.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            sv.addView(nt)
            p.addView(sv, LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(84f)).also { it.topMargin = Ui.dp(8f) })
        }
        val e = engine
        val asset = o.asset
        if (e != null && asset != null) {
            line(p, s(R.string.upd_size, mb(asset.size)), 12f, Ui.CYAN, true)
            line(p, s(R.string.upd_hint_direct), 11f, Ui.DIM)
            val resumable = e.resumableBytes(o)
            val label = when {
                e.isReady(o) -> s(R.string.upd_install)
                resumable > 0 -> s(R.string.upd_resume, mb(resumable))
                else -> s(R.string.upd_download)
            }
            val go = Ui.button(a, label, Ui.GREEN, true, 16f) { startDownload(o) }
            if (o.mandatory) buttons(p, go, Ui.button(a, s(R.string.upd_exit), Ui.RED, false, 14f) { a.finishAffinity() })
            else buttons(p, go, Ui.button(a, s(R.string.upd_later), Ui.CYAN, false, 15f) { dismiss() })
        } else {
            line(p, s(R.string.upd_hint_myket), 11f, Ui.DIM)
            val go = Ui.button(a, s(R.string.upd_open_myket), Ui.GREEN, true, 16f) { if (!o.mandatory) dismiss(); openStore(true) }
            if (o.mandatory) buttons(p, go, Ui.button(a, s(R.string.upd_exit), Ui.RED, false, 14f) { a.finishAffinity() })
            else buttons(p, go, Ui.button(a, s(R.string.upd_later), Ui.CYAN, false, 15f) { dismiss() })
        }
        if (!o.mandatory) {
            val skip = line(p, s(R.string.upd_skip), 12f, Ui.DIM, true, 4f)
            skip.setPadding(0, Ui.dp(8f), 0, Ui.dp(2f))
            skip.setOnClickListener { save.skippedUpdate = o.versionCode.toString(); dismiss() }
        }
        sfx()
    }

    fun openStore(checkUpdate: Boolean) {
        if (!StoreChannel.openStore(a, checkUpdate)) toast(s(R.string.upd_no_store), Ui.YELLOW)
    }

    // ------------------------------------------------------------------ download
    private var bar: ProgressView? = null
    private var pctText: TextView? = null
    private var infoText: TextView? = null
    private var stateText: TextView? = null

    private fun startDownload(o: UpdateOffer) {
        val e = engine ?: return
        if (e.isReady(o)) { installFlow(o); return }
        val p = newPanel(Ui.CYAN, false)
        title(p, s(R.string.upd_downloading), Ui.CYAN)
        line(p, buildLabel(o.versionName, o.versionCode), 12f, Ui.DIM)
        val row = Ui.hbox(a)
        val st = Ui.text(a, s(R.string.upd_connecting), 12f, Ui.TEXT, Ui.bold)
        row.addView(st, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        val pct = Ui.text(a, Lang.num(0) + if (Lang.isFa) "٪" else "%", 16f, Ui.CYAN, Ui.bold)
        row.addView(pct)
        p.addView(row, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).also { it.topMargin = Ui.dp(12f) })
        val b = ProgressView(a)
        p.addView(b, LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(10f)).also { it.topMargin = Ui.dp(6f) })
        val info = line(p, "", 12f, Ui.DIM)
        bar = b; pctText = pct; infoText = info; stateText = st
        buttons(p, Ui.button(a, s(R.string.upd_cancel), Ui.RED, false, 15f) { e.cancel() })
        e.start(o, object : ApkUpdateEngine.Listener {
            override fun onProgress(done: Long, total: Long, speedBps: Long) {
                val f = if (total > 0) done.toFloat() / total else 0f
                bar?.setProgress(f)
                pctText?.text = Lang.num((f * 100f).toInt()) + if (Lang.isFa) "٪" else "%"
                stateText?.text = s(R.string.upd_downloading)
                val speed = if (speedBps > 0) "   •   " + s(R.string.upd_speed, mb(speedBps)) else ""
                infoText?.text = s(R.string.upd_progress, mb(done), mb(total)) + speed
            }
            override fun onVerifying() { stateText?.text = s(R.string.upd_verifying) }
            override fun onReady() { installFlow(o) }
            override fun onFailed(error: Int, detail: String?) { showError(o, downloadError(error, detail)) }
            override fun onCancelled() {
                if (o.mandatory) showOffer(o) else { dismiss(); toast(s(R.string.upd_cancelled), Ui.YELLOW) }
            }
        })
    }

    private fun downloadError(e: Int, d: String?): String = when (e) {
        ApkUpdateEngine.E_NETWORK -> s(R.string.upd_e_network)
        ApkUpdateEngine.E_TIMEOUT -> s(R.string.upd_err_timeout)
        ApkUpdateEngine.E_HTTP -> s(R.string.upd_e_http, Lang.digits(d ?: "?"))
        ApkUpdateEngine.E_STORAGE -> s(R.string.upd_e_storage, Lang.digits(d ?: "0"))
        ApkUpdateEngine.E_SIZE -> s(R.string.upd_e_size)
        ApkUpdateEngine.E_HASH -> s(R.string.upd_e_hash)
        ApkUpdateEngine.E_PACKAGE -> s(R.string.upd_e_package)
        ApkUpdateEngine.E_SIGNATURE -> s(R.string.upd_e_signature)
        ApkUpdateEngine.E_OLDER -> s(R.string.upd_e_older)
        else -> s(R.string.upd_err_io)
    }

    private fun showError(o: UpdateOffer, msg: String) {
        val p = newPanel(Ui.RED, false)
        title(p, s(R.string.upd_error_title), Ui.RED)
        line(p, msg, 13f, Ui.TEXT, true)
        val e = engine
        val resumable = e?.resumableBytes(o) ?: 0
        if (resumable > 0) line(p, s(R.string.upd_resume_note, mb(resumable)), 11f, Ui.DIM)
        val retry = Ui.button(a, s(R.string.upd_retry), Ui.GREEN, true, 15f) { startDownload(o) }
        if (o.mandatory) buttons(p, retry, Ui.button(a, s(R.string.upd_exit), Ui.RED, false, 14f) { a.finishAffinity() })
        else buttons(p, retry, Ui.button(a, s(R.string.upd_close), Ui.CYAN, false, 15f) { dismiss() })
    }

    // ------------------------------------------------------------------ install
    private fun installFlow(o: UpdateOffer) {
        val e = engine ?: return
        activeOffer = o
        if (!e.canInstall(a)) showPermission(o) else doInstall(o)
    }

    private fun showPermission(o: UpdateOffer) {
        val p = newPanel(Ui.YELLOW, false)
        title(p, s(R.string.upd_perm_title), Ui.YELLOW)
        line(p, s(R.string.upd_ready), 12f, Ui.GREEN, true)
        line(p, s(R.string.upd_perm_text), 12.5f, Ui.TEXT)
        val open = Ui.button(a, s(R.string.upd_perm_open), Ui.YELLOW, true, 15f) {
            awaitingPermission = true
            if (engine?.openInstallPermissionSettings(a) != true) { awaitingPermission = false; toast(s(R.string.upd_perm_no_screen), Ui.RED) }
        }
        val other = if (o.mandatory) Ui.button(a, s(R.string.upd_exit), Ui.RED, false, 14f) { a.finishAffinity() }
        else Ui.button(a, s(R.string.upd_later), Ui.CYAN, false, 15f) { dismiss() }
        buttons(p, open, other)
    }

    private fun doInstall(o: UpdateOffer) {
        val e = engine ?: return
        val p = newPanel(Ui.GREEN, false)
        title(p, s(R.string.upd_install), Ui.GREEN)
        val st = line(p, s(R.string.upd_i_preparing), 13f, Ui.TEXT, true)
        line(p, s(R.string.upd_i_keep), 11f, Ui.DIM)
        e.install(a, o) { status, msg ->
            when (status) {
                ApkUpdateEngine.I_USER_ACTION -> st.text = s(R.string.upd_i_waiting)
                ApkUpdateEngine.I_SUCCESS -> { dismiss(); toast(s(R.string.upd_i_success), Ui.GREEN) }
                ApkUpdateEngine.I_ABORTED -> if (o.mandatory) showOffer(o) else { dismiss(); toast(s(R.string.upd_i_aborted), Ui.YELLOW) }
                ApkUpdateEngine.I_CONFLICT -> showError(o, s(R.string.upd_i_conflict))
                ApkUpdateEngine.I_INCOMPATIBLE -> showError(o, s(R.string.upd_i_incompatible))
                ApkUpdateEngine.I_STORAGE -> showError(o, s(R.string.upd_i_storage))
                ApkUpdateEngine.I_INVALID -> { e.discard(); showError(o, s(R.string.upd_i_invalid)) }
                ApkUpdateEngine.I_BLOCKED -> showError(o, s(R.string.upd_i_blocked))
                else -> showError(o, s(R.string.upd_i_failed, msg ?: "?"))
            }
        }
    }

    /** Determinate progress bar (no animation that could suggest fake progress). */
    private class ProgressView(ctx: Context) : View(ctx) {
        private var p = 0f
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
        private val fg = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        fun setProgress(v: Float) { p = v.coerceIn(0f, 1f); invalidate() }
        override fun onDraw(c: Canvas) {
            val r = height / 2f
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            c.drawRoundRect(rect, r, r, bgPaint)
            val w = width * p
            if (w < 1f) return
            if (layoutDirection == LAYOUT_DIRECTION_RTL) rect.set(width - w, 0f, width.toFloat(), height.toFloat())
            else rect.set(0f, 0f, w, height.toFloat())
            fg.shader = LinearGradient(rect.left, 0f, rect.right, 0f, Ui.CYAN, Ui.GREEN, Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, r, r, fg)
        }
    }
}
