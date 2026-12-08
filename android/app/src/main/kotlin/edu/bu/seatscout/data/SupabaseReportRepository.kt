package edu.bu.seatscout.data

import edu.bu.seatscout.Atmosphere
import edu.bu.seatscout.Report
import edu.bu.seatscout.ReportDao
import edu.bu.seatscout.ReportRepository
import edu.bu.seatscout.Seats
import edu.bu.seatscout.StudyArea
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal class SupabaseReportRepository(
    private val dao: ReportDao,
    private val download: suspend () -> List<Report> = ::fetchReports,
    private val upload: suspend (StudyArea, Seats, Atmosphere) -> Report = ::uploadReport
) : ReportRepository {
    private val mutations = Mutex()

    // The UI always reads Room. Successful fetches replace this user's cache.
    override val reports = dao.observeReports()

    // Upsert to Supabase first, then cache the confirmed report; serialize with refreshes.
    override suspend fun save(area: StudyArea, seats: Seats, atmosphere: Atmosphere) {
        mutations.withLock {
            val confirmed = upload(area, seats, atmosphere)
            dao.save(confirmed)
        }
    }

    // Replace Room with the server results atomically; failed downloads leave the cache intact.
    override suspend fun refresh() {
        mutations.withLock {
            // Fetch everything before changing Room; failures preserve the cache.
            dao.replaceAll(download())
        }
    }

}

// Restore the saved Auth session or sign in anonymously, then return the client and user ID.
private suspend fun signedInClient(): Pair<SupabaseClient, String> {
    val client = SupabaseProvider.client
    client.auth.awaitInitialization()
    if (client.auth.currentSessionOrNull() == null) client.auth.signInAnonymously()
    val userId = checkNotNull(client.auth.currentUserOrNull()) {
        "Anonymous sign-in did not create a user."
    }.id
    return client to userId
}

// Fetch every page of the current user's reports from Supabase for cache reconciliation.
private suspend fun fetchReports(): List<Report> {
    val (client, userId) = signedInClient()
    val reports = mutableListOf<Report>()
    var offset = 0L
    val pageSize = 500L
    do {
        val page = client.from("reports").select {
            filter { eq("user_id", userId) }
            order("area_id", Order.ASCENDING)
            range(offset..offset + pageSize - 1)
        }.decodeList<ReportRow>()
        reports += page.map { it.toReport() }
        offset += page.size
    } while (page.size == pageSize.toInt())
    return reports
}

// Upsert by user_id and area_id, returning the saved values and server-generated timestamp.
private suspend fun uploadReport(area: StudyArea, seats: Seats, atmosphere: Atmosphere): Report {
    val (client, userId) = signedInClient()
    val row = client.from("reports").upsert(
        ReportWrite(userId, area.id, seats.name, atmosphere.name)
    ) {
        onConflict = "user_id,area_id"
        select()
    }.decodeSingle<ReportRow>()
    return row.toReport()
}

@Serializable
private data class ReportWrite(
    @SerialName("user_id") val userId: String,
    @SerialName("area_id") val areaId: String,
    val seats: String,
    val atmosphere: String
)

@Serializable
private data class ReportRow(
    @SerialName("area_id") val areaId: String,
    val seats: String,
    val atmosphere: String,
    @SerialName("saved_at") val savedAt: Long
) {
    // Convert the Supabase row into the report model stored in Room and observed by the UI.
    fun toReport() = Report(areaId, Seats.valueOf(seats), Atmosphere.valueOf(atmosphere), savedAt)
}
