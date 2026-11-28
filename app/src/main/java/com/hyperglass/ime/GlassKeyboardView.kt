package com.hyperglass.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.inputmethodservice.KeyboardView
import android.util.AttributeSet
import kotlin.math.min

class GlassKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : KeyboardView(context, attrs) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(20f)
    }
    private val rect = RectF()
    private var dark = false
    private var textColor: Int = 0xFF1B2733.toInt()
    private var specialTop = 0x66B7D7FF.toInt()
    private var specialBottom = 0x3A8FB6F2.toInt()
    private var specialStroke = 0x88FFFFFF.toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val desired = layoutParams?.height ?: 0
        if (desired > 0 && desired != measuredHeight) {
            setMeasuredDimension(measuredWidth, desired)
        }
    }

    fun setDark(enabled: Boolean) {
        dark = enabled
        specialTop = if (enabled) 0x4A6FA8FF.toInt() else 0x66B7D7FF.toInt()
        specialBottom = if (enabled) 0x2E4E86E6.toInt() else 0x3A8FB6F2.toInt()
        specialStroke = if (enabled) 0x55B9D6FF.toInt() else 0x88FFFFFF.toInt()
        invalidate()
    }

    fun setPalette(isDark: Boolean, top: Int, bottom: Int, stroke: Int) {
        dark = isDark
        specialTop = top
        specialBottom = bottom
        specialStroke = stroke
        invalidate()
    }

    fun setTextColor(color: Int) {
        textColor = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val keyboard = keyboard ?: return

        val radius = dp(14f)
        val inset = dp(2f)
        val shadowRadius = dp(7f)

        for (key in keyboard.keys) {
            rect.set(
                (key.x + inset).toFloat(),
                (key.y + inset).toFloat(),
                (key.x + key.width - inset).toFloat(),
                (key.y + key.height - inset).toFloat()
            )
            if (rect.width() <= 0f || rect.height() <= 0f) continue

            val code = key.codes.firstOrNull() ?: 0
            val special = code < 0 || code == 32
            val pressed = key.pressed

            val top: Int
            val bottom: Int
            val stroke: Int
            val shadow: Int

            if (special) {
                top = specialTop
                bottom = specialBottom
                stroke = specialStroke
            } else if (dark) {
                top = 0x2FFFFFFF.toInt()
                bottom = 0x12FFFFFF.toInt()
                stroke = 0x33FFFFFF.toInt()
            } else {
                top = 0x33FFFFFF.toInt()
                bottom = 0x14FFFFFF.toInt()
                stroke = 0x77FFFFFF.toInt()
            }
            shadow = if (dark) 0x99000000.toInt() else 0x3D1B2A3A.toInt()

            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                if (pressed) brighten(top) else top,
                if (pressed) brighten(bottom) else bottom,
                Shader.TileMode.CLAMP
            )
            fillPaint.style = Paint.Style.FILL
            fillPaint.setShadowLayer(shadowRadius, 0f, dp(3f), shadow)
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            fillPaint.clearShadowLayer()

            strokePaint.color = stroke
            canvas.drawRoundRect(rect, radius, radius, strokePaint)

            highlightPaint.color = if (dark) 0x22FFFFFF else 0x66FFFFFF
            canvas.drawLine(rect.left + radius, rect.top + dp(1f), rect.right - radius, rect.top + dp(1f), highlightPaint)
        }

        val metrics = labelPaint.fontMetrics
        val baselineOffset = (metrics.ascent + metrics.descent) / 2f
        for (key in keyboard.keys) {
            val label = key.label ?: continue
            labelPaint.color = if (key.pressed) brighten(textColor) else textColor
            canvas.drawText(
                label.toString(),
                key.x + key.width / 2f,
                key.y + key.height / 2f - baselineOffset,
                labelPaint
            )
        }
    }

    private fun brighten(color: Int): Int {
        val alpha = min(255, Color.alpha(color) + 35)
        val red = min(255, Color.red(color) + 30)
        val green = min(255, Color.green(color) + 30)
        val blue = min(255, Color.blue(color) + 30)
        return Color.argb(alpha, red, green, blue)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}
