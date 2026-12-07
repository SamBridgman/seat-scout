package edu.bu.seatscout

import edu.bu.seatscout.data.SupabaseReportRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SupabaseReportRepositoryTest {
    private val area = StudyArea("42", "Study", "Library", "Silent", "Available")

    @Test fun failedUploadDoesNotSaveLocalReport() = runBlocking {
        val dao = FakeDao()
        val failure = IllegalStateException("Upload rejected")
        val repository = SupabaseReportRepository(dao) { _, _, _ -> throw failure }
        try {
            repository.save(area, Seats.FEW, Atmosphere.QUIET)
            fail("Expected upload failure")
        } catch (error: IllegalStateException) {
            assertSame(failure, error)
        }
        assertNull(dao.saved)
    }

    @Test fun localReportUsesConfirmedServerTimestamp() = runBlocking {
        val dao = FakeDao()
        val confirmed = Report(area.id, Seats.FEW, Atmosphere.QUIET, 123456789L)
        val repository = SupabaseReportRepository(dao) { _, _, _ ->
            assertNull(dao.saved)
            confirmed
        }
        repository.save(area, Seats.FEW, Atmosphere.QUIET)
        assertEquals(confirmed, dao.saved)
    }

    @Test fun refreshReplacesDeletedAndChangedCachedReports() = runBlocking {
        val dao = FakeDao()
        dao.save(Report("deleted", Seats.FULL, Atmosphere.NOISY, 1L))
        val updated = Report(area.id, Seats.FEW, Atmosphere.QUIET, 2L)
        val repository = SupabaseReportRepository(dao, download = { listOf(updated) })
        repository.refresh()
        assertEquals(listOf(updated), repository.reports.first())
    }

    @Test fun successfulEmptyRefreshClearsCache() = runBlocking {
        val dao = FakeDao()
        dao.save(Report(area.id, Seats.FEW, Atmosphere.QUIET, 1L))
        SupabaseReportRepository(dao, download = { emptyList() }).refresh()
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test fun failedRefreshPreservesCachedReports() = runBlocking {
        val dao = FakeDao()
        val previous = Report(area.id, Seats.FEW, Atmosphere.QUIET, 1L)
        dao.save(previous)
        val repository = SupabaseReportRepository(dao, download = { error("Offline") })
        try {
            repository.refresh()
            fail("Expected fetch failure")
        } catch (_: IllegalStateException) { }
        assertEquals(listOf(previous), dao.rows.value)
    }

    @Test fun inFlightRefreshCannotOverwriteNewSubmission() = runBlocking {
        val dao = FakeDao()
        val fetchStarted = CompletableDeferred<Unit>()
        val finishFetch = CompletableDeferred<Unit>()
        val old = Report(area.id, Seats.FULL, Atmosphere.NOISY, 1L)
        val confirmed = Report(area.id, Seats.MANY, Atmosphere.QUIET, 2L)
        val repository = SupabaseReportRepository(dao, download = {
            fetchStarted.complete(Unit)
            finishFetch.await()
            listOf(old)
        }, upload = { _, _, _ -> confirmed })
        val refresh = launch { repository.refresh() }
        fetchStarted.await()
        val save = launch { repository.save(area, Seats.MANY, Atmosphere.QUIET) }
        yield()
        assertFalse(save.isCompleted)
        finishFetch.complete(Unit)
        refresh.join()
        save.join()
        assertEquals(listOf(confirmed), dao.rows.value)
    }

    private class FakeDao : ReportDao {
        var saved: Report? = null
        val rows = MutableStateFlow<List<Report>>(emptyList())
        override fun observeReports() = rows
        override suspend fun clear() { rows.value = emptyList() }
        override suspend fun saveAll(reports: List<Report>) { reports.forEach { save(it) } }
        override suspend fun save(report: Report) {
            saved = report
            rows.value = rows.value.filterNot { it.areaId == report.areaId } + report
        }
    }
}
