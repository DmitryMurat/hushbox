package com.hushbox.app.notification

import android.app.NotificationManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelImportancePeekTest {

    @Test
    fun `LOW and MIN hide when guards are clear`() {
        assertTrue(
            shouldPeekHideByChannelImportance(
                channelImportance = NotificationManager.IMPORTANCE_LOW,
                isCallOrAlarm = false,
                isUnhideable = false,
                isSmsPackage = false,
                isCriticalOrEmergency = false,
                hasUnconditionalWhitelist = false,
                hasTextPatternWhitelistCandidate = false,
            ),
        )
        assertTrue(
            shouldPeekHideByChannelImportance(
                channelImportance = NotificationManager.IMPORTANCE_MIN,
                isCallOrAlarm = false,
                isUnhideable = false,
                isSmsPackage = false,
                isCriticalOrEmergency = false,
                hasUnconditionalWhitelist = false,
                hasTextPatternWhitelistCandidate = false,
            ),
        )
    }

    @Test
    fun `DEFAULT and null do not hide`() {
        assertFalse(
            shouldPeekHideByChannelImportance(
                channelImportance = NotificationManager.IMPORTANCE_DEFAULT,
                isCallOrAlarm = false,
                isUnhideable = false,
                isSmsPackage = false,
                isCriticalOrEmergency = false,
                hasUnconditionalWhitelist = false,
                hasTextPatternWhitelistCandidate = false,
            ),
        )
        assertFalse(
            shouldPeekHideByChannelImportance(
                channelImportance = null,
                isCallOrAlarm = false,
                isUnhideable = false,
                isSmsPackage = false,
                isCriticalOrEmergency = false,
                hasUnconditionalWhitelist = false,
                hasTextPatternWhitelistCandidate = false,
            ),
        )
    }

    @Test
    fun `guards block importance peek`() {
        fun blocked(
            isCallOrAlarm: Boolean = false,
            isUnhideable: Boolean = false,
            isSmsPackage: Boolean = false,
            isCriticalOrEmergency: Boolean = false,
            hasUnconditionalWhitelist: Boolean = false,
            hasTextPatternWhitelistCandidate: Boolean = false,
        ) = shouldPeekHideByChannelImportance(
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            isCallOrAlarm = isCallOrAlarm,
            isUnhideable = isUnhideable,
            isSmsPackage = isSmsPackage,
            isCriticalOrEmergency = isCriticalOrEmergency,
            hasUnconditionalWhitelist = hasUnconditionalWhitelist,
            hasTextPatternWhitelistCandidate = hasTextPatternWhitelistCandidate,
        )

        assertFalse(blocked(isCallOrAlarm = true))
        assertFalse(blocked(isUnhideable = true))
        assertFalse(blocked(isSmsPackage = true))
        assertFalse(blocked(isCriticalOrEmergency = true))
        assertFalse(blocked(hasUnconditionalWhitelist = true))
        assertFalse(blocked(hasTextPatternWhitelistCandidate = true))
    }
}
