package ru.mcclicker

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import androidx.annotation.Keep

/**
 * Работает в отдельном процессе с uid 2000 (shell) через Shizuku.
 *
 * Инжектит события КЛАВИАТУРЫ (KeyEvent, ACTION_DOWN + ACTION_UP) через
 * InputManagerGlobal.injectInputEvent — это НЕ dispatchGesture и НЕ `input keyevent`,
 * поэтому:
 *   - чужие касания (джойстик, прыжок) не отменяются;
 *   - нет запуска процесса на каждое нажатие, поэтому держим 50 CPS.
 */
class ClickService : IClickService.Stub() {

    // Официальный шаблон Shizuku (demo/.../service/UserService.java):
    //   public UserService() { }
    //   @Keep public UserService(Context context) { }
    // В Kotlin у класса с вызовом суперконструктора в заголовке есть НЕЯВНЫЙ primary
    // конструктор без аргументов, поэтому вторичный ОБЯЗАН делегировать через this(),
    // а не super() — иначе компилятор выдаёт "Primary constructor call expected".
    // this() даёт ровно то же самое: неявный primary -> IClickService.Stub().
    @Keep
    @Suppress("unused", "UNUSED_PARAMETER")
    constructor(context: Context) : this()

    // Конструктор без аргументов НЕ объявляем: у класса с вызовом суперконструктора
    // в заголовке уже есть неявный primary без параметров — это и есть аналог
    // `public UserService()` из demo. Явное объявление дало бы Conflicting overloads.

    @Volatile
    private var error: String = ""

    // Android 11+ — InputManagerGlobal, Android 8–10 — InputManager.
    private val imClass: Class<*> by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Class.forName("android.hardware.input.InputManagerGlobal")
        } else {
            Class.forName("android.hardware.input.InputManager")
        }
    }
    private val imInstance: Any by lazy {
        imClass.getMethod("getInstance").invoke(null)
    }
    private val injectMethod by lazy {
        imClass.getMethod(
            "injectInputEvent",
            InputEvent::class.java,
            Integer.TYPE
        )
    }

    override fun isReady(): Boolean = true

    override fun lastError(): String = error

    override fun destroy() {
        try {
            System.exit(0)
        } catch (_: Throwable) {
        }
    }

    /**
     * Одно нажатие клавиши: DOWN, пауза holdMs, UP.
     * holdMs = 0 — мгновенное нажатие (DOWN и UP в одну миллисекунду).
     */
    override fun pressKey(keyCode: Int, holdMs: Int) {
        // Сбрасываем прошлую ошибку: иначе после первого сбоя lastError() навсегда
        // возвращал бы старое значение и pressKey всегда считался бы неудачным.
        error = ""
        try {
            val downTime = SystemClock.uptimeMillis()

            val down = KeyEvent(
                downTime, downTime,
                KeyEvent.ACTION_DOWN, keyCode, 0
            )
            down.source = InputDevice.SOURCE_KEYBOARD
            inject(down)

            if (holdMs > 0) SystemClock.sleep(holdMs.toLong())

            val up = KeyEvent(
                downTime, SystemClock.uptimeMillis(),
                KeyEvent.ACTION_UP, keyCode, 0
            )
            up.source = InputDevice.SOURCE_KEYBOARD
            inject(up)
        } catch (t: Throwable) {
            error = t.toString()
        }
    }

    private fun inject(ev: InputEvent) {
        // displayId у KeyEvent по умолчанию INVALID_DISPLAY — событие уйдёт
        // на дисплей с текущим фокусом. Это именно то, что нужно.
        injectMethod.invoke(imInstance, ev, 0)
    }
}
