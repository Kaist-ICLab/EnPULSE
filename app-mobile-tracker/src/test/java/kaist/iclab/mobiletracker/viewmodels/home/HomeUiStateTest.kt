package kaist.iclab.mobiletracker.viewmodels.home

import kaist.iclab.mobiletracker.repository.WatchConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Unit tests for [HomeUiState] and the campaign period helpers of the Home screen.
 */
class HomeUiStateTest {

    @Test
    fun `default state has tracking inactive`() {
        val state = HomeUiState()
        assertFalse(state.isTrackingActive)
    }

    @Test
    fun `default state has no campaign info`() {
        val state = HomeUiState()
        assertNull(state.campaignName)
        assertNull(state.campaignDescription)
        assertNull(state.campaignStartDate)
        assertNull(state.campaignEndDate)
        assertNull(state.campaignProgress)
    }

    @Test
    fun `default watch status is DISCONNECTED`() {
        val state = HomeUiState()
        assertEquals(WatchConnectionStatus.DISCONNECTED, state.watchStatus)
    }

    @Test
    fun `default connected devices is empty`() {
        val state = HomeUiState()
        assertTrue(state.connectedDevices.isEmpty())
    }

    @Test
    fun `default userName is null`() {
        val state = HomeUiState()
        assertNull(state.userName)
    }

    @Test
    fun `copy preserves unmodified fields`() {
        val original = HomeUiState()
        val modified = original.copy(
            isTrackingActive = true,
            campaignName = "Pilot",
            userName = "Alice"
        )
        assertTrue(modified.isTrackingActive)
        assertEquals("Pilot", modified.campaignName)
        assertEquals("Alice", modified.userName)
        // Unchanged fields remain defaults
        assertNull(modified.campaignProgress)
        assertEquals(WatchConnectionStatus.DISCONNECTED, modified.watchStatus)
    }

    @Test
    fun `equality works for identical states`() {
        val a = HomeUiState(isTrackingActive = true, campaignName = "Pilot")
        val b = HomeUiState(isTrackingActive = true, campaignName = "Pilot")
        assertEquals(a, b)
    }

    @Test
    fun `inequality for different states`() {
        val a = HomeUiState(campaignName = "A")
        val b = HomeUiState(campaignName = "B")
        assertNotEquals(a, b)
    }

    @Test
    fun `parseCampaignDate accepts dates and timestamps`() {
        assertEquals(LocalDate.of(2026, 11, 11), parseCampaignDate("2026-11-11"))
        assertEquals(LocalDate.of(2026, 11, 11), parseCampaignDate("2026-11-11T09:00:00+09:00"))
        assertNull(parseCampaignDate(null))
        assertNull(parseCampaignDate(""))
        assertNull(parseCampaignDate("not a date"))
    }

    @Test
    fun `campaignProgress is the elapsed fraction clamped to 0 to 1`() {
        val start = LocalDate.of(2026, 11, 1)
        val end = LocalDate.of(2026, 11, 11)
        assertEquals(0.5f, campaignProgress(start, end, LocalDate.of(2026, 11, 6))!!, 0.0001f)
        assertEquals(0f, campaignProgress(start, end, LocalDate.of(2026, 10, 1))!!, 0.0001f)
        assertEquals(1f, campaignProgress(start, end, LocalDate.of(2026, 12, 1))!!, 0.0001f)
        assertNull(campaignProgress(null, end, start))
        assertNull(campaignProgress(start, null, start))
    }
}
