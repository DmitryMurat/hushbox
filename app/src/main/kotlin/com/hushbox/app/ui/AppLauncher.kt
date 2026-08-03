package com.hushbox.app.ui

import android.content.Context

/**
 * Тап по карточке → открыть исходное приложение. Без проксирования actions/PendingIntent
 * (решение из docs/PLAN.md, раздел «Прочие точечные оптимизации») — просто и надёжно.
 * Молча ничего не делает, если у приложения нет launch-интента (например, оно уже удалено).
 */
fun launchApp(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return
    context.startActivity(intent)
}
