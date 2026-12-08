package edu.bu.seatscout

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.net.Uri
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.activity.viewModels
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import edu.bu.seatscout.data.COMMENT_AUTH_HOST
import edu.bu.seatscout.data.COMMENT_AUTH_SCHEME

private const val DETAILS_ROUTE = "details/{areaId}?transit={transit}"
internal const val REPORT_POLL_INTERVAL_MS = 30_000L

private val Burgundy = Color(0xFF781D3B)
private val Rose = Color(0xFFF7E5EB)
private val Cream = Color(0xFFFFFAF6)
private val Paper = Color(0xFFF7F2EE)
private val Ink = Color(0xFF291F24)
internal val CardShape = RoundedCornerShape(16.dp)
internal val PhotoShape = RoundedCornerShape(20.dp)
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
    private var reminderLink by mutableStateOf<Uri?>(null)
    private val model: ScoutViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == "edu.bu.seatscout.OPEN_REMINDER") reminderLink = intent.data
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
                    ScoutNavigation(model, reminderLink) { reminderLink = null }
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
                }
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == "edu.bu.seatscout.OPEN_REMINDER") reminderLink = intent.data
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ScoutNavigation(model: ScoutViewModel, reminder: Uri?, onReminderOpened: () -> Unit) {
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
    val areasError by model.studyAreasError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var mapRequest by rememberSaveable { mutableIntStateOf(0) }
    var mapAreaId by rememberSaveable { mutableStateOf<String?>(null) }
    var mapWalk by remember { mutableStateOf<MapWalk?>(null) }
    LaunchedEffect(lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (context.hasLocationPermission()) model.locate()
                delay(12_000)
            }
        }
    }
    LaunchedEffect(reminder) {
        val target = reminder ?: return@LaunchedEffect
        when (target.host) {
            CLASS_PLAN -> {
                nav.popBackStack("browse", false)
                mapAreaId = null
                mapWalk = null
                mapRequest++
            }
            TRANSIT_PLAN -> target.lastPathSegment?.let {
                nav.navigate("details/${Uri.encode(it)}?transit=true") { launchSingleTop = true }
            }
        }
        onReminderOpened()
    }

    SharedTransitionLayout {
        val shared = this
        NavHost(navController = nav, startDestination = "browse",
            enterTransition = { pageEnter(1) },
            exitTransition = { pageExit(-1) },
            popEnterTransition = { pageEnter(-1) },
            popExitTransition = { pageExit(1) }) {
            composable("browse") {
                val visibility = this
                val nearby by model.nearby.collectAsStateWithLifecycle()
                val context = LocalContext.current
                val permissions = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
                    if (context.hasLocationPermission()) model.locate() else model.locationPermissionDenied()
                }
                Browse(state, favorites, areas, areasLoading, areasError, model::loadStudyAreas, nearby,
                    openMapRequest = mapRequest,
                    onRewards = { nav.navigate("rewards") { launchSingleTop = true } },
                    requestedMapArea = areas.firstOrNull { it.id == mapAreaId }, requestedWalk = mapWalk,
                    roomMotion = { shared.roomBounds(it, visibility) },
                    onLocate = {
                        if (context.hasLocationPermission()) model.locate()
                        else permissions.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
                    }
                ) { area, showTransit ->
                    nav.navigate("details/${Uri.encode(area.id)}?transit=$showTransit") { launchSingleTop = true }
                }
            }
            composable("rewards") { RewardsScreen { nav.popBackStack() } }
            composable(
                DETAILS_ROUTE,
                arguments = listOf(navArgument("transit") {
                    type = NavType.BoolType
                    defaultValue = false
                })
            ) { entry ->
                val area = areas.firstOrNull { it.id == entry.arguments?.getString("areaId") }
                if (area == null) {
                    CatalogDestination(areasLoading, areasError, model::loadStudyAreas) { nav.popBackStack() }
                    return@composable
                }
                val opensTransit = entry.arguments?.getBoolean("transit") == true
                val motion = if (opensTransit) Modifier else shared.roomBounds(area.id, this)
                val commentsModel: CommentsViewModel = viewModel(viewModelStoreOwner = entry)
                Details(area, state, area.id in favorites, savedArea == area.id,
                    showTransit = opensTransit, heroMotion = motion,
                    onBack = { nav.popBackStack() },
                    onFavorite = { model.toggleFavorite(area) },
                    onOpenMap = { walk ->
                        mapAreaId = area.id
                        mapWalk = walk
                        mapRequest++
                        nav.popBackStack("browse", false)
                    },
                    onReport = {
                        model.saveError.value = false
                        model.savedArea.value = null
                        nav.navigate("report/${Uri.encode(area.id)}") { launchSingleTop = true }
                    },
                    comments = {
                        CommentPreview(commentsModel) { write ->
                            nav.navigate("comments/${Uri.encode(area.id)}/$write") { launchSingleTop = true }
                        }
                    })
            }
            composable("comments/{areaId}/{write}") { entry ->
                val area = areas.firstOrNull { it.id == entry.arguments?.getString("areaId") }
                if (area == null) {
                    CatalogDestination(areasLoading, areasError, model::loadStudyAreas) { nav.popBackStack() }
                    return@composable
                }
                val owner = remember(entry) { nav.getBackStackEntry(DETAILS_ROUTE) }
                CommentThread(area, viewModel(viewModelStoreOwner = owner),
                    startWriting = entry.arguments?.getString("write") == "true",
                    onBack = { if (nav.currentBackStackEntry == entry) nav.popBackStack() })
            }
            composable("report/{areaId}") { entry ->
                val area = areas.firstOrNull { it.id == entry.arguments?.getString("areaId") }
                if (area == null) {
                    CatalogDestination(areasLoading, areasError, model::loadStudyAreas) { nav.popBackStack() }
                    return@composable
                }
                ReportScreen(area, model) {
                    if (nav.currentBackStackEntry == entry) nav.popBackStack()
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.roomBounds(id: String, visibility: AnimatedVisibilityScope): Modifier =
    Modifier.sharedBounds(
        rememberSharedContentState("room:$id"),
        animatedVisibilityScope = visibility,
        boundsTransform = { _, _ -> tween(275, easing = GlassMorph) },
        resizeMode = SharedTransitionScope.ResizeMode.ScaleToBounds(),
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(130))
    )

@Composable
private fun CatalogDestination(loading: Boolean, error: String?, onRetry: () -> Unit, onBack: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Page(Modifier.safeDrawingPadding()) {
            IconButton(onClick = onBack) { LineIcon(StrokeIcon.BACK, "Back") }
            CatalogStatus(loading, error, onRetry)
        }
    }
}
