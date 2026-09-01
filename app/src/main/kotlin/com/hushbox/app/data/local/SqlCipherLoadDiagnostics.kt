package com.hushbox.app.data.local

import android.content.Context
import android.os.Build
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.hushbox.app.BuildConfig
import java.io.File

/**
 * Custom keys для Crashlytics при сбое загрузки `libsqlcipher.so` — помогает отличить битую
 * установку, отсутствие ABI и OEM-специфичные проблемы с извлечением native-библиотек.
 */
internal object SqlCipherLoadDiagnostics {

    fun report(context: Context, cause: Throwable, attemptedStrategies: List<String>) {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val crashlytics = FirebaseCrashlytics.getInstance()
        crashlytics.setCustomKey("sqlcipher_load_failed", true)
        crashlytics.setCustomKey("sqlcipher_attempted_strategies", attemptedStrategies.joinToString())
        crashlytics.setCustomKey("sqlcipher_supported_abis", Build.SUPPORTED_ABIS.joinToString())
        crashlytics.setCustomKey("sqlcipher_device", "${Build.MANUFACTURER}/${Build.MODEL}")
        crashlytics.setCustomKey("sqlcipher_sdk_int", Build.VERSION.SDK_INT)
        crashlytics.setCustomKey("sqlcipher_app_version", BuildConfig.VERSION_NAME)
        crashlytics.setCustomKey("sqlcipher_version_code", BuildConfig.VERSION_CODE)

        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        crashlytics.setCustomKey("sqlcipher_native_library_dir", nativeLibDir ?: "null")
        val libFile = nativeLibDir?.let { File(it, "libsqlcipher.so") }
        crashlytics.setCustomKey("sqlcipher_lib_file_exists", libFile?.exists() == true)
        if (libFile?.exists() == true) {
            crashlytics.setCustomKey("sqlcipher_lib_file_size", libFile.length())
        }

        crashlytics.recordException(cause)
    }
}
