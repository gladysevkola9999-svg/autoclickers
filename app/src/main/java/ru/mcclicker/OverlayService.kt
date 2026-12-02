package ru.mcclicker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import kotlin.math.hypot

/**
 * Один кружок поверх игры.
 *
 * «Зажал — идут нажатия выбранной клавиши с частотой CPS, отпустил — стоп».
 * Перетаскивание — перемещение кружка (пока тянешь, нажатия не идут).
 *
 * Ввод идёт через TermuxInput: `adb shell input text <клавиша>` в Termux.
 *
 * Окно кружка создаётся с FLAG_NOT_FOCUSABLE, поэтому клавиша уходит
 * в активное окно (Minecraft), а не в оверлей.
 *
 * Размер, прозрачность и состояние фиксации берутся из Prefs и сохраняются
 * между запусками.
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        const val ACTION_REFRESH = "refresh"
        const val EXTRA_CPS = "cps"
        private const val CHANNEL_ID = "mc_clicker"
        private const val NOTIF_ID = 1001
        private const val TAP_SLOP_DP = 8
    }

    private lateinit var wm: WindowManager
    private var ball: BallView? = null
    private var ballLp: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())

    // Цикл нажатий — в отдельном потоке, чтобы не дёргать UI.
    private val pressThread = HandlerThread("press-loop").apply { start() }
    private val pressHandler = Handler(pressThread.looper)

    @Volatile
    private var cps = Prefs.CPS_DEFAULT

    @Volatile
    private var pressing = false

    private val pressRunnable = object : Runnable {
        override fun run() {
            if (!pressing) return

            // Перечитываем CPS каждый тик: ползунок в Activity мог измениться,
            // пока оверлей работал. Без этого сервис застревал на старом значении.
            val current = Prefs.cps.coerceAtLeast(1)
            if (current != cps) {
                cps = current
                handler.post { ball?.invalidate() }
            }

            // `input text QQQQ` — пачка за один запуск, иначе 50 CPS недостижимы.
            val burst = (current / 10).coerceAtLeast(1)
            val ok = TermuxInput.pressKey(burst)
            if (!ok) {
                stopPressing()
                toast("Ошибка нажатия: ${TermuxInput.lastError}")
                return
            }

            val period = (1000L * burst / current).coerceAtLeast(20L)
            pressHandler.postDelayed(this, period)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Prefs.init(this)
        when (intent?.action) {
            ACTION_STOP -> {
                stopPressing()
                removeViews()
                stopForeground(true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH -> {
                // Настройки поменяли в Activity — пересобрать кружок на месте.
                cps = Prefs.cps
                applyLook()
                return START_STICKY
            }
            else -> {
                cps = intent?.getIntExtra(EXTRA_CPS, Prefs.cps) ?: Prefs.cps
                startForeground(NOTIF_ID, buildNotification())
                if (ball == null) addViews()
            }
        }
        return START_STICKY
    }

    /**
     * FLAG_NOT_FOCUSABLE — ключевой флаг: окно не забирает ввод-фокус,
     * поэтому KeyEvent уходит в игру. FLAG_NOT_TOUCH_MODAL — касания вне
     * кружка проходят в игру.
     */
    private fun baseFlags() =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun addViews() {
        val metrics = resources.displayMetrics
        val bSize = dp(Prefs.ballSizeDp)
        val bv = BallView(this)

        // Позиция: сохранённая, иначе по умолчанию — слева, треть высоты экрана.
        val savedX = Prefs.ballX
        val savedY = Prefs.ballY
        val startX = if (savedX >= 0) savedX else dp(24)
        val startY = if (savedY >= 0) savedY else metrics.heightPixels / 3

        val blp = WindowManager.LayoutParams(
            bSize, bSize, overlayType(), baseFlags(), PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }

        try {
            wm.addView(bv, blp)
            ball = bv
            ballLp = blp
            applyLook()
        } catch (t: Throwable) {
            toast("Не удалось показать оверлей: ${t.message}")
            stopSelf()
        }
    }

    /** Применить размер, прозрачность и фиксацию к уже показанному кружку. */
    private fun applyLook() {
        val bv = ball ?: return
        val lp = ballLp ?: return

        val newSize = dp(Prefs.ballSizeDp)
        if (lp.width != newSize || lp.height != newSize) {
            lp.width = newSize
            lp.height = newSize
            runCatching { wm.updateViewLayout(bv, lp) }
        }

        // Прозрачность всего кружка: 100 % — непрозрачный, 0 % — невидимый,
        // но касания по его площади продолжают работать.
        val a = Prefs.ballAlpha.coerceIn(0, 100) / 100f
        if (bv.alpha != a) bv.alpha = a

        bv.invalidate()
    }

    private fun removeViews() {
        ball?.let { runCatching { wm.removeView(it) } }
        ball = null
        ballLp = null
    }

    private fun startPressing() {
        if (!TermuxInput.isReady()) {
            TermuxInput.refresh()
        }
        if (!TermuxInput.isReady()) {
            toast("Termux не готов: ${TermuxInput.lastError}")
            return
        }
        cps = Prefs.cps
        pressing = true
        ball?.invalidate()
        pressHandler.removeCallbacks(pressRunnable)
        pressHandler.post(pressRunnable)
    }

    private fun stopPressing() {
        pressing = false
        pressHandler.removeCallbacks(pressRunnable)
        handler.post { ball?.invalidate() }
    }

    private fun toast(msg: String) {
        handler.post { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID, "Автокликер", NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)
        val pin = if (Prefs.pinned) " · зафиксирован" else ""
        return builder
            .setContentTitle("MC Key Clicker")
            .setContentText("Кружок активен · ${displayKey()} · CPS $cps · Termux$pin")
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_delete, "Стоп", stopIntent)
            .build()
    }

    /** Как показать выбранную клавишу: пробел — словом, иначе как есть. */
    private fun displayKey(): String {
        val k = Prefs.key
        return if (k == " ") "Space" else k
    }

    override fun onDestroy() {
        stopPressing()
        removeViews()
        pressThread.quitSafely()
        super.onDestroy()
    }

    /**
     * Кружок: удержание = нажатия, перетаскивание = перемещение.
     * Если включена фиксация (Prefs.pinned), перетаскивание заблокировано —
     * удержание по-прежнему работает.
     */
    private inner class BallView(ctx: Context) : View(ctx) {

        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E53935")
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(3).toFloat()
            color = Color.WHITE
        }
        private val pinRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            color = Color.parseColor("#FFC107")
        }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f) - dp(3)

            fill.color = if (pressing) Color.parseColor("#43A047") else Color.parseColor("#E53935")
            canvas.drawCircle(cx, cy, r, fill)
            canvas.drawCircle(cx, cy, r, ring)

            // Жёлтое кольцо — кружок зафиксирован.
            if (Prefs.pinned) {
                canvas.drawCircle(cx, cy, r - dp(5), pinRing)
            }

            // Подпись масштабируется под размер кружка.
            text.textSize = (minOf(width, height) * 0.30f).coerceAtLeast(dp(10).toFloat())
            val label = when {
                pressing -> "СТОП"
                Prefs.pinned -> "${displayKey()}🔒"
                else -> displayKey()
            }
            canvas.drawText(label, cx, cy + text.textSize / 3f, text)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val lp = ballLp ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    startPressing()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    // Фиксация: кружок не двигается, но нажатия продолжаются.
                    if (Prefs.pinned) return true

                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx, dy) > dp(TAP_SLOP_DP)) {
                        dragging = true
                        stopPressing()   // тянешь кружок — не кликаем
                    }
                    if (dragging) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        runCatching { wm.updateViewLayout(this, lp) }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopPressing()
                    if (dragging) {
                        // Запомнить позицию, чтобы кружок вернулся туда же.
                        Prefs.ballX = lp.x
                        Prefs.ballY = lp.y
                    }
                    dragging = false
                    return true
                }
            }
            return false
        }
    }
}
