package edu.bu.seatscout

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import edu.bu.seatscout.data.SupabaseProvider
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.DateFormat
import java.util.Date

@Serializable
private data class RewardStatus(
    @SerialName("round_label") val roundLabel: String?,
    @SerialName("ends_at_ms") val endsAt: Long?,
    val closed: Boolean,
    val drawn: Boolean,
    val leaders: List<Contributor>,
    val contributor: String?,
    @SerialName("own_count") val ownCount: Int,
    val winner: String?,
    val prizes: List<Prize>
)

@Serializable
private data class Contributor(val place: Int, val contributor: String, val updates: Int)

@Serializable
private data class GiftCard(val code: String?)

@Serializable
private data class Prize(val id: String, val label: String, val ready: Boolean)

private val previewRound = RewardStatus(
    roundLabel = "Sample campus bookstore gift card round",
    endsAt = null,
    closed = true,
    drawn = true,
    leaders = listOf(
        Contributor(1, "A01", 12),
        Contributor(2, "B02", 10),
        Contributor(3, "C03", 8),
        Contributor(4, "D04", 7),
        Contributor(5, "E05", 5)
    ),
    contributor = null,
    ownCount = 0,
    winner = "C03",
    prizes = emptyList()
)

@Composable
internal fun RewardsScreen(onBack: () -> Unit) {
    var status by remember { mutableStateOf<RewardStatus?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(reload) {
        if (!BuildConfig.ENABLE_CONTRIBUTOR_REWARDS) return@LaunchedEffect
        loading = true
        failed = false
        try {
            val client = SupabaseProvider.client
            client.auth.awaitInitialization()
            status = client.postgrest.rpc("reward_status").decodeAs<RewardStatus>()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Page(Modifier.safeDrawingPadding()) {
            TextButton(onClick = onBack) { Text("Back") }
            PageTitle("Contributor rewards")
            val current = status
            when {
                !BuildConfig.ENABLE_CONTRIBUTOR_REWARDS -> {
                    Muted("Demo preview with sample rankings and a sample winner. No prize is awarded.")
                    RewardLeaderboard(previewRound)
                }
                failed -> {
                    Muted("Couldn’t load contributor rewards.")
                    TextButton(onClick = { reload++ }) { Text("Try again") }
                }
                loading && current == null -> CircularProgressIndicator(Modifier.size(28.dp))
                current != null -> {
                    if (current.roundLabel == null) Muted("No reward round has started.")
                    else {
                        RewardLeaderboard(current)
                        TextButton(enabled = !loading, onClick = { reload++ }) { Text("Refresh results") }
                    }
                    current.prizes.forEach { prize -> key(prize.id) { RewardPrize(prize) } }
                }
            }
        }
    }
}

@Composable
private fun RewardPrize(prize: Prize) {
    var claimLoading by remember { mutableStateOf(false) }
    var claimError by remember { mutableStateOf(false) }
    var giftCard by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    DetailPanel {
        Heading("You won")
        Text(prize.label)
        when {
            giftCard != null -> SelectionContainer { Text(giftCard.orEmpty()) }
            !prize.ready -> Muted("The organizer is preparing your gift card.")
            else -> GlassButton(enabled = !claimLoading, onClick = {
                scope.launch {
                    claimLoading = true
                    claimError = false
                    try {
                        val client = SupabaseProvider.client
                        client.auth.awaitInitialization()
                        val params = buildJsonObject { put("round_id", prize.id) }
                        giftCard = client.postgrest.rpc("reward_claim", params).decodeAs<GiftCard>().code
                        claimError = giftCard == null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        claimError = true
                    } finally {
                        claimLoading = false
                    }
                }
            }) { Text(if (claimLoading) "Loading gift card…" else "Reveal gift card code") }
        }
        if (claimError) Muted("Couldn’t load your gift card. Try again.")
    }
}

@Composable
private fun RewardLeaderboard(status: RewardStatus) {
    Heading(status.roundLabel.orEmpty())
    val deadline = status.endsAt?.let {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).apply {
            timeZone = bostonZone
        }.format(Date(it))
    }
    Muted(when {
        status.drawn && status.winner != null -> "Winner: Contributor ${status.winner}"
        status.drawn -> "The drawing is complete."
        status.closed && status.leaders.size < 5 -> "Round closed with fewer than five contributors."
        status.closed -> "Round closed. The drawing is pending."
        deadline != null -> "Entries close $deadline Boston time."
        else -> "Round is open."
    })
    DetailPanel {
        Heading("Top five")
        if (status.leaders.isEmpty()) Muted("No credited reports yet.")
        status.leaders.forEach { leader ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${leader.place}.", style = MaterialTheme.typography.titleSmall)
                Text(if (leader.contributor == status.contributor) "You" else "Contributor ${leader.contributor}",
                    Modifier.weight(1f))
                Text("${leader.updates}", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
    if (status.contributor != null) Muted("Your credited reports: ${status.ownCount}")
    Muted("One credit per room each Boston calendar day. Ties go to whoever earned their first credit earlier. The organizer draws one winner at random from the top five.")
}
