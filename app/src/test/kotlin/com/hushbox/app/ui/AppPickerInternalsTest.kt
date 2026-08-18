package com.hushbox.app.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.R
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** [rememberFilteredSortedApps]/[AppRowsList] — общий движок фильтрации/сортировки/списка,
 * вынесенный из [AppPicker] и переиспользуемый [NotificationFilterBar]. */
@HiltAndroidTest
class AppPickerInternalsTest : HiltComposeScreenTest() {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `filters case-insensitively by label, not by package name`() {
        val apple = installApp("com.unit.test.pkg.one", label = "Apple")
        val banana = installApp("com.unit.test.pkg.two", label = "Banana")

        composeRule.setContent {
            HushboxTheme {
                val result = rememberFilteredSortedApps(listOf(apple, banana), "APP")
                Text(result.joinToString(","))
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(apple).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(apple).assertIsDisplayed()
    }

    @Test
    fun `sorts the result by label, not by package name`() {
        val zebraPackage = installApp("com.unit.test.zzz", label = "Apple")
        val applePackage = installApp("com.unit.test.aaa", label = "Zebra")
        // zebraPackage резолвится в лейбл "Apple", applePackage — в "Zebra", поэтому по лейблу
        // zebraPackage должен идти первым, хотя по имени пакета порядок обратный.
        val expected = "$zebraPackage,$applePackage"

        composeRule.setContent {
            HushboxTheme {
                val result = rememberFilteredSortedApps(listOf(zebraPackage, applePackage), "")
                Text(result.joinToString(","))
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(expected).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(expected).assertIsDisplayed()
    }

    @Test
    fun `AppRowsList shows the empty state when nothing matches the query`() {
        composeRule.setContent {
            HushboxTheme {
                AppRowsList(apps = emptyList(), maxHeight = 200.dp) { packageName, itemModifier ->
                    Text(packageName, modifier = itemModifier)
                }
            }
        }

        composeRule.onNodeWithText(string(R.string.nothing_found)).assertIsDisplayed()
    }

    @Test
    fun `rememberFilteredSortedApps does not crash on an empty app list and yields the empty state`() {
        composeRule.setContent {
            HushboxTheme {
                val result = rememberFilteredSortedApps(emptyList(), "")
                AppRowsList(apps = result, maxHeight = 200.dp) { packageName, itemModifier ->
                    Text(packageName, modifier = itemModifier)
                }
            }
        }

        composeRule.onNodeWithText(string(R.string.nothing_found)).assertIsDisplayed()
    }

    @Test
    fun `a label already resolved in AppIconCache is picked up immediately via the peekLabel fallback`() {
        val zebraPackage = installApp("com.unit.test.prewarmed.zzz", label = "Apple")
        val applePackage = installApp("com.unit.test.prewarmed.aaa", label = "Zebra")
        // Имитируем, что лейблы уже были зарезолвлены где-то в другом месте приложения —
        // тогда результат должен быть корректным сразу, ещё до отработки LaunchedEffect
        // внутри rememberFilteredSortedApps, за счёт фолбэка на AppIconCache.peekLabel.
        runBlocking {
            AppIconCache.label(context, zebraPackage)
            AppIconCache.label(context, applePackage)
        }
        val expected = "$zebraPackage,$applePackage"

        composeRule.setContent {
            HushboxTheme {
                val result = rememberFilteredSortedApps(listOf(zebraPackage, applePackage), "")
                Text(result.joinToString(","))
            }
        }

        composeRule.onNodeWithText(expected).assertIsDisplayed()
    }

    private fun installApp(packageName: String, label: String): String {
        val appInfo = ApplicationInfo().apply {
            this.packageName = packageName
            nonLocalizedLabel = label
        }
        val packageInfo = PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = appInfo
        }
        shadowOf(context.packageManager).installPackage(packageInfo)
        return packageName
    }
}
