package ru.mcclicker

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import rikka.shizuku.Shizuku

/**
 * Единственное место, где живёт вся логика Shizuku.
 *
 * Сверено с официальной документацией RikkaApps/Shizuku-API (README, раздел UserService)
 * и с demo/src/main/java/rikka/shizuku/demo/service/UserService.java.
 *
 * Имя пакета — moe.shizuku.privileged.api (НЕ moe.shizuku.manager).
 *
 * ГЛАВНОЕ ПРО ЗАВИСАНИЕ «подключение…»:
 * bindUserService() — асинхронный вызов без колбэка об ошибке. Если UserService не поднялся
 * (процесс упал, класс переименован R8, Shizuku-приложение убито системой, старый процесс
 * с тем же tag висит), onServiceConnected НЕ вызовется НИКОГДА, и приложение будет вечно
 * показывать «подключение…». Поэтому здесь:
 *   - таймаут 10 с с внятной ошибкой;
 *   - addBinderReceivedListenerSticky (а не обычный — обычный не срабатывает, если binder
 *     уже был получен до init, и канал не поднимался до перезапуска приложения);
 *   - addBinderDeadListener — сброс состояния при смерти Shizuku;
 *   - unbindUserService перед повторным bind — снимает зависшее соединение;
 *   - диагностика (версия Shizuku, uid) прямо в интерфейсе.
 */
object ShizukuBridge {

    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 4242

    /**
     * Версия UserService. Меняйте при изменении кода ClickService — Shizuku пересоздаст сервис.
     *
     * Поднята до 2 намеренно: если в системе остался зависший процесс UserService
     * от прошлой установки с тем же tag и той же версией, Shizuku считает его «тем же самым»
     * и НЕ перезапускает — bindUserService висит без ответа. Смена версии заставляет
     * Shizuku убить старый процесс и поднять новый.
     */
    private const val SERVICE_VERSION = 2

    /** Сколько ждём onServiceConnected, прежде чем честно сказать «не вышло». */
    private const val BIND_TIMEOUT_MS = 10_000L

    enum class State { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, BINDING, READY, FAILED }

    @Volatile
    var state: State = State.NOT_INSTALLED
        private set

    @Volatile
    var lastError: String = ""
        private set

    /** Строка для экрана: версия Shizuku, uid. Пусто, если Shizuku не запущен. */
    @Volatile
    var diagnostics: String = ""
        private set

    private var service: IClickService? = null
    private var appContext: Context? = null
    private var listener: ((State, String) -> Unit)? = null
    private var initialized = false
    private var bound = false

    private val main = Handler(Looper.getMainLooper())

    private val userServiceArgs by lazy {
        // ВАЖНО: пакет в ComponentName — НАШ пакет, а не пакет Shizuku.
        // tag() задаём явно: по документации без него используется имя класса,
        // а оно нестабильно после R8/ProGuard.
        Shizuku.UserServiceArgs(
            ComponentName(appContext!!.packageName, ClickService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("clicker")
            .debuggable(false)
            .tag("ru.mcclicker.ClickService")
            .version(SERVICE_VERSION)
    }

    /** Срабатывает, если onServiceConnected так и не пришёл. */
    private val timeoutRunnable = Runnable {
        if (state == State.BINDING) {
            state = State.FAILED
            lastError = "Shizuku не ответил за 10 секунд. Что делать: " +
                "1) откройте Shizuku и убедитесь, что он «Работает»; " +
                "2) отключите для Shizuku оптимизацию батареи (иначе система убивает его " +
                "фоновый процесс и UserService не поднимается); " +
                "3) нажмите «Переподключить»."
            notifyListener()
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            main.removeCallbacks(timeoutRunnable)
            if (binder == null || !binder.pingBinder()) {
                state = State.FAILED
                lastError = "Shizuku вернул пустой binder — UserService не запустился"
                notifyListener()
                return
            }
            service = IClickService.Stub.asInterface(binder)
            bound = true
            state = State.READY
            lastError = ""
            notifyListener()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
            state = State.FAILED
            lastError = "Служба Shizuku отключилась. Нажмите «Переподключить»"
            notifyListener()
        }
    }

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode != REQUEST_CODE) return@OnRequestPermissionResultListener
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                bind()
            } else {
                state = State.NO_PERMISSION
                lastError = "Разрешение Shizuku отклонено"
                notifyListener()
            }
        }

    /**
     * STICKY-вариант: если binder уже получен до init (обычный случай — Shizuku запущен
     * заранее), обычный addBinderReceivedListener не вызовется вообще, и канал не поднимется
     * до перезапуска приложения. Sticky вызывает колбэк сразу.
     */
    private val binderReceivedListener =
        Shizuku.OnBinderReceivedListener {
            if (state != State.READY) start()
        }

    private val binderDeadListener =
        Shizuku.OnBinderDeadListener {
            service = null
            bound = false
            diagnostics = ""
            state = State.NOT_RUNNING
            lastError = "Shizuku остановился. Запустите его снова и нажмите «Переподключить»"
            notifyListener()
        }

    fun init(context: Context, onState: (State, String) -> Unit) {
        appContext = context.applicationContext
        listener = onState
        if (initialized) {
            notifyListener()
            return
        }
        initialized = true
        Shizuku.addRequestPermissionResultListener(permissionListener)
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        start()
    }

    fun start() {
        // checkSelfPermission()/shouldShowRequestPermissionRationale() внутри вызывают
        // requireService(), который бросает IllegalStateException, если binder умер
        // между pingBinder() и вызовом. Ловим целиком, чтобы не уронить приложение.
        try {
            startInternal()
        } catch (t: Throwable) {
            state = State.FAILED
            lastError = "Shizuku: ${t.message ?: t.toString()}"
            notifyListener()
        }
    }

    /** Кнопка «Переподключить»: снимаем старое соединение и пробуем заново. */
    fun retry() {
        main.removeCallbacks(timeoutRunnable)
        service = null
        if (bound) {
            runCatching { Shizuku.unbindUserService(userServiceArgs, connection, true) }
            bound = false
        }
        state = State.NOT_INSTALLED
        lastError = ""
        start()
    }

    private fun startInternal() {
        val ctx = appContext ?: return

        if (!isInstalled(ctx)) {
            state = State.NOT_INSTALLED
            lastError = "Shizuku не установлен ($SHIZUKU_PACKAGE)"
            notifyListener()
            return
        }
        if (!Shizuku.pingBinder()) {
            state = State.NOT_RUNNING
            diagnostics = ""
            lastError = "Shizuku не запущен. Откройте Shizuku и нажмите «Запустить»"
            notifyListener()
            return
        }
        if (Shizuku.isPreV11()) {
            state = State.FAILED
            lastError = "Слишком старая версия Shizuku (нужна 11+)"
            notifyListener()
            return
        }

        diagnostics = buildDiagnostics()

        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            state = State.NO_PERMISSION
            // По документации: если пользователь выбрал «Запретить и не спрашивать»,
            // requestPermission уже не покажет диалог — говорим об этом прямо.
            val deniedForever = Shizuku.shouldShowRequestPermissionRationale()
            lastError = if (deniedForever) {
                "Разрешение Shizuku отклонено. Выдайте его вручную в приложении Shizuku"
            } else {
                "Нужно разрешение Shizuku — подтвердите диалог"
            }
            notifyListener()
            if (!deniedForever) {
                Shizuku.requestPermission(REQUEST_CODE)
            }
            return
        }
        bind()
    }

    private fun buildDiagnostics(): String = try {
        val uid = Shizuku.getUid()
        val who = when (uid) {
            0 -> "root"
            2000 -> "ADB/shell"
            else -> "uid $uid"
        }
        "Shizuku ${Shizuku.getVersion()} · $who"
    } catch (t: Throwable) {
        ""
    }

    private fun bind() {
        if (appContext == null) return
        if (state == State.READY && service != null) return

        state = State.BINDING
        lastError = ""
        notifyListener()

        main.removeCallbacks(timeoutRunnable)
        main.postDelayed(timeoutRunnable, BIND_TIMEOUT_MS)

        try {
            // Снимаем возможное зависшее соединение с тем же tag — иначе Shizuku может
            // не прислать binder повторно.
            if (bound) {
                runCatching { Shizuku.unbindUserService(userServiceArgs, connection, true) }
            }
            bound = true
            Shizuku.bindUserService(userServiceArgs, connection)
        } catch (t: Throwable) {
            main.removeCallbacks(timeoutRunnable)
            bound = false
            state = State.FAILED
            lastError = "bindUserService: ${t.message ?: t.toString()}"
            notifyListener()
        }
    }

    /** Возвращает true, если нажатие реально отправлено. Никакого тихого отката. */
    fun pressKey(keyCode: Int, holdMs: Int): Boolean {
        val s = service
        if (state != State.READY || s == null) {
            lastError = "Канал Shizuku не готов (${state.name})"
            return false
        }
        return try {
            s.pressKey(keyCode, holdMs)
            val err = s.lastError()
            if (err.isNotEmpty()) {
                lastError = err
                false
            } else true
        } catch (t: Throwable) {
            lastError = "pressKey: ${t.message ?: t.toString()}"
            false
        }
    }

    fun isReady(): Boolean = state == State.READY && service != null

    private fun isInstalled(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun notifyListener() {
        listener?.invoke(state, lastError)
    }
}
