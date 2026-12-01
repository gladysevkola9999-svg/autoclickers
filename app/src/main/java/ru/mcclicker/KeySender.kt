package ru.mcclicker

import android.content.Context
import android.content.SharedPreferences

/**
 * Единая точка отправки клавиши. Два бэкенда:
 *   - SHIZUKU — UserService + injectInputEvent (быстро, но нужен Shizuku);
 *   - ADB     — shell-стрим к adbd по «Беспроводной отладке» (без Shizuku).
 *
 * Остальной код (OverlayService) не знает, какой режим выбран.
 */
object KeySender {

    enum class Mode { SHIZUKU, ADB, AUTO }

    private const val PREFS = "mc_clicker"
    private const val KEY_MODE = "mode"

    @Volatile
    var mode: Mode = Mode.AUTO
        private set

    private var prefs: SharedPreferences? = null

    fun init(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        mode = runCatching { Mode.valueOf(p.getString(KEY_MODE, Mode.AUTO.name)!!) }
            .getOrDefault(Mode.AUTO)
        AdbInput.init(ctx)
    }

    fun setMode(m: Mode) {
        mode = m
        prefs?.edit()?.putString(KEY_MODE, m.name)?.apply()
    }

    /** Готов ли хоть один канал. */
    fun isReady(): Boolean = when (mode) {
        Mode.SHIZUKU -> ShizukuBridge.isReady()
        Mode.ADB -> AdbInput.isReady()
        Mode.AUTO -> ShizukuBridge.isReady() || AdbInput.isReady()
    }

    /** Какой канал реально будет использован сейчас. */
    fun activeChannel(): String = when {
        mode == Mode.ADB -> "ADB"
        mode == Mode.SHIZUKU -> "Shizuku"
        ShizukuBridge.isReady() -> "Shizuku"
        AdbInput.isReady() -> "ADB"
        else -> "нет"
    }

    fun lastError(): String = when (activeChannel()) {
        "ADB" -> AdbInput.lastError
        "Shizuku" -> ShizukuBridge.lastError
        else -> ShizukuBridge.lastError.ifEmpty { AdbInput.lastError }
    }

    /**
     * Одно «нажатие» = DOWN+UP клавиши keyCode.
     * holdMs — желаемая длительность удержания (для Shizuku).
     * burst — сколько нажатий отправить за вызов (для ADB: пачка в одном `input`).
     */
    fun press(keyCode: Int, holdMs: Int, burst: Int = 1): Boolean {
        val ch = activeChannel()
        return when (ch) {
            "ADB" -> AdbInput.sendBurst(keyCode, burst)
            "Shizuku" -> ShizukuBridge.pressKey(keyCode, holdMs)
            else -> false
        }
    }
}
