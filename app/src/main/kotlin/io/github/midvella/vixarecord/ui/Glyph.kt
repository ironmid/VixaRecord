package io.github.midvella.vixarecord.ui

import android.graphics.*
import android.view.View

enum class Glyph {
    RECORD, CLIPS, OPTIONS, ARROW, EXPAND, FPS, AUDIO, TIMER, CLOCK, CHECK, MARK,
    SELECT, SHARE
}

fun Studio.icon(symbol: Glyph, color: Int = colors.text): View = object : View(this) {
    val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.85f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        this.color = color
    }
    private val path = Path()
    override fun onDraw(c: Canvas) {
        c.scale(width / 24f, height / 24f)
        fun stroke(vararg xy: Int) {
            path.reset()
            path.moveTo(xy[0].toFloat(), xy[1].toFloat())
            for (i in 2 until xy.size step 2) path.lineTo(xy[i].toFloat(), xy[i + 1].toFloat())
            c.drawPath(path, pen)
        }
        fun circle(x: Int, y: Int, r: Float) = c.drawCircle(x.toFloat(), y.toFloat(), r, pen)
        fun dot(x: Int, y: Int, r: Float) {
            pen.style = Paint.Style.FILL
            circle(x, y, r)
            pen.style = Paint.Style.STROKE
        }
        when (symbol) {
            Glyph.MARK -> {
                pen.style = Paint.Style.FILL
                c.scale(.75f, .75f)
                c.translate(0f, 1f)
                c.drawPath(path.apply {
                    reset()
                    moveTo(1f, 5f); lineTo(9.2f, 5f); lineTo(16f, 20.2f); lineTo(20.2f, 11f)
                    lineTo(28f, 11f); lineTo(19.1f, 29f); lineTo(12.6f, 29f); close()
                }, pen)
                pen.color = CORAL
                c.drawCircle(25.5f, 5f, 4.5f, pen)
                pen.color = color
            }
            Glyph.RECORD -> { circle(12,12,9f); dot(12,12,4.4f) }
            Glyph.CLIPS -> {
                stroke(6,3,18,3)
                c.drawRoundRect(2f,6.5f,22f,21f,4f,4f,pen)
                pen.style = Paint.Style.FILL
                stroke(10,10,16,14,10,18)
            }
            Glyph.OPTIONS -> {
                for (y in listOf(5,12,19)) {
                    val knob = if (y == 12) 16 else 8
                    stroke(3,y,knob-3,y); stroke(knob+3,y,21,y); circle(knob,y,2.6f)
                }
            }
            Glyph.ARROW -> stroke(9,6,15,12,9,18)
            Glyph.EXPAND -> {
                repeat(4) { stroke(3,9,3,5,4,4,9,4); c.rotate(90f,12f,12f) }
            }
            Glyph.FPS -> {
                c.drawArc(2f,3f,22f,23f,150f,240f,false,pen)
                stroke(12,14,17,9)
                dot(12,14,2.1f)
                stroke(6,18,18,18)
            }
            Glyph.AUDIO -> {
                stroke(3,10,3,14); stroke(7,6,7,18); stroke(12,3,12,21)
                stroke(17,8,17,16); stroke(21,10,21,14)
            }
            Glyph.TIMER -> { circle(12,14,8f); stroke(10,2,14,2); stroke(18,7,20,5); stroke(12,14,12,10) }
            Glyph.CLOCK -> { circle(12,12,9f); stroke(12,7,12,12,16,14) }
            Glyph.CHECK -> stroke(4,12,10,18,20,6)
            Glyph.SELECT -> circle(12,12,9f)
            Glyph.SHARE -> {
                circle(6,12,2.8f); circle(18,5,2.8f); circle(18,19,2.8f)
                stroke(8,10,15,6); stroke(8,14,15,18)
            }
        }
    }
}
