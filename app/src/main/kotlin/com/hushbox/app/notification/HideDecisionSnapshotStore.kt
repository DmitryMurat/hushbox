package com.hushbox.app.notification

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Зеркало HIDE-ключей [HideDecisionCache] вне SQLCipher (обычные SharedPreferences).
 * После kill процесса можно восстановить peek до открытия Keystore/Room.
 *
 * Только pkg+channel без текста уведомлений. SHOW не храним — peek смотрит на HIDE.
 */
interface HideDecisionSnapshotMirror {
    fun mirrorPut(packageName: String, channelId: String?, decision: CachedHideDecision, templateId: String?)
    fun mirrorInvalidateAll()
    fun mirrorInvalidateFor(packageName: String, channelId: String?)
}

object NoOpHideDecisionSnapshotMirror : HideDecisionSnapshotMirror {
    override fun mirrorPut(
        packageName: String,
        channelId: String?,
        decision: CachedHideDecision,
        templateId: String?,
    ) = Unit

    override fun mirrorInvalidateAll() = Unit

    override fun mirrorInvalidateFor(packageName: String, channelId: String?) = Unit
}

@Singleton
class HideDecisionSnapshotStore @Inject constructor(
    @ApplicationContext context: Context,
) : HideDecisionSnapshotMirror {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun mirrorPut(
        packageName: String,
        channelId: String?,
        decision: CachedHideDecision,
        templateId: String?,
    ) {
        // Template-ключи в peek не участвуют (getForPeekHide без template) — на диск не пишем.
        if (!templateId.isNullOrBlank()) return
        val encoded = encode(packageName, channelId)
        val current = prefs.getStringSet(KEY_HIDE, emptySet())?.toMutableSet() ?: mutableSetOf()
        when (decision) {
            CachedHideDecision.HIDE -> current.add(encoded)
            CachedHideDecision.SHOW -> current.remove(encoded)
        }
        prefs.edit().putStringSet(KEY_HIDE, current).apply()
    }

    override fun mirrorInvalidateAll() {
        prefs.edit().remove(KEY_HIDE).apply()
    }

    override fun mirrorInvalidateFor(packageName: String, channelId: String?) {
        val prefix = encode(packageName, channelId)
        val current = prefs.getStringSet(KEY_HIDE, emptySet())?.toMutableSet() ?: return
        // Как HideDecisionCache: точный канал (+ template-суффиксы, которых в снимке нет).
        if (!current.remove(prefix)) return
        prefs.edit().putStringSet(KEY_HIDE, current).apply()
    }

    /** Синхронно заливает HIDE-ключи в кэш без обратной записи в prefs. */
    fun restoreInto(cache: HideDecisionCache) {
        val keys = prefs.getStringSet(KEY_HIDE, emptySet()).orEmpty()
        for (encoded in keys) {
            val (pkg, channel) = decode(encoded) ?: continue
            cache.putLocal(pkg, channel, CachedHideDecision.HIDE)
        }
    }

    companion object {
        const val PREFS_NAME = "hushbox_hide_decision_snapshot"
        private const val KEY_HIDE = "hide_keys"

        internal fun encode(packageName: String, channelId: String?): String =
            packageName + '\u0000' + (channelId ?: "")

        internal fun decode(encoded: String): Pair<String, String>? {
            val sep = encoded.indexOf('\u0000')
            if (sep < 0) return null
            return encoded.substring(0, sep) to encoded.substring(sep + 1)
        }

        /** Юнит-тесты без Android Context. */
        fun inMemory(): HideDecisionSnapshotStoreForTests = HideDecisionSnapshotStoreForTests()
    }
}

/** In-memory зеркало для тестов — тот же контракт, без SharedPreferences. */
class HideDecisionSnapshotStoreForTests : HideDecisionSnapshotMirror {
    private val hideKeys = linkedSetOf<String>()

    override fun mirrorPut(
        packageName: String,
        channelId: String?,
        decision: CachedHideDecision,
        templateId: String?,
    ) {
        if (!templateId.isNullOrBlank()) return
        val encoded = HideDecisionSnapshotStore.encode(packageName, channelId)
        when (decision) {
            CachedHideDecision.HIDE -> hideKeys.add(encoded)
            CachedHideDecision.SHOW -> hideKeys.remove(encoded)
        }
    }

    override fun mirrorInvalidateAll() {
        hideKeys.clear()
    }

    override fun mirrorInvalidateFor(packageName: String, channelId: String?) {
        val prefix = HideDecisionSnapshotStore.encode(packageName, channelId)
        hideKeys.removeAll { it == prefix || it.startsWith("$prefix\u0000") }
    }

    fun restoreInto(cache: HideDecisionCache) {
        for (encoded in hideKeys.toList()) {
            val (pkg, channel) = HideDecisionSnapshotStore.decode(encoded) ?: continue
            cache.putLocal(pkg, channel, CachedHideDecision.HIDE)
        }
    }

    fun snapshotKeys(): Set<String> = hideKeys.toSet()
}
