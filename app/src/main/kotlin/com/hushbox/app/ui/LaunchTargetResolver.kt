package com.hushbox.app.ui

import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.Priority
import com.hushbox.app.ui.nav.HushboxDestination
import javax.inject.Inject

/**
 * Куда переключиться при открытии MainActivity из шторки (см. [EXTRA_FROM_SHADE]) — вынесено из
 * MainActivity, чтобы логика не зависела от Activity напрямую (см. [MainActivity.resolveLaunchTarget]
 * и ветку EXTRA_FROM_SHADE в `onCreate`, единственные вызывающие стороны).
 *
 * [resolveInitial] — синхронная догадка по последнему открытому экрану/вкладке ([LastScreenStore]).
 * [resolveUnreadOverride] — асинхронная проверка непрочитанных «Скрытых» (требует похода в БД),
 * которая при находке переопределяет initial на вкладку «Скрытые»; `null`, если переопределять
 * нечего — вызывающая сторона в этом случае оставляет уже показанный initial-таргет как есть.
 */
class LaunchTargetResolver @Inject constructor(
    private val lastScreenStore: LastScreenStore,
    private val statusNotifier: HushboxStatusNotifier,
) {
    fun resolveInitial(nextId: () -> Int): LaunchTarget = LaunchTarget(
        destination = HushboxDestination.fromRouteId(lastScreenStore.getLastRoute()) ?: HushboxDestination.Main,
        priority = lastScreenStore.getLastTabPriority(),
        id = nextId(),
    )

    suspend fun resolveUnreadOverride(nextId: () -> Int): LaunchTarget? =
        if (statusNotifier.hasUnreadHidden()) {
            LaunchTarget(destination = HushboxDestination.Main, priority = Priority.LOW, id = nextId())
        } else {
            null
        }
}
