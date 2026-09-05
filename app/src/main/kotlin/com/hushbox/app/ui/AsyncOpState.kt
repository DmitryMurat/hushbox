package com.hushbox.app.ui

/**
 * Состояние асинхронной операции с индикацией прогресса — общий паттерн для отправки обратной
 * связи ([FeedbackViewModel.sendState]), экспорта истории ([DebugNotificationsViewModel.historyExportState])
 * и ручного экспорта/импорта бэкапа ([BackupViewModel.exportState]/[BackupViewModel.importState]).
 */
enum class AsyncOpState { IDLE, IN_PROGRESS, SUCCESS, ERROR }
