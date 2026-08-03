# Hushbox

Нативное Android-приложение, которое перехватывает уведомления через `NotificationListenerService`,
классифицирует их по важности и учится на реакциях пользователя, чтобы показывать только то,
что действительно важно. Полный план — [docs/PLAN.md](docs/PLAN.md), архитектурные решения — [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Статус

Фаза 1 (перехват и хранение) реализована:

- Gradle-проект: Kotlin, Jetpack Compose, Hilt, Room (single module), `minSdk 26` / `targetSdk 35`.
- Room-схема: `notifications`, `notification_features` (1:1, под будущие признаки классификатора),
  `notification_events` (append-only лог implicit-сигналов для персонализации в Фазе 3).
- `HushboxNotificationListenerService` перехватывает `onNotificationPosted`/`onNotificationRemoved`
  и пишет в БД через `NotificationRepository` (доступ — через Hilt `EntryPoint`, т.к. сервис создаётся системой).
- Экран запроса доступа к уведомлениям (deep link в системные настройки) и debug-экран со списком
  перехваченных уведомлений.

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

## Приватность

Вся обработка происходит on-device, сетевого слоя в MVP нет (ни `INTERNET`-permission, ни
сетевого клиента). См. [docs/PRIVACY_POLICY.md](docs/PRIVACY_POLICY.md) — черновик для декларации
в Google Play Console (Notification Listener permission требует отдельного обоснования и Privacy Policy).
