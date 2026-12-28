package io.github.midvella.vixarecord.capture

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.*
import android.view.WindowManager.LayoutParams
import android.widget.*
import io.github.midvella.vixarecord.R
import io.github.midvella.vixarecord.ui.Consent
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** A launcher button before capture, then countdown and controls owned by the service. */
class Overlay(private val app: Context, private val opacity: Int) {
    companion object {
        private var idle: WeakReference<Overlay>? = null

        fun arm(context: Context, opacity: Int) {
            disarm()
            val overlay = Overlay(context.applicationContext, opacity).apply {
                attachBall()
                bubble?.apply {
                    text = "●"
                    contentDescription = app.getString(R.string.start)
                }
            }
            // The attached view owns its listeners. Never keep a dismissed window alive.
            idle = WeakReference(overlay)
        }

        fun disarm() {
            idle?.get()?.close()
            idle = null
        }
    }
    private val wm = app.getSystemService(WindowManager::class.java)
    private var view: View? = null
    private var number: TextView? = null
    private var bubble: TextView? = null
    private var reported = false
    private var state = Status()
    private fun dp(n: Int) = (app.resources.displayMetrics.density * n).roundToInt()
    private fun TextView.face(text: String, size: Float) = apply {
        this.text = text
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
    }
    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(color)
    }

    private fun show(window: View, params: LayoutParams) {
        try {
            wm.addView(window, params)
            view = window
        } catch (_: RuntimeException) {
            close()
            if (!reported) Toast.makeText(app, R.string.overlay_denied, Toast.LENGTH_LONG).show()
            reported = true
        }
    }

    private fun params(w: Int, h: Int) = LayoutParams(w, h, LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_SECURE,
        PixelFormat.TRANSLUCENT)

    fun render(next: Status) {
        state = next
        if (next.phase == Phase.COUNTDOWN) {
            if (number == null && !reported) {
                close()
                val panel = LinearLayout(app).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(10), dp(20), dp(20))
                    background = shape(0xee1b1828.toInt(), 30)
                    number = TextView(app).face(next.seconds.toString(), 62f)
                    addView(number, dp(168), dp(90))
                    addView(TextView(app).face(app.getString(R.string.skip), 16f).apply {
                        background = shape(0xff6741cc.toInt(), 20)
                        setOnClickListener { app.command(Command.SKIP) }
                    }, dp(168), dp(48))
                }
                show(panel, params(-2, -2).apply { gravity = Gravity.CENTER })
            }
            number?.text = "%d".format(next.seconds)
        } else if (next.active && opacity > 0) {
            if (bubble == null && !reported) {
                close()
                attachBall()
            }
            val replay = next.replaySeconds > 0
            bubble?.apply {
                text = when {
                    replay -> "↶${next.replaySeconds}"
                    next.phase == Phase.LIVE -> "Ⅱ"
                    else -> "▶"
                }
                contentDescription = if (replay) app.getString(R.string.save_last, next.replaySeconds)
                    else app.getString(if (next.phase == Phase.LIVE) R.string.pause else R.string.resume)
            }
        } else close()
    }

    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    private fun attachBall() {
        val size = dp(50)
        val layout = params(size, size).apply {
            // Coordinates follow the physical pointer even in RTL locales.
            gravity = Gravity.TOP or Gravity.LEFT
            alpha = opacity / 100f
        }
        val prefs = app.getSharedPreferences("studio", Context.MODE_PRIVATE)
        var right = prefs.getBoolean("ballRight", true)
        var vertical = prefs.getFloat("ballY", .35f)
        var travelX = 0
        var travelY = 0
        fun move(x: Int, y: Int) {
            layout.x = x.coerceIn(0, travelX)
            layout.y = y.coerceIn(0, travelY)
            val ball = bubble ?: return
            if (ball.isAttachedToWindow) runCatching { wm.updateViewLayout(ball, layout) }
        }
        fun dock() {
            val margin = minOf(dp(4), travelX / 2)
            move(if (right) travelX - margin else margin, (vertical * travelY).roundToInt())
        }
        fun resize() {
            val metrics = app.resources.displayMetrics
            var width = metrics.widthPixels
            var height = metrics.heightPixels
            if (Build.VERSION.SDK_INT >= 30) {
                val window = wm.maximumWindowMetrics
                val bars = window.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                width = window.bounds.width() - bars.left - bars.right
                height = window.bounds.height() - bars.top - bars.bottom
            }
            travelX = (width - size).coerceAtLeast(0)
            travelY = (height - size).coerceAtLeast(0)
            dock()
        }
        // The start button can be visible before a capture service exists.
        val ball = object : TextView(app) {
            override fun onConfigurationChanged(newConfig: Configuration) {
                super.onConfigurationChanged(newConfig)
                resize()
            }
        }.face("", 17f)
        bubble = ball
        ball.background = shape(0xff6741cc.toInt(), 32).apply { setStroke(dp(2), Color.WHITE) }
        ball.setOnClickListener {
            if (state.phase == Phase.READY) {
                // Consent removes the launcher once it actually opens.
                runCatching {
                    app.startActivity(Intent(app, Consent::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { Toast.makeText(app, R.string.open_error, Toast.LENGTH_LONG).show() }
                return@setOnClickListener
            }
            app.command(when {
                state.replaySeconds > 0 -> Command.SAVE
                state.phase == Phase.LIVE -> Command.PAUSE
                else -> Command.RESUME
            })
        }
        ball.setOnLongClickListener {
            if (state.phase == Phase.READY) disarm() else app.command(Command.STOP)
            true
        }
        var x = 0f
        var y = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        val slop = ViewConfiguration.get(app).scaledTouchSlop
        ball.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x = event.rawX
                    y = event.rawY
                    startX = layout.x
                    startY = layout.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - x
                    val dy = event.rawY - y
                    if (!dragging && dx * dx + dy * dy > slop * slop) {
                        dragging = true
                        v.cancelLongPress()
                        v.isPressed = false
                    }
                    if (dragging) {
                        move((startX + dx).roundToInt(), (startY + dy).roundToInt())
                        if (event.actionMasked == MotionEvent.ACTION_UP) {
                            right = layout.x > travelX / 2
                            vertical = layout.y.toFloat() / travelY.coerceAtLeast(1)
                            prefs.edit().putBoolean("ballRight", right).putFloat("ballY", vertical).apply()
                            dock()
                        }
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_CANCEL -> dock()
            }
            false
        }
        resize()
        show(ball, layout)
    }

    fun close() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
        bubble = null
        number = null
    }
}
