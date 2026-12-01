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
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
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
    private lateinit var modeBtn: Button
    private lateinit var adbBox: LinearLayout
    private lateinit var adbStatus: TextView
    private lateinit var pairPort: EditText
    private lateinit var pairCode: EditText
    private lateinit var connPort: EditText

    private var cps = 20

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
            setBackgroundColor(Color.parseColor("#121212"))
        }

        root.addView(title("MC Key Clicker"))
        root.addView(sub("Нажатия клавиши Q · Shizuku или ADB по Wi-Fi · без dispatchGesture"))

        // ---------------------------------------------------------- режим
        root.addView(divider())
        root.addView(sub("РЕЖИМ ВВОДА"))
        modeBtn = button("Режим: Авто") { cycleMode() }
        root.addView(modeBtn)
        root.addView(sub("Авто — сначала Shizuku, если он не готов, то ADB. Можно выбрать принудительно."))

        // ---------------------------------------------------------- Shizuku
        root.addView(divider())
        root.addView(sub("SHIZUKU"))
        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#FFB300"))
            textSize = 15f
            setPadding(0, dp(4), 0, dp(4))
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

        // ---------------------------------------------------------- ADB
        root.addView(divider())
        root.addView(sub("ADB ПО WI-FI (БЕЗ SHIZUKU)"))

        adbStatus = TextView(this).apply {
            setTextColor(Color.parseColor("#FFB300"))
            textSize = 15f
            setPadding(0, dp(4), 0, dp(4))
            text = "ADB: не подключён"
        }
        root.addView(adbStatus)

        adbBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(adbBox)

        adbBox.addView(sub("1) Настройки → Для разработчиков → Беспроводная отладка → ВКЛ."))
        adbBox.addView(sub("2) Нажмите «Подключить по коду» — телефон покажет порт и 6-значный код."))
        adbBox.addView(sub("3) Введите их ниже и нажмите «Спарить»."))
        adbBox.addView(sub("4) Потом «Подключить» — порт подключения найдётся сам."))

        pairPort = field("Порт сопряжения (напр. 37123)", InputType.TYPE_CLASS_NUMBER)
        adbBox.addView(pairPort)
        pairCode = field("Код сопряжения (6 цифр)", InputType.TYPE_CLASS_NUMBER)
        adbBox.addView(pairCode)

        adbBox.addView(button("Спарить") { doPair() })

        connPort = field("Порт подключения (необязательно)", InputType.TYPE_CLASS_NUMBER)
        adbBox.addView(connPort)
        adbBox.addView(button("Подключить") { doConnect() })
        adbBox.addView(button("Открыть настройки отладки") { openDevOptions() })

        // ---------------------------------------------------------- CPS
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

        // ---------------------------------------------------------- оверлей
        root.addView(divider())
        overlayBtn = button("Показать кружок") { toggleOverlay() }
        root.addView(overlayBtn)
        root.addView(sub("Кружок — управление: зажали — идут нажатия Q, отпустили — стоп. Перетаскивание — перемещение кружка."))

        root.addView(divider())
        root.addView(sub("Порядок: 1) разрешение на оверлей  2) канал ввода «Готов»  3) Показать кружок  4) открыть Minecraft и зажать кружок"))

        setContentView(ScrollView(this).apply { addView(root) })

        KeySender.init(this)
        ShizukuBridge.init(this) { state, err -> runOnUiThread { renderState(state, err) } }
        requestNotificationPermission()
        renderMode()
    }

    override fun onResume() {
        super.onResume()
        if (ShizukuBridge.state != ShizukuBridge.State.READY &&
            ShizukuBridge.state != ShizukuBridge.State.BINDING
        ) {
            ShizukuBridge.start()
        }
        updateOverlayBtn()
        renderAdb()
    }

    // ------------------------------------------------------------- режим

    private fun cycleMode() {
        val next = when (KeySender.mode) {
            KeySender.Mode.AUTO -> KeySender.Mode.SHIZUKU
            KeySender.Mode.SHIZUKU -> KeySender.Mode.ADB
            KeySender.Mode.ADB -> KeySender.Mode.AUTO
        }
        KeySender.setMode(next)
        renderMode()
    }

    private fun renderMode() {
        modeBtn.text = when (KeySender.mode) {
            KeySender.Mode.AUTO -> "Режим: Авто"
            KeySender.Mode.SHIZUKU -> "Режим: только Shizuku"
            KeySender.Mode.ADB -> "Режим: только ADB"
        }
        adbBox.visibility = if (KeySender.mode == KeySender.Mode.SHIZUKU) View.GONE else View.VISIBLE
        renderAdb()
    }

    private fun renderAdb() {
        val (t, c) = when (AdbInput.state) {
            AdbInput.State.READY -> "ADB: готов ✓" to "#4CAF50"
            AdbInput.State.CONNECTING -> "ADB: подключение…" to "#FFB300"
            AdbInput.State.NEED_PAIR -> "ADB: сопряжено, нажмите «Подключить»" to "#FFB300"
            AdbInput.State.FAILED -> "ADB: ошибка" to "#FF5252"
            AdbInput.State.OFF -> "ADB: не подключён" to "#9E9E9E"
        }
        adbStatus.text = if (AdbInput.lastError.isEmpty()) t else "$t\n${AdbInput.lastError}"
        adbStatus.setTextColor(Color.parseColor(c))
    }

    private fun doPair() {
        val port = pairPort.text.toString().trim().toIntOrNull() ?: 0
        val code = pairCode.text.toString().trim()
        if (port <= 0 || code.isEmpty()) {
            Toast.makeText(this, "Введите порт и код сопряжения", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Сопряжение…", Toast.LENGTH_SHORT).show()
        Thread {
            val ok = AdbInput.pair(port, code)
            runOnUiThread {
                renderAdb()
                Toast.makeText(
                    this,
                    if (ok) "Сопряжено. Теперь «Подключить»" else "Не вышло: ${AdbInput.lastError}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }

    private fun doConnect() {
        val port = connPort.text.toString().trim().toIntOrNull() ?: 0
        Toast.makeText(this, "Подключение…", Toast.LENGTH_SHORT).show()
        Thread {
            val ok = if (port > 0) AdbInput.connectPort(port) else AdbInput.connect()
            runOnUiThread {
                renderAdb()
                Toast.makeText(
                    this,
                    if (ok) "ADB готов" else "Не вышло: ${AdbInput.lastError}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }

    private fun openDevOptions() {
        val tries = listOf(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
            Intent("android.settings.DEVELOPMENT_SETTINGS")
        )
        for (i in tries) {
            try {
                startActivity(i)
                return
            } catch (_: Throwable) {
            }
        }
        Toast.makeText(this, "Откройте Настройки → Для разработчиков вручную", Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------- Shizuku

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

    // ------------------------------------------------------------- оверлей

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
        if (!KeySender.isReady()) {
            Toast.makeText(
                this,
                "Канал ввода не готов: ${KeySender.lastError()}",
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

    // ------------------------------------------------------------- виджеты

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

    private fun field(hintText: String, inputType: Int) = EditText(this).apply {
        hint = hintText
        setTextColor(Color.WHITE)
        setHintTextColor(Color.parseColor("#757575"))
        textSize = 15f
        this.inputType = inputType
        setPadding(dp(8), dp(8), dp(8), dp(8))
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
