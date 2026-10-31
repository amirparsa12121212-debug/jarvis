package com.jarvis.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.random.Random

object AvatarState {
    @Volatile var speaking = false
}

object AppControl {
    var shutdown: (() -> Unit)? = null
}

@Composable
fun AvatarBox() {
    AndroidView(factory = { AvatarView(it) }, modifier = Modifier.size(195.dp, 260.dp))
}

class AvatarView(ctx: Context) : View(ctx) {
    companion object {
        private var bmp: Bitmap? = null
        private var tried = false
        // مختصات روی تصویر اصلی ۷۸۴×۱۱۶۸
        private const val CROP_L = 110f
        private const val CROP_T = 70f
        private const val CROP_W = 564f
        private const val SPLIT_Y = 437f
        private const val MOUTH_L = 333f
        private const val MOUTH_R = 455f
        private const val MAX_DROP = 26f
    }

    private val density = resources.displayMetrics.density
    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#00E5FF")
    }
    private var open = 0f
    private var target = 0f
    private var nextChange = 0L
    private val srcR = Rect()
    private val dstR = RectF()

    init {
        if (!tried) {
            tried = true
            bmp = runCatching { ctx.assets.open("jarvis.jpg").use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            if (AvatarState.speaking) {
                if (now >= nextChange) {
                    target = if (Random.nextFloat() < 0.2f) 0.05f else 0.35f + Random.nextFloat() * 0.65f
                    nextChange = now + 70 + Random.nextInt(90)
                }
            } else target = 0f
            val before = open
            open += (target - open) * 0.4f
            if (open < 0.01f) open = 0f
            if (open != before) invalidate()
            if (open == 0f && !AvatarState.speaking) postDelayed(this, 120) else postOnAnimation(this)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rad = 26f * density
        val clip = Path().apply { addRoundRect(RectF(0f, 0f, w, h), rad, rad, Path.Direction.CW) }
        c.save()
        c.clipPath(clip)
        val b = bmp
        if (b == null) {
            c.drawColor(Color.parseColor("#06222B"))
            fill.color = Color.parseColor("#00E5FF")
            fill.textSize = h * 0.4f
            fill.textAlign = Paint.Align.CENTER
            c.drawText("J", w / 2, h * 0.6f, fill)
        } else drawFace(c, b, w)
        c.restore()
        border.strokeWidth = 2.5f * density
        c.drawRoundRect(RectF(1f, 1f, w - 1, h - 1), rad, rad, border)
    }

    private fun drawFace(c: Canvas, b: Bitmap, viewW: Float) {
        val k = b.width / 784f
        val s = viewW / (CROP_W * k)
        val bw = b.width
        val bh = b.height
        val sy = (SPLIT_Y * k).toInt()
        val d = open * MAX_DROP * k
        c.save()
        c.scale(s, s)
        c.translate(-CROP_L * k, -CROP_T * k)

        srcR.set(0, 0, bw, sy)
        dstR.set(0f, 0f, bw.toFloat(), sy.toFloat())
        c.drawBitmap(b, srcR, dstR, imgPaint)

        if (d > 0.5f) {
            srcR.set(0, sy - 2, bw, sy)
            dstR.set(0f, sy.toFloat(), bw.toFloat(), sy + d)
            c.drawBitmap(b, srcR, dstR, imgPaint)
        }

        srcR.set(0, sy, bw, bh)
        dstR.set(0f, sy + d, bw.toFloat(), bh + d)
        c.drawBitmap(b, srcR, dstR, imgPaint)

        if (d > 0.5f) {
            val l = MOUTH_L * k
            val r = MOUTH_R * k
            val cx = (l + r) / 2
            val p = Path()
            p.moveTo(l, sy.toFloat())
            p.lineTo(r, sy.toFloat())
            p.cubicTo(r, sy + d * 1.3f, l, sy + d * 1.3f, l, sy.toFloat())
            p.close()
            fill.color = Color.parseColor("#1E0508")
            c.drawPath(p, fill)
            if (d > 10f * k) {
                fill.color = Color.parseColor("#7A2E34")
                val tw = (r - l) * 0.26f
                val th = d * 0.22f
                val ty = sy + d * 0.62f
                c.drawOval(RectF(cx - tw, ty - th, cx + tw, ty + th), fill)
            }
        }
        c.restore()
    }
}
