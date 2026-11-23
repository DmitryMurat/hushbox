package com.hushbox.app.notification

import android.app.Notification
import android.app.NotificationManager
import android.service.notification.NotificationListenerService
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HushboxNotificationListenerServiceLogicTest {

    @Test
    fun `own package's notifications are ignored, any other package is not`() {
        assertTrue(isOwnNotification("com.hushbox.app", ownPackageName = "com.hushbox.app"))
        assertFalse(isOwnNotification("com.example.other", ownPackageName = "com.hushbox.app"))
    }

    @Test
    fun `notifications are skipped while paused, and processed once resumed`() {
        assertTrue(shouldSkipWhilePaused(enabled = false))
        assertFalse(shouldSkipWhilePaused(enabled = true))
    }

    @Test
    fun `ongoing and no-clear notifications are unhideable, a plain notification is not`() {
        assertTrue(isUnhideable(Notification.FLAG_ONGOING_EVENT))
        assertTrue(isUnhideable(Notification.FLAG_NO_CLEAR))
        assertTrue(isUnhideable(Notification.FLAG_ONGOING_EVENT or Notification.FLAG_NO_CLEAR))
        assertFalse(isUnhideable(0))
    }

    @Test
    fun `blank ongoing extras still get a card title and do not wipe an existing one`() {
        assertEquals(
            "VPN" to null,
            ongoingCardContent(
                extractedTitle = null,
                extractedText = null,
                existingTitle = null,
                existingText = null,
                packageName = "com.vpn",
                appLabel = "VPN",
            ),
        )
        assertEquals(
            "com.vpn" to null,
            ongoingCardContent(
                extractedTitle = " ",
                extractedText = "",
                existingTitle = null,
                existingText = null,
                packageName = "com.vpn",
                appLabel = null,
            ),
        )
        assertEquals(
            null,
            ongoingCardContent(
                extractedTitle = null,
                extractedText = null,
                existingTitle = "Connected",
                existingText = "1 Mb/s",
                packageName = "com.vpn",
                appLabel = "VPN",
            ),
        )
        assertEquals(
            "Connected" to "2 Mb/s",
            ongoingCardContent(
                extractedTitle = "Connected",
                extractedText = "2 Mb/s",
                existingTitle = "Connected",
                existingText = "1 Mb/s",
                packageName = "com.vpn",
                appLabel = "VPN",
            ),
        )
    }

    @Test
    fun `ongoing status is snoozed only after the same hide threshold as ordinary notifications`() {
        assertEquals(24L * 60 * 60 * 1000, ONGOING_SNOOZE_DURATION_MS)
        assertTrue(
            isOngoingSnoozeCandidate(
                isUnhideableNotification = true,
                isCall = false,
                isAlarm = false,
                isMedia = false,
                isEmergencyPackage = false,
                hasFullScreenIntent = false,
            ),
        )
        assertFalse(
            isOngoingSnoozeCandidate(
                isUnhideableNotification = false,
                isCall = false,
                isAlarm = false,
                isMedia = false,
                isEmergencyPackage = false,
                hasFullScreenIntent = false,
            ),
        )
        listOf(
            isOngoingSnoozeCandidate(true, isCall = true, isAlarm = false, isMedia = false, isEmergencyPackage = false, hasFullScreenIntent = false),
            isOngoingSnoozeCandidate(true, isCall = false, isAlarm = true, isMedia = false, isEmergencyPackage = false, hasFullScreenIntent = false),
            isOngoingSnoozeCandidate(true, isCall = false, isAlarm = false, isMedia = true, isEmergencyPackage = false, hasFullScreenIntent = false),
            isOngoingSnoozeCandidate(true, isCall = false, isAlarm = false, isMedia = false, isEmergencyPackage = true, hasFullScreenIntent = false),
            isOngoingSnoozeCandidate(true, isCall = false, isAlarm = false, isMedia = false, isEmergencyPackage = false, hasFullScreenIntent = true),
        ).forEach { assertFalse(it) }

        val lowImportance = NotificationClassifier.decidePostedNotification(
            features = feature(channelImportance = NotificationManager.IMPORTANCE_LOW),
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = null,
            rulePriority = null,
        )
        assertTrue(lowImportance.shouldHide)
        assertFalse(ongoingLearnedHide(userDismissals = 0.0, classifierWouldHide = lowImportance.shouldHide))
        assertTrue(ongoingLearnedHide(userDismissals = 1.0, classifierWouldHide = lowImportance.shouldHide))

        val untouchedDefault = NotificationClassifier.decidePostedNotification(
            features = feature(channelImportance = NotificationManager.IMPORTANCE_DEFAULT),
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = null,
            rulePriority = null,
        )
        assertFalse(untouchedDefault.shouldHide)
        assertFalse(ongoingLearnedHide(userDismissals = 3.0, classifierWouldHide = untouchedDefault.shouldHide))

        val dismissedDefault = NotificationClassifier.decidePostedNotification(
            features = feature(channelImportance = NotificationManager.IMPORTANCE_DEFAULT),
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = com.hushbox.app.data.local.AppAffinityEntity(
                packageName = "com.example.vpn",
                channelId = "status",
                opens = 0.0,
                dismissals = 3.0,
                score = 0.0,
                updatedAt = 0L,
            ),
            rulePriority = null,
        )
        assertTrue(dismissedDefault.shouldHide)
        assertTrue(ongoingLearnedHide(userDismissals = 3.0, classifierWouldHide = dismissedDefault.shouldHide))
        assertTrue(shouldKeepOngoingVisible(com.hushbox.app.notification.Priority.IMPORTANT))
        assertFalse(shouldKeepOngoingVisible(com.hushbox.app.notification.Priority.LOW))
        assertFalse(shouldKeepOngoingVisible(null))
        assertEquals(1L, ONGOING_UNSNOOZE_DURATION_MS)
        assertTrue(
            shouldPeekSnoozeOngoing(
                cachedChannel = true,
                processingEnabled = true,
                isUnhideableNotification = true,
                isCall = false,
                isAlarm = false,
                isMedia = false,
                isEmergencyPackage = false,
                hasFullScreenIntent = false,
            ),
        )
        assertFalse(
            shouldPeekSnoozeOngoing(
                cachedChannel = false,
                processingEnabled = true,
                isUnhideableNotification = true,
                isCall = false,
                isAlarm = false,
                isMedia = false,
                isEmergencyPackage = false,
                hasFullScreenIntent = false,
            ),
        )
        assertFalse(
            shouldPeekSnoozeOngoing(
                cachedChannel = true,
                processingEnabled = false,
                isUnhideableNotification = true,
                isCall = false,
                isAlarm = false,
                isMedia = false,
                isEmergencyPackage = false,
                hasFullScreenIntent = false,
            ),
        )
        assertFalse(
            shouldPeekSnoozeOngoing(
                cachedChannel = true,
                processingEnabled = true,
                isUnhideableNotification = true,
                isCall = true,
                isAlarm = false,
                isMedia = false,
                isEmergencyPackage = false,
                hasFullScreenIntent = false,
            ),
        )
    }

    @Test
    fun `swipe after important hides the ongoing status even if the classifier would keep it`() {
        assertEquals(
            OngoingShadeDecision.Leave,
            ongoingShadeDecision(
                correctedPriority = Priority.IMPORTANT,
                userSwipedWhileImportant = false,
                dismissals = 3.0,
                classifierWouldHide = true,
            ),
        )
        assertEquals(
            OngoingShadeDecision.SnoozeForced,
            ongoingShadeDecision(
                correctedPriority = Priority.IMPORTANT,
                userSwipedWhileImportant = true,
                dismissals = 1.0,
                classifierWouldHide = false,
            ),
        )
        assertEquals(
            OngoingShadeDecision.SnoozeForced,
            ongoingShadeDecision(
                correctedPriority = Priority.LOW,
                userSwipedWhileImportant = false,
                dismissals = 1.0,
                classifierWouldHide = false,
            ),
        )
        assertFalse(
            ongoingNeedsClassifier(
                correctedPriority = Priority.IMPORTANT,
                userSwipedWhileImportant = true,
                dismissals = 1.0,
            ),
        )
        assertTrue(
            ongoingNeedsClassifier(
                correctedPriority = null,
                userSwipedWhileImportant = false,
                dismissals = 1.0,
            ),
        )
    }

    @Test
    fun `call, alarm and media signals are recognized beyond the category`() {
        assertTrue(isCallNotification(Notification.CATEGORY_CALL, templateClassName = null))
        assertTrue(isCallNotification(null, templateClassName = "android.app.Notification\$CallStyle"))
        assertFalse(isCallNotification(Notification.CATEGORY_STATUS, templateClassName = null))
        assertTrue(isAlarmNotification(Notification.CATEGORY_ALARM))
        assertFalse(isAlarmNotification(Notification.CATEGORY_CALL))
        assertTrue(isMediaNotification(Notification.CATEGORY_TRANSPORT, hasMediaSession = false, templateClassName = null))
        assertTrue(isMediaNotification(null, hasMediaSession = true, templateClassName = null))
        assertTrue(isMediaNotification(null, hasMediaSession = false, templateClassName = "android.app.Notification\$MediaStyle"))
        assertTrue(
            isMediaNotification(
                null,
                hasMediaSession = false,
                templateClassName = "android.app.Notification\$DecoratedMediaCustomViewStyle",
            ),
        )
        assertFalse(isMediaNotification(Notification.CATEGORY_STATUS, hasMediaSession = false, templateClassName = null))
    }

    @Test
    fun `call and alarm categories are detected regardless of package, other categories are not`() {
        assertTrue(isCallOrAlarmCategory(Notification.CATEGORY_CALL))
        assertTrue(isCallOrAlarmCategory(Notification.CATEGORY_ALARM))
        assertFalse(isCallOrAlarmCategory(Notification.CATEGORY_MESSAGE))
        assertFalse(isCallOrAlarmCategory(Notification.CATEGORY_REMINDER))
        assertFalse(isCallOrAlarmCategory(null))
    }

    @Test
    fun `system DND is considered on for any interruption filter other than ALL`() {
        assertFalse(isSystemDndOn(NotificationListenerService.INTERRUPTION_FILTER_ALL))
        assertTrue(isSystemDndOn(NotificationListenerService.INTERRUPTION_FILTER_PRIORITY))
        assertTrue(isSystemDndOn(NotificationListenerService.INTERRUPTION_FILTER_NONE))
        assertTrue(isSystemDndOn(NotificationListenerService.INTERRUPTION_FILTER_ALARMS))
    }

    @Test
    fun `a ringing clock alarm is only recognized for the alarm category from a clock package`() {
        assertTrue(isRingingClockAlarm(isClockPackage = true, category = Notification.CATEGORY_ALARM))
        assertFalse(isRingingClockAlarm(isClockPackage = true, category = null))
        assertFalse(isRingingClockAlarm(isClockPackage = true, category = Notification.CATEGORY_REMINDER))
        assertFalse(isRingingClockAlarm(isClockPackage = false, category = Notification.CATEGORY_ALARM))
    }

    @Test
    fun `an emergency package is never routed to SYSTEM, even when unhideable or a clock`() {
        assertFalse(
            isSystemNotification(
                isUnhideableNotification = true,
                isClockPackage = false,
                isRingingClockAlarm = false,
                isEmergencyPackage = true,
                isSystemPackage = true,
                isCriticalPackage = false,
            ),
        )
        assertFalse(
            isSystemNotification(
                isUnhideableNotification = false,
                isClockPackage = true,
                isRingingClockAlarm = false,
                isEmergencyPackage = true,
                isSystemPackage = true,
                isCriticalPackage = false,
            ),
        )
    }

    @Test
    fun `without the emergency flag, unhideable or non-ringing clock notifications are still SYSTEM`() {
        assertTrue(
            isSystemNotification(
                isUnhideableNotification = true,
                isClockPackage = false,
                isRingingClockAlarm = false,
                isEmergencyPackage = false,
                isSystemPackage = false,
                isCriticalPackage = false,
            ),
        )
        assertTrue(
            isSystemNotification(
                isUnhideableNotification = false,
                isClockPackage = true,
                isRingingClockAlarm = false,
                isEmergencyPackage = false,
                isSystemPackage = false,
                isCriticalPackage = false,
            ),
        )
        assertFalse(
            isSystemNotification(
                isUnhideableNotification = false,
                isClockPackage = true,
                isRingingClockAlarm = true,
                isEmergencyPackage = false,
                isSystemPackage = false,
                isCriticalPackage = false,
            ),
        )
        assertFalse(
            isSystemNotification(
                isUnhideableNotification = false,
                isClockPackage = false,
                isRingingClockAlarm = false,
                isEmergencyPackage = false,
                isSystemPackage = false,
                isCriticalPackage = false,
            ),
        )
    }

    @Test
    fun `a dismissible system-package notification is still routed to SYSTEM, unless it's a ringing alarm`() {
        // Пример: "No internet" от pkg=android, channel=NETWORK_STATUS — закрываемое, без
        // FLAG_ONGOING_EVENT/FLAG_NO_CLEAR, но должно попасть в "Системные", а не в ML-классификатор.
        assertTrue(
            isSystemNotification(
                isUnhideableNotification = false,
                isClockPackage = false,
                isRingingClockAlarm = false,
                isEmergencyPackage = false,
                isSystemPackage = true,
                isCriticalPackage = false,
            ),
        )
        assertFalse(
            isSystemNotification(
                isUnhideableNotification = false,
                isClockPackage = true,
                isRingingClockAlarm = true,
                isEmergencyPackage = false,
                isSystemPackage = true,
                isCriticalPackage = false,
            ),
        )
    }

    @Test
    fun `a critical package notification is never routed to SYSTEM, even when it's also a system package`() {
        // Пример: предустановленный com.google.android.calendar или com.android.mms — лежит в
        // /system (isSystemPackage=true), но это critical-пакет и должен дойти до классификатора
        // и стать CRITICAL, а не молча уйти в "Системные".
        assertFalse(
            isSystemNotification(
                isUnhideableNotification = false,
                isClockPackage = false,
                isRingingClockAlarm = false,
                isEmergencyPackage = false,
                isSystemPackage = true,
                isCriticalPackage = true,
            ),
        )
        assertFalse(
            isSystemNotification(
                isUnhideableNotification = true,
                isClockPackage = false,
                isRingingClockAlarm = false,
                isEmergencyPackage = false,
                isSystemPackage = true,
                isCriticalPackage = true,
            ),
        )
    }

    @Test
    fun `attachments are extracted only for non-system notifications whose text is not redacted`() {
        assertTrue(shouldExtractAttachment(isSystemNotification = false, title = "Hello", text = "World"))
        assertFalse(shouldExtractAttachment(isSystemNotification = true, title = "Hello", text = "World"))
        assertFalse(
            shouldExtractAttachment(
                isSystemNotification = false,
                title = "Sensitive notification content hidden",
                text = "123456",
            ),
        )
        assertFalse(
            shouldExtractAttachment(
                isSystemNotification = false,
                title = "Bank",
                text = "Sensitive notification content hidden",
            ),
        )
        assertFalse(
            shouldExtractAttachment(
                isSystemNotification = true,
                title = "Sensitive notification content hidden",
                text = null,
            ),
        )
        assertFalse(
            shouldExtractAttachment(
                isSystemNotification = false,
                title = "Messages",
                text = "Чувствительное уведомление скрыто",
                rankingSensitive = true,
            ),
        )
    }

    @Test
    fun `a group summary notification is recognized, a plain notification is not`() {
        assertTrue(isGroupSummary(Notification.FLAG_GROUP_SUMMARY))
        assertTrue(isGroupSummary(Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT))
        assertFalse(isGroupSummary(0))
        assertFalse(isGroupSummary(Notification.FLAG_ONGOING_EVENT))
    }

    @Test
    fun `a summary is redundant only when a real sibling child of the same group is active`() {
        val summary = GroupNotificationInfo(key = "summary", packageName = "com.example.chat", groupKey = "chat-1", isGroupSummary = true)
        val child = GroupNotificationInfo(key = "child", packageName = "com.example.chat", groupKey = "chat-1", isGroupSummary = false)
        val otherAppChild = GroupNotificationInfo(key = "other", packageName = "com.example.other", groupKey = "chat-1", isGroupSummary = false)
        val anotherSummary = GroupNotificationInfo(key = "summary2", packageName = "com.example.chat", groupKey = "chat-1", isGroupSummary = true)

        assertTrue(hasSiblingGroupChildren(summary, listOf(child)))
        assertFalse(hasSiblingGroupChildren(summary, listOf(otherAppChild)))
        assertFalse(hasSiblingGroupChildren(summary, listOf(anotherSummary)))
        assertFalse(hasSiblingGroupChildren(summary, emptyList()))
        assertFalse(hasSiblingGroupChildren(summary.copy(groupKey = null), listOf(child)))

        val noise = (1..40).map { i ->
            GroupNotificationInfo(
                key = "noise-$i",
                packageName = "com.other.$i",
                groupKey = "other-group",
                isGroupSummary = false,
            )
        }
        assertTrue(hasSiblingGroupChildren(summary, noise + child))
        assertFalse(hasSiblingGroupChildren(summary, noise))
    }

    @Test
    fun `groupSummaryIngestDecision abandons peek only when sibling summary was cancelled`() {
        assertEquals(
            GroupSummaryIngestDecision(skipIngest = false, abandonPeekCancel = false),
            groupSummaryIngestDecision(isGroupSummary = false, hasSibling = true, alreadyCancelled = true),
        )
        assertEquals(
            GroupSummaryIngestDecision(skipIngest = false, abandonPeekCancel = false),
            groupSummaryIngestDecision(isGroupSummary = true, hasSibling = false, alreadyCancelled = true),
        )
        assertEquals(
            GroupSummaryIngestDecision(skipIngest = true, abandonPeekCancel = true),
            groupSummaryIngestDecision(isGroupSummary = true, hasSibling = true, alreadyCancelled = true),
        )
        assertEquals(
            GroupSummaryIngestDecision(skipIngest = true, abandonPeekCancel = false),
            groupSummaryIngestDecision(isGroupSummary = true, hasSibling = true, alreadyCancelled = false),
        )
    }

    @Test
    fun `isSiblingGroupChild requires same package, same group and a non-summary other`() {
        val summary = GroupNotificationInfo(
            key = "summary",
            packageName = "com.example.chat",
            groupKey = "chat-1",
            isGroupSummary = true,
        )
        assertTrue(
            isSiblingGroupChild(
                current = summary,
                otherKey = "child",
                otherPackageName = "com.example.chat",
                otherGroupKey = "chat-1",
                otherIsGroupSummary = false,
            ),
        )
        assertFalse(
            isSiblingGroupChild(
                current = summary,
                otherKey = "child",
                otherPackageName = "com.example.other",
                otherGroupKey = "chat-1",
                otherIsGroupSummary = false,
            ),
        )
        assertFalse(
            isSiblingGroupChild(
                current = summary,
                otherKey = "summary",
                otherPackageName = "com.example.chat",
                otherGroupKey = "chat-1",
                otherIsGroupSummary = false,
            ),
        )
        assertFalse(
            isSiblingGroupChild(
                current = summary,
                otherKey = "child",
                otherPackageName = "com.example.chat",
                otherGroupKey = "chat-1",
                otherIsGroupSummary = true,
            ),
        )
        assertFalse(
            isSiblingGroupChild(
                current = summary,
                otherKey = "child",
                otherPackageName = "com.example.chat",
                otherGroupKey = "chat-2",
                otherIsGroupSummary = false,
            ),
        )
        assertFalse(
            isSiblingGroupChild(
                current = summary.copy(groupKey = null),
                otherKey = "child",
                otherPackageName = "com.example.chat",
                otherGroupKey = "chat-1",
                otherIsGroupSummary = false,
            ),
        )
    }

    @Test
    fun `LOW priority notifications are hidden from the shade`() {
        val decision = NotificationClassifier.decidePostedNotification(
            features = feature(channelImportance = NotificationManager.IMPORTANCE_LOW),
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = null,
            rulePriority = null,
        )

        assertEquals(Priority.LOW, decision.priority)
        assertTrue(decision.shouldHide)
    }

    @Test
    fun `IMPORTANT and CRITICAL notifications stay in the shade`() {
        val important = NotificationClassifier.decidePostedNotification(
            features = feature(channelImportance = NotificationManager.IMPORTANCE_HIGH),
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = null,
            rulePriority = null,
        )
        assertEquals(Priority.IMPORTANT, important.priority)
        assertFalse(important.shouldHide)

        val critical = NotificationClassifier.decidePostedNotification(
            features = feature(hasSensitiveKeyword = true),
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = null,
            rulePriority = null,
        )
        assertEquals(Priority.CRITICAL, critical.priority)
        assertFalse(critical.shouldHide)
    }

    @Test
    fun `an emergency package always stays CRITICAL and visible, overriding a corrected LOW priority`() {
        val decision = NotificationClassifier.decidePostedNotification(
            features = feature(channelImportance = NotificationManager.IMPORTANCE_LOW),
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = null,
            rulePriority = Priority.LOW,
            isEmergencyPackage = true,
        )

        assertEquals(Priority.CRITICAL, decision.priority)
        assertFalse(decision.shouldHide)
    }

    @Test
    fun `a LOW rule hides its notifications even when the raw classifier would not`() {
        val decision = NotificationClassifier.decidePostedNotification(
            features = feature(channelImportance = NotificationManager.IMPORTANCE_HIGH),
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = null,
            rulePriority = Priority.LOW,
        )

        assertTrue(decision.shouldHide)
    }

    @Test
    fun `an IMPORTANT rule keeps a notification that would otherwise be hidden`() {
        val decision = NotificationClassifier.decidePostedNotification(
            features = feature(channelImportance = NotificationManager.IMPORTANCE_LOW),
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = null,
            rulePriority = Priority.IMPORTANT,
        )

        assertEquals(Priority.IMPORTANT, decision.priority)
        assertFalse(decision.shouldHide)
    }

    @Test
    fun `a noisy app's high dismissal history can push it into being hidden`() {
        val features = feature(channelImportance = null, appCategory = android.content.pm.ApplicationInfo.CATEGORY_SOCIAL)
        val affinity = AppAffinityEntity(
            packageName = "com.example.social",
            channelId = AppAffinityEntity.UNKNOWN_CHANNEL_ID,
            opens = 0.0,
            dismissals = 5.0,
            score = -0.9,
            updatedAt = 0,
        )

        val decision = NotificationClassifier.decidePostedNotification(
            features = features,
            weights = ClassifierWeightsEntity.DEFAULT,
            affinity = affinity,
            rulePriority = null,
        )

        assertTrue(decision.shouldHide)
    }

    @Test
    fun `own status notification swiped by the user should be restored`() {
        assertTrue(shouldRefreshOwnNotification(STATUS_NOTIFICATION_ID, NotificationListenerService.REASON_CANCEL))
        assertTrue(shouldRefreshOwnNotification(STATUS_NOTIFICATION_ID, NotificationListenerService.REASON_GROUP_SUMMARY_CANCELED))
    }

    @Test
    fun `other removal reasons or a different notification id do not trigger a restore`() {
        assertFalse(shouldRefreshOwnNotification(STATUS_NOTIFICATION_ID, NotificationListenerService.REASON_APP_CANCEL))
        assertFalse(shouldRefreshOwnNotification(STATUS_NOTIFICATION_ID, NotificationListenerService.REASON_CLICK))
        assertFalse(shouldRefreshOwnNotification(42, NotificationListenerService.REASON_CANCEL))
    }

    @Test
    fun `a read hidden ongoing status becomes unread again after a gap`() {
        val now = 1_000_000L
        val stale = hiddenOngoing(postedAt = now - ONGOING_SAME_ARRIVAL_WINDOW_MS - 1, isRead = true)
        assertTrue(shouldUnreadOngoingArrival(stale, storedIsRead = true, now))
    }

    @Test
    fun `a recent content update of a read hidden ongoing status stays read`() {
        val now = 1_000_000L
        val fresh = hiddenOngoing(postedAt = now - 30_000, isRead = true)
        assertFalse(shouldUnreadOngoingArrival(fresh, storedIsRead = true, now))
    }

    @Test
    fun `an unread hidden ongoing status is not rewritten`() {
        val now = 1_000_000L
        val unread = hiddenOngoing(postedAt = now - ONGOING_SAME_ARRIVAL_WINDOW_MS - 1, isRead = false)
        assertFalse(shouldUnreadOngoingArrival(unread, storedIsRead = false, now))
    }

    @Test
    fun `a new ongoing key merged into a read card is unread`() {
        assertTrue(shouldUnreadOngoingArrival(existing = null, storedIsRead = true, now = 1_000_000L))
        assertFalse(shouldUnreadOngoingArrival(existing = null, storedIsRead = false, now = 1_000_000L))
    }

    private fun hiddenOngoing(postedAt: Long, isRead: Boolean) = NotificationEntity(
        notificationKey = "ongoing",
        packageName = "com.android.systemui",
        title = "Интерфейс системы",
        text = null,
        postedAt = postedAt,
        isRead = isRead,
        classifiedPriority = Priority.LOW,
    )

    private fun feature(
        appCategory: Int? = null,
        channelImportance: Int? = null,
        hasSensitiveKeyword: Boolean = false,
    ) = NotificationFeatureEntity(
        notificationId = 1,
        appCategory = appCategory,
        channelId = null,
        channelImportance = channelImportance,
        hasSensitiveKeyword = hasSensitiveKeyword,
        hourOfDay = 12,
    )
}
