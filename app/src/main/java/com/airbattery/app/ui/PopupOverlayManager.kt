package com.airbattery.app.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.airbattery.app.model.AirPodsModel
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.CaseBattery
import com.airbattery.app.model.LidState
import com.airbattery.app.model.MicSide
import com.airbattery.app.model.PodBattery

/**
 * Displays an iPhone-inspired floating battery card over other apps when the
 * AirPods lid is opened near the phone. Uses pure Android Views to avoid
 * LifecycleOwner requirements inside WindowManager overlay windows.
 */
class PopupOverlayManager(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: View? = null
    private var titleView: TextView? = null
    private var subtitleView: TextView? = null
    private var leftValueView: TextView? = null
    private var rightValueView: TextView? = null
    private var caseValueView: TextView? = null
    private var leftBar: ProgressBar? = null
    private var rightBar: ProgressBar? = null
    private var caseBar: ProgressBar? = null

    private val autoDismissRunnable = Runnable { dismiss() }

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(appContext)

    fun isShowing(): Boolean = overlayView != null

    fun show(status: AirPodsStatus, deviceName: String?, autoDismissMs: Long = AUTO_DISMISS_MS) {
        if (!canDrawOverlays() || windowManager == null) return

        mainHandler.post {
            if (overlayView == null) {
                createAndAttachOverlay()
            }
            bindData(status, deviceName)
            mainHandler.removeCallbacks(autoDismissRunnable)
            mainHandler.postDelayed(autoDismissRunnable, autoDismissMs)
        }
    }

    fun updateIfShowing(status: AirPodsStatus, deviceName: String?) {
        if (overlayView == null) return
        mainHandler.post {
            if (overlayView != null) {
                bindData(status, deviceName)
            }
        }
    }

    fun showPreview(currentStatus: AirPodsStatus?, deviceName: String?) {
        val sample = currentStatus ?: AirPodsStatus(
            model = AirPodsModel.AIRPODS_PRO_1,
            rawModelId = AirPodsModel.AIRPODS_PRO_1.modelId,
            left = PodBattery(levelPercent = 90, isCharging = false, isInEar = false),
            right = PodBattery(levelPercent = 80, isCharging = false, isInEar = false),
            caseBattery = CaseBattery(levelPercent = 70, isCharging = true, isCached = false),
            isFlipped = false,
            isLidOpen = true,
            rssi = -52,
            bleAddress = null,
            timestampMs = System.currentTimeMillis(),
            rawHex = ""
        )
        show(sample, deviceName ?: "AirPods Pro (Xem thử)")
    }

    fun dismiss() {
        mainHandler.post {
            mainHandler.removeCallbacks(autoDismissRunnable)
            val view = overlayView ?: return@post
            runCatching { windowManager?.removeViewImmediate(view) }
            overlayView = null
            titleView = null
            subtitleView = null
            leftValueView = null
            rightValueView = null
            caseValueView = null
            leftBar = null
            rightBar = null
            caseBar = null
        }
    }

    private fun createAndAttachOverlay() {
        val isDark = (appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (isDark) Color.parseColor("#F21C222D") else Color.parseColor("#F7FFFFFF")
        val primaryText = if (isDark) Color.WHITE else Color.parseColor("#111827")
        val secondaryText = if (isDark) Color.parseColor("#B0BEC5") else Color.parseColor("#6B7280")
        val strokeColor = if (isDark) Color.parseColor("#33FFFFFF") else Color.parseColor("#1A000000")

        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            val padH = dp(20)
            val padV = dp(18)
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(bgColor)
                setStroke(dp(1), strokeColor)
            }
            elevation = dp(12).toFloat()
        }

        val headerRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleCol = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        titleView = TextView(appContext).apply {
            setTextColor(primaryText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }
        subtitleView = TextView(appContext).apply {
            setTextColor(secondaryText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
        }
        titleCol.addView(titleView)
        titleCol.addView(subtitleView)

        val closeBtn = TextView(appContext).apply {
            text = "✕"
            setTextColor(secondaryText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            val size = dp(32)
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isDark) Color.parseColor("#26FFFFFF") else Color.parseColor("#14000000"))
            }
            setOnClickListener { dismiss() }
        }

        headerRow.addView(titleCol)
        headerRow.addView(closeBtn)
        card.addView(headerRow)

        val batteryRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
            }
        }

        val (leftCol, lVal, lBar) = buildBatteryColumn("Tai trái", primaryText, secondaryText)
        val (rightCol, rVal, rBar) = buildBatteryColumn("Tai phải", primaryText, secondaryText)
        val (caseCol, cVal, cBar) = buildBatteryColumn("Hộp sạc", primaryText, secondaryText)

        leftValueView = lVal
        rightValueView = rVal
        caseValueView = cVal
        leftBar = lBar
        rightBar = rBar
        caseBar = cBar

        batteryRow.addView(leftCol)
        batteryRow.addView(rightCol)
        batteryRow.addView(caseCol)
        card.addView(batteryRow)

        val params = WindowManager.LayoutParams(
            appContext.resources.displayMetrics.widthPixels - dp(24),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }

        runCatching {
            windowManager?.addView(card, params)
            overlayView = card
        }
    }

    private fun buildBatteryColumn(
        label: String,
        primaryText: Int,
        secondaryText: Int
    ): Triple<LinearLayout, TextView, ProgressBar> {
        val col = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val labelView = TextView(appContext).apply {
            text = label
            setTextColor(secondaryText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

        val valueView = TextView(appContext).apply {
            text = "--"
            setTextColor(primaryText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(6))
        }

        val bar = ProgressBar(appContext, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(6)
            )
        }

        col.addView(labelView)
        col.addView(valueView)
        col.addView(bar)
        return Triple(col, valueView, bar)
    }

    private fun bindData(status: AirPodsStatus, deviceName: String?) {
        titleView?.text = deviceName?.takeIf { it.isNotBlank() } ?: status.model.displayName
        subtitleView?.text = buildString {
            append(status.model.displayName)
            append(" • ")
            when (status.lidState) {
                LidState.OPEN -> append("Nắp đang mở")
                LidState.CLOSED -> append("Nắp đã đóng")
                LidState.NOT_IN_CASE -> append("Đang dùng")
                LidState.UNKNOWN -> append("BLE trực tiếp")
            }
            if (status.activeMicSide != MicSide.NONE) {
                append(" • ")
                append(status.activeMicSide.label)
            }
        }

        bindBatterySlot(leftValueView, leftBar, status.left.levelPercent, status.left.isCharging)
        bindBatterySlot(rightValueView, rightBar, status.right.levelPercent, status.right.isCharging)
        val suffix = if (status.caseBattery.isCached && status.caseBattery.levelPercent != null) "*" else ""
        bindBatterySlot(
            caseValueView,
            caseBar,
            status.caseBattery.levelPercent,
            status.caseBattery.isCharging,
            suffix
        )
    }

    private fun bindBatterySlot(
        valueView: TextView?,
        bar: ProgressBar?,
        percent: Int?,
        isCharging: Boolean,
        suffix: String = ""
    ) {
        val bolt = if (isCharging) " ⚡" else ""
        valueView?.text = percent?.let { "$it%$suffix$bolt" } ?: "--"
        bar?.progress = percent?.coerceIn(0, 100) ?: 0

        val color = when {
            percent == null -> Color.parseColor("#9E9E9E")
            isCharging -> Color.parseColor("#2E7D32")
            percent <= 20 -> Color.parseColor("#D32F2F")
            percent <= 40 -> Color.parseColor("#ED6C02")
            else -> Color.parseColor("#2E7D32")
        }
        bar?.progressDrawable?.setTint(color)
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            appContext.resources.displayMetrics
        ).toInt()
    }

    companion object {
        private const val AUTO_DISMISS_MS = 6_000L
    }
}
