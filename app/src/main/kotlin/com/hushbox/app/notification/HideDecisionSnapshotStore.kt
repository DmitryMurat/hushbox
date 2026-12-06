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
 * Только pkg+channel без текста уведомлений. SHOW не храним — peek смотрит на HIDE и SNOOZE.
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
        val hide = prefs.getStringSet(KEY_HIDE, emptySet())?.toMutableSet() ?: mutableSetOf()
        val snooze = prefs.getStringSet(KEY_SNOOZE, emptySet())?.toMutableSet() ?: mutableSetOf()
        when (decision) {
            CachedHideDecision.HIDE -> {
                hide.add(encoded)
                snooze.remove(encoded)
            }
            CachedHideDecision.SNOOZE -> {
                snooze.add(encoded)
                hide.remove(encoded)
            }
            CachedHideDecision.SHOW -> {
                hide.remove(encoded)
                snooze.remove(encoded)
            }
        }
        prefs.edit().putStringSet(KEY_HIDE, hide).putStringSet(KEY_SNOOZE, snooze).apply()
    }

    override fun mirrorInvalidateAll() {
        prefs.edit().remove(KEY_HIDE).remove(KEY_SNOOZE).apply()
    }

    override fun mirrorInvalidateFor(packageName: String, channelId: String?) {
        val prefix = encode(packageName, channelId)
        val hide = prefs.getStringSet(KEY_HIDE, emptySet())?.toMutableSet() ?: mutableSetOf()
        val snooze = prefs.getStringSet(KEY_SNOOZE, emptySet())?.toMutableSet() ?: mutableSetOf()
        val changed = hide.remove(prefix) or snooze.remove(prefix)
        if (!changed) return
        prefs.edit().putStringSet(KEY_HIDE, hide).putStringSet(KEY_SNOOZE, snooze).apply()
    }

    /** Синхронно заливает HIDE и SNOOZE в кэш без обратной записи в prefs. */
    fun restoreInto(cache: HideDecisionCache) {
        restoreSet(cache, prefs.getStringSet(KEY_HIDE, emptySet()).orEmpty(), CachedHideDecision.HIDE)
        restoreSet(cache, prefs.getStringSet(KEY_SNOOZE, emptySet()).orEmpty(), CachedHideDecision.SNOOZE)
    }

    private fun restoreSet(cache: HideDecisionCache, keys: Set<String>, decision: CachedHideDecision) {
        for (encoded in keys) {
            val (pkg, channel) = decode(encoded) ?: continue
            cache.putLocal(pkg, channel, decision)
        }
    }

    companion object {
        const val PREFS_NAME = "hushbox_hide_decision_snapshot"
        private const val KEY_HIDE = "hide_keys"
        private const val KEY_SNOOZE = "snooze_keys"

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
    private val snoozeKeys = linkedSetOf<String>()

    override fun mirrorPut(
        packageName: String,
        channelId: String?,
        decision: CachedHideDecision,
        templateId: String?,
    ) {
        if (!templateId.isNullOrBlank()) return
        val encoded = HideDecisionSnapshotStore.encode(packageName, channelId)
        when (decision) {
            CachedHideDecision.HIDE -> {
                hideKeys.add(encoded)
                snoozeKeys.remove(encoded)
            }
            CachedHideDecision.SNOOZE -> {
                snoozeKeys.add(encoded)
                hideKeys.remove(encoded)
            }
            CachedHideDecision.SHOW -> {
                hideKeys.remove(encoded)
                snoozeKeys.remove(encoded)
            }
        }
    }

    override fun mirrorInvalidateAll() {
        hideKeys.clear()
        snoozeKeys.clear()
    }

    override fun mirrorInvalidateFor(packageName: String, channelId: String?) {
        val prefix = HideDecisionSnapshotStore.encode(packageName, channelId)
        hideKeys.removeAll { it == prefix || it.startsWith("$prefix\u0000") }
        snoozeKeys.removeAll { it == prefix || it.startsWith("$prefix\u0000") }
    }

    fun restoreInto(cache: HideDecisionCache) {
        for (encoded in hideKeys.toList()) {
            val (pkg, channel) = HideDecisionSnapshotStore.decode(encoded) ?: continue
            cache.putLocal(pkg, channel, CachedHideDecision.HIDE)
        }
        for (encoded in snoozeKeys.toList()) {
            val (pkg, channel) = HideDecisionSnapshotStore.decode(encoded) ?: continue
            cache.putLocal(pkg, channel, CachedHideDecision.SNOOZE)
        }
    }

    fun snapshotKeys(): Set<String> = hideKeys.toSet()
}
