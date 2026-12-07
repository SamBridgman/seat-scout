package edu.bu.seatscout

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import edu.bu.seatscout.data.LocationComment
import edu.bu.seatscout.data.CommentReportReason
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import edu.bu.seatscout.data.COMMENT_LIST_LIMIT
import edu.bu.seatscout.data.COMMENT_MAX_LENGTH
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

@Composable
internal fun CommentPreview(model: CommentsViewModel, open: (Boolean) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val latest = state.comments.firstOrNull()
    DetailPanel {
        Heading("Comments")
        CommentRow(latest, placeholder = emptyMessage(state))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ open(false) }, Modifier.weight(1f)) { Text("View comments") }
            FilledTonalButton({ open(true) }, Modifier.weight(1f)) {
                Text(if (state.draft.isBlank()) "Write" else "Resume draft")
            }
        }
    }
}

private fun emptyMessage(state: CommentsState) = when {
    state.loading -> "Loading comments…"
    state.loadFailed -> "Couldn’t load comments."
    else -> "No comments yet. Be the first to share a tip."
}

@Composable
private fun CommentRow(
    comment: LocationComment?,
    placeholder: String? = null,
    actions: (@Composable () -> Unit)? = null
) {
    val preview = placeholder != null
    val date = remember(comment?.createdAt) { comment?.createdAt?.let(::commentDate) }
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            modifier = Modifier.size(38.dp),
            shape = CircleShape,
            color = colors.secondaryContainer
        ) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(20.dp)) {
                    val foreground = colors.onSecondaryContainer
                    drawCircle(foreground, size.width * .16f, Offset(center.x, size.height * .29f))
                    drawArc(
                        color = foreground,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(size.width * .16f, size.height * .52f),
                        size = Size(size.width * .68f, size.height * .56f)
                    )
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (comment == null) "Latest comment" else "Anonymous",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!preview && date != null) {
                        Text(date, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                actions?.invoke()
            }
            Text(
                comment?.body ?: placeholder.orEmpty(),
                minLines = if (preview) 2 else 1,
                maxLines = if (preview) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                color = if (comment == null) colors.onSurfaceVariant else colors.onSurface,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun CommentActions(enabled: Boolean, onReport: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box {
        IconButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = "Comment options" }
        ) {
            Canvas(Modifier.size(24.dp)) {
                val spacing = 6.dp.toPx()
                for (offset in -1..1) {
                    drawCircle(color, 1.5.dp.toPx(), Offset(center.x + offset * spacing, center.y))
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Report") }, onClick = {
                expanded = false
                onReport()
            })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentThread(area: StudyArea, model: CommentsViewModel, startWriting: Boolean, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val comments = state.comments
    var composing by rememberSaveable { mutableStateOf(startWriting) }
    var reportId by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(model) { model.refresh() }

    Scaffold(
        snackbarHost = { SnackbarHost(messages) },
        topBar = {
            TopAppBar(
                title = { Text("Comments") },
                navigationIcon = {
                    IconButton(onBack) { LineIcon(StrokeIcon.BACK, "Back to location") }
                },
                actions = {
                    TextButton(model::refresh, enabled = !state.loading && !state.working) {
                        Text(if (state.loadFailed) "Retry" else "Refresh")
                    }
                }
            )
        },
        bottomBar = {
            Surface(shadowElevation = 4.dp) {
                Button({
                    model.clearError()
                    composing = true
                }, Modifier.navigationBarsPadding().padding(16.dp)
                    .fillMaxWidth().heightIn(min = 50.dp)) {
                    Text(if (state.draft.isBlank()) "Write a comment" else "Continue writing")
                }
            }
        }
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), state = list,
            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Muted(area.building)
                Heading(area.name)
                if (state.signedIn == false) Muted("Anyone can read. Use your BU email to post.")
            }
            if (comments.isEmpty()) item { Muted(emptyMessage(state)) }
            else if (state.loadFailed) item { Muted("Couldn’t refresh comments.") }
            itemsIndexed(comments, key = { _, comment -> comment.id }) { index, comment ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    CommentRow(comment, actions = {
                        CommentActions(enabled = !state.working) {
                            model.clearError()
                            reportId = comment.id
                        }
                    })
                    if (index < comments.lastIndex) {
                        HorizontalDivider(Modifier.padding(start = 50.dp),
                            color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            if (comments.size == COMMENT_LIST_LIMIT) item { Muted("Showing the latest $COMMENT_LIST_LIMIT comments.") }
        }
    }

    if (composing || reportId != null) {
        ModalBottomSheet(
            onDismissRequest = {
                composing = false
                reportId = null
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Muted(area.name)
                val selectedComment = reportId
                if (selectedComment != null) Text("Report comment", style = MaterialTheme.typography.titleLarge)
                when {
                    state.signedIn == true && selectedComment != null -> ReportCommentForm(selectedComment, state, model) {
                        reportId = null
                        scope.launch { messages.showSnackbar("Report received") }
                    }
                    state.signedIn == true -> CommentComposer(state, model) {
                        composing = false
                        scope.launch {
                            list.scrollToItem(0)
                            messages.showSnackbar("Comment posted")
                        }
                    }
                    state.signedIn == null -> Muted("Checking sign-in…")
                    else -> CommentSignIn(state, model, reporting = selectedComment != null)
                }
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }
    }
}

@Composable
private fun CommentComposer(state: CommentsState, model: CommentsViewModel, onPosted: () -> Unit) {
    Text("Leave a tip", style = MaterialTheme.typography.titleMedium)
    Muted("Your comment is shown anonymously.")
    OutlinedTextField(
        value = state.draft,
        onValueChange = { if (it.length <= COMMENT_MAX_LENGTH) model.updateDraft(it) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Your comment") },
        placeholder = { Text("What should someone know about this spot?") },
        supportingText = { Text("${state.draft.length} / $COMMENT_MAX_LENGTH") },
        minLines = 2,
        maxLines = 5,
        enabled = !state.working
    )
    Button(
        { model.post(onPosted) },
        modifier = Modifier.fillMaxWidth(),
        enabled = !state.working && !state.loading && state.draft.isNotBlank()
    ) {
        Text("Post anonymously")
    }
    TextButton(
        onClick = model::signOut,
        enabled = !state.working
    ) {
        Text("Sign out of comments")
    }
}

@Composable
private fun ReportCommentForm(
    commentId: String,
    state: CommentsState,
    model: CommentsViewModel,
    onReported: () -> Unit
) {
    var reason by rememberSaveable(commentId) { mutableStateOf<CommentReportReason?>(null) }
    var choosingReason by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { choosingReason = true },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.working
        ) {
            Text(reason?.label ?: "Choose a reason")
        }
        DropdownMenu(expanded = choosingReason, onDismissRequest = { choosingReason = false }) {
            CommentReportReason.entries.forEach { option ->
                DropdownMenuItem(text = { Text(option.label) }, onClick = {
                    reason = option
                    choosingReason = false
                })
            }
        }
    }
    Button(
        { reason?.let { model.report(commentId, it, onReported) } },
        modifier = Modifier.fillMaxWidth(),
        enabled = reason != null && !state.working
    ) {
        Text("Submit report")
    }
}

@Composable
private fun CommentSignIn(state: CommentsState, model: CommentsViewModel, reporting: Boolean) {
    var email by rememberSaveable { mutableStateOf("") }
    val linkSentTo = state.linkSentTo
    if (linkSentTo == null) {
        Text(if (reporting) "Sign in to report" else "Sign in to comment", style = MaterialTheme.typography.titleMedium)
        Muted(if (reporting) "Use your @bu.edu email to submit a private report."
            else "Use your @bu.edu email to post. Your email is hidden from readers.")
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("BU email") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            enabled = !state.working
        )
        Button({ model.sendSignInLink(email) }, modifier = Modifier.fillMaxWidth(),
            enabled = email.isNotBlank() && !state.working) {
            Text("Email me a sign-in link")
        }
    } else {
        Text("Check your inbox", style = MaterialTheme.typography.titleMedium)
        Muted("Open the link sent to $linkSentTo on this device to return to SeatScout and sign in.")
        TextButton({ model.sendSignInLink(linkSentTo) }, enabled = !state.working) {
            Text("Send a new link")
        }
        TextButton(model::changeEmail, enabled = !state.working) { Text("Use a different email") }
    }
}

private fun commentDate(timestamp: String): String? = try {
    OffsetDateTime.parse(timestamp).atZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
} catch (_: DateTimeParseException) {
    null
}
