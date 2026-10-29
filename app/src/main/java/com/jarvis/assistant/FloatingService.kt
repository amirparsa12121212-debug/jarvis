package com.jarvis.assistant

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import androidx.core.app.ServiceCompat
import kotlin.math.abs
import kotlin.math.min

class OrbView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var angle = 0f
    private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3500; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { angle = it.animatedValue as Float; invalidate() }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(cx, cy) - 4f
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#E0020B12"); c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.parseColor("#00E5FF"); c.drawCircle(cx, cy, r, p)
        val rect = RectF(cx - r * .72f, cy - r * .72f, cx + r * .72f, cy + r * .72f)
        p.strokeWidth = 5f
        for (k in 0 until 3) c.drawArc(rect, angle + k * 120f, 70f, false, p)
        val rect2 = RectF(cx - r * .45f, cy - r * .45f, cx + r * .45f, cy + r * .45f)
        p.strokeWidth = 3f
        for (k in 0 until 2) c.drawArc(rect2, -angle * 1.5f + k * 180f, 100f, false, p)
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#B5F6FF"); c.drawCircle(cx, cy, r * .16f, p)
    }
}

class FloatingService : Service() {
    companion object { @Volatile var running = false }
    private var wm: WindowManager? = null
    private var orb: OrbView? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("jarvis", "Jarvis", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, "jarvis").setContentTitle("جارویس فعال است")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
        ServiceCompat.startForeground(
            this, 1, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        addOrb()
    }

    private fun addOrb() {
        val w = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = w
        val size = (64 * resources.displayMetrics.density).toInt()
        val lp = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 300 }
        val v = OrbView(this)
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - sx).toInt(); val dy = (e.rawY - sy).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    if (moved) { lp.x = ox + dx; lp.y = oy + dy; w.updateViewLayout(v, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> { if (!moved) openJarvis(); true }
                else -> false
            }
        }
        w.addView(v, lp)
        orb = v
    }

    private fun openJarvis() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("listen", true)
        )
    }

    override fun onDestroy() {
        running = false
        orb?.let { runCatching { wm?.removeView(it) } }
        super.onDestroy()
    }
}
