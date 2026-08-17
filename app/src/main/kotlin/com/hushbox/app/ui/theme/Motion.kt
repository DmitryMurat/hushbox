package com.hushbox.app.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * Единый источник анимационных длительностей и кривых для всего приложения — вместо
 * разрозненных inline-значений в отдельных экранах. Цель — одинаковая "мягкость" везде: смена
 * верхнеуровневых экранов, диалоги, точки/кнопки PIN-клавиатуры и т.д. должны ощущаться как
 * одна и та же анимационная система, а не набор случайно подобранных чисел.
 */
object Motion {
    /** Короткие, малозаметные эффекты — например, изменение цвета одного элемента. */
    const val DURATION_SHORT_MS = 150

    /** Переходы между экранами/состояниями списка — основная единица "плавности" в приложении. */
    const val DURATION_MEDIUM_MS = 220

    /** Более заметные эффекты вроде shake при ошибке ввода. */
    const val DURATION_LONG_MS = 350

    /** Стандартный fade/crossfade между экранами или состояниями. */
    fun <T> softFade(durationMillis: Int = DURATION_MEDIUM_MS): FiniteAnimationSpec<T> =
        tween(durationMillis = durationMillis)

    /** Мягкая пружина для scale/position-эффектов (нажатия, пульсация точек и т.п.). */
    fun <T> softSpring(
        dampingRatio: Float = Spring.DampingRatioMediumBouncy,
        stiffness: Float = Spring.StiffnessMedium,
    ): FiniteAnimationSpec<T> = spring(dampingRatio = dampingRatio, stiffness = stiffness)

    /** Некритично-затухающая пружина (без отскока) для слайда целых экранов — [softSpring]
     * с его отскоком тут смотрится как дёрганье вправо-влево на подлёте к финальной позиции. */
    fun <T> screenSlideSpring(): FiniteAnimationSpec<T> =
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
}
