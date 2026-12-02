package ru.mcclicker

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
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
 *
 * Оформление собирается кодом (никаких XML-лейаутов), поэтому тема
 * переключается пересборкой экрана — без перезапуска приложения.
 */
class MainActivity : Activity() {

    private var statusView: TextView? = null
    private var diagView: TextView? = null
    private var cpsView: TextView? = null
    private var sizeView: TextView? = null
    private var alphaView: TextView? = null
    private var keyView: TextView? = null
    private var pinView: TextView? = null
    private var overlayBtn: Button? = null
    private var pinBtn: Button? = null

    private var cps = Prefs.CPS_DEFAULT
    private var sizeDp = Prefs.SIZE_DEFAULT
    private var alphaPct = Prefs.ALPHA_DEFAULT

    /** Цветовая схема экрана: одно место, где заданы оба варианта темы. */
    private class Palette(
        val bg: Int,
        val surface: Int,
        val stroke: Int,
        val text: Int,
        val dim: Int,
        val accent: Int,
        val onAccent: Int
    )

    private fun palette(): Palette = if (Prefs.darkTheme) {
        Palette(
            bg = Color.parseColor("#0E1116"),
            surface = Color.parseColor("#171B22"),
            stroke = Color.parseColor("#232A35"),
            text = Color.parseColor("#F2F5F9"),
            dim = Color.parseColor("#8A94A6"),
            accent = Color.parseColor("#4C7DFF"),
            onAccent = Color.WHITE
        )
    } else {
        Palette(
            bg = Color.parseColor("#F1F4F9"),
            surface = Color.WHITE,
            stroke = Color.parseColor("#DDE3EE"),
            text = Color.parseColor("#10141B"),
            dim = Color.parseColor("#5E6B7D"),
            accent = Color.parseColor("#2F63E8"),
            onAccent = Color.WHITE
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            Prefs.init(this)
            readPrefs()
            buildUi()
        } catch (t: Throwable) {
            // Последний рубеж: даже если UI не собрался, приложение не падает.
            val tv = TextView(this).apply {
                text = "Ошибка запуска: ${t.javaClass.simpleName}: ${t.message}"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#0E1116"))
                textSize = 15f
                setPadding(dp(20), dp(40), dp(20), dp(20))
            }
            setContentView(ScrollView(this).apply { addView(tv) })
        }

        try {
            TermuxInput.init(this)
        } catch (_: Throwable) {
        }
        requestNotificationPermission()
        refreshDynamic()
    }

    private fun readPrefs() {
        Prefs.init(this)
        cps = Prefs.cps
        sizeDp = Prefs.ballSizeDp
        alphaPct = Prefs.ballAlpha
    }

    /** Пересобрать экран (после смены темы). */
    private fun rebuild() {
        readPrefs()
        buildUi()
        refreshDynamic()
    }

    private fun refreshDynamic() {
        renderTermux()
        updateOverlayBtn()
        renderPin()
        renderKey()
    }

    // ---------------------------------------------------------------- UI

    private fun buildUi() {
        val p = palette()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(28), dp(18), dp(32))
            setBackgroundColor(p.bg)
        }

        // ---------- шапка: иконка + название
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply { rightMargin = dp(14) }
            contentDescription = null
        })

        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            text = "MC Key Clicker"
            setTextColor(p.text)
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        titles.addView(TextView(this).apply {
            text = "Нажатия клавиши в игре · Termux + ADB"
            setTextColor(p.dim)
            textSize = 13f
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(titles)
        root.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(20) })

        // ---------- тема
        val themeCard = card(p)
        themeCard.addView(sectionTitle("ОФОРМЛЕНИЕ", p))
        themeCard.addView(switchRow("Тёмная тема", Prefs.darkTheme, p) { on ->
            Prefs.darkTheme = on
            rebuild()
        })
        root.addView(themeCard)

        // ---------- канал ввода
        val termuxCard = card(p)
        termuxCard.addView(sectionTitle("КАНАЛ ВВОДА · TERMUX + ADB", p))

        statusView = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(2))
            text = "Проверка Termux…"
        }
        termuxCard.addView(statusView)

        diagView = TextView(this).apply {
            setTextColor(p.dim)
            textSize = 12f
            setPadding(0, 0, 0, dp(6))
            text = ""
        }
        termuxCard.addView(diagView)

        termuxCard.addView(primaryButton("Проверить снова", p) { renderTermux() })
        termuxCard.addView(ghostButton("Дать разрешение Termux", p) { requestTermuxPermission() })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(ghostButton("Открыть Termux", p) { openTermux() }, weightParams(1f, dp(8)))
        row.addView(ghostButton("F-Droid", p) { openTermuxStore() }, weightParams(1f, 0))
        termuxCard.addView(row)

        termuxCard.addView(TextView(this).apply {
            text = "1 · Установите Termux (F-Droid), откройте один раз\n" +
                "2 · pkg update && pkg install android-tools\n" +
                "3 · В ~/.termux/termux.properties: allow-external-apps=true\n" +
                "4 · Перезапустите Termux полностью\n" +
                "5 · adb pair IP:ПОРТ КОД, затем adb connect IP:ПОРТ\n" +
                "6 · Проверка: adb shell input text Q"
            setTextColor(p.dim)
            textSize = 12f
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(10), 0, 0)
        })
        root.addView(termuxCard)

        // ---------- клавиша
        val keyCard = card(p)
        keyCard.addView(sectionTitle("КЛАВИША", p))

        keyView = TextView(this).apply {
            setTextColor(p.text)
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            text = ""
        }
        keyCard.addView(keyView)

        keyCard.addView(ghostButton("Выбрать клавишу", p) { showKeyDialog() })
        keyCard.addView(hint("Любая буква, цифра или пробел. Регистр значим: «Q» — с Shift, «q» — без. Выбор сохраняется.", p))
        root.addView(keyCard)

        // ---------- CPS
        val cpsCard = card(p)
        cpsCard.addView(sectionTitle("ЧАСТОТА", p))

        cpsView = TextView(this).apply {
            setTextColor(p.text)
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            text = "Частота: $cps CPS"
        }
        cpsCard.addView(cpsView)

        cpsCard.addView(SeekBar(this).apply {
            max = Prefs.CPS_MAX - Prefs.CPS_MIN
            progress = cps - Prefs.CPS_MIN
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, pr: Int, fromUser: Boolean) {
                    cps = pr + Prefs.CPS_MIN
                    cpsView?.text = "Частота: $cps CPS"
                    if (fromUser) {
                        Prefs.cps = cps
                        // Сообщаем работающему сервису — иначе он останется на старом значении.
                        notifyOverlay()
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        cpsCard.addView(hint("${Prefs.CPS_MIN} — медленно, ${Prefs.CPS_MAX} — очень быстро. Для Minecraft обычно 15–25.", p))
        root.addView(cpsCard)

        // ---------- размер и прозрачность
        val lookCard = card(p)
        lookCard.addView(sectionTitle("ВНЕШНИЙ ВИД КРУЖКА", p))

        sizeView = TextView(this).apply {
            setTextColor(p.text)
            textSize = 16f
            text = "Размер: $sizeDp dp"
        }
        lookCard.addView(sizeView)

        lookCard.addView(SeekBar(this).apply {
            max = Prefs.SIZE_MAX - Prefs.SIZE_MIN
            progress = sizeDp - Prefs.SIZE_MIN
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, pr: Int, fromUser: Boolean) {
                    sizeDp = pr + Prefs.SIZE_MIN
                    sizeView?.text = "Размер: $sizeDp dp"
                    if (fromUser) {
                        Prefs.ballSizeDp = sizeDp
                        notifyOverlay()
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        alphaView = TextView(this).apply {
            setTextColor(p.text)
            textSize = 16f
            setPadding(0, dp(10), 0, 0)
            text = "Прозрачность: $alphaPct %"
        }
        lookCard.addView(alphaView)

        lookCard.addView(SeekBar(this).apply {
            max = Prefs.ALPHA_MAX - Prefs.ALPHA_MIN
            progress = alphaPct - Prefs.ALPHA_MIN
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, pr: Int, fromUser: Boolean) {
                    alphaPct = pr + Prefs.ALPHA_MIN
                    alphaView?.text = "Прозрачность: $alphaPct %"
                    if (fromUser) {
                        Prefs.ballAlpha = alphaPct
                        notifyOverlay()
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        lookCard.addView(hint("100 % — плотный кружок, 0 % — совсем невидимый. Нажатия работают и при 0 %.", p))
        root.addView(lookCard)

        // ---------- фиксация
        val pinCard = card(p)
        pinCard.addView(sectionTitle("ФИКСАЦИЯ", p))

        pinView = TextView(this).apply {
            textSize = 13f
            setPadding(0, dp(2), 0, dp(6))
            text = ""
        }
        pinCard.addView(pinView)

        pinBtn = ghostButton("Зафиксировать", p) { togglePin() }
        pinCard.addView(pinBtn)
        pinCard.addView(hint("Поставьте кружок в нужное место и нажмите «Зафиксировать» — после этого его нельзя сдвинуть. Нажатия продолжают работать. Состояние сохраняется.", p))
        root.addView(pinCard)

        // ---------- кружок
        val actionCard = card(p)
        overlayBtn = primaryButton("Показать кружок", p) { toggleOverlay() }
        actionCard.addView(overlayBtn)
        actionCard.addView(hint("Зажали кружок — идут нажатия, отпустили — стоп. Перетаскивание — перемещение (если фиксация выключена).", p))
        root.addView(actionCard)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(p.bg)
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        try {
            TermuxInput.refresh()
        } catch (_: Throwable) {
        }
        refreshDynamic()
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
            TermuxInput.State.READY -> "Termux готов ✓" to "#2E9E5B"
            TermuxInput.State.NO_TERMUX -> "Termux не установлен" to "#D9534F"
            TermuxInput.State.NO_PERMISSION -> "Termux: нет разрешения" to "#D99A22"
            TermuxInput.State.FAILED -> "Termux: ошибка" to "#D9534F"
            TermuxInput.State.UNKNOWN -> "Termux: проверка…" to "#8A94A6"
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

    // ------------------------------------------------------------- клавиша

    private fun keyLabel(): String {
        val k = Prefs.key
        return if (k == " ") "Пробел (Space)" else k
    }

    private fun renderKey() {
        keyView?.text = keyLabel()
    }

    /**
     * Диалог выбора клавиши: буквы A–Z, цифры 0–9, дефис и пробел.
     * Регистр буквы выбирается переключателем внутри диалога и попадает
     * в Prefs.key как есть.
     */
    private fun showKeyDialog() {
        val p = palette()
        val current = Prefs.key
        var upper = if (current == " ") true else current.first().isUpperCase()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(4), dp(14), dp(4))
            setBackgroundColor(p.surface)
        }

        // 0-й ребёнок — переключатель регистра, 1-й — контейнер сетки.
        content.addView(switchRow("Заглавные буквы (Shift)", upper, p) { on ->
            upper = on
            fillGrid(content, p, upper)
        })

        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(8))
        }
        content.addView(grid)
        fillGrid(content, p, upper)

        val body = ScrollView(this).apply {
            setBackgroundColor(p.surface)
            addView(content)
        }

        // Тема диалога берётся из android:style, чтобы заголовок и кнопки
        // не спорили с выбранной темой приложения.
        val themeRes = if (Prefs.darkTheme)
            android.R.style.Theme_Material_Dialog_Alert
        else
            android.R.style.Theme_Material_Light_Dialog_Alert

        AlertDialog.Builder(this, themeRes)
            .setTitle("Клавиша для нажатий")
            .setView(body)
            .setNegativeButton("Закрыть", null)
            .create()
            .show()
    }

    /** Перерисовать сетку клавиш (последний ребёнок [content]). */
    private fun fillGrid(content: LinearLayout, p: Palette, upper: Boolean) {
        if (content.childCount < 2) return
        val holder = content.getChildAt(content.childCount - 1) as? LinearLayout ?: return
        holder.removeAllViews()

        val letters = ('A'..'Z').map { ch ->
            if (upper) ch.toString() else ch.lowercaseChar().toString()
        }
        letters.chunked(6).forEach { row -> holder.addView(chipRow(row, p)) }
        holder.addView(chipRow(listOf("1", "2", "3", "4", "5", "6"), p))
        holder.addView(chipRow(listOf("7", "8", "9", "0", "-", "_"), p))
        holder.addView(chipRow(listOf("Пробел"), p))
    }

    private fun chipRow(labels: List<String>, p: Palette): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, 0)
        }
        for (label in labels) {
            val value = if (label == "Пробел") " " else label
            val chip = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextColor(p.text)
                textSize = 15f
                setPadding(dp(4), dp(11), dp(4), dp(11))
                background = rounded(dp(10), p.surface, p.stroke, dp(1))
                isClickable = true
                setOnClickListener { chooseKey(value) }
            }
            row.addView(chip, weightParams(1f, dp(3)))
        }
        return row
    }

    private fun chooseKey(value: String) {
        Prefs.key = value
        renderKey()
        notifyOverlay()
        Toast.makeText(this, "Клавиша: ${if (value == " ") "Пробел" else value}", Toast.LENGTH_SHORT).show()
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
            "Сейчас: зафиксирован — кружок нельзя сдвинуть"
        else
            "Сейчас: не зафиксирован — кружок можно перетаскивать"
        pinView?.setTextColor(Color.parseColor(if (pinned) "#D99A22" else "#8A94A6"))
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

    private fun card(p: Palette): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(dp(18), p.surface, p.stroke, dp(1))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun sectionTitle(t: String, p: Palette) = TextView(this).apply {
        text = t
        setTextColor(p.dim)
        textSize = 11f
        letterSpacing = 0.12f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(0, 0, 0, dp(10))
    }

    private fun hint(t: String, p: Palette) = TextView(this).apply {
        text = t
        setTextColor(p.dim)
        textSize = 12f
        setLineSpacing(dp(2).toFloat(), 1f)
        setPadding(0, dp(8), 0, 0)
    }

    private fun primaryButton(label: String, p: Palette, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 15f
        isAllCaps = false
        setTextColor(p.onAccent)
        background = rounded(dp(14), p.accent, p.accent, 0)
        stateListAnimator = null
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(48)
        ).apply { topMargin = dp(10) }
    }

    private fun ghostButton(label: String, p: Palette, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 14f
        isAllCaps = false
        setTextColor(p.text)
        background = rounded(dp(14), p.surface, p.stroke, dp(1))
        stateListAnimator = null
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(46)
        ).apply { topMargin = dp(8) }
    }

    /** Строка «подпись + переключатель».
     *  Тема переключается пересборкой экрана, поэтому событие откладывается
     *  на следующий тик — иначе View пересоздаётся внутри своего же обработчика.
     */
    private fun switchRow(
        label: String,
        checked: Boolean,
        p: Palette,
        onToggle: (Boolean) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(TextView(this).apply {
            text = label
            setTextColor(p.text)
            textSize = 15f
        }, weightParams(1f, 0))
        row.addView(Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { view, isOn ->
                view.post { onToggle(isOn) }
            }
        })
        return row
    }

    private fun weightParams(weight: Float, rightMargin: Int) = LinearLayout.LayoutParams(
        0, ViewGroup.LayoutParams.WRAP_CONTENT, weight
    ).apply { this.rightMargin = rightMargin }

    /** Прямоугольник со скруглением и рамкой — без XML-ресурсов. */
    private fun rounded(radius: Int, fill: Int, stroke: Int, strokeWidth: Int) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius.toFloat()
            setColor(fill)
            if (strokeWidth > 0) setStroke(strokeWidth, stroke)
        }

    /** Плотность в пикселях. */
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
