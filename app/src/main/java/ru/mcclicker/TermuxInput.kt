package ru.mcclicker

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Единственный канал ввода: Termux + ADB.
 *
 * Приложение не подключается к adbd само. Оно просит Termux выполнить команду
 * `adb shell input keyevent 45` через официальный механизм Termux RUN_COMMAND
 * (https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent).
 *
 * Почему это работает:
 *   - `adb` в Termux уже сопряжён с adbd по Wi-Fi (`adb pair` / `adb connect`);
 *   - `input keyevent 45` — это НАСТОЯЩЕЕ событие клавиатуры KEYCODE_Q,
 *     а не касание: джойстик и обзор в игре не сбиваются;
 *   - root не нужен, компьютер после настройки не нужен.
 *
 * CPS: `input keyevent` принимает несколько кодов за один запуск
 * (`input keyevent 45 45 45`), поэтому мы шлём пачку за один вызов Termux,
 * а не запускаем процесс на каждое нажатие.
 */
object TermuxInput {

    const val TERMUX_PACKAGE = "com.termux"
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"

    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val SERVICE_CLASS = "com.termux.app.RunCommandService"

    private const val EXTRA_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    private const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"

    private const val ADB_BINARY = "/data/data/com.termux/files/usr/bin/adb"
    private const val HOME_DIR = "/data/data/com.termux/files/home"

    enum class State { UNKNOWN, NO_TERMUX, NO_PERMISSION, READY, FAILED }

    @Volatile
    var state: State = State.UNKNOWN
        private set

    @Volatile
    var lastError: String = ""
        private set

    @Volatile
    var diagnostics: String = ""
        private set

    private var appContext: Context? = null

    fun init(ctx: Context) {
        if (appContext != null) return
        appContext = ctx.applicationContext
        refresh()
    }

    /** Пересчитать состояние: установлен ли Termux и выдано ли разрешение. */
    fun refresh() {
        val ctx = appContext ?: return
        if (!isTermuxInstalled(ctx)) {
            state = State.NO_TERMUX
            diagnostics = ""
            lastError = "Termux не установлен. Поставьте его из F-Droid или Google Play."
            return
        }
        if (!hasPermission(ctx)) {
            state = State.NO_PERMISSION
            diagnostics = "Termux установлен"
            lastError = "Нет разрешения «Run commands in Termux environment». " +
                "Нажмите «Дать разрешение Termux»."
            return
        }
        state = State.READY
        diagnostics = "Termux готов"
        lastError = ""
    }

    fun isReady(): Boolean = state == State.READY

    fun isTermuxInstalled(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun hasPermission(ctx: Context): Boolean = try {
        ctx.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    /**
     * Отправить [count] нажатий клавиши [keyCode] одной командой Termux.
     * Возвращает true, если интент принят системой (не значит, что adb отработал).
     */
    fun press(keyCode: Int, count: Int): Boolean {
        val ctx = appContext ?: return fail("TermuxInput не инициализирован")
        if (count <= 0) return true

        if (state != State.READY) refresh()
        if (state == State.NO_TERMUX) return fail("Termux не установлен")
        if (state == State.NO_PERMISSION) return fail("Нет разрешения Termux RUN_COMMAND")

        val args = ArrayList<String>(3 + count)
        args.add("shell")
        args.add("input")
        args.add("keyevent")
        repeat(count) { args.add(keyCode.toString()) }

        val intent = Intent().apply {
            action = ACTION_RUN_COMMAND
            component = ComponentName(TERMUX_PACKAGE, SERVICE_CLASS)
            putExtra(EXTRA_PATH, ADB_BINARY)
            putExtra(EXTRA_ARGUMENTS, args.toTypedArray())
            putExtra(EXTRA_WORKDIR, HOME_DIR)
            // true — без открытия терминала на экране; игра остаётся на переднем плане.
            putExtra(EXTRA_BACKGROUND, true)
            // 0 — не переключать сессию терминала.
            putExtra(EXTRA_SESSION_ACTION, 0)
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
            lastError = ""
            true
        } catch (t: Throwable) {
            // SecurityException — нет разрешения; IllegalStateException — фон;
            // ActivityNotFoundException — Termux без RunCommandService.
            fail("Termux: ${t.javaClass.simpleName}: ${t.message ?: ""}")
        }
    }

    private fun fail(msg: String): Boolean {
        lastError = msg
        state = State.FAILED
        return false
    }
}
