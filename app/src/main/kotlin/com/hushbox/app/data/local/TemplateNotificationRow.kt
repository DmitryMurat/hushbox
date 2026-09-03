package com.hushbox.app.data.local

import com.hushbox.app.notification.Priority

/** Карточка с данным [templateId] в окне истории — для сидирования [ContentAffinityEntity]. */
data class TemplateNotificationRow(
    val notificationId: Long,
    val postedAt: Long,
    val classifiedPriority: Priority?,
    val correctedPriority: Priority?,
)
