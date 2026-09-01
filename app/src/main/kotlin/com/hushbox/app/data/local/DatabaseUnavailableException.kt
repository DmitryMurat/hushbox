package com.hushbox.app.data.local

/**
 * Бросается из [DatabaseModule], если native SQLCipher не удалось загрузить — см.
 * [SqlCipherNative.ensureLoaded]. Не означает повреждение данных: чаще всего это сбой установки
 * или OEM-специфичный `dlopen` на конкретном устройстве.
 */
class DatabaseUnavailableException(
    cause: Throwable,
) : IllegalStateException("SQLCipher native library is unavailable", cause)
