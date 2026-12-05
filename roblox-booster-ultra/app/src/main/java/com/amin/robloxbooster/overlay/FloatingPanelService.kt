package com.amin.robloxbooster.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.amin.robloxbooster.MainActivity
import com.amin.robloxbooster.R
import com.amin.robloxbooster.data.Monitors
import com.amin.robloxbooster.data.Prefs
import com.amin.robloxbooster.data.RobloxRepo
import com.amin.robloxbooster.data.SessionManager
import com.amin.robloxbooster.data.pingHost
import com.amin.robloxbooster.util.Feedback
import com.amin.robloxbooster.util.Format
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Official Android floating overlay (SYSTEM_ALERT_WINDOW).
 *
 * - Circular launcher button that expands into a draggable control panel.
 * - Every number shown is sampled from real system APIs while visible.
 * - Runs only as a foreground service with a visible notification (nothing hidden).
 * - FLAG_NOT_FOCUSABLE keeps all touch input flowing to Roblox outside the panel.
 */
class FloatingPanelService : Service() {

    companion object {
        const val ACTION_STOP = "com.amin.robloxbooster.action.PANEL_STOP"
        const val CHANNEL_ID = "panel_channel"
        private const val NOTIF_ID = 4210

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            context.startForegroundService(
                Intent(context, FloatingPanelService::class.java)
            )
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, FloatingPanelService::class.java).setAction(ACTION_STOP)
            )
        }

        fun overlayGranted(context: Context): Boolean = Settings.canDrawOverlays(context)
    }

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: Prefs
    private lateinit var feedback: Feedback
    private lateinit var container: FrameLayout
    private lateinit var circle: TextView
    private lateinit var panel: LinearLayout
    private lateinit var txtRam: TextView
    private lateinit var txtCpu: TextView
    private lateinit var txtBatt: TextView
    private lateinit var txtPing: TextView
    private lateinit var txtSession: TextView
    private lateinit var btnSession: TextView

    private var expanded = false
    private var panelShown = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var statsJob: Job? = null
    private var pingJob: Job? = null
    private var fpsJob: Job? = null
    private var lastFps = 0f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = Prefs.get(this)
        feedback = Feedback(this)
        SessionManager.restore(this)

        // Foreground notification FIRST (required after startForegroundService).
        createChannel()
        startAsForeground()

        if (!overlayGranted(this)) {
            // Official grant screen — the panel cannot be shown without it.
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
            stopSelf()
            return
        }

        buildViews()
        showPanel()
        startStatsLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            teardown()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    // ---------------------------------------------------------- notification

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_panel),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_panel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun startAsForeground() {
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, FloatingPanelService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }
        return builder
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_panel_text))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    null, getString(R.string.notif_action_stop), stopIntent
                ).build()
            )
            .build()
    }

    // ----------------------------------------------------------------- views

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private fun buildViews() {
        val opacity = prefs.panelOpacity.value.coerceIn(40, 100) / 100f

        container = FrameLayout(this)

        circle = TextView(this).apply {
            text = "⚡"
            textSize = 20f
            setTextColor(Color.parseColor("#FF2E4D"))
            gravity = Gravity.CENTER
            background = resources.getDrawable(R.drawable.bg_overlay_circle, theme)
            layoutParams = FrameLayout.LayoutParams(dp(54), dp(54))
            elevation = dp(6).toFloat()
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.open_panel)
            setOnTouchListener(DragTapListener { onCircleTap() })
        }

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = resources.getDrawable(R.drawable.bg_overlay_panel, theme)
            elevation = dp(8).toFloat()
            visibility = View.GONE
            setPadding(dp(14), dp(12), dp(14), dp(12))
            alpha = opacity
        }

        // Header: title + drag area + minimize + close
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnTouchListener(DragTapListener(null))
        }
        header.addView(
            TextView(this).apply {
                text = getString(R.string.app_name)
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        header.addView(smallButton("–") { collapse() })
        header.addView(smallButton("✕") {
            feedback.tick(strong = true)
            stopSelf()
        })
        panel.addView(header)

        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        txtRam = addStatRow(rows, getString(R.string.dashboard_ram))
        txtCpu = addStatRow(rows, getString(R.string.dashboard_cpu))
        txtBatt = addStatRow(rows, getString(R.string.dashboard_battery))
        txtPing = addStatRow(rows, getString(R.string.net_ping))
        txtSession = addStatRow(rows, getString(R.string.dashboard_session))
        panel.addView(rows)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        actions.addView(actionButton(getString(R.string.clean_now)) { runCleanup() })
        btnSession = actionButton(getString(R.string.session_start)) { toggleSession() }
        actions.addView(btnSession)
        actions.addView(actionButton("Roblox") { launchRoblox() })
        panel.addView(actions)

        container.addView(circle)
        container.addView(panel)
    }

    private fun addStatRow(parent: LinearLayout, label: String): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
        }
        row.addView(
            TextView(this).apply {
                text = label
                setTextColor(Color.parseColor("#9AA0A6"))
                textSize = 12f
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        val value = TextView(this).apply {
            text = "—"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.END
        }
        row.addView(value)
        parent.addView(row)
        return value
    }

    private fun smallButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#FF2E4D"))
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun actionButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = resources.getDrawable(R.drawable.bg_overlay_button, theme)
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) }
            isClickable = true
            setOnClickListener {
                feedback.tick()
                feedback.beep(Feedback.Kind.CLICK)
                onClick()
            }
        }

    // ----------------------------------------------------------- window mgmt

    @Suppress("UNCHECKED_CAST")
    private fun currentParams(): WindowManager.LayoutParams =
        container.layoutParams as WindowManager.LayoutParams

    private fun showPanel() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(140)
        }
        try {
            windowManager.addView(container, params)
            panelShown = true
            isRunning = true
            container.alpha = 0f
            container.scaleX = 0.6f
            container.scaleY = 0.6f
            container.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(240)
                .setInterpolator(OvershootInterpolator(1.2f))
                .start()
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun teardown() {
        statsJob?.cancel()
        pingJob?.cancel()
        fpsJob?.cancel()
        try {
            if (panelShown) windowManager.removeView(container)
        } catch (_: Exception) {
        }
        panelShown = false
        isRunning = false
    }

    override fun onDestroy() {
        teardown()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------ interaction

    private fun onCircleTap() {
        if (expanded) collapse() else expand()
        feedback.tick()
        feedback.beep(Feedback.Kind.CLICK)
    }

    private fun expand() {
        expanded = true
        circle.visibility = View.GONE
        panel.visibility = View.VISIBLE
        val target = prefs.panelOpacity.value.coerceIn(40, 100) / 100f
        panel.alpha = 0f
        panel.scaleX = 0.7f
        panel.scaleY = 0.7f
        panel.animate().alpha(target).scaleX(1f).scaleY(1f)
            .setDuration(200)
            .setInterpolator(OvershootInterpolator(1.1f))
            .start()
        startPingLoop()
    }

    private fun collapse() {
        expanded = false
        panel.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f)
            .setDuration(150)
            .withEndAction {
                panel.visibility = View.GONE
                circle.visibility = View.VISIBLE
                circle.alpha = 0f
                circle.animate().alpha(1f).setDuration(150).start()
            }
            .start()
        pingJob?.cancel()
    }

    /** Drag the window from the circle or header; tap (without moving) activates. */
    private inner class DragTapListener(
        private val onTap: (() -> Unit)?
    ) : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private val slop = ViewConfiguration.get(this@FloatingPanelService).scaledTouchSlop

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val lp = currentParams()
                    downX = event.rawX
                    downY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        val lp = currentParams()
                        lp.x = (startX + dx).roundToInt()
                        lp.y = (startY + dy).roundToInt()
                        try {
                            windowManager.updateViewLayout(container, lp)
                        } catch (_: Exception) {
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    val wasDragging = dragging
                    dragging = false
                    if (!wasDragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        when {
                            onTap != null -> onTap.invoke()
                            v is TextView && v.isClickable -> v.performClick()
                        }
                    }
                    return true
                }
            }
            return false
        }
    }

    // ----------------------------------------------------------------- stats

    private fun startStatsLoop() {
        statsJob?.cancel()
        statsJob = scope.launch {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            var cpu: Int? = null
            var tick = 0
            while (true) {
                val ram = Monitors.readRam(am)
                val batt = Monitors.readBattery(this@FloatingPanelService)
                if (tick % 4 == 0) {
                    cpu = Monitors.sampleCpuUsage(400)
                }
                tick++

                txtRam.text = "${ram.usedPct}%  ${Format.bytes(ram.availBytes)} free"
                txtCpu.text = cpu?.let { "$it%" } ?: "—"
                txtBatt.text = buildString {
                    if (batt.level >= 0) append("${batt.level}%")
                    if (batt.temperatureC > 0) append("  ${batt.temperatureC.roundToInt()}°C")
                    if (isEmpty()) append("—")
                }
                SessionManager.tick()
                if (SessionManager.isRunning) {
                    txtSession.text = Format.duration(SessionManager.elapsedMs.value)
                    btnSession.text = getString(R.string.session_stop)
                } else {
                    txtSession.text = "—"
                    btnSession.text = getString(R.string.session_start)
                }
                if (prefs.panelFpsBadge.value && fpsJob == null) startFpsBadge()

                delay(1000)
            }
        }
    }

    private fun startFpsBadge() {
        fpsJob = scope.launch {
            var last = 0L
            val cb = object : Choreographer.FrameCallback {
                override fun doFrame(t: Long) {
                    if (last != 0L) {
                        val dt = (t - last) / 1_000_000f
                        if (dt in 1f..250f) lastFps = 1000f / dt
                    }
                    last = t
                    circle.text =
                        if (prefs.panelFpsBadge.value) lastFps.roundToInt().toString()
                        else "⚡"
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
            Choreographer.getInstance().postFrameCallback(cb)
            try {
                while (true) delay(500)
            } finally {
                Choreographer.getInstance().removeFrameCallback(cb)
            }
        }
    }

    private fun startPingLoop() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (expanded) {
                try {
                    val r = pingHost("8.8.8.8", count = 1, timeoutSec = 2)
                    txtPing.text = if (r.avgMs != null) {
                        buildString {
                            append(r.avgMs.roundToInt()).append(" ms")
                            if (!r.viaIcmp) append(" (tcp)")
                        }
                    } else "—"
                } catch (_: Exception) {
                    txtPing.text = "—"
                }
                delay(5000)
            }
        }
    }

    private fun runCleanup() {
        scope.launch {
            val freed = Monitors.cleanOwnTemporaryFiles(this@FloatingPanelService)
            Toast.makeText(
                this@FloatingPanelService,
                if (freed > 0) getString(R.string.perf_cleanup_result, Format.bytes(freed))
                else getString(R.string.perf_cleanup_none),
                Toast.LENGTH_SHORT
            ).show()
            feedback.tick(strong = true)
            feedback.beep(Feedback.Kind.SUCCESS)
        }
    }

    private fun toggleSession() {
        if (SessionManager.isRunning) SessionManager.stop(this)
        else SessionManager.start(this)
        feedback.tick(strong = true)
    }

    private fun launchRoblox() {
        if (RobloxRepo.launch(this)) {
            feedback.beep(Feedback.Kind.SUCCESS)
        } else {
            Toast.makeText(this, getString(R.string.launch_missing), Toast.LENGTH_SHORT).show()
        }
    }
}
