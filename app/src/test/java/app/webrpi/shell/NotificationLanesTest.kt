package app.webrpi.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationLanesTest {
    @Test fun `clear all keeps only the standing watch lane`() {
        val surviving = NotificationLane.entries.filter { it.survivesClearAll }
        assertEquals(listOf(NotificationLane.WATCH), surviving)
        assertTrue(NotificationLane.WATCH.standing)
        for (lane in NotificationLane.entries - NotificationLane.WATCH) {
            assertFalse("$lane must stay clearable", lane.standing)
            assertFalse("$lane must not survive Clear all", lane.survivesClearAll)
        }
    }

    @Test fun `every lane is explicitly grouped so the system cannot auto-bundle it`() {
        for (lane in NotificationLane.entries) {
            assertTrue("$lane must have an explicit group key", lane.groupKey.isNotBlank())
            assertFalse("$lane must opt out of auto bundling", lane.canBeAutoGrouped)
            assertTrue("$lane key must be package scoped", lane.groupKey.startsWith("app.webrpi.shell."))
        }
    }

    @Test fun `event lanes are timed notices while the watch lane stands`() {
        assertEquals(0L, NotificationLane.WATCH.eventTimeoutMs)
        for (lane in NotificationLane.entries - NotificationLane.WATCH) {
            assertTrue("$lane event notices must expire", lane.eventTimeoutMs > 0L)
        }
    }

    @Test fun `lanes never share a group key`() {
        val keys = NotificationLane.entries.map { it.groupKey }
        assertEquals(keys.size, keys.toSet().size)
    }
}
