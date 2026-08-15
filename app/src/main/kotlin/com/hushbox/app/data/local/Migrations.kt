package com.hushbox.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Явные миграции схемы БД начиная с version = 3.
 *
 * При любом изменении сущностей в этой БД (добавление/удаление колонки,
 * новая таблица и т.п.) нужно поднять version в AppDatabase и добавить сюда
 * Migration с SQL, переносящим сохранённые оповещения и связанные данные
 * в новую структуру — не полагаться на fallbackToDestructiveMigration.
 */
object Migrations {
    /** Ручная коррекция классификации для конкретного оповещения (см. [NotificationEntity.correctedPriority]). */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN correctedPriority TEXT DEFAULT NULL")
        }
    }

    /** Сырой removal-reason (NotificationListenerService.REASON_*) для отображения на экране отладки. */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notification_events ADD COLUMN reasonCode INTEGER DEFAULT NULL")
        }
    }

    /**
     * `app_affinity`: ключ был только `packageName` — одно приложение усредняло в один score
     * все свои уведомления, даже когда часть каналов (например, "Сообщения") важна, а часть
     * ("Промо") — нет. Составной ключ (packageName, channelId) разделяет их. Старые агрегаты
     * переносим под sentinel channelId '' (пустая строка не встречается как реальный
     * NotificationChannel.getId()) — история не теряется, но по конкретным каналам счётчики
     * стартуют заново с нуля, так как ретроактивно неизвестно, к какому каналу относилось каждое
     * прошлое событие.
     */
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            recreateTable(
                db,
                tableName = "app_affinity",
                createNewTableSql = """
                    CREATE TABLE IF NOT EXISTS app_affinity_new (
                        packageName TEXT NOT NULL,
                        channelId TEXT NOT NULL,
                        opens INTEGER NOT NULL,
                        dismissals INTEGER NOT NULL,
                        score REAL NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(packageName, channelId)
                    )
                """.trimIndent(),
                insertSelectSql = """
                    INSERT INTO app_affinity_new (packageName, channelId, opens, dismissals, score, updatedAt)
                    SELECT packageName, '', opens, dismissals, score, updatedAt FROM app_affinity
                """.trimIndent(),
            )
        }
    }

    /** Вес классификатора на момент постановки уведомления (см. [NotificationEntity.score]) — для экрана отладки. */
    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN score REAL DEFAULT NULL")
        }
    }

    /** Отмечает уведомления, которые Android не даёт скрыть (см. [NotificationEntity.isSystem]) — идут в отдельную вкладку "Системные". */
    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN isSystem INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * Новая таблица `critical_packages` — раньше был захардкоженный набор пакетов в объекте
     * CriticalPackages (см. [CriticalPackageEntity]). [seedDefaultCriticalPackages] наполняет её
     * тем же дефолтным набором, что был захардкожен, чтобы апгрейд не терял жёсткий оверрайд.
     */
    val MIGRATION_8_9: Migration = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS critical_packages (
                    packageName TEXT NOT NULL PRIMARY KEY,
                    appType TEXT NOT NULL
                )
                """.trimIndent(),
            )
            seedDefaultCriticalPackages(db)
        }
    }

    /**
     * Новая таблица `app_rules` — allowlist-правила «показывать всегда» для пары пакет+канал,
     * заводятся пользователем на экране «Правила» (см. [AppWhitelistRuleEntity]). В отличие от
     * `critical_packages` не имеет дефолтных строк — пустая на старте, пользователь наполняет сам.
     */
    val MIGRATION_9_10: Migration = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS app_rules (
                    packageName TEXT NOT NULL,
                    channelId TEXT NOT NULL,
                    enabled INTEGER NOT NULL,
                    createdAt INTEGER NOT NULL,
                    PRIMARY KEY(packageName, channelId)
                )
                """.trimIndent(),
            )
        }
    }

    /**
     * Разовое сглаживание накопленного дрейфа `wChannelImportance` при апгрейде с version 10.
     * До этой версии вес учился с той же скоростью (0.1), что и остальные, и мог сильно уехать от
     * дефолта под влиянием прошлых ручных коррекций — начиная с этой версии он учится в 5 раз
     * медленнее ([OnlineLogisticRegression]), поэтому такой унаследованный дрейф без разовой
     * коррекции застревал бы надолго. Стягиваем ровно наполовину к дефолту, а не сбрасываем
     * целиком — часть уже накопленной персонализации всё ещё имеет право быть услышанной.
     * Таблица `classifier_weights` — синглтон (0 или 1 строка), UPDATE на пустой таблице безвреден.
     */
    val MIGRATION_10_11: Migration = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                UPDATE classifier_weights
                SET wChannelImportance = wChannelImportance * (1 - $WEIGHT_DECAY_TOWARD_DEFAULT)
                    + ${ClassifierWeightsEntity.DEFAULT.wChannelImportance} * $WEIGHT_DECAY_TOWARD_DEFAULT
                """.trimIndent(),
            )
        }
    }

    /**
     * Словарь приоритетов сводится в один механизм (Фаза 6, п.1): `app_rules` получает колонку
     * `priority` (только `IMPORTANT`/`LOW` доходят до пользователя через правила — см.
     * [AppWhitelistRuleEntity]), а раздельный `app_settings` (пакетный `pinnedPriority`, ныне удалённый
     * [com.hushbox.app.data.repository.AppSettingsRepository]) поглощается: его строки переносятся
     * в `app_rules` с `channelId = ''` (см. [AppWhitelistRuleEntity.ALL_CHANNELS_ID]), после чего таблица
     * удаляется. `setPinnedPriority`/`clearPinnedPriority` нигде не вызывались в продакшен-коде —
     * реальных строк в `app_settings` почти наверняка нет, но перенос на случай, если они всё же
     * появились каким-то другим путём, ничего не стоит. `INSERT OR IGNORE` — если по той же паре
     * (packageName, '') уже есть настоящее allowlist-правило, оно не перезаписывается: явно
     * заведённое пользователем правило важнее унаследованного пакетного pinned-приоритета.
     * `CRITICAL` в `app_settings.pinnedPriority` (тип поля разрешал, хотя ни один UI туда не писал)
     * не переносится — в `app_rules.priority` этому значению нет места (см. комментарий у
     * [AppWhitelistRuleEntity.priority]).
     */
    val MIGRATION_11_12: Migration = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE app_rules ADD COLUMN priority TEXT NOT NULL DEFAULT 'IMPORTANT'")
            db.execSQL(
                """
                INSERT OR IGNORE INTO app_rules (packageName, channelId, priority, enabled, createdAt)
                SELECT packageName, '', pinnedPriority, 1, updatedAt FROM app_settings
                WHERE pinnedPriority IN ('IMPORTANT', 'LOW')
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE app_settings")
        }
    }

    /**
     * `app_affinity.opens`/`dismissals` переходят из INTEGER в REAL (Фаза 6, п. "Decay весов
     * персонализации" — см. [AffinityDecay]): начиная с этой версии оба счётчика перед учётом
     * нового события умножаются на дробный коэффициент затухания, целочисленный тип этого не
     * выражает. SQLite не поддерживает ALTER COLUMN для смены типа — таблица пересоздаётся тем же
     * способом, что и в [MIGRATION_5_6]; существующие целые значения переносятся как есть (REAL
     * losslessly хранит любое целое, дробей на момент апгрейда ещё не существует).
     */
    val MIGRATION_12_13: Migration = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            recreateTable(
                db,
                tableName = "app_affinity",
                createNewTableSql = """
                    CREATE TABLE IF NOT EXISTS app_affinity_new (
                        packageName TEXT NOT NULL,
                        channelId TEXT NOT NULL,
                        opens REAL NOT NULL,
                        dismissals REAL NOT NULL,
                        score REAL NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(packageName, channelId)
                    )
                """.trimIndent(),
                insertSelectSql = """
                    INSERT INTO app_affinity_new (packageName, channelId, opens, dismissals, score, updatedAt)
                    SELECT packageName, channelId, opens, dismissals, score, updatedAt FROM app_affinity
                """.trimIndent(),
            )
        }
    }

    /** Расширение дефолтного списка `critical_packages` (дозвонщики + доп. будильники/календари/SMS вендоров). */
    val MIGRATION_13_14: Migration = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            seedDefaultCriticalPackages(db)
        }
    }

    /**
     * Индексы под уже существующие горячие запросы к `notifications`: `postedAt` — под
     * `ORDER BY postedAt` в [NotificationDao.observeAll]/[NotificationDao.pagingSource] (раньше
     * шёл full table scan + сортировка без индекса), составной `(packageName, postedAt)` — под
     * фильтр по пакету в [NotificationDao.pagingSource] и под
     * [NotificationDao.findRecentDuplicateByContent], который дергается на каждое входящее
     * уведомление из [com.hushbox.app.notification.HushboxNotificationListenerService].
     */
    val MIGRATION_14_15: Migration = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS index_notifications_postedAt ON notifications(postedAt)")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_notifications_packageName_postedAt ON notifications(packageName, postedAt)",
            )
        }
    }

    /** Флаг «избранное» (см. [NotificationEntity.isFavorite]) — избранные уведомления исключаются из ретеншна. */
    val MIGRATION_15_16: Migration = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** Новый тип BANKING в `critical_packages` — банковские приложения всегда CRITICAL, список пополняется отдельно. */
    val MIGRATION_16_17: Migration = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            seedDefaultCriticalPackages(db)
        }
    }

    /** Расширение списка BANKING: Райффайзенбанк, ОТП Банк, МТС Банк, Ozon Банк. */
    val MIGRATION_17_18: Migration = object : Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            seedDefaultCriticalPackages(db)
        }
    }

    /** Расширение списка BANKING: Совкомбанк (приложение «Халва»). */
    val MIGRATION_18_19: Migration = object : Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            seedDefaultCriticalPackages(db)
        }
    }

    /** Новый признак [NotificationFeatureEntity.isCallOrAlarmCategory] — жёсткий CRITICAL-оверрайд
     * по `Notification.category` (CALL/ALARM), не завязанный на конкретный пакет. */
    val MIGRATION_19_20: Migration = object : Migration(19, 20) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE notification_features ADD COLUMN isCallOrAlarmCategory INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    /** Сырое значение `Notification.category` в [NotificationFeatureEntity.notificationCategory] —
     * только для экрана отладки, дублирует [NotificationFeatureEntity.isCallOrAlarmCategory]. */
    val MIGRATION_20_21: Migration = object : Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notification_features ADD COLUMN notificationCategory TEXT DEFAULT NULL")
        }
    }

    /** Расширение вендорского покрытия: Huawei/Honor/Meizu (CALENDAR), Huawei/Honor/MIUI/oplus (CLOCK),
     * Huawei/Honor (SMS), Honor/Motorola/MIUI (PHONE), Почта Банк/Росбанк/Хоум Кредит/ПСБ (BANKING). */
    val MIGRATION_21_22: Migration = object : Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            seedDefaultCriticalPackages(db)
        }
    }

    /** Новый тип EMERGENCY в `critical_packages` — системный приёмник Cell Broadcast/WEA (штормовые/
     * эвакуационные оповещения оператора) всегда CRITICAL, список пополняется отдельно. */
    val MIGRATION_22_23: Migration = object : Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            seedDefaultCriticalPackages(db)
        }
    }

    /**
     * Флаг «совпало с allowlist-правилом на момент постановки» (см. [NotificationEntity.isWhitelisted]) —
     * whitelisted-уведомления теперь всегда сохраняются в БД (см. [HushboxNotificationListenerService]),
     * но скрываются из общих вкладок тумблером `processRuleNotifications` и всегда видны на экране
     * «Отладка».
     */
    val MIGRATION_23_24: Migration = object : Migration(23, 24) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN isWhitelisted INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * Новая таблица `classifier_weights_pair` — веса онлайн-классификатора, персонализированные
     * под пару пакет+канал (см. [ClassifierWeightsPairEntity]), в дополнение к общей singleton-
     * модели `classifier_weights`. Строки создаются лениво при первом обучении конкретной пары,
     * поэтому миграция только создаёт пустую таблицу.
     */
    val MIGRATION_24_25: Migration = object : Migration(24, 25) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `classifier_weights_pair` (
                    `packageName` TEXT NOT NULL,
                    `channelId` TEXT NOT NULL,
                    `wBias` REAL NOT NULL,
                    `wChannelImportance` REAL NOT NULL,
                    `wCategoryPrior` REAL NOT NULL,
                    `wAffinity` REAL NOT NULL,
                    `updateCount` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`packageName`, `channelId`)
                )
                """.trimIndent(),
            )
        }
    }

    /**
     * Новая таблица `app_blacklist_rules` — зеркало `app_rules` (см. [MIGRATION_19_20]), но для
     * скрытия уведомлений вместо принудительного повышения приоритета; плюс колонка `isBlacklisted`
     * на `notifications` — зеркало `isWhitelisted` из [MIGRATION_23_24].
     */
    val MIGRATION_25_26: Migration = object : Migration(25, 26) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS app_blacklist_rules (
                    packageName TEXT NOT NULL,
                    channelId TEXT NOT NULL,
                    enabled INTEGER NOT NULL,
                    createdAt INTEGER NOT NULL,
                    PRIMARY KEY(packageName, channelId)
                )
                """.trimIndent(),
            )
            db.execSQL("ALTER TABLE notifications ADD COLUMN isBlacklisted INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * Опциональное текстовое условие правил (см. `AppWhitelistRuleEntity.textPattern`,
     * `AppBlacklistRuleEntity.textPattern`) — правило применяется, только если заголовок/текст
     * уведомления содержат заданную подстроку. `NULL` по умолчанию — прежнее поведение (правило
     * зависит только от пакета+канала).
     */
    val MIGRATION_26_27: Migration = object : Migration(26, 27) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE app_rules ADD COLUMN textPattern TEXT")
            db.execSQL("ALTER TABLE app_blacklist_rules ADD COLUMN textPattern TEXT")
        }
    }

    /**
     * Переименование `app_rules` в `app_whitelist_rules` — уточняем назначение таблицы (allowlist,
     * см. [MIGRATION_9_10]) в противовес `app_blacklist_rules` ([MIGRATION_25_26]), схема не меняется.
     */
    val MIGRATION_27_28: Migration = object : Migration(27, 28) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE app_rules RENAME TO app_whitelist_rules")
        }
    }

    /**
     * Заменяет одиночный индекс по notificationId на составной (notificationId, reasonCode,
     * timestamp) — см. NotificationEventEntity.indices. Старый индекс — строгий префикс нового,
     * держать оба избыточно.
     */
    val MIGRATION_28_29: Migration = object : Migration(28, 29) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP INDEX IF EXISTS index_notification_events_notificationId")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS " +
                    "index_notification_events_notificationId_reasonCode_timestamp " +
                    "ON notification_events(notificationId, reasonCode, timestamp)",
            )
        }
    }

    /**
     * `app_whitelist_rules`/`app_blacklist_rules`: составной PRIMARY KEY(packageName, channelId) не
     * позволял завести два правила с одинаковым пакетом+каналом, но разным textPattern (см.
     * [AppRuleEntity.textPattern] — на момент этой миграции соответствующее поле было ещё в старых
     * раздельных Entity)
     * — вторая запись просто заменяла первую (`onConflict = REPLACE`). Переходим на суррогатный
     * autoIncrement `id`, пара packageName+channelId остаётся лишь индексом (не уникальным) для
     * поиска кандидатов. Пересоздание таблиц тем же способом, что и в [MIGRATION_5_6]/[MIGRATION_12_13].
     */
    val MIGRATION_29_30: Migration = object : Migration(29, 30) {
        override fun migrate(db: SupportSQLiteDatabase) {
            recreateTable(
                db,
                tableName = "app_whitelist_rules",
                createNewTableSql = """
                    CREATE TABLE IF NOT EXISTS app_whitelist_rules_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        packageName TEXT NOT NULL,
                        channelId TEXT NOT NULL,
                        priority TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        textPattern TEXT
                    )
                """.trimIndent(),
                insertSelectSql = """
                    INSERT INTO app_whitelist_rules_new (packageName, channelId, priority, enabled, createdAt, textPattern)
                    SELECT packageName, channelId, priority, enabled, createdAt, textPattern FROM app_whitelist_rules
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_app_whitelist_rules_packageName_channelId " +
                    "ON app_whitelist_rules(packageName, channelId)",
            )

            recreateTable(
                db,
                tableName = "app_blacklist_rules",
                createNewTableSql = """
                    CREATE TABLE IF NOT EXISTS app_blacklist_rules_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        packageName TEXT NOT NULL,
                        channelId TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        textPattern TEXT
                    )
                """.trimIndent(),
                insertSelectSql = """
                    INSERT INTO app_blacklist_rules_new (packageName, channelId, enabled, createdAt, textPattern)
                    SELECT packageName, channelId, enabled, createdAt, textPattern FROM app_blacklist_rules
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_app_blacklist_rules_packageName_channelId " +
                    "ON app_blacklist_rules(packageName, channelId)",
            )
        }
    }

    /**
     * `app_whitelist_rules`/`app_blacklist_rules` были физически раздельными таблицами с почти
     * идентичной структурой (см. [MIGRATION_29_30]) — объединяем их в одну `app_rules` с
     * дискриминатором `kind` (`WHITELIST`/`BLACKLIST`, см. [RuleKind]), чтобы убрать дублирование
     * DAO/репозиториев/ViewModel на уровне кода. `priority` у перенесённых BLACKLIST-строк — просто
     * заполнитель `'IMPORTANT'` (у `app_blacklist_rules` такого столбца не было вовсе): для
     * BLACKLIST-правил это поле не используется, правило только скрывает уведомление. Пересоздание
     * не нужно — таблицы создаются заново под новым именем, как в [MIGRATION_25_26].
     */
    val MIGRATION_30_31: Migration = object : Migration(30, 31) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS app_rules (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    kind TEXT NOT NULL,
                    packageName TEXT NOT NULL,
                    channelId TEXT NOT NULL,
                    priority TEXT NOT NULL,
                    enabled INTEGER NOT NULL,
                    createdAt INTEGER NOT NULL,
                    textPattern TEXT
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO app_rules (kind, packageName, channelId, priority, enabled, createdAt, textPattern)
                SELECT 'WHITELIST', packageName, channelId, priority, enabled, createdAt, textPattern FROM app_whitelist_rules
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO app_rules (kind, packageName, channelId, priority, enabled, createdAt, textPattern)
                SELECT 'BLACKLIST', packageName, channelId, 'IMPORTANT', enabled, createdAt, textPattern FROM app_blacklist_rules
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE app_whitelist_rules")
            db.execSQL("DROP TABLE app_blacklist_rules")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_app_rules_kind_packageName_channelId " +
                    "ON app_rules(kind, packageName, channelId)",
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13,
        MIGRATION_13_14,
        MIGRATION_14_15,
        MIGRATION_15_16,
        MIGRATION_16_17,
        MIGRATION_17_18,
        MIGRATION_18_19,
        MIGRATION_19_20,
        MIGRATION_20_21,
        MIGRATION_21_22,
        MIGRATION_22_23,
        MIGRATION_23_24,
        MIGRATION_24_25,
        MIGRATION_25_26,
        MIGRATION_26_27,
        MIGRATION_27_28,
        MIGRATION_28_29,
        MIGRATION_29_30,
        MIGRATION_30_31,
    )

    private const val WEIGHT_DECAY_TOWARD_DEFAULT = 0.5

    /**
     * SQLite не поддерживает `ALTER TABLE ... ALTER COLUMN`, поэтому смена типа/ключа существующей
     * таблицы делается пересозданием: `{tableName}_new` по [createNewTableSql], копирование строк
     * по [insertSelectSql], `DROP` старой, `RENAME` новой на исходное имя — см. [MIGRATION_5_6],
     * [MIGRATION_12_13] и [MIGRATION_29_30], которые раньше повторяли этот SQL-паттерн дословно.
     */
    private fun recreateTable(
        db: SupportSQLiteDatabase,
        tableName: String,
        createNewTableSql: String,
        insertSelectSql: String,
    ) {
        db.execSQL(createNewTableSql)
        db.execSQL(insertSelectSql)
        db.execSQL("DROP TABLE $tableName")
        db.execSQL("ALTER TABLE ${tableName}_new RENAME TO $tableName")
    }

    /**
     * Дефолтные строки `critical_packages`. Используется из [MIGRATION_8_9] (апгрейд с version 8),
     * [MIGRATION_13_14] (добавление дозвонщиков и доп. вендорских будильников/календарей/SMS),
     * [MIGRATION_16_17] (добавление банковских приложений, тип BANKING),
     * [MIGRATION_17_18] (расширение BANKING: Райффайзенбанк, ОТП Банк, МТС Банк, Ozon Банк),
     * [MIGRATION_18_19] (расширение BANKING: Совкомбанк/«Халва»),
     * [MIGRATION_21_22] (расширение вендорского покрытия CALENDAR/CLOCK/SMS/PHONE и BANKING),
     * [MIGRATION_22_23] (новый тип EMERGENCY — системный приёмник Cell Broadcast/WEA) и из
     * `RoomDatabase.Callback.onCreate` в [com.hushbox.app.di.DatabaseModule] (свежая установка —
     * Room создаёт таблицу сразу по Entity, минуя миграции, так что её тоже нужно наполнить).
     * `INSERT OR IGNORE` делает вызов идемпотентным на случай повторного срабатывания.
     */
    fun seedDefaultCriticalPackages(db: SupportSQLiteDatabase) {
        val defaults = listOf(
            "com.google.android.calendar" to "CALENDAR",
            "com.samsung.android.calendar" to "CALENDAR",
            "com.oneplus.calendar" to "CALENDAR",
            "com.android.calendar" to "CALENDAR",
            "com.miui.calendar" to "CALENDAR",
            "com.coloros.calendar" to "CALENDAR",
            "com.sonymobile.calendar" to "CALENDAR",
            "com.xiaomi.calendar" to "CALENDAR",
            "com.bbk.calendar" to "CALENDAR",
            "com.coloros.alarmclock" to "CLOCK",
            "com.google.android.deskclock" to "CLOCK",
            "com.android.deskclock" to "CLOCK",
            "com.sec.android.app.clockpackage" to "CLOCK",
            "com.oneplus.deskclock" to "CLOCK",
            "com.android.BBKClock" to "CLOCK",
            "com.lge.clock" to "CLOCK",
            "com.google.android.apps.messaging" to "SMS",
            "com.samsung.android.messaging" to "SMS",
            "com.oneplus.mms" to "SMS",
            "com.sonyericsson.conversations" to "SMS",
            "com.android.mms" to "SMS",
            "com.huawei.ohos.mms" to "SMS",
            "com.asus.message" to "SMS",
            "com.lge.message" to "SMS",
            "com.asus.clock" to "CLOCK",
            "com.android.bbkclock" to "CLOCK",
            "com.sonyericsson.alarm" to "CLOCK",
            "com.asus.calendar" to "CALENDAR",
            "com.lge.calendar" to "CALENDAR",
            "com.google.android.dialer" to "PHONE",
            "com.samsung.android.dialer" to "PHONE",
            "com.android.incallui" to "PHONE",
            "com.coloros.dialer" to "PHONE",
            "com.bbk.dialer" to "PHONE",
            "com.oneplus.dialer" to "PHONE",
            "com.android.dialer" to "PHONE",
            "com.sonymobile.dialer" to "PHONE",
            "com.lge.dialer" to "PHONE",
            "com.asus.dialer" to "PHONE",
            "com.huawei.contacts" to "PHONE",
            "ru.sberbankmobile" to "BANKING",
            "com.idamob.tinkoff.android" to "BANKING",
            "ru.alfabank.mobile.android" to "BANKING",
            "ru.vtb24.mobilebanking.android" to "BANKING",
            "ru.gazprombank.android.mobilebank.app" to "BANKING",
            "ru.mkb.mobile" to "BANKING",
            "ru.raiffeisennews" to "BANKING",
            "ru.otpbank.mobile" to "BANKING",
            "ru.mts.money" to "BANKING",
            "ru.ozon.fintech.finance" to "BANKING",
            "ru.sovcomcard.halva.v1" to "BANKING",
            "com.huawei.calendar" to "CALENDAR",
            "com.hihonor.calendar" to "CALENDAR",
            "com.meizu.calendar" to "CALENDAR",
            "com.huawei.deskclock" to "CLOCK",
            "com.hihonor.deskclock" to "CLOCK",
            "com.miui.clock" to "CLOCK",
            "com.oplus.alarmclock" to "CLOCK",
            "com.huawei.message" to "SMS",
            "com.hihonor.message" to "SMS",
            "com.hihonor.contacts" to "PHONE",
            "com.motorola.dialer" to "PHONE",
            "com.miui.contacts" to "PHONE",
            "ru.pochtabank" to "BANKING",
            "ru.rosbank.android" to "BANKING",
            "ru.homecredit.mobile" to "BANKING",
            "ru.psb.app" to "BANKING",
            // Системный приёмник Cell Broadcast/WEA — публикует штормовые/эвакуационные оповещения
            // оператора как обычное Notification (в дополнение к полноэкранному алерту с сиреной).
            // См. EMERGENCY-оверрайд в NotificationClassifier: единственный тип, который не глушится
            // ни персонализацией, ни ручной коррекцией пользователя.
            "com.android.cellbroadcastreceiver" to "EMERGENCY",
            "com.google.android.cellbroadcastreceiver" to "EMERGENCY",
            "com.android.cellbroadcastservice" to "EMERGENCY",
            "com.google.android.cellbroadcastservice" to "EMERGENCY",
        )
        for ((packageName, appType) in defaults) {
            db.execSQL(
                "INSERT OR IGNORE INTO critical_packages (packageName, appType) VALUES (?, ?)",
                arrayOf(packageName, appType),
            )
        }
    }
}
