package edu.bu.seatscout

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import edu.bu.seatscout.data.LocationCommentRepository
import edu.bu.seatscout.data.StudyAreaRepository
import edu.bu.seatscout.data.SupabaseProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch


internal data class ScoutState(
    val reports: Map<String, Report> = emptyMap(),
    val now: Long = System.currentTimeMillis(),
    val loading: Boolean = true,
    val readFailed: Boolean = false,
    val refreshFailed: Boolean = false
)


class ScoutViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as SeatScoutApp).repository

    private val signInMessages = Channel<String>(Channel.BUFFERED)
    internal val commentSignInMessages = signInMessages.receiveAsFlow()
    private var completingCommentSignIn = false

    internal fun completeCommentSignIn(code: String?) {
        if (completingCommentSignIn) return
        completingCommentSignIn = true
        viewModelScope.launch {
            val message = try {
                requireNotNull(code)
                LocationCommentRepository(SupabaseProvider.forComments(getApplication())).completeSignIn(code)
                "Signed in. You can now post comments anonymously."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                "Couldn’t sign in. Request a new link and open it on this device."
            } finally {
                completingCommentSignIn = false
            }
            signInMessages.send(message)
        }
    }

    private val studyAreaRepository by lazy { StudyAreaRepository() }
    private val _studyAreas = MutableStateFlow<List<StudyArea>>(emptyList())
    internal val studyAreas = _studyAreas.asStateFlow()
    private val _studyAreasLoading = MutableStateFlow(false)
    internal val studyAreasLoading = _studyAreasLoading.asStateFlow()
    private val _studyAreasError = MutableStateFlow<String?>(null)
    internal val studyAreasError = _studyAreasError.asStateFlow()

    init {
        loadStudyAreas()
    }

    internal fun loadStudyAreas() {
        if (!_studyAreasLoading.compareAndSet(false, true)) return
        _studyAreasError.value = null
        viewModelScope.launch {
            try {
                _studyAreas.value = studyAreaRepository.getStudyAreas()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.e("ScoutViewModel", "Failed to load study areas", error)
                _studyAreasError.value = "Unable to load study areas. Please try again."
            } finally {
                _studyAreasLoading.value = false
            }
        }
    }



    private val preferences = app.getSharedPreferences("seat-scout", Application.MODE_PRIVATE)
    private val savedIds = MutableStateFlow(preferences.getStringSet("saved-areas", emptySet()).orEmpty().toSet())
    internal val favorites = savedIds.asStateFlow()
    private val _nearby = MutableStateFlow(NearbyLocation())
    internal val nearby = _nearby.asStateFlow()

    internal fun locate() {
        val current = _nearby.value
        if (current.locating) return
        _nearby.value = current.copy(locating = true, error = null)
        viewModelScope.launch {
            val fix = findNearbyLocation(getApplication())
            _nearby.value = if (fix.position != null || !getApplication<Application>().hasLocationPermission()) fix
                else fix.copy(position = current.position, approximate = current.position != null)
        }
    }

    internal fun locationPermissionDenied() {
        _nearby.value = NearbyLocation(error = "Allow location access to sort by distance.")
    }

    internal fun toggleFavorite(area: StudyArea) {
        val current = savedIds.value
        val next = if (area.id in current) current - area.id else current + area.id
        preferences.edit().putStringSet("saved-areas", next).apply()
        savedIds.value = next
    }

    internal val saving = MutableStateFlow(false)
    internal val saveError = MutableStateFlow(false)
    internal val savedArea = MutableStateFlow<String?>(null)

    private val refreshFailed = MutableStateFlow(false)

    internal suspend fun refreshReports() {
        try {
            repository.refresh()
            refreshFailed.value = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.e("ScoutViewModel", "Could not refresh reports; keeping cache", error)
            refreshFailed.value = true
        }
    }

    private val clock = flow {
        while (true) {
            emit(Unit)
            delay(1_000)
        }
    }

    internal val state = combine(repository.reports, clock, refreshFailed) { reports, _, failed ->
        ScoutState(reports.associateBy { it.areaId }, System.currentTimeMillis(), loading = false, refreshFailed = failed)
    }.catch { emit(ScoutState(loading = false, readFailed = true)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), ScoutState())

    internal fun save(area: StudyArea, seats: Seats, atmosphere: Atmosphere) {
        if (!saving.compareAndSet(false, true)) return
        saveError.value = false
        viewModelScope.launch {
            try {
                repository.save(area, seats, atmosphere)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                saveError.value = true
                return@launch
            } finally {
                saving.value = false
            }
            savedArea.value = area.id
        }
    }
}
