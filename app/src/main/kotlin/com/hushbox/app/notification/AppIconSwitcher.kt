package com.hushbox.app.notification

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

// Alias-компоненты объявлены только в AndroidManifest.xml (android:targetActivity=".ui.MainActivity") —
// без backing-класса, поэтому адресуем их по строковому имени, а не Foo::class.java.
private const val ALIAS_DEFAULT = "com.hushbox.app.ui.MainActivityAliasDefault"
private const val ALIAS_UNREAD = "com.hushbox.app.ui.MainActivityAliasUnread"

/**
 * ColorOS (и часть других OEM-прошивок) в статус-баре и шторке рисует не `setSmallIcon()` статус-
 * уведомления, а иконку приложения (лончер-mipmap) — см. ARCHITECTURE.md, обходной путь для
 * HushboxStatusNotifier. Единственный способ реально повлиять на то, что видно в статус-баре на
 * таких прошивках — подменить сам лончер-icon через переключение между двумя activity-alias
 * (см. AndroidManifest.xml), а не сам `MainActivity`, у которого нет своего launcher intent-filter.
 */
@Singleton
class AppIconSwitcher @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var lastUnread: Boolean? = null

    /** Идемпотентно — setComponentEnabledSetting лишний раз трогать не нужно (лишняя пересборка
     * значка лончером), поэтому пропускаем вызов, если состояние не изменилось. */
    fun setUnreadIndicator(unread: Boolean) {
        if (lastUnread == unread) return
        lastUnread = unread

        val pm = context.packageManager
        val defaultAlias = ComponentName(context.packageName, ALIAS_DEFAULT)
        val unreadAlias = ComponentName(context.packageName, ALIAS_UNREAD)
        pm.setComponentEnabledSetting(
            defaultAlias,
            if (unread) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        pm.setComponentEnabledSetting(
            unreadAlias,
            if (unread) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }
}
