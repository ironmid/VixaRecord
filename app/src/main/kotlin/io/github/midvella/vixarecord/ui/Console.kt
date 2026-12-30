package io.github.midvella.vixarecord.ui

import android.content.Intent
import android.graphics.*
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.midvella.vixarecord.R
import io.github.midvella.vixarecord.capture.*
import kotlin.math.*

/** A decorative pair of contour fields, independent of microphone access. */
private class Contours(studio: android.content.Context) : View(studio) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val curve = Path()
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        line.strokeWidth = resources.displayMetrics.density * .85f
        line.shader = LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(0xff8161ff.toInt(), 0xffc192ff.toInt(), 0xffff7266.toInt(), 0xfffba494.toInt()),
            null, Shader.TileMode.CLAMP)
    }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        repeat(24) { n ->
            val t = n / 23f
            curve.reset()
            curve.moveTo(0f, h * (.38f + .48f*t))
            curve.cubicTo(w*.23f,h*(.95f-.94f*t),w*.26f,h*(.02f+.69f*t),w*.5f,h*.52f)
            curve.cubicTo(w*.74f,h*(1.02f-.7f*t),w*.8f,h*(-.13f+.99f*t),w,h*(.64f-.47f*t))
            line.alpha = 80 + (145 * t).toInt()
            c.drawPath(curve,line)
        }
    }
}

fun Studio.console(state: Status) = stack().apply {
    val p = preferences.profile
    val seconds = if (state.phase == Phase.READY) preferences.controls.replaySeconds else state.replaySeconds
    val replay = seconds > 0
    add(stack(true).apply {
        add(icon(Glyph.MARK), dp(33), dp(33))
        space(dp(7))
        add(label("VixaRecord", 24, weight = 800).apply { letterSpacing = -.045f }, 0, WRAP, 1f)
        add(stack(true, true).apply {
            background = box(colors.card, 30)
            setPadding(dp(12),0,dp(12),0)
            add(icon(Glyph.CLOCK),dp(22),dp(22))
            if (p.limitMinutes > 0) {
                space(dp(4))
                add(label(getString(R.string.minutes,p.limitMinutes),13))
            }
        }.tap(getString(R.string.timer)) { setting(Option.LIMIT) }, WRAP, dp(46))
    }, FULL, dp(68))
    space(dp(9))
    if (state.phase == Phase.READY) {
        add(stack(true).apply {
            background = box(colors.card, 20)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            fun mode(title: String, active: Boolean, action: () -> Unit) {
                add(label(title, 14, if (active) colors.accent else colors.muted, 650, Gravity.CENTER).apply {
                    if (active) background = box(colors.tint, 16)
                    isSelected = active
                }.tap(action = action), 0, dp(42), 1f)
            }
            mode(getString(R.string.normal), !replay) {
                preferences.controls = preferences.controls.copy(replaySeconds = 0)
                refresh()
            }
            mode(getString(R.string.replay) + if (replay) " · $seconds" else "", replay) { setting(Option.REPLAY) }
        })
        space(dp(12))
    }
    val wide = resources.configuration.screenWidthDp >= 600 && resources.configuration.screenHeightDp < 520
    val dial = stack(horizontal = wide, center = true).apply {
        background = box(INK, 32)
        clipToOutline = true
        val readout = stack(center = true).apply {
            space(dp(22))
            add(stack(true, true).apply {
                val light = when (state.phase) {
                    Phase.READY -> 0xFF82EDC0.toInt()
                    Phase.LIVE -> CORAL
                    else -> 0xFFFFD080.toInt()
                }
                add(View(this@console).apply { background = box(light, 9) }, dp(7), dp(7))
                space(dp(8))
                add(label(getString(if (replay && state.phase == Phase.LIVE) R.string.buffering else state.phase.label).uppercase(resources.configuration.locales[0]), 12,
                    Color.WHITE, 650).apply { letterSpacing = .13f }, WRAP)
            }, FULL, dp(21))
            space(dp(6))
            timerText = label(duration(state.seconds), if (wide) 33 else 49, Color.WHITE, 550, Gravity.CENTER).apply {
                letterSpacing = -.036f
                fontFeatureSettings = "tnum"
            }
            add(timerText!!)
            space(dp(6))
            val size = state.size ?: screen().oriented(p.direction).fit(p.shortEdge)
            val codec = state.encoding?.let { "${it.codec.label}   ·   ${it.fps} fps" }
                ?: p.codec.label.ifEmpty { getString(R.string.automatic) }
            add(label("$size   ·   $codec", 14, 0xFFCAC5DB.toInt(), 500, Gravity.CENTER))
            if (wide) space(dp(22))
        }
        if (wide) add(readout,0,WRAP,1f) else add(readout)
        val action = when (state.phase) {
            Phase.READY -> if (replay) R.string.start_replay else R.string.start
            Phase.PREPARING, Phase.COUNTDOWN -> R.string.cancel
            Phase.SAVING -> R.string.saving
            else -> R.string.stop
        }
        fun toggle() {
            when (state.phase) {
                Phase.READY -> startActivity(Intent(this@console, Consent::class.java))
                Phase.SAVING -> Unit
                else -> command(Command.STOP)
            }
        }
        add(FrameLayout(this@console).apply {
            addView(Contours(this@console), FrameLayout.LayoutParams(FULL, FULL))
            val round = FrameLayout(this@console).apply {
                background = box(0xFF2E2333.toInt(), 62).apply { setStroke(dp(2), 0xFFB46572.toInt()) }
                val face = FrameLayout(this@console).apply {
                    background = box(CORAL, 50).apply {
                        setColors(intArrayOf(0xFFFF8263.toInt(), 0xFFFF493F.toInt()))
                    }
                    elevation = dp(6).toFloat()
                    val countdown = state.phase == Phase.COUNTDOWN
                    val mark = if (countdown) label(state.seconds.toString(), 28, Color.WHITE, 700, Gravity.CENTER)
                    else View(this@console).apply { background = box(Color.WHITE, if (state.active) 6 else 30) }
                    addView(mark, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
                }
                addView(face, FrameLayout.LayoutParams(dp(88), dp(88), Gravity.CENTER))
            }.tap(getString(action), ::toggle)
            addView(round, FrameLayout.LayoutParams(dp(106), dp(106), Gravity.CENTER))
        }, if (wide) dp(158) else FULL, dp(137))
        if (wide) space(dp(8))
        if (state.active) {
            val pause = state.phase == Phase.LIVE
            add(label(getString(if (pause) R.string.pause else R.string.resume), 15, Color.WHITE,
                650, Gravity.CENTER).apply { background = box(0xFF3E384F.toInt(), 24) }
                .tap { command(if (pause) Command.PAUSE else Command.RESUME) }, dp(148), dp(43))
        } else add(label(getString(action), 17, Color.WHITE, 650, Gravity.CENTER).tap(action = ::toggle), if (wide) dp(148) else FULL)
        if (wide) space(dp(20)) else space(dp(24))
    }
    add(dial)
    space(dp(12))
    when {
        state.phase == Phase.COUNTDOWN -> add(button(getString(R.string.skip)) { command(Command.SKIP) })
        state.active && replay -> add(button(getString(R.string.save_last, seconds)) { command(Command.SAVE) })
        state.phase == Phase.READY -> {
            add(presetStrip())
            val opacity = preferences.controls.bubbleOpacity
            if (opacity > 0) {
                space(dp(8))
                add(button(getString(if (Overlay.armed) R.string.disarm else R.string.arm)) {
                    when {
                        Overlay.armed -> Overlay.disarm()
                        android.provider.Settings.canDrawOverlays(this@console) -> Overlay.arm(this@console, opacity)
                        else -> overlayPermission()
                    }
                })
            }
            if (replay) {
                space(dp(8))
                add(label(getString(R.string.replay_brief), 13, colors.muted))
            }
        }
    }
    add(stack(true).apply {
        add(label(getString(R.string.quick), 20, weight = 720).apply { letterSpacing = -.02f }, 0, WRAP, 1f)
        add(stack(true, true).apply {
            add(label(getString(R.string.all_settings), 14, colors.accent, 600),WRAP)
            space(dp(3))
            add(icon(Glyph.ARROW, colors.accent),dp(15),dp(15))
        }.tap { navigate(2) }, WRAP, dp(48))
    })
    space(dp(5))
    fun tile(key: Option, glyph: Glyph) = stack().apply {
        background = box(colors.card, 22)
        setPadding(dp(16), dp(15), dp(16), dp(16))
        add(stack(true).apply {
            add(icon(glyph,colors.accent),dp(24),dp(24))
            flex()
            add(icon(Glyph.ARROW,colors.muted),dp(15),dp(15))
        })
        space(dp(14))
        add(label(getString(key.id), 13, colors.muted, 500))
        space(dp(5))
        add(label(value(key), 17, weight = 670))
    }.tap { setting(key) }
    add(stack(true).apply {
        add(tile(Option.SIZE,Glyph.EXPAND),0,WRAP,1f)
        space(dp(12))
        add(tile(Option.FPS,Glyph.FPS),0,WRAP,1f)
    })
    space(dp(12))
    add(stack(true).apply {
        add(tile(Option.SOUND,Glyph.AUDIO),0,WRAP,1f)
        space(dp(12))
        add(tile(Option.DELAY,Glyph.TIMER),0,WRAP,1f)
    })
}
