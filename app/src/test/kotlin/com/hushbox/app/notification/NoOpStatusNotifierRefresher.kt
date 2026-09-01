package com.hushbox.app.notification

/** Тестовый двойник [StatusNotifierRefresher] — реальный [HushboxStatusNotifier] тянет за собой
 *  полный граф зависимостей и фоновые подписки. */
object NoOpStatusNotifierRefresher : StatusNotifierRefresher {
    override suspend fun refresh() = Unit
}
