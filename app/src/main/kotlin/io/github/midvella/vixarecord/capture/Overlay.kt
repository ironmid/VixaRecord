package io.github.midvella.vixarecord.capture

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import io.github.midvella.vixarecord.ui.Consent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.WindowManager.LayoutParams
import android.widget.*
import io.github.midvella.vixarecord.R
import kotlin.math.abs
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** The foreground service owns both windows. No overlay survives the projection. */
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
    private fun face(text: String, size: Float) = TextView(app).apply {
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
                    number = face(next.seconds.toString(), 62f)
                    addView(number, dp(168), dp(90))
                    addView(face(app.getString(R.string.skip), 16f).apply {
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

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBall() {
        val size = dp(50)
        val layout = params(size, size).apply {
            gravity = Gravity.TOP or Gravity.START
            flags = flags or LayoutParams.FLAG_LAYOUT_NO_LIMITS
            alpha = opacity / 100f
        }
        val ball = face("", 17f)
        bubble = ball
        var right = true
        var hidden = false
        var vertical = .35f
        fun width() = app.resources.displayMetrics.widthPixels
        fun height() = (app.resources.displayMetrics.heightPixels - size).coerceAtLeast(1)
        fun move() {
            layout.y = (vertical * height()).roundToInt()
            if (ball.isAttachedToWindow) runCatching { wm.updateViewLayout(ball, layout) }
        }
        fun dock(hide: Boolean) {
            hidden = hide
            val offset = if (hide) size - dp(18) else 0
            layout.x = if (right) width() - size + offset else -offset
            // A window with zero layout alpha loses touch events on some devices.
            // Clear the drawing, keep a narrow tappable edge, then drop masking.
            ball.alpha = if (hide) 0f else 1f
            layout.flags = if (hide) layout.flags and LayoutParams.FLAG_SECURE.inv()
                else layout.flags or LayoutParams.FLAG_SECURE
            layout.alpha = if (hide) .01f else opacity / 100f
            move()
        }
        val tuck = Runnable { dock(true) }
        fun reveal() {
            dock(false)
            ball.removeCallbacks(tuck)
            ball.postDelayed(tuck, 3200)
        }
        ball.background = shape(0xff6741cc.toInt(), 32).apply { setStroke(dp(2), Color.WHITE) }
        ball.setOnClickListener {
            if (!hidden && state.phase == Phase.READY) {
                runCatching {
                    app.startActivity(Intent(app, Consent::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { Toast.makeText(app, R.string.open_error, Toast.LENGTH_LONG).show() }
                disarm()
                return@setOnClickListener
            }
            if (!hidden) app.command(when {
                state.replaySeconds > 0 -> Command.SAVE
                state.phase == Phase.LIVE -> Command.PAUSE
                else -> Command.RESUME
            })
            reveal()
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
                    v.removeCallbacks(tuck)
                    x = event.rawX
                    y = event.rawY
                    startX = layout.x
                    startY = layout.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - x
                    val dy = event.rawY - y
                    if (abs(dx) + abs(dy) > slop) dragging = true
                    if (dragging) {
                        v.cancelLongPress()
                        layout.x = (startX + dx).roundToInt().coerceIn(0, (width() - size).coerceAtLeast(0))
                        vertical = ((startY + dy) / height()).coerceIn(0f, 1f)
                        move()
                    }
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> if (dragging) {
                    right = layout.x + size / 2 > width() / 2
                    reveal()
                    return@setOnTouchListener true
                }
            }
            false
        }
        reposition = { dock(hidden) }
        dock(false)
        show(ball, layout)
        if (view != null) reveal()
    }

    var reposition: (() -> Unit)? = null
        private set

    fun close() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
        bubble = null
        number = null
        reposition = null
    }
}
