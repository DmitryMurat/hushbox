package com.hushbox.app.ui

import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [ChannelSoundSettings] — диплинк на системный экран звука уведомлений из пункта меню
 * "Отключить звук" (см. NotificationCard). Проверяем только buildIntent() — launch() не
 * покрываем тестом, т.к. startActivity() в Robolectric требует Activity-контекст (в реальном
 * приложении вызов идёт из LocalContext.current внутри Compose-экрана, это всегда Activity).
 */
@RunWith(RobolectricTestRunner::class)
class ChannelSoundSettingsTest {

    @Test
    fun `buildIntent targets the channel screen when channelId is known`() {
        val intent = ChannelSoundSettings.buildIntent("com.example.app", "promo_channel")

        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
        assertEquals("com.example.app", intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertEquals("promo_channel", intent.getStringExtra(Settings.EXTRA_CHANNEL_ID))
    }

    @Test
    fun `buildIntent falls back to the app screen when channelId is unknown`() {
        val intent = ChannelSoundSettings.buildIntent("com.example.app", null)

        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
        assertEquals("com.example.app", intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertNull(intent.getStringExtra(Settings.EXTRA_CHANNEL_ID))
    }
}
