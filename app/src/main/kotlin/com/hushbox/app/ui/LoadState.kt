package com.hushbox.app.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Отличает "поток ещё не выдал первое значение" от "выдал значение, и оно пустое" — без этого
 * различия combine(...).stateIn(..., initialValue = <пустой сентинел>) на первом кадре
 * неотличим от "данных действительно нет", и экран на мгновение показывает заглушку "нет
 * данных" до прихода реальной первой эмиссии.
 */
sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Loaded<T>(val value: T) : LoadState<T>
}

fun <T> LoadState<T>.valueOrNull(): T? = (this as? LoadState.Loaded)?.value

inline fun <T, R> LoadState<T>.map(transform: (T) -> R): LoadState<R> = when (this) {
    LoadState.Loading -> LoadState.Loading
    is LoadState.Loaded -> LoadState.Loaded(transform(value))
}

fun <T> Flow<T>.stateInLoadable(
    scope: CoroutineScope,
    started: SharingStarted = SharingStarted.WhileSubscribed(5_000),
): StateFlow<LoadState<T>> = map<T, LoadState<T>> { LoadState.Loaded(it) }
    .stateIn(scope, started, LoadState.Loading)
