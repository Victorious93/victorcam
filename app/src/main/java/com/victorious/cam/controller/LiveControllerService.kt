package com.victorious.cam.controller

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.victorious.cam.MainActivity
import com.victorious.cam.R
import com.victorious.cam.data.DisclosurePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service behind the live controller. It always owns the notification (with pause/resume,
 * blank and close actions). When the user has granted "display over other apps" it also draws a small
 * draggable bubble that opens a panel: switch source, pause, blank, five quick presets.
 *
 * It only drives the feed VictorCam's main screen already holds; it never starts a camera or capture by itself.
 */
class LiveControllerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: ViewGroup? = null
    private var panelHost: LinearLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var lastState = ControllerState()
    private var bubbleX = 0
    private var bubbleY = 200
    private val stateJobStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        running = true
        LiveController.install(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !ControllerSetup.canStartService(DisclosurePrefs(this).hasAccepted())) {
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel()
        goForeground(buildNotification(lastState))
        if (bubble == null && ControllerSetup.canShowBubble(true, Settings.canDrawOverlays(this))) addBubble()
        if (stateJobStarted.compareAndSet(false, true)) {
            scope.launch {
                LiveController.get().state.collect { s ->
                    lastState = s
                    getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(s))
                    refreshBubble(s)
                    if (panel != null) rebuildPanel(s)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        stateJobStarted.set(false)
        removePanel()
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        scope.cancel()
        super.onDestroy()
    }

    // ---- notification -------------------------------------------------------------------------

    private fun goForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.ctl_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(s: ControllerState): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(getString(R.string.ctl_notif_title))
            .setContentText(ControllerLabels.statusLine(s))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (s.mode != FeedMode.OFFLINE) {
            val toggleLabel = if (s.mode == FeedMode.LIVE) R.string.ctl_pause else R.string.ctl_resume
            b.addAction(0, getString(toggleLabel), action(ControllerActionReceiver.ACTION_TOGGLE, 1))
            val blankLabel = if (s.mode == FeedMode.BLANK) R.string.ctl_unblank else R.string.ctl_blank
            b.addAction(0, getString(blankLabel), action(ControllerActionReceiver.ACTION_BLANK, 2))
        }
        b.addAction(0, getString(R.string.ctl_close), action(ControllerActionReceiver.ACTION_CLOSE, 3))
        return b.build()
    }

    private fun action(name: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
        this, code, Intent(this, ControllerActionReceiver::class.java).setAction(name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    // ---- bubble -------------------------------------------------------------------------------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun screenW() = resources.displayMetrics.widthPixels
    private fun screenH() = resources.displayMetrics.heightPixels

    private fun overlayParams(w: Int, h: Int, gravity: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).also { it.gravity = gravity }

    private fun addBubble() {
        val size = dp(BUBBLE_DP)
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.SWEEP_GRADIENT
            colors = intArrayOf(NEON_CYAN, NEON_MAGENTA, NEON_CYAN)
        }
        val core = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(BG) }
        val label = TextView(this).apply {
            text = "V"; gravity = Gravity.CENTER; textSize = 18f; setTextColor(NEON_CYAN)
            background = core
            layoutParams = FrameLayout.LayoutParams(size - dp(8), size - dp(8), Gravity.CENTER)
            tag = "label"
        }
        val root = FrameLayout(this).apply {
            background = ring
            addView(label)
            contentDescription = getString(R.string.ctl_bubble_desc)
        }
        val p = overlayParams(size, size, Gravity.TOP or Gravity.START).also { it.x = bubbleX; it.y = bubbleY }
        bubbleParams = p
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        root.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = p.x; startY = p.y; true }
                MotionEvent.ACTION_MOVE -> {
                    val c = BubblePlacement.clamp(startX + (e.rawX - downX).toInt(), startY + (e.rawY - downY).toInt(), size, screenW(), screenH())
                    p.x = c.x; p.y = c.y
                    runCatching { wm.updateViewLayout(v, p) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = (e.rawX - downX).toInt(); val dy = (e.rawY - downY).toInt()
                    if (BubblePlacement.isTap(dx, dy, dp(6))) {
                        v.performClick()
                        togglePanel()
                    } else {
                        val s = BubblePlacement.snapToEdge(p.x, p.y, size, screenW(), screenH())
                        p.x = s.x; p.y = s.y; bubbleX = s.x; bubbleY = s.y
                        runCatching { wm.updateViewLayout(v, p) }
                    }
                    true
                }
                else -> false
            }
        }
        runCatching { wm.addView(root, p) }.onSuccess { bubble = root }
        refreshBubble(lastState)
    }

    private fun refreshBubble(s: ControllerState) {
        val label = (bubble as? FrameLayout)?.findViewWithTag<TextView>("label") ?: return
        label.setTextColor(
            when (s.mode) {
                FeedMode.LIVE -> NEON_CYAN
                FeedMode.PAUSED -> AMBER
                FeedMode.BLANK -> RED
                else -> GREY
            }
        )
    }

    // ---- panel --------------------------------------------------------------------------------

    private fun togglePanel() {
        if (panel != null) removePanel() else showPanel()
    }

    private fun showPanel() {
        val host = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat(); setColor(BG); setStroke(dp(2), NEON_CYAN)
            }
        }
        val scroll = ScrollView(this).apply { addView(host) }
        panelHost = host
        panel = scroll
        rebuildPanel(lastState)
        val p = overlayParams(dp(PANEL_DP), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        runCatching { wm.addView(scroll, p) }.onFailure { panel = null; panelHost = null }
        fitPanel()
    }

    private fun fitPanel() {
        val v = panel ?: return
        val host = panelHost ?: return
        host.measure(
            View.MeasureSpec.makeMeasureSpec(dp(PANEL_DP), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.UNSPECIFIED
        )
        val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
        lp.height = minOf(host.measuredHeight, (screenH() * 0.8f).toInt())
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun removePanel() {
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
        panelHost = null
    }

    private fun rebuildPanel(s: ControllerState) {
        val host = panelHost ?: return
        host.removeAllViews()
        val ctl = LiveController.get()
        host.addView(text(getString(R.string.ctl_panel_title), 16f, NEON_CYAN, bold = true))
        host.addView(text(ControllerLabels.statusLine(s), 13f, Color.WHITE))
        s.message?.let { host.addView(text(it, 12f, AMBER)) }

        if (s.mode == FeedMode.OFFLINE) {
            host.addView(button(getString(R.string.ctl_open_app)) { openApp() })
        } else {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val pause = if (s.mode == FeedMode.LIVE) R.string.ctl_pause else R.string.ctl_resume
            row.addView(button(getString(pause), 1f) { ctl.dispatch(ControlIntent.Toggle) })
            val blank = if (s.mode == FeedMode.BLANK) R.string.ctl_unblank else R.string.ctl_blank
            row.addView(button(getString(blank), 1f) {
                ctl.dispatch(if (s.mode == FeedMode.BLANK) ControlIntent.Unblank else ControlIntent.Blank)
            })
            host.addView(row)

            host.addView(text(getString(R.string.ctl_sources), 13f, NEON_MAGENTA, bold = true))
            s.sources.forEach { src ->
                val mark = if (src.id == s.sourceId) "● " else "○ "
                host.addView(button(mark + src.name) { ctl.dispatch(ControlIntent.SelectSource(src.id)) { openApp() } })
            }

            host.addView(text(getString(R.string.ctl_presets), 13f, NEON_MAGENTA, bold = true))
            host.addView(text(getString(R.string.ctl_presets_hint), 11f, GREY))
            val slots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until QuickPresetBook.SLOT_COUNT) {
                val preset = s.presets.getOrNull(i)
                val b = button("${i + 1}", 1f) { ctl.dispatch(ControlIntent.ApplySlot(i)) { openApp() } }
                b.alpha = if (preset == null) 0.5f else 1f
                b.setOnLongClickListener { ctl.dispatchSaveSlot(i); true }
                if (s.activeSlot == i) b.setTextColor(NEON_CYAN)
                b.contentDescription = preset?.name ?: getString(R.string.ctl_slot_empty, i + 1)
                slots.addView(b)
            }
            host.addView(slots)
        }
        val foot = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        foot.addView(button(getString(R.string.ctl_open_app), 1f) { openApp() })
        foot.addView(button(getString(R.string.ctl_hide), 1f) { removePanel() })
        host.addView(foot)
        host.addView(text(getString(R.string.capture_banner), 10f, GREY))
        fitPanel()
    }

    private fun openApp() {
        removePanel()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(2))
    }

    private fun button(label: String, weight: Float = 0f, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f; setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat(); setColor(Color.parseColor("#1A2236")); setStroke(dp(1), NEON_CYAN)
        }
        minHeight = 0; minimumHeight = dp(40)
        setOnClickListener { onClick() }
        layoutParams = if (weight > 0f) {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight).also { it.setMargins(dp(2), dp(3), dp(2), dp(3)) }
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.setMargins(0, dp(3), 0, dp(3)) }
        }
    }

    companion object {
        const val ACTION_START = "com.victorious.cam.action.CONTROLLER_START"
        const val ACTION_STOP = "com.victorious.cam.action.CONTROLLER_STOP"
        const val CHANNEL_ID = "victorcam_live_controller"
        const val NOTIF_ID = 4401
        private const val BUBBLE_DP = 52
        private const val PANEL_DP = 280
        private val NEON_CYAN = Color.parseColor("#00E5FF")
        private val NEON_MAGENTA = Color.parseColor("#FF2BD6")
        private val BG = Color.parseColor("#0B0F1A")
        private val AMBER = Color.parseColor("#FFB300")
        private val RED = Color.parseColor("#FF5252")
        private val GREY = Color.parseColor("#8A94A6")

        @Volatile var running: Boolean = false
            private set

        fun start(context: Context) {
            context.startForegroundService(
                Intent(context, LiveControllerService::class.java).setAction(ACTION_START)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LiveControllerService::class.java))
        }
    }
}

/** Text for the surfaces; pure so it can be tested. */
object ControllerLabels {
    fun statusLine(s: ControllerState): String = when (s.mode) {
        FeedMode.OFFLINE -> "Open VictorCam to control the feed"
        FeedMode.IDLE -> "Stopped" + (s.sourceName?.let { " · $it" } ?: "")
        FeedMode.LIVE -> "Live" + (s.sourceName?.let { " · $it" } ?: "")
        FeedMode.PAUSED -> "Paused" + (s.sourceName?.let { " · $it" } ?: "")
        FeedMode.BLANK -> "Blank" + (s.sourceName?.let { " · $it" } ?: "")
    }
}
