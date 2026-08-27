# Hushbox — предложения по оптимизациям (третий разбор)

Дата: 2026-08-27. Фокусы те же: **стабильность**, **безопасность**, **скорость**, **переиспользование**.

Два предыдущих раунда закрыты:

- Первый ([OPTIMIZATION_PROPOSALS_1.md](OPTIMIZATION_PROPOSALS_1.md)): FLAG_SECURE, cooldown PIN, атомарный/валидируемый бэкап, debug-проекция, индекс `isFavorite`, батч в сводке, декомпозиция экранов, `AppStartupCoordinator`.
- Второй ([OPTIMIZATION_PROPOSALS_2.md](OPTIMIZATION_PROPOSALS_2.md)): транзакции persist/SGD, PIN и вложения вне Auto Backup, один матч в гейте, общая сводка Enricher, last-reason вне контекста, JOIN features, бэкап через кэш, общий paged VM, идемпотентный restore, boot без Activity, `VISIBILITY_SECRET`, permission на receiver, Firestore allowlist, SQL-статистика, будильник старта тихого режима, typed `combine`, undo History/Favorites, ретеншн affinity.

Ниже — только то, что **ещё видно в текущем коде** после этих двух волн. Не повторяем закрытое и сознательно отложенное (Keystore `setUserAuthenticationRequired`, Gradle-модули, FTS, LRU без профайлера, Macrobenchmark холодного старта вслепую, App Check «пока нет спама»).

## Что уже хорошо — не трогать без новой причины

- `decide()` / `persist()` с транзакцией и `cancelNotification()` после upsert строки.
- Один `findMatchingRule` в гейте; `enrichmentContext` без last-reason; JOIN features в `observeToday` / `observeRecent` / paging.
- Один проход `toListItem` на тик сводки, общий `WidgetSummary` для шторки и обоих виджетов.
- `QuietModeScheduleEndScheduler` ставит будильник и на начало, и на конец окна.
- SQL-агрегаты статистики; ретеншн affinity в том же runner, что чистит уведомления.
- Baseline Profile, R8, SQLCipher + Keystore-обёртка, exclude PIN/вложений из Auto Backup.

---

## Приоритет 1 — высокая ценность, опирается на уже существующий код

| Готово | Фокус | Пункт | Ценность | Что не так | Что переиспользовать |
|---|---|---|---|---|---|
| [x] | Скорость + безопасность | 1. Вложения — после гейта и не из redact'а | Декод JPEG и запись на диск не делаются для системных/пропускаемых уведомлений. OTP/скрин чата из redact'нутого уведомления не оседает в `files/attachments/`. | `HushboxNotificationListenerService.onNotificationPosted` вызывает `NotificationAttachmentExtractor.extract` **до** `gate.resolve()` — даже для системных пакетов и веток, которые `decide()` потом классифицирует без features. Если `NotificationRedaction.isHidden` и publicVersion не вернул текст, картинка из `EXTRA_PICTURE` / MessagingStyle URI всё равно пишется на диск: текст стёрт, превью — нет. | Тот же `extract` на IO. Порядок: redact → gate → extract только если уведомление реально будет сохранено и текст не скрыт. Для `gateResult.isSystemNotification` вложения не нужны. |
| [x] | Безопасность + стабильность | 2. Ограничить декод картинки из URI/Icon | Враждебный или багованный `content://` URI не раздувает кучу до OOM на горячем пути listener'а. | `loadFromUri` делает `BitmapFactory.decodeStream` без лимита размера. `loadFromIcon` рисует drawable в bitmap по `intrinsicWidth/Height` без потолка. `downscale` до 1024px срабатывает **после** полного декада. Мессенджеры обычно кладут превью, но URI — чужой ContentProvider. | Уже есть `MAX_DIMENSION_PX` / `downscale`. Считать bounds (`inJustDecodeBounds` + `inSampleSize`) или читать в буфер с потолком 2–4 МБ **до** полного bitmap. |
| [x] | Стабильность | 3. Ограничить параллелизм ingestion | Всплеск (групповой чат, синхронизация почты) не запускает десятки одновременных IO-пайплайнов на SQLCipher и PackageManager. Сбой одного уведомления по-прежнему не роняет процесс. | Каждый `onNotificationPosted` делает `applicationScope.launch { }` без backpressure. Мьютекс в `persist()` сериализует только записи **одного пакета**; декод bitmap, гейт и `decide()` идут параллельно. `SupervisorJob` + exception handler защищают от краша, не от пика CPU/IO/RAM. | Тот же `applicationScope` и `CoroutineExceptionHandler` из `CoroutineModule`. `Semaphore(N)` или single-worker `Channel` на пайплайн posted; `onNotificationRemoved` можно оставить как есть — он дешевле. |
| [x] | Стабильность | 4. PBKDF2 PIN и backup-кода с главного потока | Разблокировка и задание кода не фризит UI на 210k итераций PBKDF2-HMAC-SHA256. На слабом устройстве это сотни миллисекунд jank, не «мгновенный тап». | `AppLockViewModel.verifyPin` / `setPin` синхронно зовут `AppLockStore.hashPin` с главного потока (`AppLockScreen` / `MainActivity`). `BackupViewModel.setBackupCode` → `BackupCodeStore.setCode` → `BackupCrypto.deriveKey` — то же самое. UI (`verifyPin: (String) -> Boolean`) ждёт возврата. | Уже есть `viewModelScope` у Backup VM и паттерн suspend в сторах. Сделать `verifyPin`/`setPin`/`setCode` suspend на `Dispatchers.Default`; экран — `LaunchedEffect` / кнопка с disabled на время хеша. Тесты `AppLockStoreTest` / `AppLockViewModelTest` уже покрывают семантику — сменить только поток. |

---

## Приоритет 2 — заметно, измеримо, без новой инфраструктуры

| Готово | Фокус | Пункт | Ценность | Что не так | Что переиспользовать |
|---|---|---|---|---|---|
| [x] | Скорость | 5. Сводка шторки не классифицирует 9 дней на каждый тик | На каждое входящее уведомление (debounce 300 мс) не гоняется `toListItem` по всему окну виджета. Шторке нужны только сегодняшние LOW; виджету — дневные счётчики. | Раунд 2 п.4 убрал **тройную** классификацию, но один проход всё ещё грузит `observeRecent(WIDGET_SUMMARY_WINDOW_MS)` (~9 суток JOIN) и для **каждой** строки зовёт `hiddenLow` → `toListItem`. Шторка из этого берёт только `postedAt >= startOfDay`. Виджету нужны скрытые по дням — это уже умеет SQL (`observeHiddenLowCountsByDay` на экране статистики). | Сделано: `start()` подписан на `observeToday()` (шторка, точный `toListItem` по суткам) + `observeHiddenLowCountsByDay`/`observeEarliestPostedAt` (виджет, SQL COUNT/GROUP BY). `updateNotification` принимает карту дневных счётчиков; сегодняшний день в `WidgetSummary` берётся из точного списка, прошлые — из SQL-приближения. `cachedWidgetSummary` не тронут. |
| [x] | Скорость | 6. `getFeatures` только на OPENED/DISMISSED | Снятие уведомления приложением, timeout, `REASON_LISTENER_CANCEL` не ходят в таблицу features впустую. | `NotificationEventRecorder.recordEventForKey` всегда делает `classifierDataRepository.getFeatures` и `applyForEvent`. Сам `applyForEvent` сразу `return` на любом типе кроме OPENED/DISMISSED — лишний Round-trip на каждое автоскрытие и на каждое «приложение само убрало». | Сделано: единая функция `isClassifierTrainingEvent(eventType)` в `ClassifierFeedbackUseCase.kt`; `recordEventForKey` проверяет её до `getFeatures`, `applyForEvent` — тоже (защита). Тест со счётчиком: POSTED/REMOVED не читают features, OPENED читает. |
| [x] | Стабильность | 7. `upsert` не теряет `attachmentPath` | Картинка, извлечённая при обновлении того же key, попадает в строку и в карточку. Сироты на диске не копятся. | `NotificationDao.upsert`: при совпадении key/содержимого вызываются `updatePostedAt` / `updateContent` / duplicate-по-контенту — колонка `attachmentPath` не обновляется. Файл к этому моменту уже записан экстрактором. Удаление строки чистит файл (`NotificationAttachmentStore.delete`); merge — нет. | Сделано в `NotificationRepositoryImpl.upsert` (не в DAO, чтобы не ломать `Long`-контракт `dao.upsert`, на который завязаны ~15 тестов): после `dao.upsert`, если пришла новая непустая картинка и она отличается от текущей в строке (для чистой вставки совпадает — no-op), `updateAttachmentPath(id, newPath)` + `NotificationAttachmentStore.delete(oldPath)`. Доп. `findAttachmentPathById` — только когда `entity.attachmentPath != null` (меньшинство с вложениями). Тесты: merge переставляет колонку и удаляет старый файл; merge с `null` картинку сохраняет. |
| [x] | Стабильность | 8. Транзакция `revertCorrection` (+ `correctPriority`) | «Отменить» ручную коррекцию откатывает приоритет, событие, score, веса и affinity атомарно — как уже сделано для `apply()`. | Раунд 2 п.2 обернул `ClassifierFeedbackUseCase.apply`. `revertCorrection` по-прежнему пишет 5–7 отдельных мутаций без `withTransaction`. Крэш посередине оставляет приоритет откаченным, а веса — нет (или наоборот). Undo на карточке как раз этот путь. | Сделано: `revertCorrection` целиком и `correctPriority` (приоритет + событие + `applyInTransaction`) обёрнуты в `database.withTransaction` с тем же `catch → invalidateCaches → throw`, что в `apply`. `correctPriority` без сохранённых признаков по-прежнему пишет приоритет/событие и возвращает `null`. Тесты на откат обоих путей. |
| [x] | Стабильность | 9. `NotificationCancellationBus` не молча теряет cancel | «Пометить как скрытое» после показа в шторке всегда доходит до `cancelNotification`. | `MutableSharedFlow(extraBufferCapacity = 16)` + `tryEmit` без проверки. Если listener занят или буфер полон (серия ручных hide), запрос теряется — уведомление остаётся в системной шторке, хотя в Hushbox уже LOW. | Сделано: `onBufferOverflow = DROP_OLDEST` + буфер 64. `tryEmit` больше не возвращает `false`; `requestCancel` вызывается только пользовательскими действиями, так что 64 не набирается, а при гипотетическом переполнении теряется самый старый запрос, не самый свежий. Тест на burst > буфера. |
| [x] | Стабильность | 10. Auto Backup prefs без БД | После OEM/облачного переноса пользователь не оказывается «уже прошедшим онбординг» с пустой SQLCipher-БД и невыданным разрешением listener'а. | Exclude: БД, ключ, backup-code, PIN, `attachments/`. **Не** exclude: `hushbox_settings` (онбординг, processing, тихий режим, язык, тема, DND-sync), `hushbox_backup`, `hushbox_retention`, `hushbox_navigation_state`. БД на новом устройстве пустая (ключ install-bound), prefs оживают. Онбординг расходится с реальностью. | Сделано условным сбросом, а не исключением из бэкапа (настройки надо сохранять). `DatabaseKeyProvider` в ветке «обёрнутый passphrase не расшифровался» (Keystore-ключ утрачен = новое устройство) ставит флаг `db_key_lost_on_restore`. `AppEntryPoint.startBackgroundWork` читает его и сбрасывает **только** `onboardingCompleted` (processing по дефолту уже `true`, онбординг его подтверждает; тема/язык/расписание тихого режима не трогаются). Флаг одноразовый. |
| [x] | Стабильность | 11. Просроченный snooze при reschedule | После reboot напоминание, чьё время уже прошло, показывается сразу, а не ставится «в прошлое» с неопределённым поведением OEM. | `SnoozeAlarmScheduler.rescheduleAllPending` ставит `setExactAndAllowWhileIdle` на любой `snoozedUntil`, включая `until <= now`. На части прошивок alarm в прошлом стреляет сразу (дубль), на части — нет (напоминание потеряно). | Сделано: `rescheduleAllPending(now = …)` для `until <= now` зовёт `showSnoozeReminder` + `setSnoozedUntil(id, null)` inline, alarm не ставит; будущие — как раньше. Тест на просроченное vs будущее. |
| [x] | Переиспользование | 12. Общий builder репоста snooze / очереди тихого режима | Правка канала, visibility, иконки, PendingIntent больше не делается в двух местах. Расхождение VISIBILITY_SECRET / largeIcon не повторится. | `showSnoozeReminder` и `showQueuedNotification` — почти копия: permission, `getApplicationIcon().toBitmap()`, launch PI, `VISIBILITY_SECRET`, BigText, autoCancel. Отличаются канал и id-offset. | Сделано: `repostStoredNotification(context, notification, channelId, notificationIdOffset)` в `NotificationRepost.kt`; обе функции — тонкие обёртки над ним. Существующие тесты обеих обёрток зелёные. |

---

## Приоритет 3 — по необходимости / защита в глубину

| Готово | Фокус | Пункт | Ценность | Комментарий |
|---|---|---|---|---|
| [ ] | Скорость | 13. Один lookup критичного пакета | На горячем пути три `allPackages().any` сжимаются в одно. Список крошечный (десяток-другой seed-пакетов) — ценность низкая, трогать при следующем касании `PostedNotificationGate` / `CriticalPackageRepository`. | `isEmergencyPackage` + `isClockPackage` + `isCriticalPackage` — три линейных прохода одного кэша на каждое уведомление. Метод вроде `lookup(packageName): CriticalAppType?` → `Map`. |
| [ ] | Скорость | 14. Белый и чёрный список одним проходом | Два `findMatchingRule` по двум кэшам одной таблицы `app_rules`. После раунда 2 внутри каждого списка уже один матч; объединять — только если правил станет много. | `PostedNotificationGate` зовёт whitelist, затем blacklist. Общий `RuleMatcher` по `List<AppRuleEntity>` вернул бы оба вида за один scan. |
| [ ] | Скорость | 15. `recordEventForKey` одним запросом | Сейчас `findIdByKey` + insert события + `findPackageNameByKey` — три обращения. На OPENED/DISMISSED это горячий путь снятия. | Вернуть `(id, packageName)` одним SELECT. |
| [ ] | Скорость | 16. Не сканировать все `activeNotifications` для group summary | `hasSiblingGroupChildren` мапит **весь** массив активных уведомлений. На шумном устройстве O(N) на каждый post. | Фильтровать по `packageName` + `groupKey` до построения списка; чистая функция `hasSiblingGroupChildren` уже тестируется без Android-типов. |
| [x] | Стабильность | 17. Декод вложения в диалоге не на композиции | `AttachmentViewerDialog` делает `BitmapFactory.decodeFile` внутри `remember` на главном потоке. Файл ≤1024px, но IO на composition — jank при открытии. | Сделано: `produceState(Loading, path)` + `withContext(Dispatchers.IO)` — декод в фоне, три состояния (Loading → крутилка, Loaded → Image, Failed → текст-заглушка). Новый юнит-тест не добавлял: существующий `NotificationCardAttachmentIconTest` покрывает открытие диалога, а ветку декода под Robolectric этот файл сознательно не тестирует (шэдоу `decodeFile` всегда «успешен», см. комментарий в тесте). |
| [ ] | Скорость | 18. Даунскейл иконок при кэшировании | `AppIconCache` кладёт полноразмерный launcher-icon как `ImageBitmap`. LRU **не** заводим (раунд 2 п.19 — сотни пакетов). Имеет смысл только уменьшить bitmap до размера карточки (~48–64 dp) в момент insert. | `toBitmap(width, height)` вместо полного drawable. Профайлер — по-прежнему стоп-кран на LRU. |
| ~~[ ]~~ отклонено | Стабильность | 19. Не учить affinity по `features == null` | ~~OPENED/DISMISSED системного уведомления инкрементит `app_affinity` на `UNKNOWN_CHANNEL_ID`, хотя SGD пропускается.~~ | Предпосылка «пары, которые классификатор не использует» неверна: `NotificationEnricher` показывает `affinityScore` на карточках уведомлений **без** признаков именно из `(пакет, UNKNOWN_CHANNEL_ID)` (тесты `NotificationFeedViewModelTest`: dismiss featureless-уведомления обновляет его score), и скоринг реальных channel-less уведомлений того же пакета тоже читает эту пару. Пропуск affinity ломает отображаемый сигнал. Отклонено. |
| [ ] | Переиспользование | 20. Добить split debug / лента | `NotificationFeedViewModel` всё ещё держит Today + Debug + `exportHistoryDump()` (`observeAll()` всей БД). Debug-проекция уже отдельный StateFlow (`WhileSubscribed`) — осталось вынести VM, чтобы экспорт и in-memory фильтр не жили на главном экране. | Тот же приём, что `PagedNotificationListViewModel` / вынос `BackupViewModel` из Settings. |
| [ ] | Скорость | 21. Виджеты: диск-кэш `WidgetSummary` | Холодный `provideGlance` при пустом `cachedWidgetSummary` заново считает 9-дневное окно. После п.5 это дешевле; дополнительно можно писать последний снимок в prefs/DataStore, чтобы Glance не ходил в SQLCipher на первом кадре. | Уже есть `@Volatile cachedWidgetSummary` в `HushboxStatusNotifier`. |
| [ ] | Скорость | 22. Стабильные модели списка — после измерения | `NotificationListItem` содержит `NotificationEntity` (нестабильный для Compose). Лямбды действий в `TabNotificationScreen` не `remember`. Имеет смысл только если Layout Inspector / Macrobenchmark покажет лишние рекомпозиции карточек. | `@Immutable` на row-model из примитивов; `remember(viewModel) { … }` на колбэки. Не спринт «пометить всё @Stable». |
| [ ] | Скорость | 23. Paging на «Сегодня» — только если окно раздуется | `observeToday()` грузит календарные сутки целиком. История уже Paging 3. План когда-то решил, что сутки — короткий список; группировку «сегодня/вчера» отвергли по той же причине. Не переводить на Paging заранее. | Тот же `PagedNotificationListScreen`, если ретеншн/шум реально даст сотни строк за день. |

---

## Что сознательно не предлагаем

- **FTS по истории** — раунды 1–2: при ретеншене 7–90 дней `LIKE` + paging хватает.
- **Gradle-модули `:data`/`:domain`/`:ui`** — нет реальной границы процесса.
- **Keystore `setUserAuthenticationRequired`** — сломает фоновый ingestion.
- **LRU на `AppIconCache` / category / ingestMutexes** — объём сотни пакетов; чистить по профайлеру, не заранее.
- **Macrobenchmark / параллельный `startBackgroundWork` вслепую** — Firebase уже отложен, Baseline Profile есть. Сначала измерить.
- **Firebase App Check** — раунд 2 п.16: правила already `keys().hasOnly`; App Check — если спам станет реальным.
- **Декомпозиция экранов спринтом** — раунд 1: остальные экраны по одному, когда их всё равно трогаем (`RulesScreen` / `OnboardingScreen` / `SnoozeDialog` ~350–380 строк — не блокер).
- **Удлинять PIN / EncryptedSharedPreferences** — модель угроз зафиксирована (лок от случайного взгляда, не forensic).
- **Исключить `backup/snapshot.json` из Auto Backup** — раунд 2: файл удаляется при выключении тумблера; облачный перенос с кодом остаётся фичей.
- **`PendingIntent` requestCode = `id.toInt()`** — overflow Room autoincrement на практике недостижим.
- **`bitmap.recycle()` после save** — на современном ART не даёт выигрыша и легко устроить use-after-recycle.

---

## Рекомендуемый порядок внедрения

1. **П.1 + п.2** (вложения после гейта, лимит декада, skip redact) — горячий путь каждого уведомления, плюс реальный пробел в безопасности картинок.
2. **П.3** (семафор ingestion) — тот же файл сервиса, защита от всплесков.
3. **П.4** (PBKDF2 off main) — точечно сторы/VM, тесты уже есть.
4. ~~**П.6 + п.8 + п.9**~~ (features только на train-событиях; транзакция revert/correct; bus не дропает) — все сделаны.
5. **П.7 + ~~п.11~~** (attachmentPath на merge; ~~просроченный snooze — сделано~~).
6. ~~**П.5** (сводка без 9-дневного `toListItem`)~~ — сделано: `observeToday()` для шторки, SQL-дни для виджета.
7. ~~**П.10 + п.12**~~ (сброс онбординга при утрате ключа БД; общий repost-builder) — сделаны.
8. Приоритет 3 — только вместе с правкой соответствующего файла.

Проверка: юнит-тесты ingestion / gate / listener / status notifier / app lock / snooze / backup должны остаться зелёными. Новые тесты — на «extract не зовётся для system/redacted», «decode не принимает гигантский поток», «revert в транзакции откатывается», «просроченный snooze показывается сразу», «REMOVED не читает features».
