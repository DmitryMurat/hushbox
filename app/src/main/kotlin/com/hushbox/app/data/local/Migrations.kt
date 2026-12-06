package com.hushbox.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.hushbox.app.notification.NotificationTemplateFingerprint

/**
 * Явные миграции схемы БД. История версий 3..30 (первые ~27 миграций разработки) схлопнута —
 * ни одна установка приложения за пределами устройств разработчика никогда не существовала, поэтому
 * не было причин тащить длинный migration-path с нуля в первый публичный релиз. Ныне единственная
 * миграция [MIGRATION_30_31] — реальный переход, через который уже прошли существующие
 * install'ы разработчика (version 30 → 31), поэтому она сохранена как есть.
 *
 * При любом дальнейшем изменении сущностей в этой БД (добавление/удаление колонки, новая таблица
 * и т.п.) нужно поднять version в AppDatabase и добавить сюда Migration с SQL, переносящим
 * сохранённые оповещения и связанные данные в новую структуру — не полагаться на
 * fallbackToDestructiveMigration.
 */
object Migrations {
    /**
     * `app_whitelist_rules`/`app_blacklist_rules` были физически раздельными таблицами с почти
     * идентичной структурой — объединяем их в одну `app_rules` с дискриминатором `kind`
     * (`WHITELIST`/`BLACKLIST`, см. [RuleKind]), чтобы убрать дублирование DAO/репозиториев/ViewModel
     * на уровне кода. `priority` у перенесённых BLACKLIST-строк — просто заполнитель `'IMPORTANT'`
     * (у `app_blacklist_rules` такого столбца не было вовсе): для BLACKLIST-правил это поле не
     * используется, правило только скрывает уведомление. Пересоздание не нужно — таблица создаётся
     * заново под новым именем, старые таблицы просто дропаются после переноса данных.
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

    /**
     * Добавляет `notifications.scoreAfter` — вес, зафиксированный сразу после последнего действия
     * пользователя над уведомлением (open/dismiss, перенос между IMPORTANT и LOW), в дополнение к
     * `score`, фиксируемому на момент постановки (см. [NotificationEntity]).
     */
    val MIGRATION_31_32: Migration = object : Migration(31, 32) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN scoreAfter REAL")
        }
    }

    /**
     * Добавляет `notifications.snoozedUntil` — момент (epoch millis), на который уведомление
     * отложено через пункт меню «Отложить уведомление» (см. [NotificationEntity]).
     */
    val MIGRATION_32_33: Migration = object : Migration(32, 33) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN snoozedUntil INTEGER")
        }
    }

    /**
     * Добавляет `notifications.attachmentPath` — путь к сохранённому превью изображения-вложения,
     * извлечённому из extras уведомления (см. [com.hushbox.app.notification.NotificationAttachmentExtractor]
     * и [NotificationEntity.attachmentPath]).
     */
    val MIGRATION_33_34: Migration = object : Migration(33, 34) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN attachmentPath TEXT")
        }
    }

    /**
     * Добавляет составной индекс `(isFavorite, postedAt)` — без него `pagingSourceFavorites`
     * (см. [NotificationDao]) делал полный скан таблицы по `isFavorite = 1` перед сортировкой по
     * `postedAt`, единственная из частых фильтр-комбинаций без индекса (`packageName, postedAt`
     * уже был).
     */
    val MIGRATION_34_35: Migration = object : Migration(34, 35) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_notifications_isFavorite_postedAt " +
                    "ON notifications(isFavorite, postedAt)",
            )
        }
    }

    /**
     * Добавляет `notification_events.ruleId` — id сработавшего [AppRuleEntity] (whitelist или
     * blacklist), если уведомление подпало под правило при ингестии (см.
     * [com.hushbox.app.notification.NotificationIngestionUseCase.ingest]) — основа для дашборда
     * «Эффективность правил» на экране «Статистика».
     */
    val MIGRATION_35_36: Migration = object : Migration(35, 36) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notification_events ADD COLUMN ruleId INTEGER")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_notification_events_ruleId_timestamp " +
                    "ON notification_events(ruleId, timestamp)",
            )
        }
    }

    /**
     * Добавляет `notifications.queuedForQuietMode` — флаг важного (Priority.IMPORTANT) уведомления,
     * приглушённого тихим режимом при включённой настройке «Важные уведомления» (см.
     * [com.hushbox.app.notification.NotificationIngestionUseCase.ingest]); по нему
     * [com.hushbox.app.notification.QueuedImportantNotifier] находит накопленные уведомления, когда
     * тихий режим заканчивается, и репостит их.
     */
    val MIGRATION_36_37: Migration = object : Migration(36, 37) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN queuedForQuietMode INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * Добавляет `app_rules.isNegated` — инверсия текстового условия правила (`textPattern`):
     * при `true` правило матчится, когда подстрока НЕ найдена (см. [com.hushbox.app.data.repository.matchesTextPattern]).
     */
    val MIGRATION_37_38: Migration = object : Migration(37, 38) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE app_rules ADD COLUMN isNegated INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * Шаблонный слой персонализации: `templateId`/`templatePreview` на признаках и таблица
     * `content_affinity` (пакет+канал+отпечаток текста). Старые строки признаков остаются с NULL —
     * отпечаток появится у новых уведомлений.
     */
    val MIGRATION_38_39: Migration = object : Migration(38, 39) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notification_features ADD COLUMN templateId TEXT")
            db.execSQL("ALTER TABLE notification_features ADD COLUMN templatePreview TEXT")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_notification_features_channelId_templateId " +
                    "ON notification_features(channelId, templateId)",
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS content_affinity (
                    packageName TEXT NOT NULL,
                    channelId TEXT NOT NULL,
                    templateId TEXT NOT NULL,
                    preview TEXT NOT NULL,
                    opens REAL NOT NULL,
                    dismissals REAL NOT NULL,
                    score REAL NOT NULL,
                    updatedAt INTEGER NOT NULL,
                    PRIMARY KEY(packageName, channelId, templateId)
                )
                """.trimIndent(),
            )
        }
    }

    /**
     * Добавляет `notifications.classifiedPriority` — итоговый приоритет (Hidden/Important/Critical/
     * System) на момент постановки и после ручной коррекции. Бэкап существующих строк повторяет
     * оверрайды, которые есть в таблицах: system, correctedPriority, hasSensitiveKeyword,
     * isCallOrAlarmCategory, critical_packages (кроме CLOCK). Правила с textPattern в SQL не
     * воспроизводим — новые строки пишут колонку при ingest.
     */
    val MIGRATION_39_40: Migration = object : Migration(39, 40) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN classifiedPriority TEXT")
            db.execSQL(
                """
                UPDATE notifications SET classifiedPriority = CASE
                    WHEN isSystem = 1 THEN 'SYSTEM'
                    WHEN correctedPriority IS NOT NULL THEN correctedPriority
                    WHEN EXISTS (
                        SELECT 1 FROM notification_features f
                        WHERE f.notificationId = notifications.id
                          AND (f.hasSensitiveKeyword = 1 OR f.isCallOrAlarmCategory = 1)
                    ) THEN 'CRITICAL'
                    WHEN EXISTS (
                        SELECT 1 FROM critical_packages cp
                        WHERE cp.packageName = notifications.packageName
                          AND cp.appType != 'CLOCK'
                    ) THEN 'CRITICAL'
                    WHEN score IS NOT NULL AND score < 0.5 THEN 'LOW'
                    ELSE 'IMPORTANT'
                END
                """.trimIndent(),
            )
        }
    }

    /**
     * Досев `critical_packages`: новые банки/платёжные приложения и дефолтные OEM-пакеты
     * звонилок/SMS/календарей. Схема таблиц не меняется — миграция нужна, чтобы `INSERT OR IGNORE`
     * из [seedDefaultCriticalPackages] отработал на уже существующих установках (Callback.onCreate
     * срабатывает только на свежей БД).
     */
    val MIGRATION_40_41: Migration = object : Migration(40, 41) {
        override fun migrate(db: SupportSQLiteDatabase) {
            seedDefaultCriticalPackages(db)
        }
    }

    /** Досев аутентификаторов (`AUTH`). Схема не меняется — как [MIGRATION_40_41]. */
    val MIGRATION_41_42: Migration = object : Migration(41, 42) {
        override fun migrate(db: SupportSQLiteDatabase) {
            seedDefaultCriticalPackages(db)
        }
    }

    /**
     * Пересчёт `templateId`/`templatePreview`: в отпечаток теперь входят дни недели, месяцы
     * и относительные даты, а не только цифры. Без backfill старые карточки Ozon-выдачи
     * остались бы с хешами «до воскресенья, # сентября» и не склеились бы с новыми.
     * `content_affinity` сбрасывается — [com.hushbox.app.notification.ContentTemplatePromoter]
     * заново сидирует шаблоны из истории при следующем совпадении.
     */
    val MIGRATION_42_43: Migration = object : Migration(42, 43) {
        override fun migrate(db: SupportSQLiteDatabase) {
            recomputeTemplateFingerprints(db)
        }
    }

    /**
     * Английские дни недели, месяцы и today/tomorrow/yesterday в том же отпечатке.
     * Установки, уже прошедшие 42→43 с только русской нормализацией, иначе не
     * склеили бы «Sunday, September 20» с «Monday, October 3».
     */
    val MIGRATION_43_44: Migration = object : Migration(43, 44) {
        override fun migrate(db: SupportSQLiteDatabase) {
            recomputeTemplateFingerprints(db)
        }
    }

    /** Affinity по отправителю SMS (title) — слой вместо channel app_affinity при soft SMS. */
    val MIGRATION_44_45: Migration = object : Migration(44, 45) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS sender_affinity (
                    packageName TEXT NOT NULL,
                    channelId TEXT NOT NULL,
                    senderId TEXT NOT NULL,
                    opens REAL NOT NULL,
                    dismissals REAL NOT NULL,
                    score REAL NOT NULL,
                    updatedAt INTEGER NOT NULL,
                    PRIMARY KEY(packageName, channelId, senderId)
                )
                """.trimIndent(),
            )
        }
    }

    /**
     * Ranking.hasSensitiveContent: текст слушателю уже подменён, оригинал только в шторке.
     * Старые строки — 0, оверрайд включается только у новых ingest.
     */
    val MIGRATION_45_46: Migration = object : Migration(45, 46) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE notification_features ADD COLUMN systemRedactedSensitive INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    /**
     * Пересчёт `templateId`/`templatePreview`: фрагмент в кавычках с достаточным каркасом
     * снаружи теперь один слот. Без backfill «объявление «Диван»» и «объявление «iPhone»»
     * остались бы разными хешами. `content_affinity` сбрасывается — промоутер заново
     * сидирует шаблоны из истории при следующем совпадении.
     */
    val MIGRATION_46_47: Migration = object : Migration(46, 47) {
        override fun migrate(db: SupportSQLiteDatabase) {
            recomputeTemplateFingerprints(db)
        }
    }

    /**
     * Досев `critical_packages`: недостающие пакеты топ-20 банков (НСПК) и доп. OEM.
     * Схема не меняется — как [MIGRATION_40_41].
     */
    val MIGRATION_47_48: Migration = object : Migration(47, 48) {
        override fun migrate(db: SupportSQLiteDatabase) {
            seedDefaultCriticalPackages(db)
        }
    }

    /** Рейтинговое скрытие, которое ещё можно вернуть в шторку до смены суток. */
    val MIGRATION_48_49: Migration = object : Migration(48, 49) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE notifications ADD COLUMN ratingSnoozed INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(
        MIGRATION_30_31,
        MIGRATION_31_32,
        MIGRATION_32_33,
        MIGRATION_33_34,
        MIGRATION_34_35,
        MIGRATION_35_36,
        MIGRATION_36_37,
        MIGRATION_37_38,
        MIGRATION_38_39,
        MIGRATION_39_40,
        MIGRATION_40_41,
        MIGRATION_41_42,
        MIGRATION_42_43,
        MIGRATION_43_44,
        MIGRATION_44_45,
        MIGRATION_45_46,
        MIGRATION_46_47,
        MIGRATION_47_48,
        MIGRATION_48_49,
    )

    /**
     * Пересчитывает отпечатки по сохранённым title/text и чистит шаблонный affinity.
     * Схема не меняется — как [MIGRATION_40_41], но данные шаблонного слоя должны
     * соответствовать актуальному [NotificationTemplateFingerprint].
     */
    fun recomputeTemplateFingerprints(db: SupportSQLiteDatabase) {
        val cursor = db.query(
            """
            SELECT f.notificationId, n.title, n.text
            FROM notification_features f
            INNER JOIN notifications n ON n.id = f.notificationId
            """.trimIndent(),
        )
        cursor.use {
            while (it.moveToNext()) {
                val notificationId = it.getLong(0)
                val title = if (it.isNull(1)) null else it.getString(1)
                val text = if (it.isNull(2)) null else it.getString(2)
                val fingerprint = NotificationTemplateFingerprint.from(title, text)
                db.execSQL(
                    "UPDATE notification_features SET templateId = ?, templatePreview = ? WHERE notificationId = ?",
                    arrayOf<Any>(fingerprint.templateId, fingerprint.preview, notificationId),
                )
            }
        }
        db.execSQL("DELETE FROM content_affinity")
    }

    /**
     * Дефолтные строки `critical_packages` — используется и при апгрейде через будущие миграции, и
     * из `RoomDatabase.Callback.onCreate` в [com.hushbox.app.di.DatabaseModule] (свежая установка —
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
            // ColorOS 12+ / OxygenOS: пакеты уехали с com.coloros.* / com.oneplus.* на com.oplus.*.
            "com.oplus.calendar" to "CALENDAR",
            "com.oplus.dialer" to "PHONE",
            "com.oplus.mms" to "SMS",
            "com.coloros.mms" to "SMS",
            // AOSP Messaging (Motorola, Nokia/HMD, кастомные прошивки) — не путать с com.android.mms.
            "com.android.messaging" to "SMS",
            "com.motorola.messaging" to "SMS",
            // Xiaomi/HyperOS Phone (контакты+звонилка) и Samsung InCallUI (пропущенные звонки).
            "com.android.contacts" to "PHONE",
            "com.samsung.android.incallui" to "PHONE",
            "org.codeaurora.dialer" to "PHONE",
            // Актуальные пакеты банков, у которых в сиде остался старый id (RuStore уже 404).
            "ru.lewis.dbo" to "BANKING",
            "ru.homecredit.mycredit" to "BANKING",
            // Крупный ритейл и финтех, которых не было в исходном списке.
            "ru.rshb.dbo" to "BANKING",
            "ru.yoo.money" to "BANKING",
            "com.yandex.bank" to "BANKING",
            "ru.akbars.mobile" to "BANKING",
            "ru.bankuralsib.mb.android" to "BANKING",
            "ru.bspb" to "BANKING",
            "ru.wildberries.bank" to "BANKING",
            "ru.simpls.brs2.mobbank" to "BANKING",
            "cz.bsc.rc" to "BANKING",
            "com.bank.domrf.v2" to "BANKING",
            "ru.skbbank.ib" to "BANKING",
            "com.openbank" to "BANKING",
            "cb.ibank" to "BANKING",
            "com.bankffin.portfolio" to "BANKING",
            "ru.mts.bank" to "BANKING",
            // Бизнес-банки.
            "ru.sberbank_sbbol" to "BANKING",
            "ru.tinkoff.sme" to "BANKING",
            "ru.alfabank.oavdo.amc" to "BANKING",
            "ru.zhuck.webapp" to "BANKING",
            "modulbank.ru.app" to "BANKING",
            "wildberries.business" to "BANKING",
            "ru.bspb.b2b" to "BANKING",
            "ru.mtsbank.dbosme" to "BANKING",
            "ru.ubrr.corporate" to "BANKING",
            // Платёжные приложения: пуши об оплате по критичности как у банка.
            "ru.nspk.sbpay" to "BANKING",
            "ru.nspk.mirpay" to "BANKING",
            // Топ-20 по активам (окт. 2026): только недостающие/обновлённые пакеты из НСПК.
            // Остальные из топа уже выше (Сбер, ВТБ, ГПБ, Альфа, РСХБ, Т-Банк, МКБ, …).
            "logo.com.mbanking" to "BANKING", // ПСБ — актуальный пакет (старый ru.psb.app оставляем)
            "com.bssys.roscapretail" to "BANKING", // ДОМ.РФ — пакет из НСПК (рядом com.bank.domrf.v2)
            "com.bssys.novikomretail" to "BANKING", // Новиком
            "ru.artsofte.russiafl" to "BANKING", // Банк «Россия»
            "com.bifit.nrb" to "BANKING", // Национальный резервный банк
            "ru.unicredit.android" to "BANKING", // ЮниКредит
            // Доп. OEM-дефолты: Transsion/TECNO и альтернативный Google Dialer.
            "com.transsion.calendar" to "CALENDAR",
            "com.transsion.deskclock" to "CLOCK",
            "com.tecno.dialer" to "PHONE",
            "com.tecno.contacts" to "PHONE",
            "com.google.android.apps.dialer" to "PHONE",

            // Аутентификаторы: push-to-approve и TOTP. Не менеджеры паролей — у тех слишком много
            // промо и служебного шума, SMS-OTP и так ловится regex'ом.
            "com.google.android.apps.authenticator2" to "AUTH",
            "com.azure.authenticator" to "AUTH",
            "com.authy.authy" to "AUTH",
            "ru.yandex.key" to "AUTH",
            "com.beemdevelopment.aegis" to "AUTH",
            "com.twofasapp" to "AUTH",
            "com.duosecurity.duomobile" to "AUTH",
            "com.okta.android.auth" to "AUTH",
            "com.bitwarden.authenticator" to "AUTH",
            "proton.android.authenticator" to "AUTH",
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
