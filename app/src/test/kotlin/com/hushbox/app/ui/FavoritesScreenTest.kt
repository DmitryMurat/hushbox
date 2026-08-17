package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import com.hushbox.app.R
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test

/**
 * [FavoritesScreen] — как [HistoryScreenTest], только пустое состояние по умолчанию.
 *
 * Раньше здесь был ещё один тест — "shows the notification once it is marked as favorite",
 * ожидавший появления карточки в списке через `composeRule.waitUntil(...)` после
 * `NotificationRepository.setFavorite`. Он был недетерминированно флейковым по той же причине,
 * что и аналогичный (уже удалённый) тест в [HistoryScreenTest] — см. подробное расследование в
 * его KDoc про `AndroidUiDispatcher` в `collectAsLazyPagingItems()` из paging-compose 3.5.1.
 *
 * Сходимость `PagingData` из [FavoritesViewModel.favoriteItems] теперь проверяется
 * детерминированно на уровне ViewModel — `androidx.paging.testing.asSnapshot()` в
 * [FavoritesViewModelTest] (тест `favoriteItems contains the notification once it is marked as
 * favorite`). Здесь остаётся только Compose-smoke-тест начального (пустого) состояния экрана.
 */
@HiltAndroidTest
class FavoritesScreenTest : HiltComposeScreenTest() {

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                FavoritesScreen()
            }
        }
    }

    @Test
    fun `shows the empty state when there are no favorites`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.favorites_empty)).assertIsDisplayed()
    }
}
