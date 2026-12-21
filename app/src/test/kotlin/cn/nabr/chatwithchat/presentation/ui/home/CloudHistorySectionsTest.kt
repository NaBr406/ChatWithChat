package cn.nabr.chatwithchat.presentation.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class CloudHistorySectionsTest {
    @Test
    fun keepsArchivedThreadsSeparateFromActiveThreads() {
        val entries = listOf(
            CloudHistoryEntry("active-1", "Active", archived = false, running = false),
            CloudHistoryEntry("archived-1", "Archived", archived = true, running = false),
            CloudHistoryEntry("active-2", "Running", archived = false, running = true)
        )

        val sections = entries.sections()

        assertEquals(listOf("active-1", "active-2"), sections.active.map { it.id })
        assertEquals(listOf("archived-1"), sections.archived.map { it.id })
    }
}
