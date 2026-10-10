package com.hushbox.app.data.repository

import com.hushbox.app.data.local.CriticalPackageDao
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.notification.CriticalAppType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Жёсткий CRITICAL-оверрайд по пакету (календари/SMS/телефон/банки/аутентификаторы) — см. [CriticalPackageEntity].
 * Часы обрабатываются отдельно через [isClockPackage] — их уведомления всегда SYSTEM, а не CRITICAL.
 * Emergency (Cell Broadcast/WEA) — отдельно через [isEmergencyPackage]: это единственный тип, который
 * должен побеждать даже ручную коррекцию пользователя, см. [com.hushbox.app.notification.NotificationClassifier]. */
interface CriticalPackageRepository {
    /** Тип пакета из `critical_packages`, или null если пакета нет в таблице. */
    suspend fun lookup(packageName: String?): CriticalAppType?
    /**
     * Синхронный lookup по уже прогретому кэшу — для binder-потока (peek hide).
     * Пока кэш не прогрет ([ensureCacheLoaded]), возвращает null.
     */
    fun cachedLookup(packageName: String?): CriticalAppType?
    /** false, пока [ensureCacheLoaded] не отработал: cachedLookup тогда неотличим от «пакета нет». */
    fun isCacheReady(): Boolean
    /** Прогрев кэша до первого [lookup] / binder-peek. */
    suspend fun ensureCacheLoaded()
    suspend fun isCriticalPackage(packageName: String?): Boolean
    suspend fun isClockPackage(packageName: String?): Boolean
    suspend fun isEmergencyPackage(packageName: String?): Boolean
    fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>>
}

/**
 * Список редко меняется (десяток-другой предустановленных пакетов, засеянных миграцией) и в рантайме
 * приложения вообще не пишется — единственная точка записи в `critical_packages` сейчас это
 * SQL-миграция схемы, а не код репозитория. Поэтому кэш здесь — простейший вариант: ленивая
 * однократная загрузка на первое обращение, без write-through (писать некуда) и без риска
 * устаревания (писателя, который мог бы разойтись с кэшем, не существует).
 */
@Singleton
class CriticalPackageRepositoryImpl @Inject constructor(
    private val criticalPackageDao: CriticalPackageDao,
) : CriticalPackageRepository {

    @Volatile private var cache: Map<String, CriticalAppType>? = null

    private suspend fun byPackage(): Map<String, CriticalAppType> =
        cache ?: criticalPackageDao.observeAll().first()
            .associate { it.packageName to it.appType }
            .also { cache = it }

    override fun cachedLookup(packageName: String?): CriticalAppType? =
        packageName?.let { cache?.get(it) }

    override fun isCacheReady(): Boolean = cache != null

    /** Прогрев [cache] до первого suspend-[lookup] — вызывается из фонового старта приложения. */
    override suspend fun ensureCacheLoaded() {
        byPackage()
    }

    override suspend fun lookup(packageName: String?): CriticalAppType? =
        packageName?.let { byPackage()[it] }

    override suspend fun isCriticalPackage(packageName: String?): Boolean =
        lookup(packageName) != null

    override suspend fun isClockPackage(packageName: String?): Boolean =
        lookup(packageName) == CriticalAppType.CLOCK

    override suspend fun isEmergencyPackage(packageName: String?): Boolean =
        lookup(packageName) == CriticalAppType.EMERGENCY

    override fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>> = criticalPackageDao.observeAll()
}
