package edu.bu.seatscout

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import edu.bu.seatscout.data.BU_EMAIL
import edu.bu.seatscout.data.COMMENT_MAX_LENGTH
import edu.bu.seatscout.data.CommentReportReason
import edu.bu.seatscout.data.LocationComment
import edu.bu.seatscout.data.LocationCommentRepository
import edu.bu.seatscout.data.SupabaseProvider
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class CommentsState(
    val comments: List<LocationComment> = emptyList(),
    val loading: Boolean = false,
    val loadFailed: Boolean = false,
    val signedIn: Boolean? = null,
    val linkSentTo: String? = null,
    val draft: String = "",
    val working: Boolean = false,
    val error: String? = null
)

internal class CommentsViewModel(
    app: Application,
    private val savedState: SavedStateHandle
) : AndroidViewModel(app) {
    private val areaId = checkNotNull(savedState.get<String>("areaId"))
    private val repository = LocationCommentRepository(SupabaseProvider.forComments(app))
    private val mutableState = MutableStateFlow(CommentsState(draft = savedState["commentDraft"] ?: ""))
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.signedIn.collect { signedIn ->
                mutableState.update {
                    it.copy(signedIn = signedIn, linkSentTo = if (signedIn == true) null else it.linkSentTo)
                }
            }
        }
        refresh()
    }

    fun refresh() {
        if (state.value.loading || state.value.working) return
        mutableState.update { it.copy(loading = true, loadFailed = false) }
        viewModelScope.launch {
            try {
                val comments = repository.list(areaId)
                mutableState.update { it.copy(comments = comments) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(loadFailed = true) }
            } finally {
                mutableState.update { it.copy(loading = false) }
            }
        }
    }

    fun sendSignInLink(email: String) {
        val address = email.trim().lowercase()
        if (!BU_EMAIL.matches(address)) {
            mutableState.update { it.copy(error = "Enter a valid @bu.edu email address.") }
            return
        }
        runAction("Couldn’t send a sign-in link. Please try again in a minute.") {
            repository.sendSignInLink(address)
            mutableState.update { it.copy(linkSentTo = address) }
        }
    }

    fun changeEmail() {
        mutableState.update { it.copy(linkSentTo = null, error = null) }
    }

    fun signOut() = runAction("Couldn’t sign out. Please try again.") {
        repository.signOut()
        updateDraft("")
    }

    fun updateDraft(draft: String) {
        savedState["commentDraft"] = draft
        savedState.remove<String>("commentDraftId")
        mutableState.update { it.copy(draft = draft) }
    }

    fun post(onPosted: () -> Unit) {
        val current = state.value
        val body = current.draft.trim()
        if (body.length !in 1..COMMENT_MAX_LENGTH) return
        if (current.signedIn != true || current.loading) return
        runAction("Couldn’t post your comment. Please try again.", onSuccess = {
            refresh()
            onPosted()
        }) {
            val id = savedState.get<String>("commentDraftId") ?: UUID.randomUUID().toString()
            savedState["commentDraftId"] = id
            repository.post(areaId, id, body)
            updateDraft("")
        }
    }

    fun clearError() = mutableState.update { it.copy(error = null) }

    fun report(commentId: String, reason: CommentReportReason, onReported: () -> Unit) {
        if (state.value.signedIn != true) return
        runAction("Couldn’t report this comment. Please try again.", onSuccess = onReported) {
            repository.report(commentId, reason)
        }
    }

    private fun runAction(errorMessage: String, onSuccess: () -> Unit = {}, action: suspend () -> Unit) {
        if (state.value.working) return
        mutableState.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(error = errorMessage) }
                return@launch
            } finally {
                mutableState.update { it.copy(working = false) }
            }
            onSuccess()
        }
    }
}
