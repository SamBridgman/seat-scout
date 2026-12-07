package edu.bu.seatscout.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.OTP
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.ExperimentalTime

internal const val COMMENT_MAX_LENGTH = 500
internal const val COMMENT_LIST_LIMIT = 50
internal const val COMMENT_AUTH_SCHEME = "edu.bu.seatscout"
internal const val COMMENT_AUTH_HOST = "comment-sign-in"
private const val COMMENT_AUTH_REDIRECT = "$COMMENT_AUTH_SCHEME://$COMMENT_AUTH_HOST"
internal val BU_EMAIL = Regex("""^[^@\s]+@bu\.edu$""", RegexOption.IGNORE_CASE)

internal class LocationCommentRepository(private val client: SupabaseClient) {
    @OptIn(ExperimentalTime::class)
    val signedIn = client.auth.sessionStatus.map { status ->
        when (status) {
            SessionStatus.Initializing, is SessionStatus.RefreshFailure -> null
            is SessionStatus.NotAuthenticated -> false
            is SessionStatus.Authenticated -> {
                val user = status.session.user
                user?.emailConfirmedAt != null && BU_EMAIL.matches(user.email.orEmpty())
            }
        }
    }

    suspend fun sendSignInLink(address: String) {
        require(BU_EMAIL.matches(address))
        client.auth.signInWith(OTP, redirectUrl = COMMENT_AUTH_REDIRECT) { email = address }
    }

    @OptIn(ExperimentalTime::class)
    suspend fun completeSignIn(code: String) {
        client.auth.awaitInitialization()
        val session = client.auth.exchangeCodeForSession(code, saveSession = false)
        val user = session.user
        check(user?.emailConfirmedAt != null && BU_EMAIL.matches(user.email.orEmpty()))
        client.auth.importSession(session)
    }

    suspend fun signOut() {
        client.auth.signOut(SignOutScope.LOCAL)
    }

    suspend fun list(areaId: String): List<LocationComment> =
        SupabaseProvider.publicComments.from("location_comments").select(Columns.list("id", "body", "created_at")) {
            filter { eq("area_id", areaId) }
            order("created_at", Order.DESCENDING)
            order("id", Order.DESCENDING)
            limit(COMMENT_LIST_LIMIT.toLong())
        }.decodeList()

    suspend fun post(areaId: String, id: String, body: String) {
        client.from("location_comments").upsert(CommentWrite(id, areaId.toLong(), body)) {
            onConflict = "id"
            ignoreDuplicates = true
        }
    }

    suspend fun report(commentId: String, reason: CommentReportReason) {
        try {
            client.from("location_comment_reports").insert(CommentReportWrite(commentId, reason.code))
        } catch (error: PostgrestRestException) {
            // An earlier submission for this account and comment already reached the queue.
            if (error.code != "23505") throw error
        }
    }
}

internal enum class CommentReportReason(val code: String, val label: String) {
    SPAM("spam", "Spam"),
    HARASSMENT("harassment", "Harassment"),
    OTHER("other", "Other")
}

@Serializable
private data class CommentReportWrite(
    @SerialName("comment_id") val commentId: String,
    val reason: String
)

@Serializable
internal data class LocationComment(
    val id: String,
    val body: String,
    @SerialName("created_at") val createdAt: String
)

@Serializable
private data class CommentWrite(
    val id: String,
    @SerialName("area_id") val areaId: Long,
    val body: String
)
