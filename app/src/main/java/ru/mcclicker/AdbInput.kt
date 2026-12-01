package ru.mcclicker

import android.content.Context
import android.os.Build
import android.util.Base64
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.x509.X509V3CertificateGenerator
import java.io.File
import java.io.OutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.security.auth.x500.X500Principal

/**
 * Второй режим ввода — БЕЗ Shizuku: приложение подключается к adbd на самом телефоне
 * по «Беспроводной отладке» и держит один постоянный shell-стрим.
 *
 * Почему это работает:
 *   - adbd уже запущен системой, когда включена «Беспроводная отладка»;
 *   - shell (uid 2000) имеет право INJECT_EVENTS, поэтому `input keyevent 45`
 *     доставляется в активное окно (Minecraft) как настоящее событие клавиатуры;
 *   - это НЕ касание: джойстик и обзор не сбиваются.
 *
 * CPS: `input keyevent` принимает НЕСКОЛЬКО кодов за один запуск
 * (`input keyevent 45 45 45`), поэтому мы шлём пачку за один процесс —
 * иначе на каждое нажатие уходило бы ~50–100 мс и 50 CPS были бы недостижимы.
 */
object AdbInput {

    enum class State { OFF, NEED_PAIR, CONNECTING, READY, FAILED }

    @Volatile
    var state: State = State.OFF
        private set

    @Volatile
    var lastError: String = ""
        private set

    @Volatile
    var diagnostics: String = ""
        private set

    private var manager: AdbManager? = null
    private var stream: AdbStream? = null
    private var out: OutputStream? = null
    private var appContext: Context? = null

    fun init(ctx: Context) {
        if (appContext != null) return
        appContext = ctx.applicationContext
        manager = AdbManager(ctx.applicationContext)
    }

    fun isReady(): Boolean = state == State.READY && out != null

    /** Сопряжение: порт и код из «Беспроводная отладка → Подключить по коду». */
    fun pair(port: Int, code: String): Boolean {
        val m = manager ?: return fail("ADB не инициализирован")
        if (port <= 0) return fail("Неверный порт сопряжения")
        if (code.isBlank()) return fail("Введите код сопряжения")
        state = State.CONNECTING
        lastError = ""
        return try {
            // Сопряжение идёт с самим собой — адрес локальный.
            m.pair("127.0.0.1", port, code.trim())
            diagnostics = "Сопряжено · порт $port"
            state = State.NEED_PAIR
            lastError = ""
            true
        } catch (t: Throwable) {
            fail("Сопряжение не удалось: ${t.message ?: t.toString()}")
        }
    }

    /** Подключение: порт подключения ищем сами через mDNS (он меняется при каждой перезагрузке). */
    fun connect(): Boolean {
        val m = manager ?: return fail("ADB не инициализирован")
        val ctx = appContext ?: return fail("ADB не инициализирован")
        state = State.CONNECTING
        lastError = ""
        return try {
            val ok = m.autoConnect(ctx, 15_000L)
            if (!ok) return fail("ADB не принял подключение. Проверьте, что «Беспроводная отладка» включена")
            openShell(m)
            state = State.READY
            diagnostics = "ADB · ${m.currentHost ?: "127.0.0.1"}"
            lastError = ""
            true
        } catch (t: Throwable) {
            fail("Подключение не удалось: ${t.message ?: t.toString()}")
        }
    }

    /** Подключение по явному порту — если mDNS не находит (некоторые прошивки). */
    fun connectPort(port: Int): Boolean {
        val m = manager ?: return fail("ADB не инициализирован")
        if (port <= 0) return fail("Неверный порт подключения")
        state = State.CONNECTING
        lastError = ""
        return try {
            val ok = m.connect("127.0.0.1", port)
            if (!ok) return fail("ADB не принял подключение на порту $port")
            openShell(m)
            state = State.READY
            diagnostics = "ADB · 127.0.0.1:$port"
            lastError = ""
            true
        } catch (t: Throwable) {
            fail("Подключение не удалось: ${t.message ?: t.toString()}")
        }
    }

    private fun openShell(m: AdbManager) {
        closeShell()
        val s = m.openStream("shell:")
        stream = s
        out = s.openOutputStream()
        // Обязательно вычитываем вывод, иначе буфер переполнится и стрим встанет.
        Thread {
            try {
                val inp = s.openInputStream()
                val buf = ByteArray(4096)
                while (inp.read(buf) >= 0) {
                    // вывод не нужен
                }
            } catch (_: Throwable) {
            }
        }.apply { isDaemon = true }.start()
    }

    /**
     * Пачка нажатий за один запуск `input`: `input keyevent 45 45 45`.
     * Возвращает true, если команда ушла в стрим.
     */
    fun sendBurst(keyCode: Int, count: Int): Boolean {
        val o = out
        if (state != State.READY || o == null) {
            lastError = "ADB-канал не готов"
            return false
        }
        if (count <= 0) return true
        val sb = StringBuilder("input keyevent")
        repeat(count) { sb.append(' ').append(keyCode) }
        sb.append('\n')
        return try {
            o.write(sb.toString().toByteArray(Charsets.UTF_8))
            o.flush()
            true
        } catch (t: Throwable) {
            lastError = "ADB: ${t.message ?: t.toString()}"
            state = State.FAILED
            closeShell()
            false
        }
    }

    fun disconnect() {
        closeShell()
        runCatching { manager?.disconnect() }
        state = State.OFF
        diagnostics = ""
    }

    private fun closeShell() {
        runCatching { out?.close() }
        runCatching { stream?.close() }
        out = null
        stream = null
    }

    private fun fail(msg: String): Boolean {
        state = State.FAILED
        lastError = msg
        return false
    }

    // ---------------------------------------------------------------- manager

    private class AdbManager(ctx: Context) : AbsAdbConnectionManager() {

        private val dir = File(ctx.filesDir, "adb").apply { mkdirs() }
        private val keyFile = File(dir, "adbkey.pk8")
        private val certFile = File(dir, "adbkey.pem")

        private var priv: PrivateKey? = null
        private var cert: Certificate? = null

        init {
            setApi(Build.VERSION.SDK_INT)
            setTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            setThrowOnUnauthorised(false)
            ensureKeys()
        }

        val currentHost: String?
            get() = runCatching { getHostAddress() }.getOrNull()

        override fun getPrivateKey(): PrivateKey {
            ensureKeys()
            return priv!!
        }

        override fun getCertificate(): Certificate {
            ensureKeys()
            return cert!!
        }

        override fun getDeviceName(): String = "mc-key-clicker"

        private fun ensureKeys() {
            if (priv != null && cert != null) return
            if (keyFile.exists() && certFile.exists()) {
                try {
                    val k = KeyFactory.getInstance("RSA").generatePrivate(
                        PKCS8EncodedKeySpec(Base64.decode(keyFile.readText(), Base64.NO_WRAP))
                    )
                    val c = CertificateFactory.getInstance("X.509")
                        .generateCertificate(certFile.inputStream())
                    priv = k
                    cert = c
                    return
                } catch (_: Throwable) {
                    // битые файлы — перегенерируем
                }
            }
            val gen = KeyPairGenerator.getInstance("RSA")
            gen.initialize(2048, SecureRandom())
            val kp = gen.generateKeyPair()
            val c = makeCert(kp)
            priv = kp.private
            cert = c
            runCatching {
                keyFile.writeText(Base64.encodeToString(kp.private.encoded, Base64.NO_WRAP))
                certFile.writeText(Base64.encodeToString(c.encoded, Base64.NO_WRAP))
            }
        }

        @Suppress("DEPRECATION")
        private fun makeCert(kp: java.security.KeyPair): X509Certificate {
            if (Security.getProvider("BC") == null) {
                Security.addProvider(BouncyCastleProvider())
            }
            val dn = X500Principal("CN=MC Key Clicker")
            val g = X509V3CertificateGenerator()
            g.setSerialNumber(BigInteger.valueOf(System.currentTimeMillis()))
            g.setIssuerDN(dn)
            g.setSubjectDN(dn)
            g.setNotBefore(Date(System.currentTimeMillis() - 86_400_000L))
            g.setNotAfter(Date(System.currentTimeMillis() + 10L * 365L * 86_400_000L))
            g.setPublicKey(kp.public)
            g.setSignatureAlgorithm("SHA256withRSA")
            return g.generate(kp.private, "BC")
        }
    }
}
