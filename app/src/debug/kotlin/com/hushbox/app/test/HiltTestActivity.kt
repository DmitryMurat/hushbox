package com.hushbox.app.test

import androidx.activity.ComponentActivity
import dagger.hilt.android.AndroidEntryPoint

/**
 * Хост-активность для Compose UI-тестов экранов, использующих `hiltViewModel()`
 * (RulesScreen, NotificationHistoryScreen, NotificationListScreen). Живёт в debug-сорс-сете,
 * потому что testDebugUnitTest мёржит main+debug манифесты, а сама unit-test-сборка
 * своего манифеста не имеет.
 */
@AndroidEntryPoint
class HiltTestActivity : ComponentActivity()
