package com.hushbox.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.hushbox.app.BuildConfig
import com.hushbox.app.R
import com.hushbox.app.backup.crypto.BackupCrypto
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.ExactAlarmRescheduler
import com.hushbox.app.di.ProfileInstallerStartup
import com.hushbox.app.notification.NotificationAccessChecker
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.THEME_DARK
import com.hushbox.app.notification.THEME_LIGHT
import com.hushbox.app.notification.wrapContextWithAppLocale
import com.hushbox.app.permission.ExactAlarmPermission
import com.hushbox.app.security.AppLockViewModel
import com.hushbox.app.ui.nav.HushboxDestination
import com.hushbox.app.ui.theme.HushboxTheme
import com.hushbox.app.ui.theme.Motion
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Extra на Intent клика по статус-уведомлению — приложение открыто из шторки, целевую вкладку/экран
 * решает [MainActivity.resolveLaunchTarget] (см. HushboxStatusNotifier). */
const val EXTRA_FROM_SHADE = "com.hushbox.app.EXTRA_FROM_SHADE"

/** Куда переключиться при открытии из шторки: экран (в частности MAIN) и, для MAIN — вкладка.
 * [id] уникален для каждого построенного экземпляра (см. [MainActivity.nextLaunchTargetId]) —
 * без него два подряд идущих открытия из шторки с одинаковым priority (например, пользователь
 * уже был на вкладке «Скрытые», свернул приложение и открыл его снова по новому уведомлению)
 * были бы структурно равны (data class), и Compose не заметил бы "изменения" launchTarget —
 * см. MainScreen/NotificationsScreen, где id прокидывается дальше как openToken. */
data class LaunchTarget(val destination: HushboxDestination, val priority: Priority?, val id: Int)

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    // FragmentActivity, а не обычный ComponentActivity — этого требует androidx.biometric.
    // BiometricPrompt (см. showBiometricPrompt): конструктор принимает только
    // FragmentActivity/Fragment, обычный ComponentActivity не поддерживается.
    private val lockViewModel: AppLockViewModel by viewModels()
    private val backupRestoreViewModel: BackupRestoreViewModel by viewModels()

    // Lazy, а не прямой @Inject: LaunchTargetResolver тянет за собой HushboxStatusNotifier, а тот —
    // конструирование AppDatabase (Keystore-шифрование, возможная миграция БД) — на обычном
    // холодном старте (без EXTRA_FROM_SHADE) он вообще не нужен, и его синхронная сборка здесь
    // гонялась бы с фоновой сборкой того же синглтона в HushboxApp.onCreate() (см.
    // AppEntryPoint.startBackgroundWork), блокируя главный поток, если Hilt успевал первым.
    // ExactAlarmRescheduler → SnoozeAlarmScheduler → NotificationRepository → AppDatabase: прямой
    // @Inject убивал бы процесс в super.onCreate() (Hilt inject), ещё до ветки DatabaseUnavailableScreen.
    @Inject lateinit var launchTargetResolver: Lazy<LaunchTargetResolver>
    @Inject lateinit var processingStateStore: ProcessingStateStore
    @Inject lateinit var exactAlarmRescheduler: Lazy<ExactAlarmRescheduler>

    private var isAccessGranted by mutableStateOf(false)
    private var isPostNotificationsGranted by mutableStateOf(false)
    private var isOnboardingCompleted by mutableStateOf(false)
    private var launchTarget by mutableStateOf<LaunchTarget?>(null)
    // Счётчик для LaunchTarget.id — каждое построение LaunchTarget (и синхронное, и последующее
    // асинхронное переопределение внутри одного и того же события) получает свой уникальный id.
    private var launchTargetSeq = 0
    private fun nextLaunchTargetId() = ++launchTargetSeq
    // Пока true — вместо контента показываем пустую подложку (см. setContent в onCreate). Не нужно
    // затягивать сам вызов setContent: NavHost/LaunchedEffect внутри MainScreen полагаются на то,
    // что Compose-дерево первично строится синхронно из onCreate — если отложить setContent до
    // конца асинхронной проверки ниже, тот же LaunchedEffect(launchTarget) успевает вызвать
    // navController.navigate() раньше, чем NavHost вызовет setGraph(), и падает с
    // IllegalStateException: "You must call setGraph() before calling getGraph()".
    private var isResolvingLaunchTarget by mutableStateOf(false)

    private val requestPostNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            isPostNotificationsGranted = granted
        }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithAppLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // installSplashScreen() до super.onCreate() — держит фирменный сплэш (Theme.Hushbox.Starting,
        // тот же значок/фон, что и у иконки приложения) на экране вместо системного дефолтного,
        // пока идёт резолв launchTarget при запуске из шторки (см. isResolvingLaunchTarget ниже) —
        // раньше после системного сплэша пользователь на кадр видел ещё и наш ручной пустой Surface.
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // ProfileInstallerInitializer убран из InitializationProvider, чтобы фоновый старт процесса
        // не трогал Choreographer (ANR в Realme FrameBoost). Ставим профиль только при открытии UI.
        ProfileInstallerStartup.schedule(applicationContext)
        // Приложение показывает содержимое приватных уведомлений — в релизной сборке запрещаем
        // скриншоты, screen recording и превью в карточке Recents на всё время жизни активности.
        // В debug-сборке флаг не ставим, чтобы не мешать разработке (снятие скриншотов, запись
        // экрана для отладки и т.п.).
        if (!BuildConfig.DEBUG) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }
        SqlCipherNative.ensureLoaded(applicationContext)
        if (!SqlCipherNative.isAvailable) {
            splashScreen.setKeepOnScreenCondition { false }
            setContent {
                HushboxTheme(darkTheme = isSystemInDarkTheme()) {
                    DatabaseUnavailableScreen(onOpenAppSettings = ::openAppSettings)
                }
            }
            return
        }
        splashScreen.setKeepOnScreenCondition { isResolvingLaunchTarget }
        isOnboardingCompleted = processingStateStore.onboardingCompleted.value
        isPostNotificationsGranted = isPostNotificationsGrantedOrNotRequired()
        // На холодном старте (в отличие от onNewIntent, где контент уже на экране и просто
        // подменяет вкладку) до резолва launchTarget показываем пустую подложку вместо реального
        // экрана — иначе пользователь на кадр-другой видит экран/вкладку по умолчанию, которые
        // тут же подменяются целевыми. Сам setContent вызывается сразу и синхронно (см. комментарий
        // у isResolvingLaunchTarget) — асинхронно резолвится только то, что показывается внутри.
        if (intent.getBooleanExtra(EXTRA_FROM_SHADE, false)) {
            isResolvingLaunchTarget = true
            launchTarget = launchTargetResolver.get().resolveInitial(::nextLaunchTargetId)
            lifecycleScope.launch {
                launchTargetResolver.get().resolveUnreadOverride(::nextLaunchTargetId)?.let { launchTarget = it }
                isResolvingLaunchTarget = false
            }
        } else {
            launchTarget = null
        }
        setContent {
            val appTheme by processingStateStore.appTheme.collectAsState()
            val darkTheme = when (appTheme) {
                THEME_LIGHT -> false
                THEME_DARK -> true
                else -> isSystemInDarkTheme()
            }
            HushboxTheme(darkTheme = darkTheme) {
                val lockEnabled by lockViewModel.lockEnabled.collectAsState()
                val isUnlocked by lockViewModel.isUnlocked.collectAsState()
                val biometricEnabled by lockViewModel.biometricEnabled.collectAsState()
                val biometricProbe by lockViewModel.biometricAvailable.collectAsState()
                val biometricAvailable = biometricProbe == true
                val backupRestoreCodeNeeded by backupRestoreViewModel.needsRestoreCode.collectAsState()

                val topLevelScreen = AppStartupCoordinator.resolveTopLevelScreen(
                    isResolvingLaunchTarget = isResolvingLaunchTarget,
                    isOnboardingCompleted = isOnboardingCompleted,
                    lockEnabled = lockEnabled,
                    isUnlocked = isUnlocked,
                    isBackupRestoreCodeNeeded = backupRestoreCodeNeeded != null,
                    isAccessGranted = isAccessGranted,
                )
                Crossfade(
                    targetState = topLevelScreen,
                    label = "main_activity_top_level",
                    animationSpec = Motion.softFade(),
                ) { screen ->
                    when (screen) {
                        TopLevelScreen.Loading ->
                            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {}
                        TopLevelScreen.Lock ->
                            AppLockScreen(
                                onUnlocked = {},
                                verifyPin = { pin -> lockViewModel.verifyPin(pin) },
                                biometricEnabled = biometricEnabled && biometricAvailable,
                                onBiometricRequested = {
                                    showBiometricPrompt(getString(R.string.security_unlock_title)) {
                                        lockViewModel.markUnlockedByBiometric()
                                    }
                                },
                                cooldownRemainingMillis = { lockViewModel.cooldownRemainingMillis() },
                            )
                        TopLevelScreen.RestoreBackup ->
                            VerifyPinScreen(
                                title = getString(R.string.settings_backup_code_verify_title),
                                subtitle = getString(R.string.backup_restore_subtitle),
                                verifyPin = { code -> backupRestoreViewModel.verifyCode(code) },
                                onVerified = {},
                                onCancel = { backupRestoreViewModel.skip() },
                                pinLength = BackupCrypto.BACKUP_CODE_LENGTH,
                                wrongCodeText = getString(R.string.settings_backup_code_wrong),
                                cancelText = getString(R.string.action_skip),
                            )
                        TopLevelScreen.Onboarding ->
                            OnboardingScreen(
                                isNotificationAccessGranted = isAccessGranted,
                                onRequestNotificationAccess = {
                                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                },
                                isPostNotificationsGranted = isPostNotificationsGranted,
                                onRequestPostNotifications = { requestPostNotificationsIfNeeded() },
                                onOpenBatteryOptimizationSettings = {
                                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                },
                                manufacturerAutostartTarget = ManufacturerAutostart.resolve(this@MainActivity),
                                onOpenManufacturerAutostart = { intent -> ManufacturerAutostart.launch(this@MainActivity, intent) },
                                onSetPin = { pin -> lockViewModel.setPin(pin) },
                                isPinAlreadySet = lockEnabled,
                                isBiometricAvailable = biometricProbe,
                                onEnableBiometric = {
                                    showBiometricPrompt(getString(R.string.security_enable_biometric_prompt_title)) {
                                        lockViewModel.setBiometricEnabled(true)
                                    }
                                },
                                onFinished = {
                                    // Онбординг мог быть запущен после debug-сброса (см.
                                    // DebugOnboardingReset), который заодно выключает обработку
                                    // уведомлений, как перед самым первым запуском — включаем её обратно,
                                    // раз пользователь только что осознанно прошёл весь флоу настройки.
                                    processingStateStore.setEnabled(true)
                                    processingStateStore.setOnboardingCompleted(true)
                                    isOnboardingCompleted = true
                                },
                            )
                        TopLevelScreen.Main ->
                            MainScreen(
                                launchTarget = launchTarget,
                                onLaunchTargetConsumed = { launchTarget = null },
                                onRequestBiometricConfirmation = { onSuccess ->
                                    showBiometricPrompt(getString(R.string.security_enable_biometric_prompt_title), onSuccess)
                                },
                            )
                        TopLevelScreen.Permission ->
                            PermissionScreen(
                                isAccessGranted = isAccessGranted,
                                onRequestAccess = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                            )
                    }
                }
            }
        }
    }

    // launchMode="singleTop" — тап по ongoing статус-уведомлению, пока MainActivity уже в стеке,
    // приходит сюда вместо нового onCreate; без этого при каждом тапе создавался новый инстанс.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // На экране восстановления DB-граф не резолвим (launchTargetResolver → AppDatabase).
        if (!SqlCipherNative.isAvailable) return
        resolveLaunchTarget(intent)
    }

    // Повторный тап по ongoing статус-уведомлению, пока MainActivity уже на экране (onNewIntent) —
    // если среди сегодняшних есть непрочитанные «Скрытые» (LOW), сразу открываем эту вкладку;
    // иначе возвращаемся туда, где пользователь был в прошлый раз (LastScreenStore). Обычный
    // запуск (значок на рабочем столе, переключатель приложений) EXTRA_FROM_SHADE не несёт —
    // launchTarget остаётся null, поведение по умолчанию не меняется.
    // Контент здесь уже отрисован (в отличие от холодного старта в onCreate) — короткая подмена
    // экрана/вкладки сразу после асинхронной проверки ниже допустима, откладывать нечего.
    private fun resolveLaunchTarget(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_FROM_SHADE, false)) {
            launchTarget = null
            return
        }
        launchTarget = launchTargetResolver.get().resolveInitial(::nextLaunchTargetId)
        // Проверка непрочитанных «Скрытых» требует похода в БД — оставляем асинхронной и,
        // если они есть, переопределяем цель на вкладку «Скрытые» уже поверх того, что решили выше.
        lifecycleScope.launch {
            launchTargetResolver.get().resolveUnreadOverride(::nextLaunchTargetId)?.let { launchTarget = it }
        }
    }

    override fun onResume() {
        super.onResume()
        // После DatabaseUnavailableScreen не трогаем ViewModel/решедулер — иначе Hilt откроет AppDatabase.
        if (!SqlCipherNative.isAvailable) return
        lockViewModel.onAppForegrounded(System.currentTimeMillis())
        isAccessGranted = NotificationAccessChecker.isEnabled(this)
        isPostNotificationsGranted = isPostNotificationsGrantedOrNotRequired()
        // Вне онбординга (уже пройден раньше) сохраняем старое поведение — просим POST_NOTIFICATIONS
        // автоматически, как только выдан доступ к уведомлениям. Во время онбординга запрос идёт
        // только по явному тапу на соответствующем шаге (см. OnboardingScreen).
        if (isOnboardingCompleted && isAccessGranted) {
            requestPostNotificationsIfNeeded()
        }
        syncExactAlarmPermissionState()
    }

    /**
     * Синхронизирует флаг диалога exact-alarm с реальной привилегией: после возврата из настроек
     * переставляем будильники; при отзыве снова показываем диалог (даже если раньше dismiss'нули).
     */
    private fun syncExactAlarmPermissionState() {
        if (ExactAlarmPermission.isGranted(this)) {
            val needed = processingStateStore.exactAlarmPermissionNeeded.value
            val firstSeenGrant = !processingStateStore.exactAlarmHadPermission.value
            if (needed || firstSeenGrant) {
                processingStateStore.noteExactAlarmGranted()
                if (needed) exactAlarmRescheduler.get().rescheduleAll()
            }
        } else if (processingStateStore.exactAlarmHadPermission.value) {
            processingStateStore.noteExactAlarmRevoked()
        }
    }

    private fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (!isPostNotificationsGranted) {
            requestPostNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun isPostNotificationsGrantedOrNotRequired(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            },
        )
    }

    // Ошибки/отмена системного диалога (onAuthenticationError/onAuthenticationFailed) намеренно
    // не обрабатываются отдельно — при разблокировке пользователь просто остаётся на
    // AppLockScreen и может ввести PIN, а при включении биометрии в Настройках/онбординге
    // тумблер/флаг просто не переключается, пока сканирование не пройдёт успешно.
    private fun showBiometricPrompt(title: String, onSuccess: () -> Unit) {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
            },
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setNegativeButtonText(getString(R.string.action_cancel))
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(promptInfo)
    }

    // Отслеживаем уход/возврат для сравнения с настроенным таймаутом повторной блокировки
    // (см. AppLockViewModel.onAppBackgrounded/onAppForegrounded) — onStop/onResume, а не
    // onPause/onCreate, чтобы короткие системные диалоги поверх активности не считались уходом.
    override fun onStop() {
        super.onStop()
        if (!SqlCipherNative.isAvailable) return
        lockViewModel.onAppBackgrounded(System.currentTimeMillis())
    }
}
