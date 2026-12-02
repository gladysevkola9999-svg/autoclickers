package ru.mcclicker

import android.content.Context
import android.content.SharedPreferences

/**
 * Настройки приложения, которые переживают перезапуск.
 *
 * Хранятся в обычном SharedPreferences. Читаются и из Activity, и из OverlayService,
 * поэтому объект инициализируется в обоих местах (init идемпотентен).
 *
 * Все геттеры безопасны: если init ещё не вызывался, возвращается значение по умолчанию,
 * а не падение с NullPointerException.
 */
object Prefs {

    private const val FILE = "mc_clicker_prefs"

    private const val K_CPS = "cps"
    private const val K_SIZE = "ball_size_dp"
    private const val K_ALPHA = "ball_alpha"
    private const val K_PINNED = "pinned"
    private const val K_X = "ball_x"
    private const val K_Y = "ball_y"
    private const val K_KEY = "key"
    private const val K_DARK = "dark_theme"

    const val CPS_MIN = 5
    const val CPS_MAX = 50
    const val CPS_DEFAULT = 20

    const val SIZE_MIN = 40
    const val SIZE_MAX = 140
    const val SIZE_DEFAULT = 64

    /** Непрозрачность кружка в процентах: 100 — плотный, 0 — полностью прозрачный. */
    const val ALPHA_MIN = 0
    const val ALPHA_MAX = 100
    const val ALPHA_DEFAULT = 100

    const val KEY_DEFAULT = "Q"

    private var sp: SharedPreferences? = null

    fun init(ctx: Context) {
        if (sp == null) {
            sp = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        }
    }

    private fun p(): SharedPreferences? = sp

    /** Частота нажатий в секунду. */
    var cps: Int
        get() = p()?.getInt(K_CPS, CPS_DEFAULT) ?: CPS_DEFAULT
        set(v) {
            p()?.edit()?.putInt(K_CPS, v.coerceIn(CPS_MIN, CPS_MAX))?.apply()
        }

    /** Диаметр кружка в dp. */
    var ballSizeDp: Int
        get() = p()?.getInt(K_SIZE, SIZE_DEFAULT) ?: SIZE_DEFAULT
        set(v) {
            p()?.edit()?.putInt(K_SIZE, v.coerceIn(SIZE_MIN, SIZE_MAX))?.apply()
        }

    /** Непрозрачность кружка: 100 — плотный, 0 — невидимый (нажатия продолжают работать). */
    var ballAlpha: Int
        get() = p()?.getInt(K_ALPHA, ALPHA_DEFAULT) ?: ALPHA_DEFAULT
        set(v) {
            p()?.edit()?.putInt(K_ALPHA, v.coerceIn(ALPHA_MIN, ALPHA_MAX))?.apply()
        }

    /** true — кружок зафиксирован и не перетаскивается. */
    var pinned: Boolean
        get() = p()?.getBoolean(K_PINNED, false) ?: false
        set(v) {
            p()?.edit()?.putBoolean(K_PINNED, v)?.apply()
        }

    /**
     * Клавиша, которая отправляется при нажатии на кружок.
     * Хранится ровно один символ — регистр сохраняется как выбран ("Q" или "q").
     */
    var key: String
        get() {
            val raw = p()?.getString(K_KEY, KEY_DEFAULT) ?: KEY_DEFAULT
            return if (raw.isEmpty()) KEY_DEFAULT else raw
        }
        set(v) {
            p()?.edit()?.putString(K_KEY, v.take(1))?.apply()
        }

    /** true — тёмная тема, false — светлая. */
    var darkTheme: Boolean
        get() = p()?.getBoolean(K_DARK, true) ?: true
        set(v) {
            p()?.edit()?.putBoolean(K_DARK, v)?.apply()
        }

    /** Последняя позиция кружка по X. -1 — позиция не задана, взять по умолчанию. */
    var ballX: Int
        get() = p()?.getInt(K_X, -1) ?: -1
        set(v) {
            p()?.edit()?.putInt(K_X, v)?.apply()
        }

    /** Последняя позиция кружка по Y. -1 — позиция не задана, взять по умолчанию. */
    var ballY: Int
        get() = p()?.getInt(K_Y, -1) ?: -1
        set(v) {
            p()?.edit()?.putInt(K_Y, v)?.apply()
        }
}
