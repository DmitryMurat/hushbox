package com.hushbox.app.notification

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryPriorTest {

    @Test
    fun `noisy categories get a negative prior`() {
        assertEquals(-1.0, categoryPrior(ApplicationInfo.CATEGORY_SOCIAL), 0.0)
        assertEquals(-1.0, categoryPrior(ApplicationInfo.CATEGORY_GAME), 0.0)
        assertEquals(-1.0, categoryPrior(ApplicationInfo.CATEGORY_AUDIO), 0.0)
        assertEquals(-1.0, categoryPrior(ApplicationInfo.CATEGORY_VIDEO), 0.0)
        assertEquals(-1.0, categoryPrior(ApplicationInfo.CATEGORY_IMAGE), 0.0)
        assertEquals(-1.0, categoryPrior(ApplicationInfo.CATEGORY_NEWS), 0.0)
    }

    @Test
    fun `important categories get a positive prior`() {
        assertEquals(1.0, categoryPrior(ApplicationInfo.CATEGORY_PRODUCTIVITY), 0.0)
        assertEquals(1.0, categoryPrior(ApplicationInfo.CATEGORY_MAPS), 0.0)
        assertEquals(1.0, categoryPrior(ApplicationInfo.CATEGORY_ACCESSIBILITY), 0.0)
    }

    @Test
    fun `undefined or unknown category is neutral`() {
        assertEquals(0.0, categoryPrior(ApplicationInfo.CATEGORY_UNDEFINED), 0.0)
        assertEquals(0.0, categoryPrior(null), 0.0)
    }

    @Test
    fun `a category not in either bucket falls back to neutral`() {
        // An arbitrary int not covered by any listed category (e.g. a future OS category)
        // must not crash and must default to neutral rather than accidentally landing in a bucket.
        assertEquals(0.0, categoryPrior(9999), 0.0)
    }
}
