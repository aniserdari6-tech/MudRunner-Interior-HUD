package com.mudrunner.interiorhud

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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout

class OverlayService : Service(), SensorEventListener {

    private lateinit var windowManager: WindowManager
    private lateinit var rootLayout: FrameLayout
    private lateinit var hudContainer: FrameLayout
    private lateinit var wheelView: SteeringWheelView
    private lateinit var sensorManager: SensorManager

    private var awdActive = false
    private var diffLockActive = false
    private var handbrakeActive = true
    private var currentGear = "1"
    private var hudVisible = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }

        setupOverlayUI()
    }

    private fun startForegroundNotification() {
        val channelId = "hud_overlay_channel"
        val channel = NotificationChannel(
            channelId,
            "Interior HUD",
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("MudRunner Interior HUD")
            .setContentText("Overlay running")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    private fun setupOverlayUI() {
        rootLayout = FrameLayout(this)
        hudContainer = FrameLayout(this)

        val cockpitView = CockpitFrameView(this)
        hudContainer.addView(cockpitView)

        wheelView = SteeringWheelView(this)
        val wheelParams = FrameLayout.LayoutParams(420, 420).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            leftMargin = 60
            bottomMargin = 20
        }
        hudContainer.addView(wheelView, wheelParams)

        val switchPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xAA181818.toInt())
            setPadding(16, 12, 16, 12)
        }

        val awdBtn = createToggleButton("AWD") { awdActive = !awdActive; awdActive }
        val diffBtn = createToggleButton("DIFF") { diffLockActive = !diffLockActive; diffLockActive }
        val parkBtn = createToggleButton("PARK", true) { handbrakeActive = !handbrakeActive; handbrakeActive }

        switchPanel.addView(awdBtn)
        switchPanel.addView(diffBtn)
        switchPanel.addView(parkBtn)

        val switchParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = 35
        }
        hudContainer.addView(switchPanel, switchParams)

        val gears = listOf("R", "N", "1", "1+", "H")
        var gearIdx = 2
        val gearBtn = Button(this).apply {
            text = "GEAR\n[$currentGear]"
            setTextColor(0xFFFFB300.toInt())
            setBackgroundColor(0xCC222222.toInt())
            setOnClickListener {
                gearIdx = (gearIdx + 1) % gears.size
                currentGear = gears[gearIdx]
                text = "GEAR\n[$currentGear]"
            }
        }
        val gearParams = FrameLayout.LayoutParams(200, 180).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            rightMargin = 60
            bottomMargin = 40
        }
        hudContainer.addView(gearBtn, gearParams)

        rootLayout.addView(hudContainer)

        val toggleHudBtn = Button(this).apply {
            text = "HUD"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(0x88000000.toInt())
            setOnClickListener {
                hudVisible = !hudVisible
                hudContainer.visibility = if (hudVisible) View.VISIBLE else View.GONE
            }
        }
        val toggleParams = FrameLayout.LayoutParams(150, 90).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            topMargin = 10
        }
        rootLayout.addView(toggleHudBtn, toggleParams)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )

        windowManager.addView(rootLayout, params)
    }

    private fun createToggleButton(label: String, initial: Boolean = false, onToggle: () -> Boolean): Button {
        return Button(this).apply {
            text = label
            textSize = 12f
            setTextColor(if (initial) 0xFFFF5252.toInt() else 0xFFAAAAAA.toInt())
            setBackgroundColor(0xFF2B2B2B.toInt())
            setOnClickListener {
                val active = onToggle()
                setTextColor(if (active) 0xFF00E676.toInt() else 0xFFAAAAAA.toInt())
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            val tiltY = event.values[1]
            val targetAngle = (tiltY * 18f).coerceIn(-160f, 160f)
            wheelView.rotation = targetAngle
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        super.onDestroy()
        sensorManager.unregisterListener(this)
        if (::rootLayout.isInitialized) windowManager.removeView(rootLayout)
    }

    inner class CockpitFrameView(context: Context) : View(context) {
        private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xDD141618.toInt()
            style = Paint.Style.FILL
        }
        private val gaugePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF263238.toInt()
            style = Paint.Style.FILL
        }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF78909C.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF3D00.toInt()
            strokeWidth = 5f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()

            canvas.drawRect(0f, 0f, w, h * 0.06f, framePaint)
            canvas.drawRect(0f, 0f, w * 0.03f, h, framePaint)
            canvas.drawRect(w * 0.97f, 0f, w, h, framePaint)
            canvas.drawRect(0f, h * 0.84f, w, h, framePaint)

            val cx1 = w * 0.30f
            val cx2 = w * 0.40f
            val cy = h * 0.90f
            val radius = h * 0.08f

            canvas.drawCircle(cx1, cy, radius, gaugePaint)
            canvas.drawCircle(cx1, cy, radius, rimPaint)
            canvas.drawLine(cx1, cy, cx1 - radius * 0.5f, cy - radius * 0.5f, needlePaint)

            canvas.drawCircle(cx2, cy, radius, gaugePaint)
            canvas.drawCircle(cx2, cy, radius, rimPaint)
            canvas.drawLine(cx2, cy, cx2 + radius * 0.3f, cy - radius * 0.6f, needlePaint)
        }
    }

    inner class SteeringWheelView(context: Context) : View(context) {
        private val wheelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEE1E1E1E.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 34f
        }
        private val spokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEE2C2C2C.toInt()
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = (width / 2f) - 24f

            canvas.drawCircle(cx, cy, r, wheelPaint)
            canvas.drawRect(cx - r, cy - 16f, cx + r, cy + 16f, spokePaint)
            canvas.drawRect(cx - 18f, cy, cx + 18f, cy + r, spokePaint)
            canvas.drawCircle(cx, cy, 48f, spokePaint)
        }
    }
}
