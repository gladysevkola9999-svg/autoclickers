package ru.mcclicker

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private lateinit var diagView: TextView
    private lateinit var cpsView: TextView
    private lateinit var overlayBtn: Button
    private lateinit var shizukuBtn: Button
    private var cps = 20

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
            setBackgroundColor(Color.parseColor("#121212"))
        }

        root.addView(title("MC Key Clicker"))
        root.addView(sub("Нажатия клавиши Q через Shizuku · без dispatchGesture"))

        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#FFB300"))
            textSize = 15f
            setPadding(0, dp(20), 0, dp(4))
            text = "Проверка Shizuku…"
        }
        root.addView(statusView)

        diagView = TextView(this).apply {
            setTextColor(Color.parseColor("#757575"))
            textSize = 12f
            setPadding(0, 0, 0, dp(8))
            text = ""
        }
        root.addView(diagView)

        shizukuBtn = button("Подключить Shizuku") { ShizukuBridge.retry() }
        root.addView(shizukuBtn)

        root.addView(button("Открыть Shizuku") { openShizuku() })

        root.addView(divider())

        cpsView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            text = "CPS: $cps"
        }
        root.addView(cpsView)

        val seek = SeekBar(this).apply {
            max = 40 // 10..50
            progress = cps - 10
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    cps = p + 10
                    cpsView.text = "CPS: $cps"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(seek)
        root.addView(sub("10 — медленно, 50 — очень быстро. Для Minecraft обычно 15–25. В игре удар должен быть забиндён на Q."))

        root.addView(divider())

        overlayBtn = button("Показать кружок") { toggleOverlay() }
        root.addView(overlayBtn)

        root.addView(sub("Кружок — управление: зажали — идут нажатия Q, отпустили — стоп. Перетаскивание — перемещение кружка."))

        root.addView(divider())
        root.addView(sub("Порядок: 1) разрешение на оверлей  2) Shizuku «Готов»  3) Показать кружок  4) открыть Minecraft и зажать кружок"))

        setContentView(ScrollView(this).apply { addView(root) })

        ShizukuBridge.init(this) { state, err -> runOnUiThread { renderState(state, err) } }
        requestNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        // Перепроверяем только если канал не готов. Если он в процессе подключения —
        // не дёргаем bind повторно, иначе таймаут никогда не сработает.
        if (ShizukuBridge.state != ShizukuBridge.State.READY &&
            ShizukuBridge.state != ShizukuBridge.State.BINDING
        ) {
            ShizukuBridge.start()
        }
        updateOverlayBtn()
    }

    private fun renderState(state: ShizukuBridge.State, err: String) {
        val (text, color) = when (state) {
            ShizukuBridge.State.READY -> "Shizuku: готов ✓" to "#4CAF50"
            ShizukuBridge.State.BINDING -> "Shizuku: подключение…" to "#FFB300"
            ShizukuBridge.State.NO_PERMISSION -> "Shizuku: нет разрешения" to "#FF5252"
            ShizukuBridge.State.NOT_RUNNING -> "Shizuku: не запущен" to "#FF5252"
            ShizukuBridge.State.NOT_INSTALLED -> "Shizuku: не установлен" to "#FF5252"
            ShizukuBridge.State.FAILED -> "Shizuku: ошибка" to "#FF5252"
        }
        statusView.text = if (err.isEmpty()) text else "$text\n$err"
        statusView.setTextColor(Color.parseColor(color))
        diagView.text = ShizukuBridge.diagnostics
        shizukuBtn.text = when (state) {
            ShizukuBridge.State.READY -> "Переподключить"
            ShizukuBridge.State.BINDING -> "Отменить и переподключить"
            else -> "Подключить Shizuku"
        }
    }

    private fun toggleOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Сначала выдайте разрешение на оверлей", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
            return
        }
        if (!ShizukuBridge.isReady()) {
            Toast.makeText(
                this,
                "Shizuku-канал не готов: ${ShizukuBridge.lastError}",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val i = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START
            putExtra(OverlayService.EXTRA_CPS, cps)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
        Toast.makeText(this, "Кружок показан. Откройте Minecraft.", Toast.LENGTH_SHORT).show()
    }

    /** Открыть приложение Shizuku — чтобы запустить его и выдать разрешение. */
    private fun openShizuku() {
        val i = packageManager.getLaunchIntentForPackage(ShizukuBridge.SHIZUKU_PACKAGE)
        if (i == null) {
            Toast.makeText(this, "Shizuku не установлен", Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivity(i)
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось открыть Shizuku: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun updateOverlayBtn() {
        overlayBtn.text = if (Settings.canDrawOverlays(this)) "Показать кружок" else "Дать разрешение на оверлей"
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
    }

    private fun title(t: String) = TextView(this).apply {
        text = t
        setTextColor(Color.WHITE)
        textSize = 26f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun sub(t: String) = TextView(this).apply {
        text = t
        setTextColor(Color.parseColor("#9E9E9E"))
        textSize = 13f
        setPadding(0, dp(6), 0, dp(6))
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 16f
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(Color.parseColor("#2A2A2A"))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ).apply { topMargin = dp(20); bottomMargin = dp(20) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
