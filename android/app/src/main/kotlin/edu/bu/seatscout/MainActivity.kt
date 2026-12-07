package edu.bu.seatscout

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import edu.bu.seatscout.data.COMMENT_AUTH_HOST
import edu.bu.seatscout.data.COMMENT_AUTH_SCHEME

internal const val REPORT_POLL_INTERVAL_MS = 30_000L

private val Burgundy = Color(0xFF781D3B)
private val Rose = Color(0xFFF7E5EB)
private val Cream = Color(0xFFFFFAF6)
private val Paper = Color(0xFFF7F2EE)
private val Ink = Color(0xFF291F24)
internal val CardShape = RoundedCornerShape(16.dp)
internal val AtlasShape = RoundedCornerShape(20.dp)
private val lightPalette = lightColorScheme(
    primary = Burgundy, onPrimary = Color.White, primaryContainer = Rose, onPrimaryContainer = Burgundy,
    background = Paper, onBackground = Ink, surface = Cream, onSurface = Ink,
    surfaceVariant = Color(0xFFEFE5E3), onSurfaceVariant = Color(0xFF62535C),
    outlineVariant = Color(0xFFE2D6DB), secondaryContainer = Rose, onSecondaryContainer = Burgundy
)
private val darkPalette = darkColorScheme(
    primary = Color(0xFFF8B4CB), onPrimary = Color(0xFF4B0925), primaryContainer = Color(0xFF55243B),
    onPrimaryContainer = Color(0xFFFFD9E6), background = Color(0xFF211A1F), onBackground = Color(0xFFF9EFF3),
    surface = Color(0xFF2E242B), onSurface = Color(0xFFF9EFF3),
    surfaceVariant = Color(0xFF40333D), onSurfaceVariant = Color(0xFFDCCCD5),
    outlineVariant = Color(0xFF564751), secondaryContainer = Color(0xFF55243B),
    onSecondaryContainer = Color(0xFFFFD9E6)
)

class MainActivity : ComponentActivity() {
    private val model: ScoutViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleCommentSignIn(intent)
        setContent {
            val dark = isSystemInDarkTheme()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = if (dark) darkPalette else lightPalette) {
                val snackbar = remember { SnackbarHostState() }
                LaunchedEffect(model) {
                    model.commentSignInMessages.collect { snackbar.showSnackbar(it) }
                }
                Box(Modifier.fillMaxSize()) {
                    ScoutNavigation(model)
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
                }
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCommentSignIn(intent)
    }

    private fun handleCommentSignIn(intent: Intent) {
        val redirect = intent.data ?: return
        if (intent.action != Intent.ACTION_VIEW ||
            redirect.scheme != COMMENT_AUTH_SCHEME || redirect.encodedAuthority != COMMENT_AUTH_HOST ||
            !redirect.path.isNullOrEmpty()) return
        model.completeCommentSignIn(redirect.getQueryParameters("code").singleOrNull()?.takeIf { it.isNotBlank() })
    }
}

@Composable
private fun ScoutNavigation(model: ScoutViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    //Poll every 30 seconds and refresh the cache
    LaunchedEffect(model, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                model.refreshReports()
                delay(REPORT_POLL_INTERVAL_MS)
            }
        }
    }
    val nav = rememberNavController()
    val state by model.state.collectAsStateWithLifecycle()
    val favorites by model.favorites.collectAsStateWithLifecycle()
    val savedArea by model.savedArea.collectAsStateWithLifecycle()
    val areas by model.studyAreas.collectAsStateWithLifecycle()
    val areasLoading by model.studyAreasLoading.collectAsStateWithLifecycle()

    NavHost(navController = nav, startDestination = "browse",
        enterTransition = { fadeIn(tween(180)) },
        exitTransition = { fadeOut(tween(180)) },
        popEnterTransition = { fadeIn(tween(180)) },
        popExitTransition = { fadeOut(tween(180)) }) {
        composable("browse") {
            Browse(state, favorites, loading = areasLoading, areas,  openArea = { nav.navigate("details/${it.id}") })
        }
        composable("details/{areaId}") { entry ->
            val area = areas.firstOrNull { it.id == entry.arguments?.getString("areaId") }
                ?: return@composable
            val commentsModel: CommentsViewModel = viewModel(viewModelStoreOwner = entry)
            Details(area, state, area.id in favorites, savedArea == area.id,
                onBack = { nav.popBackStack() },
                onFavorite = { model.toggleFavorite(area) },
                onReport = {
                    model.saveError.value = false
                    model.savedArea.value = null
                    nav.navigate("report/${area.id}")
                },
                comments = {
                    CommentPreview(commentsModel) { write ->
                        nav.navigate("comments/${area.id}/$write")
                    }
                })
        }
        composable("comments/{areaId}/{write}") { entry ->
            val area = areas.firstOrNull { it.id == entry.arguments?.getString("areaId") }
                ?: return@composable
            val owner = remember(entry) { nav.getBackStackEntry("details/${area.id}") }
            CommentThread(area, viewModel(viewModelStoreOwner = owner),
                startWriting = entry.arguments?.getString("write") == "true",
                onBack = { if (nav.currentBackStackEntry == entry) nav.popBackStack() })
        }
        composable("report/{areaId}") { entry ->
            val area = areas.firstOrNull { it.id == entry.arguments?.getString("areaId") }
                ?: return@composable
            ReportScreen(area, model) {
                if (nav.currentBackStackEntry == entry) nav.popBackStack()
            }
        }
    }
}
