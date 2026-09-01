package com.hushbox.app.data.local

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ContentAffinityDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var dao: ContentAffinityDao

    @Before
    fun setUp() {
        database = createInMemoryTestDatabase()
        dao = database.contentAffinityDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `find returns null before a template is promoted`() = runTest {
        assertNull(dao.find("ru.ozon.app.android", "push", "tpl-nps"))
    }

    @Test
    fun `incrementDismiss creates a row for a first tracked dismissal`() = runTest {
        dao.incrementDismiss("ru.ozon.app.android", "push", "tpl-nps", "вам понравился заказ?", timestamp = 1_000)

        val stored = dao.find("ru.ozon.app.android", "push", "tpl-nps")
        assertEquals(0.0, stored?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.score ?: -1.0, 0.0001)
        assertEquals("вам понравился заказ?", stored?.preview)
    }

    @Test
    fun `templates are tracked independently inside the same channel`() = runTest {
        dao.incrementOpen("ru.ozon.app.android", "push", "tpl-paid", "заказ №# оплачен", timestamp = 1_000)
        dao.incrementDismiss("ru.ozon.app.android", "push", "tpl-nps", "вам понравился заказ?", timestamp = 1_000)

        assertEquals(1.0, dao.find("ru.ozon.app.android", "push", "tpl-paid")?.score ?: -1.0, 0.0001)
        assertEquals(0.0, dao.find("ru.ozon.app.android", "push", "tpl-nps")?.score ?: -1.0, 0.0001)
    }

    @Test
    fun `deleteFor removes only the matching template row`() = runTest {
        dao.incrementOpen("ru.ozon.app.android", "push", "tpl-paid", "заказ №# оплачен", timestamp = 1_000)
        dao.incrementDismiss("ru.ozon.app.android", "push", "tpl-nps", "вам понравился заказ?", timestamp = 1_000)

        dao.deleteFor("ru.ozon.app.android", "push", "tpl-nps")

        assertNull(dao.find("ru.ozon.app.android", "push", "tpl-nps"))
        assertEquals(1.0, dao.find("ru.ozon.app.android", "push", "tpl-paid")?.opens ?: -1.0, 0.0001)
    }

    @Test
    fun `deleteSingletonsOlderThan removes one-event rows and keeps accumulated ones`() = runTest {
        dao.incrementDismiss("ru.ozon.app.android", "push", "tpl-once", "ок", timestamp = 1_000)
        dao.incrementDismiss("ru.ozon.app.android", "push", "tpl-nps", "вам понравился заказ?", timestamp = 1_000)
        dao.incrementDismiss("ru.ozon.app.android", "push", "tpl-nps", "вам понравился заказ?", timestamp = 2_000)

        dao.deleteSingletonsOlderThan(threshold = 3_000)

        assertNull(dao.find("ru.ozon.app.android", "push", "tpl-once"))
        assertEquals(2.0, dao.find("ru.ozon.app.android", "push", "tpl-nps")?.dismissals ?: -1.0, 0.0001)
    }
}
