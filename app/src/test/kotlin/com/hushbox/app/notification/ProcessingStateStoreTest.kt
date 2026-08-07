package com.hushbox.app.notification

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.boot.BootCompletedReceiver
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProcessingStateStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        context.getSharedPreferences("hushbox_settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `enabled defaults to true before anything was ever saved`() {
        val store = ProcessingStateStore(context)

        assertEquals(true, store.enabled.value)
    }

    @Test
    fun `setEnabled updates the in-memory flow`() {
        val store = ProcessingStateStore(context)

        store.setEnabled(false)

        assertEquals(false, store.enabled.value)
    }

    @Test
    fun `the saved value survives recreating the store, simulating a process restart`() {
        val store = ProcessingStateStore(context)
        store.setEnabled(false)

        val recreated = ProcessingStateStore(context)

        assertEquals(false, recreated.enabled.value)
    }

    @Test
    fun `criticalAppsProcessingEnabled defaults to false before anything was ever saved`() {
        val store = ProcessingStateStore(context)

        assertEquals(false, store.criticalAppsProcessingEnabled.value)
    }

    @Test
    fun `setCriticalAppsProcessingEnabled updates the in-memory flow`() {
        val store = ProcessingStateStore(context)

        store.setCriticalAppsProcessingEnabled(true)

        assertEquals(true, store.criticalAppsProcessingEnabled.value)
    }

    @Test
    fun `the saved critical-apps value survives recreating the store, simulating a process restart`() {
        val store = ProcessingStateStore(context)
        store.setCriticalAppsProcessingEnabled(true)

        val recreated = ProcessingStateStore(context)

        assertEquals(true, recreated.criticalAppsProcessingEnabled.value)
    }

    private fun receiverEnabledState(): Int {
        val receiver = ComponentName(context, BootCompletedReceiver::class.java)
        return context.packageManager.getComponentEnabledSetting(receiver)
    }

    @Test
    fun `autostartEnabled defaults to false before anything was ever saved`() {
        val store = ProcessingStateStore(context)

        assertEquals(false, store.autostartEnabled.value)
    }

    @Test
    fun `setAutostartEnabled updates the in-memory flow`() {
        val store = ProcessingStateStore(context)

        store.setAutostartEnabled(true)

        assertEquals(true, store.autostartEnabled.value)
    }

    @Test
    fun `the saved autostart value survives recreating the store, simulating a process restart`() {
        val store = ProcessingStateStore(context)
        store.setAutostartEnabled(true)

        val recreated = ProcessingStateStore(context)

        assertEquals(true, recreated.autostartEnabled.value)
    }

    @Test
    fun `setAutostartEnabled true enables the boot receiver component`() {
        val store = ProcessingStateStore(context)

        store.setAutostartEnabled(true)

        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, receiverEnabledState())
    }

    @Test
    fun `setAutostartEnabled false disables the boot receiver component`() {
        val store = ProcessingStateStore(context)
        store.setAutostartEnabled(true)

        store.setAutostartEnabled(false)

        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, receiverEnabledState())
    }

    @Test
    fun `constructing the store syncs the receiver component to the saved preference`() {
        val store = ProcessingStateStore(context)
        store.setAutostartEnabled(true)

        // Симулирует переустановку приложения: android:enabled компонента сбрасывается
        // системой к значению из манифеста (выключено), а SharedPreferences остаются как есть.
        val receiver = ComponentName(context, BootCompletedReceiver::class.java)
        context.packageManager.setComponentEnabledSetting(
            receiver,
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )

        ProcessingStateStore(context)

        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, receiverEnabledState())
    }
}
