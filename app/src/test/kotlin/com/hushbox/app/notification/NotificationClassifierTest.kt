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
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0),
        )
    }

    @Test
    fun `call or alarm category always wins regardless of category, channel or weights`() {
        val features = feature(
            appCategory = ApplicationInfo.CATEGORY_GAME,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            isCallOrAlarmCategory = true,
        )
        assertEquals(
            Priority.CRITICAL,
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0),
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
            classify(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_SOCIAL, dismissals = 0.0),
        )
    }

    @Test
    fun `noisy category demotes the app once it has been dismissed a few times`() {
        assertEquals(
            Priority.LOW,
            classify(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_SOCIAL, dismissals = 2.0),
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
    fun `rule priority overrides weights-based classification`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_HIGH)

        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0, rulePriority = null),
        )
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0, rulePriority = Priority.LOW),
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
                opens = 0.0,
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
                opens = 0.0,
                isCriticalPackage = false,
            ),
        )
    }

    @Test
    fun `emergency package wins over corrected priority, rule priority, and everything else`() {
        val features = feature(
            appCategory = ApplicationInfo.CATEGORY_GAME,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
        )

        assertEquals(
            Priority.CRITICAL,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0.0,
                correctedPriority = Priority.LOW,
                rulePriority = Priority.LOW,
                isEmergencyPackage = true,
            ),
        )
    }

    @Test
    fun `emergency override does not apply when the flag is false`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_MIN)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0.0,
                isEmergencyPackage = false,
            ),
        )
    }

    @Test
    fun `rule priority wins even over the critical package override`() {
        // Как и с sensitive keyword — если пользователь явно завёл правило "Общее",
        // жёсткий пакетный оверрайд не должен продолжать переклассифицировать в CRITICAL.
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_MIN)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0.0,
                rulePriority = Priority.LOW,
                isCriticalPackage = true,
            ),
        )
    }

    @Test
    fun `rule priority wins even over the sensitive keyword override`() {
        // Осознанное решение: если пользователь явно завёл правило "Общее", даже
        // похожие на OTP уведомления этого приложения не должны продолжать всплывать как CRITICAL.
        val features = feature(hasSensitiveKeyword = true)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0, rulePriority = Priority.LOW),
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
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0),
        )
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(features, personalizedWeights, opens = 0.0),
        )
    }

    @Test
    fun `an IMPORTANT rule classifies as IMPORTANT regardless of weights`() {
        val features = feature(
            appCategory = ApplicationInfo.CATEGORY_GAME,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
        )

        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0.0,
                rulePriority = Priority.IMPORTANT,
            ),
        )
    }

    // Раньше здесь проверялось, что более специфичное (канал) правило побеждает менее специфичное
    // (весь пакет) — эта специфичность теперь разрешается ДО вызова классификатора (см. вызывающий
    // код: NotificationFeedViewModel/HushboxNotificationListenerService строят единый rulePriority
    // из отдельных таблиц правил), поэтому classify() больше не видит два разных источника и не
    // обязан выбирать между ними — он получает уже готовое значение.

    @Test
    fun `corrected priority still wins over a rule`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_MIN)

        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(
                features,
                defaultWeights,
                opens = 0.0,
                correctedPriority = Priority.LOW,
                rulePriority = Priority.IMPORTANT,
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
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0, dismissals = 0.0),
        )
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0, dismissals = 20.0),
        )
    }

    @Test
    fun `high confidence real affinity overrides a positive category prior the global model would still trust`() {
        // PRODUCTIVITY имеет положительный categoryPrior — по чистой глобальной модели такое
        // приложение тянет к IMPORTANT почти независимо от channel importance. Но если у этой
        // конкретной пары приложение+канал уже 30 dismissals против 2 opens (confidence далеко за
        // порог), Bayesian-постериор по реальному поведению должен перевесить декларацию/категорию.
        val features = feature(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_PRODUCTIVITY)

        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0, dismissals = 0.0),
        )
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(features, defaultWeights, opens = 2.0, dismissals = 30.0),
        )
    }

    @Test
    fun `score blends posterior and global model, matching pure global model at zero confidence`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_DEFAULT)
        val vector = NotificationFeatureVector.from(features, opens = 0.0, dismissals = 0.0)
        val expectedGlobalScore = OnlineLogisticRegression.predict(vector, defaultWeights)

        assertEquals(
            expectedGlobalScore,
            NotificationClassifier.score(features, defaultWeights, opens = 0.0, dismissals = 0.0),
            1e-9,
        )
    }

    @Test
    fun `score converges toward the raw affinity ratio as confidence grows`() {
        val features = feature(channelImportance = NotificationManager.IMPORTANCE_HIGH)
        // 100 opens против 0 dismissals — confidence практически 1, посчитанный скор должен быть
        // очень близко к постериору (~0.99), а не к тому, что дала бы одна глобальная модель.
        val score = NotificationClassifier.score(features, defaultWeights, opens = 100.0, dismissals = 0.0)
        val posterior = AffinitySmoothing.smoothedScore(opens = 100.0, dismissals = 0.0)

        assertEquals(posterior, score, 0.02)
    }

    @Test
    fun `informational order-status notification without a number does not become CRITICAL`() {
        // Регресс на реальный кейс: уведомление OZON "Заказ принят" без номера заказа/трек-номера
        // в тексте не должно триггерить hasSensitiveKeyword и всплывать как CRITICAL — см.
        // SensitiveKeywordMatcherTest про то, почему сама фраза "номер заказа" без числа рядом
        // больше не матчится.
        val features = NotificationFeatureExtractor.extract(
            notificationId = 1,
            appCategory = ApplicationInfo.CATEGORY_SOCIAL,
            channelId = "orders",
            channelImportance = NotificationManager.IMPORTANCE_DEFAULT,
            title = "Заказ принят",
            text = "Мы получили ваш заказ и уже собираем его",
            postedAt = System.currentTimeMillis(),
        )

        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0),
        )
    }

    @Test
    fun `order-status notification with a tracking number still becomes CRITICAL`() {
        val features = NotificationFeatureExtractor.extract(
            notificationId = 1,
            appCategory = ApplicationInfo.CATEGORY_SOCIAL,
            channelId = "orders",
            channelImportance = NotificationManager.IMPORTANCE_DEFAULT,
            title = "Заказ передан в доставку",
            text = "Ваш трек-номер: RA123456789RU",
            postedAt = System.currentTimeMillis(),
        )

        assertEquals(
            Priority.CRITICAL,
            NotificationClassifier.classify(features, defaultWeights, opens = 0.0),
        )
    }

    private fun classify(
        appCategory: Int? = null,
        channelImportance: Int? = null,
        dismissals: Double = 0.0,
    ): Priority = NotificationClassifier.classify(
        feature(appCategory = appCategory, channelImportance = channelImportance),
        defaultWeights,
        opens = 0.0,
        dismissals = dismissals,
    )

    private fun feature(
        appCategory: Int? = null,
        channelImportance: Int? = null,
        hasSensitiveKeyword: Boolean = false,
        isCallOrAlarmCategory: Boolean = false,
    ) = NotificationFeatureEntity(
        notificationId = 1,
        appCategory = appCategory,
        channelId = null,
        channelImportance = channelImportance,
        hasSensitiveKeyword = hasSensitiveKeyword,
        hourOfDay = 12,
        isCallOrAlarmCategory = isCallOrAlarmCategory,
    )
}
