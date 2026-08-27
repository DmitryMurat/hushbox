# Hushbox — предложения по оптимизациям (повторный разбор)

Дата: 2026-08-27. Фокусы: **стабильность**, **безопасность**, **скорость**, **переиспользование** уже построенных механизмов.

Предыдущий раунд ([OPTIMIZATION_IMPLEMENTATION.md](OPTIMIZATION_IMPLEMENTATION.md)) закрыт: FLAG_SECURE, cooldown PIN, атомарный/валидируемый бэкап, разделение debug-проекции ленты, индекс `isFavorite`, батч в сводке статус-бара, декомпозиция экранов, `AppStartupCoordinator`. Ниже — только то, что **ещё осталось** в текущем коде (схема БД v38, версия приложения 1.2). Не повторяем закрытые пункты и сознательно отложенные (Keystore `setUserAuthenticationRequired`, Gradle-модули, FTS).

## Что уже хорошо — не трогать без новой причины

- Кэш-aside с write-through у `ClassifierDataRepository` и `BaseAppRuleRepositoryImpl` на горячем пути `onNotificationPosted`.
- Разделение `decide()` / `persist()` в `NotificationIngestionUseCase` (скрытие шторки до дорогих INSERT).
- `findEnabledRulePriorityInMemory` + `gateRulePriority` — одна функция сопоставления правил для UI и сводки.
- `NotificationEnricher` + `EnrichmentContext` — общий контекст ленты / истории / избранного / статистики.
- `NotificationCardActionsUseCase` + `NotificationCardActionsDelegate` — общие действия карточки.
- SQLCipher + обёртка passphrase в Android Keystore; Auto Backup исключает `hushbox.db` и ключ-обёртку.
- `CoroutineExceptionHandler` на `applicationScope` — сбой одного уведомления не роняет процесс.
- Paging 3 + JOIN `notification_features` в истории/избранном; debounce 300 мс у статус-сводки.
- Baseline Profile, R8 minify/shrink в release.

---

## Приоритет 1 — высокая ценность, опирается на уже существующий код

| Готово | Фокус | Пункт | Что не так | Что переиспользовать |
|---|---|---|---|---|
| [ ] | Стабильность | 1. Транзакция `persist()` + запись строки до `cancelNotification()` | `persist()` делает 4 отдельных записи (upsert, POSTED-событие, features, score) без `withTransaction`. Крэш посередине — штатное состояние «уведомление есть, features/score нет»; обогащение это переживает (`features == null` → IMPORTANT), но история/статистика/виджет расходятся. Хуже: `cancelNotification()` вызывается **до** `persist()`. Если запись падает, уведомление уже снято из шторки и **пропало из Hushbox**. Параллельно `onNotificationRemoved(REASON_LISTENER_CANCEL)` может прийти раньше upsert — `recordEventForKey` не найдёт строку. | `database.withTransaction {}` — тот же приём, что в `BackupRepositoryImpl.applySnapshot`. Порядок: upsert строки → cancel (если `shouldHide`) → остальные записи в одной транзакции. Мьютекс на пакет оставить. |
| [ ] | Стабильность | 2. Транзакция SGD в `ClassifierFeedbackUseCase.apply` | `incrementAffinity*` + `saveWeights` + `savePairWeights` + `updateScoreAfter` — четыре писателя без общей транзакции. Крэш оставляет affinity сдвинутым, а веса — нет (или наоборот). Откат ручной коррекции (`revertCorrection`) тогда восстанавливает не то состояние. | Тот же `AppDatabase.withTransaction`. Класс уже единственный писатель этих таблиц — оборачивать безопасно для in-memory кэша (write-through внутри той же suspend-функции). |
| [ ] | Безопасность | 3. Исключить `hushbox_app_lock` из Auto Backup | PIN — 4 цифры (`PIN_LENGTH = 4`), хэш PBKDF2-HMAC-SHA256 (210k) лежит в обычных SharedPreferences (`hushbox_app_lock.xml`). `backup_rules.xml` / `data_extraction_rules.xml` исключают ключ БД и код бэкапа, но **не** этот файл. Google Backup / OEM-перенос отдают hash+salt; полный перебор 10 000 значений на GPU — минуты, не годы. Плюс `last_backgrounded_at_millis` в том же файле позволяет после восстановления обойти таймаут повторной блокировки. | Тот же `<exclude domain="sharedpref" path="…"/>`, что уже стоит на `hushbox_db_key_store.xml` и `hushbox_backup_code_store.xml`. Добавить в оба XML. |
| [ ] | Скорость + переиспользование | 4. Сводка статус-бара через `EnrichmentContext` | `HushboxStatusNotifier.classifyLow` на каждый debounce заново делает `.first()` по critical packages, whitelist-правилам и features, затем повторяет `classifyFromScore` / `findEnabledRulePriorityInMemory`. Это **та же классификация**, что уже собрана в `NotificationEnricher.toListItem`. Лента считает её один раз; сводка считает второй. | Подписаться на `enricher.enrichmentContext` (уже `@Singleton` Flow) вместе с `observeRecent`, прогонять `toListItem` / фильтр `priority == LOW`. `countHiddenToday` / `widgetSummary` / `hasUnreadHidden` перестанут расходиться с вкладками при будущих правках классификатора. |
| [ ] | Скорость + переиспользование | 5. Один матч правила на уведомление в гейте | `PostedNotificationGate.resolve` для белого списка вызывает `findEnabledRulePriority` и `findEnabledRuleId` — два полных прохода `findMatchingRule` по одному кэшу. Для чёрного — `isRuleEnabled` и `findEnabledRuleId` ещё два. На каждое входящее уведомление четыре сканирования одного и того же списка. | `findMatchingRule` уже возвращает `AppRuleEntity?`. Вернуть сущность один раз, с неё взять `.priority` / `.id` / `!= null`. Новый метод вроде `findMatchingRule` на публичном API репозитория, гейт читает его. |

---

## Приоритет 2 — заметно, измеримо, без новой инфраструктуры

| Готово | Фокус | Пункт | Что не так | Что переиспользовать |
|---|---|---|---|---|
| [ ] | Скорость | 6. `lastReason` не должен жить в общем `EnrichmentContext` | `observeLastReasonByNotificationId` — коррелированный `MAX(timestamp)` по **всей** append-only таблице событий. Результат кладётся в `EnrichmentContext.lastReasonByNotificationId` и тем самым подписывает ленту, историю, избранное и статистику. Единственный UI-потребитель — `DebugScreen` (`removalReasonLabel`). Каждое POSTED/OPENED/DISMISSED инвалидирует этот запрос и пересобирает контекст для главного экрана. | Вынести `observeLastReasons()` из `NotificationEnricher.enrichmentContext`. Debug-экран пусть комбинирует контекст с last-reasons сам (как уже сделано с `includeDebugFields`). Для оставшихся потребителей контекст станет реже пересчитываться. |
| [ ] | Скорость | 7. Переписать last-reason SQL, если он всё же нужен | Даже на debug-пути текущий запрос — `WHERE timestamp = (SELECT MAX(...) WHERE e2.notificationId = e.notificationId)`: по сути O(n) коррелированных проходов. Индекс `(notificationId, reasonCode, timestamp)` смягчает, но не убирает. | JOIN с агрегатом: `GROUP BY notificationId` + `MAX(timestamp)`, затем join обратно. Тот же индекс. Window-функции не использовать: minSdk 26, SQLite без гарантии 3.25. |
| [ ] | Скорость | 8. JOIN features в `observeToday` / `observeRecent` | Лента и статистика грузят сущности, затем отдельным `getFeatures(ids)` — второй запрос на каждый тик InvalidationTracker. История уже возит features одним JOIN (`NotificationWithFeatures` / `pagingSource`). | Тот же `NotificationWithFeatures` и тот же LEFT JOIN, что в `pagingSource`. `todayWithContext` / `recentWithContext` / `StatisticsViewModel` перестают звать batch-`getFeatures`. |
| [ ] | Переиспользование | 9. `BackupRepository.buildSnapshot` ходит в DAO мимо кэша | `applySnapshot` пишет веса через `ClassifierDataRepository` (кэш обновляется). `buildSnapshot` читает `classifierWeightsDao.get()` / `classifierWeightsPairDao.observeAll()` напрямую. После restore-then-export в том же процессе снимок может разойтись с кэшем, из которого классификатор уже читает. Комментарий в `ClassifierDataRepository` говорит, что бэкап переведён на интерфейс — в `buildSnapshot` это ещё не так. | `classifierDataRepository.getRawWeights()` / `observePairWeights()`; правила уже идут через `replaceAllRules`. |
| [ ] | Переиспользование | 10. Общий paged ViewModel истории и избранного | `HistoryViewModel` и `FavoritesViewModel` — почти копия: `HistoryFilter`, `Pager(pageSize=40)`, `enricher.toListItem`, `NotificationCardActionsDelegate`, `observeDistinctPackages`. Расходятся только источник (`pagingSource` vs `pagingSourceFavorites`) и тумблер правил. | Тот же приём, что `BaseRuleViewModel` / `BaseAppRuleRepositoryImpl`: один `PagedNotificationListViewModel` с источником как лямбдой. UI уже общий (`PagedNotificationListScreen`). |
| [ ] | Стабильность | 11. Идемпотентность restore pair-весов | `applySnapshot` делает `savePairWeights` по списку из снапшота и **не удаляет** пары, которых в снапшоте нет. Повторное восстановление более старого бэкапа оставляет лишние персонализированные веса. Правила как раз заменяются через `replaceAllRules`. | Добавить `clearAll()` только для pair-таблицы (или `deleteAll` + insert) внутри уже существующей `withTransaction`. Не вызывать полный `ClassifierDataRepository.clearAll()` — он сбрасывает и affinity, которой в снапшоте нет. |
| [ ] | Стабильность | 12. Автозапуск после reboot | `BootCompletedReceiver` при `BOOT_COMPLETED` делает `startActivity(MainActivity)`. На Android 10+ Background Activity Launch это часто **молча не открывает** Activity. Процесс при этом уже стартовал (`Application.onCreate` → `startBackgroundWork`), так что listener/сводка поднимаются и без Activity. Но тумблер «Автозапуск» в настройках обещает другое поведение, чем даёт. | Не стартовать Activity. Оставить receiver как «разбудить процесс» (пустой `onReceive` / только `startBackgroundWork`, если граф ещё не готов). Listener и так поднимает система. Документировать в онбординге, что после reboot приложение не всплывает на экран — это норма. |

---

## Приоритет 3 — по необходимости / защита в глубину

| Готово | Фокус | Пункт | Комментарий |
|---|---|---|---|
| [ ] | Безопасность | 13. `android:permission` на `BootCompletedReceiver` | Receiver `exported="true"` (нужно для implicit `BOOT_COMPLETED`). `ACTION_BOOT_COMPLETED` — protected broadcast, стороннее приложение его не пошлёт; permission всё же defense-in-depth и единообразие с NLS (`BIND_NOTIFICATION_LISTENER_SERVICE` на сервисе). |
| [ ] | Безопасность | 14. Firestore: жёсткая схема документа | Правила разрешают `create`, если `text` — строка < 5000 и `timestamp == request.time`. Любые дополнительные поля проходят. В приложении лежит `google-services.json`, коллекция без Auth — спам и мусорные ключи. Ограничить allowlist полей (`keys().hasOnly([...])`) под фактический `FeedbackRepositoryImpl`. App Check — отдельный шаг, если спам станет реальным. |
| [ ] | Безопасность | 15. PIN 4 цифры vs офлайн-перебор | Даже после исключения из backup хэш в `MODE_PRIVATE` prefs читается на рутованном устройстве. Это согласованная модель угроз (лок — от случайного взгляда, не от forensic). Если модель изменится: удлинить PIN (виджет ввода уже принимает `pinLength`, бэкап-код — 8 цифр через тот же `SetupPinScreen`) или EncryptedSharedPreferences. Не Keystore-bound PIN: фоновый listener должен писать в БД без биометрии. |
| [ ] | Скорость | 16. Статистика за 30 дней в памяти | `StatisticsViewModel` грузит `observeRecent(window)` целиком, обогащает каждую строку `toListItem`, потом `aggregateStatistics`. При ретеншене 90 дней и шумном устройстве это тысячи объектов на каждый тик БД. `aggregateRuleEffectiveness` уже считается SQL-агрегатом (`observeEventCountsByRule`) — тот же путь для топа приложений / часов / приоритетов: COUNT/GROUP BY в DAO, без полного списка. |
| [ ] | Скорость | 17. Неограниченные in-memory кэши | `AppIconCache` (ImageBitmap), `AppCategoryResolver`, `SystemPackageResolver`, `ingestMutexes` (`ConcurrentHashMap<String, Mutex>`) живут до смерти процесса и никогда не эвиктятся. Реалистичный объём — сотни пакетов, не гигабайты. Чистить, только если в профиле (LeakCanary / heap dump) видно рост. Не заводить LRU заранее. |
| [ ] | Стабильность | 18. Расписание тихого режима и статус-бар | `isActiveNow()` перечитывается при каждой пересборке сводки, но сам переход границы часа **не эмитит** Flow. Конец окна закрыт `QuietModeScheduleEndScheduler`; старт окна — нет: заголовок «тихий режим» в шторке может отстать до следующего уведомления. Переиспользовать тот же AlarmManager-планировщик: будильник и на **начало** окна, не только на конец. |
| [ ] | Переиспользование | 19. Типизированный `combine` в `NotificationEnricher` | Сейчас vararg-`combine` + шесть `@Suppress("UNCHECKED_CAST")`. У coroutines есть 6-аргументный `combine`. Заодно сюда же не тащить `getWeights()` «сбоку»: веса не входят в список Flow, обновление только через побочную эмиссию affinity/pair (обычно совпадает с `apply()`, но `revertCorrection` / restore бэкапа — краевые случаи). Либо `observeWeights()`, либо оставить как есть и задокументировать. |
| [ ] | Безопасность | 20. Окно Crashlytics на холодном старте | `FirebaseInitProvider` убран сознательно (холодный старт). Крэш до `startBackgroundWork` → `FirebaseApp.initializeApp()` не попадёт в Crashlytics. Это уже описано в манифесте. Сужать окно не стоит ценой старта; можно инициализировать Firebase раньше остальных runner'ов (он и так первый в `startBackgroundWork`) — этого достаточно. |
| [ ] | Упрощение | 21. Тонкий `NotificationListenerService` | Сервис уже делегирует гейт / ingestion / event recorder. Оставшиеся `isGroupSummary` / redaction / attachment — на месте, потому что нужен `StatusBarNotification`. Резать дальше только при следующем касании этого файла. |

---

## Что сознательно не предлагаем

- **FTS по истории** — объём при ретеншене 7–90 дней мал; `LIKE` + paging хватает (см. прошлый раунд).
- **Gradle-модули `:data`/`:domain`/`:ui`** — нет реальной границы (воркер в отдельном процессе не появился).
- **Keystore `setUserAuthenticationRequired` на данные** — сломает фоновый ingestion без биометрии на каждое уведомление.
- **Транзакционный ingestion «ради консистентности features==null»** как отдельный эпик — `features == null` уже штатный путь для системных уведомлений; ценность только вместе с пунктом 1 (не потерять скрытое уведомление).
- **Макроbenchmark холодного старта вслепую** — Firebase уже отложен, Baseline Profile есть. Сначала измерить, потом трогать `HushboxApp.onCreate`.

---

## Рекомендуемый порядок внедрения

1. **П.3** (exclude app-lock из backup) — правка двух XML, нулевая регрессия поведения, закрывает реальный канал к 4-значному PIN.
2. **П.1 + п.2** (транзакции persist и SGD) — стабильность ядра; тесты `NotificationIngestionUseCaseTest` / `ClassifierFeedbackUseCaseTest` уже есть, достаточно добавить сценарий «исключение посередине».
3. **П.5** (один матч в гейте) — тривиальный рефакторинг, горячий путь каждого уведомления.
4. **П.4 + п.6** (сводка и last-reason через существующий Enricher) — меньше дублирования классификатора и меньше работы на каждый POSTED.
5. Остальное — по факту касания соответствующего экрана/файла.

Проверка каждого пункта: существующие юнит-тесты пайплайна (ingestion, gate, enricher, status notifier, backup, app lock) должны остаться зелёными без переписывания ожиданий; новые тесты — только на транзакционный откат и на «гейт возвращает id и priority из одного совпадения».
