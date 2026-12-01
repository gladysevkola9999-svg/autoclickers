package ru.mcclicker

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

/**
 * Единственное место, где живёт вся логика Shizuku.
 *
 * Сверено с официальной документацией RikkaApps/Shizuku-API (README, раздел UserService)
 * и с demo/src/main/java/rikka/shizuku/demo/service/UserService.java.
 *
 * Имя пакета — moe.shizuku.privileged.api (НЕ moe.shizuku.manager).
 */
object ShizukuBridge {

    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 4242

    /** Версия UserService. Меняйте при изменении кода ClickService — Shizuku пересоздаст сервис. */
    private const val SERVICE_VERSION = 1

    enum class State { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, BINDING, READY, FAILED }

    @Volatile
    var state: State = State.NOT_INSTALLED
        private set

    @Volatile
    var lastError: String = ""
        private set

    private var service: IClickService? = null
    private var appContext: Context? = null
    private var listener: ((State, String) -> Unit)? = null
    private var initialized = false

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

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = IClickService.Stub.asInterface(binder)
            state = State.READY
            lastError = ""
            notifyListener()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            state = State.FAILED
            lastError = "Служба Shizuku отключилась"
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
     * Binder может появиться ПОЗЖЕ запуска приложения (пользователь открыл Shizuku
     * и нажал «Запустить» уже после нас). Без этого слушателя канал не поднимется
     * до перезапуска приложения.
     */
    private val binderReceivedListener =
        Shizuku.OnBinderReceivedListener {
            if (state != State.READY) start()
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
        Shizuku.addBinderReceivedListener(binderReceivedListener)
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
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            state = State.NO_PERMISSION
            // По документации: если пользователь выбрал «Запретить и не спрашивать»,
            // requestPermission уже не покажет диалог — говорим об этом прямо.
            lastError = if (Shizuku.shouldShowRequestPermissionRationale()) {
                "Разрешение Shizuku отклонено. Выдайте его вручную в приложении Shizuku"
            } else {
                "Нужно разрешение Shizuku"
            }
            notifyListener()
            if (!Shizuku.shouldShowRequestPermissionRationale()) {
                Shizuku.requestPermission(REQUEST_CODE)
            }
            return
        }
        bind()
    }

    private fun bind() {
        if (appContext == null) return
        state = State.BINDING
        lastError = ""
        notifyListener()
        try {
            Shizuku.bindUserService(userServiceArgs, connection)
        } catch (t: Throwable) {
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
