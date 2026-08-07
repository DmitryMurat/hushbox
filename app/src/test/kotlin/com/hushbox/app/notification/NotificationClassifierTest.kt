package com.hushbox.app.notification

import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationClassifierTest {

    private val defaultWeights = ClassifierWeightsEntity.DEFAULT

    @Test
    fun `sensitive keyword always wins regardless of category, channel or weights`() {
        val features = feature(
            appCategory = ApplicationInfo.CATEGORY_GAME,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            hasSensitiveKeyword = true,
        )
        assertEquals(
            Priority.CRITICAL,
            NotificationClassifier.classify(features, defaultWeights, opens = 0),
        )
    }

    @Test
    fun `default weights map high and default channel importance to IMPORTANT`() {
        assertEquals(
            Priority.IMPORTANT,
            classify(channelImportance = NotificationManager.IMPORTANCE_HIGH),
        )
        assertEquals(
            Priority.IMPORTANT,
            classify(channelImportance = NotificationManager.IMPORTANCE_MAX),
        )
        assertEquals(
            Priority.IMPORTANT,
            classify(channelImportance = NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    @Test
    fun `default weights map low, min and none channel importance to LOW`() {
        assertEquals(Priority.LOW, classify(channelImportance = NotificationManager.IMPORTANCE_LOW))
        assertEquals(Priority.LOW, classify(channelImportance = NotificationManager.IMPORTANCE_MIN))
        assertEquals(Priority.LOW, classify(channelImportance = NotificationManager.IMPORTANCE_NONE))
    }

    @Test
    fun `default weights fall back to app category when channel importance is unknown`() {
        assertEquals(
            Priority.IMPORTANT,
            classify(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_PRODUCTIVITY),
        )
    }

    @Test
    fun `noisy category does not demote a fresh app on its first notification`() {
        // Приложение без накопленной статистики (0 смахиваний) не должно сразу падать в LOW
        // только из-за декларированной категории — иначе оно "прячется" с первого показа.
        assertEquals(
            Priority.IMPORTANT,
            classify(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_SOCIAL, dismissals = 0),
        )
    }

    @Test
    fun `noisy category demotes the app once it has been dismissed a few times`() {
        assertEquals(
            Priority.LOW,
            classify(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_SOCIAL, dismissals = 2),
        )
    }

    @Test
    fun `default weights default undefined category and unknown channel to IMPORTANT, not LOW`() {
        assertEquals(
            Priority.IMPORTANT,
            classify(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_UNDEFINED),
        )
        assertEquals(Priority.IMPORTANT, classify(channelImportance = null, appCategory = null))
    }

    @Test
    fun `pinned priority overrides weights-based classification`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_LOW)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(features, defaultWeights, opens = 0, pinnedPriority = null),
        )
        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(features, defaultWeights, opens = 0, pinnedPriority = Priority.IMPORTANT),
        )
        assertEquals(
            Priority.CRITICAL,
            NotificationClassifier.classify(features, defaultWeights, opens = 0, pinnedPriority = Priority.CRITICAL),
        )
    }

    @Test
    fun `critical packages always classify as CRITICAL regardless of weights`() {
        val features = feature(
            appCategory = ApplicationInfo.CATEGORY_GAME,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
        )

        assertEquals(
            Priority.CRITICAL,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0,
                isCriticalPackage = true,
            ),
        )
    }

    @Test
    fun `critical package override does not apply when the flag is false`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_MIN)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0,
                isCriticalPackage = false,
            ),
        )
    }

    @Test
    fun `pinned priority wins even over the critical package override`() {
        // Как и с sensitive keyword — если пользователь явно закрепил приложение как "Общее",
        // жёсткий пакетный оверрайд не должен продолжать переклассифицировать в CRITICAL.
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_MIN)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0,
                pinnedPriority = Priority.LOW,
                isCriticalPackage = true,
            ),
        )
    }

    @Test
    fun `pinned priority wins even over the sensitive keyword override`() {
        // Осознанное решение: если пользователь явно закрепил приложение как "Общее", даже
        // похожие на OTP уведомления этого приложения не должны продолжать всплывать как CRITICAL.
        val features = feature(hasSensitiveKeyword = true)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(features, defaultWeights, opens = 0, pinnedPriority = Priority.LOW),
        )
    }

    @Test
    fun `learned weights change the verdict without touching the keyword override`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_DEFAULT)
        // Достаточно сместить wChannelImportance ниже нуля, чтобы raньше IMPORTANT стало LOW —
        // именно так персонализация в Фазе 3 отклоняется от дефолтов Фазы 2.
        val personalizedWeights = defaultWeights.copy(wChannelImportance = -5.0)

        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(features, defaultWeights, opens = 0),
        )
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(features, personalizedWeights, opens = 0),
        )
    }

    @Test
    fun `matching rule always classifies as IMPORTANT regardless of weights`() {
        val features = feature(
            appCategory = ApplicationInfo.CATEGORY_GAME,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
        )

        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0,
                matchesRule = true,
            ),
        )
    }

    @Test
    fun `matching rule wins even over a pinned priority set to LOW`() {
        // Правило более специфично (конкретный канал), чем закреплённый приоритет всего пакета —
        // см. комментарий к NotificationClassifier про порядок matchesRule/pinnedPriority.
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_MIN)

        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0,
                pinnedPriority = Priority.LOW,
                matchesRule = true,
            ),
        )
    }

    @Test
    fun `corrected priority still wins over a matching rule`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_MIN)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0,
                correctedPriority = Priority.LOW,
                matchesRule = true,
            ),
        )
    }

    @Test
    fun `a declared-important channel the user consistently dismisses eventually classifies as LOW`() {
        // Приложение может выставить каналу IMPORTANCE_HIGH, чтобы обойти фильтрацию — но если
        // пользователь стабильно смахивает эти уведомления, накопленное поведение должно в итоге
        // перевесить декларацию (см. AffinitySmoothing confidence-блендинг в NotificationFeatureVector).
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_HIGH)

        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(features, defaultWeights, opens = 0, dismissals = 0),
        )
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(features, defaultWeights, opens = 0, dismissals = 20),
        )
    }

    @Test
    fun `matching rule override does not apply when the flag is false`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_MIN)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0,
                matchesRule = false,
            ),
        )
    }

    private fun classify(
        appCategory: Int? = null,
        channelImportance: Int? = null,
        dismissals: Int = 0,
    ): Priority = NotificationClassifier.classify(
        feature(appCategory = appCategory, channelImportance = channelImportance),
        defaultWeights,
        opens = 0,
        dismissals = dismissals,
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
