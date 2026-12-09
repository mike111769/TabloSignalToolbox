package com.tablotoolbox.signal

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/** Wide, rounded red-to-yellow-to-green reception meter designed for a TV at couch distance. */
class SignalMeterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff303c4c.toInt() }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var score: Int? = null

    fun setScore(value: Int?) {
        score = value?.coerceIn(0, 100)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = height.toFloat()
        val radius = h / 2f
        val bounds = RectF(0f, 0f, width.toFloat(), h)
        canvas.drawRoundRect(bounds, radius, radius, trackPaint)
        val amount = score ?: 0
        if (amount <= 0) return
        val filled = max(h, width * amount / 100f)
        fillPaint.shader = LinearGradient(
            0f, 0f, width.toFloat(), 0f,
            intArrayOf(0xffef5350.toInt(), 0xffffca45.toInt(), 0xff35c879.toInt()),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(RectF(0f, 0f, filled, h), radius, radius, fillPaint)
        fillPaint.shader = null
    }
}
