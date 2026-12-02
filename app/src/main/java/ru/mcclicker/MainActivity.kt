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
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Главный экран. Единственный канал ввода — Termux + ADB (см. TermuxInput).
 *
 * ВАЖНО: весь onCreate обёрнут в try/catch. Раньше приложение падало сразу
 * при старте, потому что инициализация канала ввода бросала исключение
 * (отсутствующий класс/провайдер) прямо в onCreate. Теперь любая ошибка
 * показывается текстом на экране, а не роняет процесс.
 */
class MainActivity : Activity() {

    private var statusView: TextView? = null
    private var diagView: TextView? = null
    private var cpsView: TextView? = null
    private var sizeView: TextView? = null
    private var pinView: TextView? = null
    private var overlayBtn: Button? = null
    private var pinBtn: Button? = null

    private var cps = Prefs.CPS_DEFAULT
    private var sizeDp = Prefs.SIZE_DEFAULT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            Prefs.init(this)
            cps = Prefs.cps
            sizeDp = Prefs.ballSizeDp
            buildUi()
        } catch (t: Throwable) {
            // Последний рубеж: даже если UI не собрался, приложение не падает.
            val tv = TextView(this).apply {
                text = "Ошибка запуска: ${t.javaClass.simpleName}: ${t.message}"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#121212"))
                textSize = 15f
                setPadding(48, 96, 48, 48)
            }
            setContentView(ScrollView(this).apply { addView(tv) })
        }

        try {
            TermuxInput.init(this)
        } catch (_: Throwable) {
        }
        requestNotificationPermission()
        renderTermux()
        updateOverlayBtn()
        renderPin()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
            setBackgroundColor(Color.parseColor("#121212"))
        }

        root.addView(title("MC Key Clicker"))
        root.addView(sub("Нажатия клавиши Q в Minecraft · Termux + ADB · без root и без ПК"))

        // ---------------------------------------------------------- Termux
        root.addView(divider())
        root.addView(sub("КАНАЛ ВВОДА: TERMUX + ADB"))

        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#FFB300"))
            textSize = 15f
            setPadding(0, dp(4), 0, dp(4))
            text = "Проверка Termux…"
        }
        root.addView(statusView)

        diagView = TextView(this).apply {
            setTextColor(Color.parseColor("#757575"))
            textSize = 12f
            setPadding(0, 0, 0, dp(8))
            text = ""
        }
        root.addView(diagView)

        root.addView(button("Проверить снова") { renderTermux() })
        root.addView(button("Дать разрешение Termux") { requestTermuxPermission() })
        root.addView(button("Открыть Termux") { openTermux() })
        root.addView(button("Открыть Termux из F-Droid") { openTermuxStore() })

        root.addView(divider())
        root.addView(sub("НАСТРОЙКА (один раз)"))
        root.addView(sub("1) Установите Termux (F-Droid или Google Play)."))
        root.addView(sub("2) В Termux: pkg update && pkg install android-tools"))
        root.addView(sub("3) В ~/.termux/termux.properties добавьте строку allow-external-apps=true и перезапустите Termux."))
        root.addView(sub("4) Включите «Беспроводную отладку» в настройках разработчика."))
        root.addView(sub("5) В Termux: adb pair IP:ПОРТ КОД, затем adb connect IP:ПОРТ"))
        root.addView(sub("6) Проверка: adb shell input text Q — в игре должен сработать удар."))
        root.addView(sub("7) Вернитесь сюда и нажмите «Дать разрешение Termux»."))

        // ---------------------------------------------------------- CPS
        root.addView(divider())
        cpsView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            text = "CPS: $cps"
        }
        root.addView(cpsView)

        val seek = SeekBar(this).apply {
            max = Prefs.CPS_MAX - Prefs.CPS_MIN
            progress = cps - Prefs.CPS_MIN
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    cps = p + Prefs.CPS_MIN
                    cpsView?.text = "CPS: $cps"
                    if (fromUser) Prefs.cps = cps
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(seek)
        root.addView(sub("${Prefs.CPS_MIN} — медленно, ${Prefs.CPS_MAX} — очень быстро. Для Minecraft обычно 15–25. В игре удар должен быть забинден на Q."))

        // ---------------------------------------------------------- размер
        root.addView(divider())
        root.addView(sub("РАЗМЕР КРУЖКА"))

        sizeView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            text = "Размер: $sizeDp dp"
        }
        root.addView(sizeView)

        val sizeSeek = SeekBar(this).apply {
            max = Prefs.SIZE_MAX - Prefs.SIZE_MIN
            progress = sizeDp - Prefs.SIZE_MIN
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    sizeDp = p + Prefs.SIZE_MIN
                    sizeView?.text = "Размер: $sizeDp dp"
                    if (fromUser) {
                        Prefs.ballSizeDp = sizeDp
                        notifyOverlay()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(sizeSeek)
        root.addView(sub("${Prefs.SIZE_MIN} — маленький, ${Prefs.SIZE_MAX} — крупный. Размер сохраняется и применяется к уже показанному кружку сразу."))

        // ---------------------------------------------------------- фиксация
        root.addView(divider())
        root.addView(sub("ФИКСАЦИЯ КРУЖКА"))

        pinView = TextView(this).apply {
            setTextColor(Color.parseColor("#9E9E9E"))
            textSize = 13f
            setPadding(0, dp(4), 0, dp(4))
            text = ""
        }
        root.addView(pinView)

        pinBtn = button("Зафиксировать") { togglePin() }
        root.addView(pinBtn)
        root.addView(sub("Поставьте кружок в нужное место, зайдите сюда и нажмите «Зафиксировать» — после этого кружок нельзя сдвинуть. Нажатия Q при этом работают. Состояние сохраняется."))

        // ---------------------------------------------------------- регистр
        root.addView(divider())
        root.addView(sub("РЕГИСТР КЛАВИШИ"))

        val upperSwitch = Switch(this).apply {
            text = "Заглавная Q (Shift+Q)"
            setTextColor(Color.WHITE)
            isChecked = Prefs.uppercase
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, checked ->
                Prefs.uppercase = checked
                Toast.makeText(
                    this@MainActivity,
                    if (checked) "Будет отправляться заглавная Q" else "Будет отправляться строчная q",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        root.addView(upperSwitch)
        root.addView(sub("Включено — отправляется заглавная Q (Shift+Q, команда input text Q). Выключено — строчная q (input keyevent 45). Если в игре не срабатывает удар, попробуйте переключить."))

        // ---------------------------------------------------------- оверлей
        root.addView(divider())
        overlayBtn = button("Показать кружок") { toggleOverlay() }
        root.addView(overlayBtn)
        root.addView(sub("Кружок — управление: зажали — идут нажатия Q, отпустили — стоп. Перетаскивание — перемещение кружка (если фиксация выключена)."))

        root.addView(divider())
        root.addView(sub("Порядок: 1) разрешение на оверлей  2) Termux «готов»  3) Показать кружок  4) открыть Minecraft и зажать кружок"))

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        try {
            TermuxInput.refresh()
        } catch (_: Throwable) {
        }
        renderTermux()
        updateOverlayBtn()
        renderPin()
    }

    // ------------------------------------------------------------- Termux

    private fun renderTermux() {
        val sv = statusView ?: return
        val dv = diagView ?: return
        try {
            TermuxInput.refresh()
        } catch (_: Throwable) {
        }
        val (text, color) = when (TermuxInput.state) {
            TermuxInput.State.READY -> "Termux: готов ✓" to "#4CAF50"
            TermuxInput.State.NO_TERMUX -> "Termux: не установлен" to "#FF5252"
            TermuxInput.State.NO_PERMISSION -> "Termux: нет разрешения" to "#FFB300"
            TermuxInput.State.FAILED -> "Termux: ошибка" to "#FF5252"
            TermuxInput.State.UNKNOWN -> "Termux: проверка…" to "#9E9E9E"
        }
        val err = TermuxInput.lastError
        sv.text = if (err.isEmpty()) text else "$text\n$err"
        sv.setTextColor(Color.parseColor(color))
        dv.text = TermuxInput.diagnostics
    }

    private fun requestTermuxPermission() {
        if (!TermuxInput.isTermuxInstalled(this)) {
            Toast.makeText(this, "Сначала установите Termux", Toast.LENGTH_LONG).show()
            return
        }
        if (TermuxInput.hasPermission(this)) {
            Toast.makeText(this, "Разрешение уже выдано", Toast.LENGTH_SHORT).show()
            renderTermux()
            return
        }
        if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(arrayOf(TermuxInput.PERMISSION), 11)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 11) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            Toast.makeText(
                this,
                if (granted) "Разрешение Termux выдано" else "Разрешение Termux не выдано",
                Toast.LENGTH_LONG
            ).show()
            renderTermux()
        }
    }

    private fun openTermux() {
        val i = packageManager.getLaunchIntentForPackage(TermuxInput.TERMUX_PACKAGE)
        if (i == null) {
            Toast.makeText(this, "Termux не установлен", Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivity(i)
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось открыть Termux: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openTermuxStore() {
        val tries = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/")),
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.termux"))
        )
        for (i in tries) {
            try {
                startActivity(i)
                return
            } catch (_: Throwable) {
            }
        }
        Toast.makeText(this, "Откройте F-Droid и найдите Termux", Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------- фиксация

    private fun togglePin() {
        Prefs.pinned = !Prefs.pinned
        renderPin()
        notifyOverlay()
        Toast.makeText(
            this,
            if (Prefs.pinned) "Кружок зафиксирован" else "Фиксация снята",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun renderPin() {
        val pinned = Prefs.pinned
        pinBtn?.text = if (pinned) "Снять фиксацию" else "Зафиксировать"
        pinView?.text = if (pinned)
            "Сейчас: зафиксирован 🔒 — кружок нельзя сдвинуть"
        else
            "Сейчас: не зафиксирован — кружок можно перетаскивать"
        pinView?.setTextColor(
            Color.parseColor(if (pinned) "#FFC107" else "#9E9E9E")
        )
    }

    /** Сообщить уже запущенному сервису, что настройки поменялись. */
    private fun notifyOverlay() {
        try {
            startService(
                Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_REFRESH)
            )
        } catch (_: Throwable) {
            // Сервис не запущен — нечего обновлять.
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
        if (!TermuxInput.isReady()) {
            Toast.makeText(
                this,
                "Termux не готов: ${TermuxInput.lastError}",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val i = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START
            putExtra(OverlayService.EXTRA_CPS, cps)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
            Toast.makeText(this, "Кружок показан. Откройте Minecraft.", Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Toast.makeText(this, "Не удалось запустить кружок: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun updateOverlayBtn() {
        overlayBtn?.text = if (Settings.canDrawOverlays(this))
            "Показать кружок"
        else
            "Дать разрешение на оверлей"
    }

    private fun requestNotificationPermission() {
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
            }
        } catch (_: Throwable) {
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
