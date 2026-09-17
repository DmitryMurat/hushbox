package com.hushbox.app.data.local

import android.annotation.SuppressLint
import android.content.Context
import com.getkeepsafe.relinker.ReLinker
import java.io.File

/**
 * Централизованная загрузка `libsqlcipher.so`. Раньше [System.loadLibrary] жил в static init
 * [DatabaseEncryptionMigrator] — при сбое класс «отравлялся» навсегда (`NoClassDefFoundError`).
 * Здесь загрузка явная, идемпотентная и с fallback-цепочкой (ReLinker → System.loadLibrary →
 * абсолютный путь из nativeLibraryDir).
 *
 * Системные компоненты (NotificationListenerService, BroadcastReceiver, виджеты) обязаны
 * вызывать [ensureLoaded] до резолва Hilt-зависимостей, которые тянут AppDatabase —
 * иначе [com.hushbox.app.di.DatabaseModule.provideAppDatabase] бросит
 * [DatabaseUnavailableException] и убьёт процесс.
 *
 * [com.hushbox.app.ui.MainActivity] не может гейтить до Hilt inject (`super.onCreate`), поэтому
 * поля Activity, транзитивно тянущие AppDatabase, должны быть `dagger.Lazy` — иначе падение
 * произойдёт до ветки [com.hushbox.app.ui.DatabaseUnavailableScreen].
 */
object SqlCipherNative {

    private const val LIB_NAME = "sqlcipher"

    @Volatile
    private var loaded = false

    @Volatile
    private var loadFailure: Throwable? = null

    @Volatile
    private var attemptedStrategies: List<String> = emptyList()

    /** Для диагностики после неудачной [ensureLoaded] — см. [SqlCipherLoadDiagnostics]. */
    internal val lastFailure: Throwable? get() = loadFailure

    internal val lastAttemptedStrategies: List<String> get() = attemptedStrategies

    val isAvailable: Boolean get() = loaded

    /** Подмена цепочки стратегий в юнит-тестах — в проде null. */
    @Volatile
    internal var loadStrategiesForTesting: List<Pair<String, (Context) -> Unit>>? = null

    /**
     * @return `true`, если native-библиотека доступна; повторные вызовы безопасны.
     * При первом сбое результат кэшируется — повторные попытки dlopen не делаются.
     */
    fun ensureLoaded(context: Context): Boolean {
        if (loaded) return true
        synchronized(this) {
            if (loaded) return true
            loadFailure?.let { return false }

            val appContext = context.applicationContext
            val strategies = loadStrategiesForTesting ?: defaultStrategies()
            val attempted = mutableListOf<String>()
            var lastError: Throwable? = null

            for ((name, loader) in strategies) {
                attempted += name
                try {
                    loader(appContext)
                    loaded = true
                    attemptedStrategies = attempted.toList()
                    return true
                } catch (error: UnsatisfiedLinkError) {
                    lastError = error
                } catch (error: RuntimeException) {
                    lastError = error
                }
            }

            val failure = lastError ?: UnsatisfiedLinkError("All SQLCipher load strategies failed")
            loadFailure = failure
            attemptedStrategies = attempted.toList()
            return false
        }
    }

    private fun defaultStrategies(): List<Pair<String, (Context) -> Unit>> = listOf(
        "relinker" to { ctx -> ReLinker.loadLibrary(ctx, LIB_NAME) },
        "system_load_library" to { _ -> System.loadLibrary(LIB_NAME) },
        "native_library_dir" to { ctx -> loadFromNativeLibraryDir(ctx) },
    )

    /** Последний fallback после ReLinker/`loadLibrary`: файл из `nativeLibraryDir` APK, не произвольный путь. */
    @SuppressLint("UnsafeDynamicallyLoadedCode")
    private fun loadFromNativeLibraryDir(context: Context) {
        val libDir = context.applicationInfo.nativeLibraryDir
            ?: throw UnsatisfiedLinkError("nativeLibraryDir is null")
        val libFile = File(libDir, "lib$LIB_NAME.so")
        if (!libFile.exists()) {
            throw UnsatisfiedLinkError("libsqlcipher.so not found in $libDir")
        }
        System.load(libFile.absolutePath)
    }

    /** Сброс состояния между юнит-тестами. */
    internal fun resetForTesting() {
        synchronized(this) {
            loaded = false
            loadFailure = null
            attemptedStrategies = emptyList()
            loadStrategiesForTesting = null
        }
    }

    /** Имитация успешной загрузки без реального dlopen. */
    internal fun markAvailableForTesting() {
        synchronized(this) {
            loaded = true
            loadFailure = null
            attemptedStrategies = listOf("test")
        }
    }

    /** Имитация неудачной загрузки без реального dlopen. */
    internal fun markUnavailableForTesting(
        cause: Throwable = UnsatisfiedLinkError("test"),
        strategies: List<String> = listOf("test"),
    ) {
        synchronized(this) {
            loaded = false
            loadFailure = cause
            attemptedStrategies = strategies
            loadStrategiesForTesting = null
        }
    }
}
