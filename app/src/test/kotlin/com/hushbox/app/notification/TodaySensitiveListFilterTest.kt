package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.local.RuleKind
import org.junit.Assert.assertEquals
import org.junit.Test

class TodaySensitiveListFilterTest {

    @Test
    fun `redacted notification from a blacklisted package is dropped even when the rule has a text pattern`() {
        val rows = listOf(
            row(packageName = "com.example.sms", key = "hidden", systemRedacted = true),
            row(packageName = "com.example.other", key = "kept", systemRedacted = true),
        )
        val blacklist = listOf(
            rule(RuleKind.BLACKLIST, "com.example.sms", textPattern = "код"),
        )

        val visible = excludeSensitiveListedFromToday(rows, emptyList(), blacklist)

        assertEquals(listOf("kept"), visible.map { it.notification.notificationKey })
    }

    @Test
    fun `redacted notification from a whitelisted package is dropped`() {
        val rows = listOf(row(packageName = "com.example.chat", key = "hidden", systemRedacted = true))
        val whitelist = listOf(rule(RuleKind.WHITELIST, "com.example.chat"))

        val visible = excludeSensitiveListedFromToday(rows, whitelist, emptyList())

        assertEquals(emptyList<String>(), visible.map { it.notification.notificationKey })
    }

    @Test
    fun `placeholder text without the feature flag is dropped when the package is listed`() {
        val rows = listOf(
            row(
                packageName = "com.example.sms",
                key = "placeholder",
                title = "Messages",
                text = "Sensitive notification content hidden",
                systemRedacted = false,
            ),
        )

        val visible = excludeSensitiveListedFromToday(
            rows,
            emptyList(),
            listOf(rule(RuleKind.BLACKLIST, "com.example.sms")),
        )

        assertEquals(emptyList<String>(), visible.map { it.notification.notificationKey })
    }

    @Test
    fun `redacted notification stays when the package is not listed`() {
        val rows = listOf(row(packageName = "com.example.sms", key = "kept", systemRedacted = true))

        val visible = excludeSensitiveListedFromToday(rows, emptyList(), emptyList())

        assertEquals(listOf("kept"), visible.map { it.notification.notificationKey })
    }

    @Test
    fun `disabled rule does not hide a redacted notification`() {
        val rows = listOf(row(packageName = "com.example.sms", key = "kept", systemRedacted = true))
        val blacklist = listOf(rule(RuleKind.BLACKLIST, "com.example.sms", enabled = false))

        val visible = excludeSensitiveListedFromToday(rows, emptyList(), blacklist)

        assertEquals(listOf("kept"), visible.map { it.notification.notificationKey })
    }

    @Test
    fun `ordinary notification from a listed package stays when it is not itself marked listed`() {
        val rows = listOf(row(packageName = "com.example.sms", key = "kept", systemRedacted = false))

        val visible = excludeSensitiveListedFromToday(
            rows,
            emptyList(),
            listOf(rule(RuleKind.BLACKLIST, "com.example.sms", textPattern = "код")),
        )

        assertEquals(listOf("kept"), visible.map { it.notification.notificationKey })
    }

    private fun row(
        packageName: String,
        key: String,
        systemRedacted: Boolean,
        title: String? = "Title",
        text: String? = "Text",
    ) = NotificationWithFeatures(
        notification = NotificationEntity(
            notificationKey = key,
            packageName = packageName,
            title = title,
            text = text,
            postedAt = 1_000,
        ),
        features = NotificationFeatureEntity(
            notificationId = 1L,
            appCategory = null,
            channelId = "sms",
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 12,
            systemRedactedSensitive = systemRedacted,
        ),
    )

    private fun rule(
        kind: RuleKind,
        packageName: String,
        textPattern: String? = null,
        enabled: Boolean = true,
    ) = AppRuleEntity(
        kind = kind,
        packageName = packageName,
        channelId = AppRuleEntity.ALL_CHANNELS_ID,
        enabled = enabled,
        createdAt = 1_000,
        textPattern = textPattern,
    )
}
