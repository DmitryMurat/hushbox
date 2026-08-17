package com.hushbox.app.ui

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.hushbox.app.test.HiltTestActivity
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Общий boilerplate для Compose-тестов экранов на Hilt + Robolectric: подключает
 * [HiltAndroidRule] и [composeRule], инжектит зависимости перед каждым тестом.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
abstract class HiltComposeScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Before
    fun injectHilt() {
        hiltRule.inject()
    }

    protected fun string(resId: Int, vararg args: Any): String = composeRule.activity.getString(resId, *args)
}
