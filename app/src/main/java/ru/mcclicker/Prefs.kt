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
    private const val K_PINNED = "pinned"
    private const val K_X = "ball_x"
    private const val K_Y = "ball_y"
    private const val K_UPPER = "uppercase"

    const val CPS_MIN = 5
    const val CPS_MAX = 50
    const val CPS_DEFAULT = 20

    const val SIZE_MIN = 40
    const val SIZE_MAX = 140
    const val SIZE_DEFAULT = 64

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

    /** true — кружок зафиксирован и не перетаскивается. */
    var pinned: Boolean
        get() = p()?.getBoolean(K_PINNED, false) ?: false
        set(v) {
            p()?.edit()?.putBoolean(K_PINNED, v)?.apply()
        }

    /** true — отправлять заглавную Q (Shift+Q), false — обычную q (keyevent 45). */
    var uppercase: Boolean
        get() = p()?.getBoolean(K_UPPER, true) ?: true
        set(v) {
            p()?.edit()?.putBoolean(K_UPPER, v)?.apply()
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
