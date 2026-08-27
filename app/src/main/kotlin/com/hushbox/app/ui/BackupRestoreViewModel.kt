package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import com.hushbox.app.backup.BackupSnapshotRunner
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * Тонкая обёртка над [BackupSnapshotRunner] для экрана-гейта в [MainActivity] — просит пользователя
 * ввести код резервного копирования, если при старте найден зашифрованный локальный снапшот, но
 * расшифровать его локальным Keystore-кэшем не удалось (типичный случай — переустановка).
 */
@HiltViewModel
class BackupRestoreViewModel @Inject constructor(
    private val backupSnapshotRunner: BackupSnapshotRunner,
) : ViewModel() {

    /** Не-null, пока нужно показывать экран ввода кода — см. [BackupSnapshotRunner.needsRestoreCode]. */
    val needsRestoreCode: StateFlow<ByteArray?> = backupSnapshotRunner.needsRestoreCode

    suspend fun verifyCode(code: String): Boolean = backupSnapshotRunner.verifyRestoreCode(code)

    fun skip() = backupSnapshotRunner.skipRestoreCode()
}
