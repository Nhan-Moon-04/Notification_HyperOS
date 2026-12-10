package com.nhandev.notificationfix.domain

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.nhandev.notificationfix.NotificationFixApp
import com.nhandev.notificationfix.R
import com.nhandev.notificationfix.ui.SleepTimerPopupActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ultra-lightweight native Dynamic Island Overlay for the Sleep Timer.
 *
 * Battery optimization:
 * - Zero Compose runtime overhead inside overlay (pure Android Views).
 * - Immediately pauses the 1s visual ticker on `ACTION_SCREEN_OFF` -> 0.0% screen-off battery drain!
 * - Auto-stops the service the instant the timer expires or is cancelled.
 *
 * Cutout-aware UX:
 * - Collapsed pill leaves a clean center bridge around the punch-hole camera:
 *   left wing shows locked app icon + sleep accent, right wing shows live tabular countdown.
 * - Tapping expands smoothly into an interactive island card showing locked app name,
 *   countdown, progress bar, and 1-tap `+5 phút`, `+10 phút`, and `Hủy` controls.
 */
class DynamicIslandOverlayService : Service() {

    companion object {
        private const val TAG = "DynamicIsland"
        private const val AUTO_COLLAPSE_MS = 8_000L

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, DynamicIslandOverlayService::class.java)
            try {
                context.startService(intent)
            } catch (e: Exception) {
                // On Android 8+ if triggered from background (e.g. boot restore), live notification
                // still works natively without needing background service launch.
                Log.w(TAG, "Deferred overlay start (background restricted): ${e.message}")
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, DynamicIslandOverlayService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var windowManager: WindowManager
    private lateinit var sleepTimerManager: SleepTimerManager
    private var rootFrame: FrameLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    // Collapsed pill views
    private var collapsedContainer: LinearLayout? = null
    private var collapsedIcon: ImageView? = null
    private var collapsedTime: TextView? = null

    // Expanded card views
    private var expandedContainer: LinearLayout? = null
    private var expandedIcon: ImageView? = null
    private var expandedTitle: TextView? = null
    private var expandedSubtitle: TextView? = null
    private var expandedTime: TextView? = null
    private var progressFill: View? = null
    private var progressTrackWidthPx: Int = 1

    private var isExpanded = false
    private var isScreenInteractive = true
    private var currentIconPkg: String = ""
    private var currentState: SleepTimerState = SleepTimerState()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    stopVisualTicker()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    refreshCountdownViews()
                    startVisualTickerIfNeeded()
                }
            }
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isScreenInteractive || !currentState.isActive) return
            val rem = currentState.remainingMillis()
            refreshCountdownViews()
            if (rem > 0L) {
                handler.postDelayed(this, 1000L)
            }
        }
    }

    private val autoCollapseRunnable = Runnable {
        if (isExpanded) setExpanded(false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        sleepTimerManager = NotificationFixApp.from(this).container.sleepTimerManager
        isScreenInteractive = (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(screenReceiver, filter)
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        attachOverlayView()

        scope.launch {
            sleepTimerManager.state.collectLatest { st ->
                currentState = st
                if (!st.isActive || !st.dynamicIslandEnabled || !Settings.canDrawOverlays(this@DynamicIslandOverlayService)) {
                    stopSelf()
                    return@collectLatest
                }
                bindStateMetadata(st)
                refreshCountdownViews()
                startVisualTickerIfNeeded()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val st = sleepTimerManager.state.value
        if (!st.isActive || !st.dynamicIslandEnabled || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        currentState = st
        bindStateMetadata(st)
        refreshCountdownViews()
        startVisualTickerIfNeeded()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopVisualTicker()
        handler.removeCallbacks(autoCollapseRunnable)
        scope.cancel()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        rootFrame?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        rootFrame = null
        super.onDestroy()
    }

    private fun attachOverlayView() {
        val root = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }

        val collapsed = buildCollapsedPill()
        val expanded = buildExpandedCard().apply {
            visibility = View.GONE
        }

        root.addView(
            collapsed,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ),
        )
        root.addView(
            expanded,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ),
        )

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(7)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            windowManager.addView(root, params)
            rootFrame = root
            layoutParams = params
            collapsedContainer = collapsed
            expandedContainer = expanded
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach Dynamic Island overlay: ${e.message}")
            stopSelf()
        }
    }

    private fun buildCollapsedPill(): LinearLayout {
        val pillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(999).toFloat()
            setColor(Color.parseColor("#F5050508"))
            setStroke(dp(1), Color.parseColor("#2A2A36"))
        }

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg
            elevation = dp(8).toFloat()
            minimumHeight = dp(34)
            setPadding(dp(10), dp(4), dp(12), dp(4))
            setOnClickListener { setExpanded(true) }
        }

        // Left wing: locked app icon (or crescent moon fallback)
        val icon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(R.drawable.ic_tile_sleep)
        }
        collapsedIcon = icon
        pill.addView(icon, LinearLayout.LayoutParams(dp(18), dp(18)))

        // Center cutout bridge so front punch-hole camera never overlaps icon or countdown!
        val cameraBridge = View(this)
        pill.addView(cameraBridge, LinearLayout.LayoutParams(dp(34), dp(1)))

        // Right wing: tiny moon accent + live tabular countdown
        val moonDot = ImageView(this).apply {
            setImageResource(R.drawable.ic_tile_sleep)
            setColorFilter(Color.parseColor("#818CF8"))
        }
        pill.addView(
            moonDot,
            LinearLayout.LayoutParams(dp(12), dp(12)).apply {
                marginEnd = dp(4)
            },
        )

        val timeTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            text = "00:00"
        }
        collapsedTime = timeTv
        pill.addView(timeTv)

        return pill
    }

    private fun buildExpandedCard(): LinearLayout {
        val screenW = resources.displayMetrics.widthPixels
        val cardWidth = min(screenW - dp(24), dp(356))

        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(26).toFloat()
            setColor(Color.parseColor("#FA09090F"))
            setStroke(dp(1), Color.parseColor("#2E2E3D"))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            elevation = dp(14).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = ViewGroup.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // ── Header Row ──
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                setExpanded(false)
                openPopupActivity()
            }
        }

        val appIcon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(R.drawable.ic_tile_sleep)
        }
        expandedIcon = appIcon
        headerRow.addView(
            appIcon,
            LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                marginEnd = dp(10)
            },
        )

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val titleTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            text = "Hẹn giờ ngủ"
        }
        expandedTitle = titleTv

        val subTv = TextView(this).apply {
            setTextColor(Color.parseColor("#A1A1B5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            text = "Khóa đếm ngược · Tự tắt khi hết giờ"
        }
        expandedSubtitle = subTv

        titleCol.addView(titleTv)
        titleCol.addView(subTv)
        headerRow.addView(
            titleCol,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            },
        )

        val bigTime = TextView(this).apply {
            setTextColor(Color.parseColor("#A5B4FC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            text = "25:00"
        }
        expandedTime = bigTime
        headerRow.addView(
            bigTime,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(8)
            },
        )

        val collapseBtn = TextView(this).apply {
            text = "▴"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#D4D4DF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1D1D28"))
            }
            setOnClickListener { setExpanded(false) }
        }
        headerRow.addView(collapseBtn, LinearLayout.LayoutParams(dp(28), dp(28)))

        card.addView(
            headerRow,
            LinearLayout.LayoutParams(cardWidth - dp(32), ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        // ── Sleek Progress Track ──
        progressTrackWidthPx = cardWidth - dp(32)
        val track = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(99).toFloat()
                setColor(Color.parseColor("#1D1D29"))
            }
        }
        val fill = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(99).toFloat()
                setColor(Color.parseColor("#6366F1"))
            }
        }
        progressFill = fill
        track.addView(fill, FrameLayout.LayoutParams(progressTrackWidthPx, dp(3)))
        card.addView(
            track,
            LinearLayout.LayoutParams(progressTrackWidthPx, dp(3)).apply {
                topMargin = dp(11)
                bottomMargin = dp(12)
            },
        )

        // ── Interactive Action Pills (+5p | +10p | Hủy) ──
        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val add5Btn = buildActionPill(
            label = "+5 phút",
            bgColor = "#252B52",
            textColor = "#C7D2FE",
        ) {
            sleepTimerManager.addMinutes(5)
            scheduleAutoCollapse()
        }
        val add10Btn = buildActionPill(
            label = "+10 phút",
            bgColor = "#1B1B26",
            textColor = "#E4E4EE",
        ) {
            sleepTimerManager.addMinutes(10)
            scheduleAutoCollapse()
        }
        val cancelBtn = buildActionPill(
            label = "Hủy",
            bgColor = "#3B1822",
            textColor = "#FDA4AF",
        ) {
            sleepTimerManager.cancelTimer()
        }

        actionsRow.addView(
            add5Btn,
            LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(8) },
        )
        actionsRow.addView(
            add10Btn,
            LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(8) },
        )
        actionsRow.addView(
            cancelBtn,
            LinearLayout.LayoutParams(0, dp(34), 0.85f),
        )

        card.addView(
            actionsRow,
            LinearLayout.LayoutParams(cardWidth - dp(32), ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        return card
    }

    private fun buildActionPill(
        label: String,
        bgColor: String,
        textColor: String,
        onClick: () -> Unit,
    ): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(textColor))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor(bgColor))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun setExpanded(expand: Boolean) {
        if (isExpanded == expand) return
        isExpanded = expand
        rootFrame?.let { root ->
            val transition = AutoTransition().apply { duration = 200L }
            TransitionManager.beginDelayedTransition(root, transition)
        }
        collapsedContainer?.visibility = if (expand) View.GONE else View.VISIBLE
        expandedContainer?.visibility = if (expand) View.VISIBLE else View.GONE

        if (expand) {
            refreshCountdownViews()
            scheduleAutoCollapse()
        } else {
            handler.removeCallbacks(autoCollapseRunnable)
        }
    }

    private fun scheduleAutoCollapse() {
        handler.removeCallbacks(autoCollapseRunnable)
        handler.postDelayed(autoCollapseRunnable, AUTO_COLLAPSE_MS)
    }

    private fun bindStateMetadata(state: SleepTimerState) {
        val label = state.targetLabel.ifBlank { "ứng dụng" }
        expandedTitle?.text = state.targetLabel.ifBlank { "Hẹn giờ ngủ" }
        expandedSubtitle?.text = if (state.volumeKeySkipEnabled) {
            "Khóa $label · Giữ Vol+/− để chuyển bài"
        } else {
            "Khóa vào $label · Tự đóng khi hết giờ"
        }

        if (state.targetPackage.isNotBlank() && state.targetPackage != currentIconPkg) {
            currentIconPkg = state.targetPackage
            val drawable: Drawable? = try {
                packageManager.getApplicationIcon(state.targetPackage)
            } catch (_: Exception) {
                null
            }
            if (drawable != null) {
                collapsedIcon?.clearColorFilter()
                collapsedIcon?.setImageDrawable(drawable)
                expandedIcon?.clearColorFilter()
                expandedIcon?.setImageDrawable(drawable)
            } else {
                collapsedIcon?.setImageResource(R.drawable.ic_tile_sleep)
                collapsedIcon?.setColorFilter(Color.parseColor("#A5B4FC"))
                expandedIcon?.setImageResource(R.drawable.ic_tile_sleep)
                expandedIcon?.setColorFilter(Color.parseColor("#A5B4FC"))
            }
        }
    }

    private fun refreshCountdownViews() {
        val rem = currentState.remainingMillis()
        val formatted = SleepTimerManager.formatCountdown(rem)
        collapsedTime?.text = formatted
        expandedTime?.text = formatted

        val progress = currentState.progress()
        progressFill?.let { fill ->
            val targetW = (progressTrackWidthPx * progress).roundToInt().coerceIn(dp(4), progressTrackWidthPx)
            val lp = fill.layoutParams
            if (lp.width != targetW) {
                lp.width = targetW
                fill.layoutParams = lp
            }
        }
    }

    private fun startVisualTickerIfNeeded() {
        stopVisualTicker()
        if (isScreenInteractive && currentState.isActive) {
            handler.postDelayed(tickRunnable, 1000L)
        }
    }

    private fun stopVisualTicker() {
        handler.removeCallbacks(tickRunnable)
    }

    private fun openPopupActivity() {
        val intent = Intent(this, SleepTimerPopupActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).roundToInt()
}
