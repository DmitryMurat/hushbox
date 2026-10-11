package com.hushbox.app.notification

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Каналы, которые уже усыпляли как постоянный статус. Живёт в обычных SharedPreferences,
 * а не в SQLCipher: на холодном старте listener-а база открывается секундами, и без этого
 * кэша Android Auto успевает показаться в шторке до snoozeNotification.
 *
 * Ключ — пакет + канал. «Важные» и полный сброс персонализации ключ стирают.
 * Флаг перехвата дублируется сюда же, чтобы peek не усыплял статус, пока обработка выключена,
 * ещё до того, как поднимется [ProcessingStateStore].
 */
@Singleton
class OngoingSnoozeCache @Inject constructor(
    @ApplicationContext context: Context,
) : OngoingSnoozeChannels {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun contains(packageName: String, channelId: String?): Boolean =
        prefs.getStringSet(KEY_CHANNELS, emptySet())?.contains(channelKey(packageName, channelId)) == true

    override fun remember(packageName: String, channelId: String?) {
        val key = channelKey(packageName, channelId)
        synchronized(LOCK) {
            val current = prefs.getStringSet(KEY_CHANNELS, emptySet()).orEmpty()
            if (key in current) return
            prefs.edit().putStringSet(KEY_CHANNELS, HashSet(current).apply { add(key) }).apply()
        }
    }

    override fun forget(packageName: String, channelId: String?) {
        val key = channelKey(packageName, channelId)
        synchronized(LOCK) {
            val current = prefs.getStringSet(KEY_CHANNELS, emptySet()).orEmpty()
            if (key !in current) return
            prefs.edit().putStringSet(KEY_CHANNELS, HashSet(current).apply { remove(key) }).apply()
        }
    }

    override fun clear() {
        synchronized(LOCK) {
            prefs.edit().remove(KEY_CHANNELS).apply()
        }
    }

    override fun isProcessingEnabled(): Boolean = prefs.getBoolean(KEY_PROCESSING_ENABLED, true)

    override fun setProcessingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PROCESSING_ENABLED, enabled).apply()
    }

    companion object {
        private val LOCK = Any()

        const val PREFS_NAME = "hushbox_ongoing_snooze"

        private const val KEY_CHANNELS = "channels"
        private const val KEY_PROCESSING_ENABLED = "processing_enabled"

        fun channelKey(packageName: String, channelId: String?): String =
            "$packageName\u0000${channelId.orEmpty()}"
    }
}

/** Запись и чтение кэша усыплённых постоянных статусов. Тесты подставляют [NoOpOngoingSnoozeChannels]. */
interface OngoingSnoozeChannels {
    fun contains(packageName: String, channelId: String?): Boolean
    fun remember(packageName: String, channelId: String?)
    fun forget(packageName: String, channelId: String?)
    fun clear()
    fun isProcessingEnabled(): Boolean
    fun setProcessingEnabled(enabled: Boolean)
}

internal object NoOpOngoingSnoozeChannels : OngoingSnoozeChannels {
    override fun contains(packageName: String, channelId: String?) = false
    override fun remember(packageName: String, channelId: String?) = Unit
    override fun forget(packageName: String, channelId: String?) = Unit
    override fun clear() = Unit
    override fun isProcessingEnabled() = true
    override fun setProcessingEnabled(enabled: Boolean) = Unit
}
