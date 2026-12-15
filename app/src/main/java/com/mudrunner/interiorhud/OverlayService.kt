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
import android.widget.LinearLayout

class OverlayService : Service(), SensorEventListener {

    private lateinit var windowManager: WindowManager
    private lateinit var sensorManager: SensorManager

    private var cockpitView: CockpitFrameView? = null
    private var wheelView: SteeringWheelView? = null
    private var switchPanel: LinearLayout? = null
    private var gearButton: Button? = null
    private var hudToggleButton: Button? = null

    private var awdActive = false
    private var diffLockActive = false
    private var handbrakeActive = true
    private var currentGear = "1"
    private var hudVisible = true
    private var smoothedTilt = 0f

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

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    private fun layoutParams(
        width: Int,
        height: Int,
        gravity: Int,
        touchable: Boolean,
        xOffset: Int = 0,
        yOffset: Int = 0
    ): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            this.gravity = gravity
            x = xOffset
            y = yOffset
        }
    }

    private fun setupOverlayUI() {
        // 1) Full-screen decoration layer (cockpit frame + wheel). Touches pass through to the game.
        val cockpit = CockpitFrameView(this)
        cockpitView = cockpit
        windowManager.addView(
            cockpit,
            layoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                Gravity.TOP or Gravity.START,
                touchable = false
            )
        )

        val wheel = SteeringWheelView(this)
        wheelView = wheel
        windowManager.addView(
            wheel,
            layoutParams(
                dp(190), dp(190),
                Gravity.BOTTOM or Gravity.START,
                touchable = false,
                xOffset = dp(30),
                yOffset = dp(10)
            )
        )

        // 2) Switch panel (touchable, small window)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xAA181818.toInt())
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        panel.addView(createToggleButton("AWD", false) { awdActive = !awdActive; awdActive })
        panel.addView(createToggleButton("DIFF", false) { diffLockActive = !diffLockActive; diffLockActive })
        panel.addView(createToggleButton("PARK", true) { handbrakeActive = !handbrakeActive; handbrakeActive })
        switchPanel = panel
        windowManager.addView(
            panel,
            layoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                touchable = true,
                yOffset = dp(16)
            )
        )

        // 3) Gear button (touchable, small window)
        val gears = listOf("R", "N", "1", "1+", "H")
        var gearIdx = gears.indexOf(currentGear).coerceAtLeast(0)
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
        gearButton = gearBtn
        windowManager.addView(
            gearBtn,
            layoutParams(
                dp(90), dp(80),
                Gravity.BOTTOM or Gravity.END,
                touchable = true,
                xOffset = dp(30),
                yOffset = dp(20)
            )
        )

        // 4) HUD show/hide button (always visible)
        val toggleBtn = Button(this).apply {
            text = "HUD"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(0x88000000.toInt())
            setOnClickListener {
                hudVisible = !hudVisible
                val v = if (hudVisible) View.VISIBLE else View.GONE
                cockpitView?.visibility = v
                wheelView?.visibility = v
                switchPanel?.visibility = v
                gearButton?.visibility = v
            }
        }
        hudToggleButton = toggleBtn
        windowManager.addView(
            toggleBtn,
            layoutParams(
                dp(70), dp(40),
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                touchable = true,
                yOffset = dp(6)
            )
        )
    }

    private fun createToggleButton(label: String, initial: Boolean, onToggle: () -> Boolean): Button {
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
            smoothedTilt += 0.2f * (tiltY - smoothedTilt)
            val targetAngle = (smoothedTilt * 18f).coerceIn(-160f, 160f)
            wheelView?.rotation = targetAngle
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        super.onDestroy()
        sensorManager.unregisterListener(this)
        listOf<View?>(cockpitView, wheelView, switchPanel, gearButton, hudToggleButton).forEach { view ->
            if (view != null) {
                try {
                    windowManager.removeView(view)
                } catch (_: Exception) {
                }
            }
        }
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
