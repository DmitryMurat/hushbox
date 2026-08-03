# Hushbox

Нативное Android-приложение, которое перехватывает уведомления через `NotificationListenerService`,
классифицирует их по важности и учится на реакциях пользователя, чтобы показывать только то,
что действительно важно. Полный план — [docs/PLAN.md](docs/PLAN.md), архитектурные решения — [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Статус

Фазы 1-3 реализованы (перехват и хранение, базовая классификация, онлайн-персонализация):

- Gradle-проект: Kotlin, Jetpack Compose, Hilt, Room (single module), `minSdk 26` / `targetSdk 35`.
- Room-схема: `notifications`, `notification_features` (1:1, признаки классификатора: категория
  приложения, важность канала, `channelId`, ключевые слова, час суток), `notification_events`
  (append-only лог implicit-сигналов), `app_affinity` (агрегаты open/dismiss по пакету),
  `classifier_weights` (веса онлайн-модели, таблица-синглтон).
- `HushboxNotificationListenerService` перехватывает `onNotificationPosted`/`onNotificationRemoved`
  (reason-aware — различает «открыл» и «смахнул») и пишет в БД через `NotificationRepository`
  (доступ — через Hilt `EntryPoint`, т.к. сервис создаётся системой).
- `NotificationClassifier` — `hasSensitiveKeyword` жёстко в CRITICAL, иначе онлайн-логистическая
  регрессия (`OnlineLogisticRegression`) по category/channelImportance/`app_affinity`, обучаемая
  на реальных `OPENED`/`DISMISSED` через SGD; `Explainability` объясняет вердикт («почему это важно»).
- Экран запроса доступа к уведомлениям (deep link в системные настройки) и debug-экран со списком
  перехваченных уведомлений, их приоритетом, `app_affinity.score` и причинами вердикта.

Дальше — Фаза 4 (UI приложения): превращение debug-списка в реальный главный экран с вкладками
Критичные/Важные/Дайджест, см. [docs/PLAN.md](docs/PLAN.md).

## Сборка

```
./gradlew :app:assembleDebug
```

Требуется Android SDK с platform 35 (см. `local.properties`, путь машинозависим — файл не в git).

## Известные ограничения на устойчивость сервиса

- **Reboot:** после перезагрузки система сама переподключает `NotificationListenerService`,
  если разрешение выдано — отдельный `BroadcastReceiver` на `BOOT_COMPLETED` не требуется.
- **Агрессивная OEM battery-оптимизация (Xiaomi/MIUI, Samsung, некоторые Huawei/Honor):** такие
  прошивки могут убивать листенер вне штатного поведения AOSP, независимо от полученного
  разрешения. Штатного программного обхода нет — единственное решение уровня приложения:
  экран с инструкцией добавить Hushbox в автозапуск / исключения battery-оптимизации для
  конкретного вендора. Это в бэклоге, не блокирует MVP.
- Сервис работает в основном процессе приложения (архитектурное решение, см. [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md),
  п. 4) — краш UI теоретически может задеть сервис, отдельная изоляция не реализована в MVP.

## Известные ограничения классификатора

- **`ApplicationInfo.category` (`CATEGORY_UNDEFINED`):** декларирование категории — необязательно
  для разработчика, поэтому значимая доля приложений придёт с `CATEGORY_UNDEFINED` (-1). Это
  ожидаемый случай, не баг: `NotificationClassifier` в этом случае опирается на важность канала
  и ключевые слова, а при отсутствии и того, и другого — намеренно дефолтит в `IMPORTANT`
  (лучше ложноположительное «важное», чем скрыть реально важное уведомление).

## Приватность

Вся обработка происходит on-device, сетевого слоя в MVP нет (ни `INTERNET`-permission, ни
сетевого клиента). См. [docs/PRIVACY_POLICY.md](docs/PRIVACY_POLICY.md) — черновик для декларации
в Google Play Console (Notification Listener permission требует отдельного обоснования и Privacy Policy).
