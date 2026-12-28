package com.hinz.ideamap.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.data.RecordingFolder
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.data.TranscriptionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class LibraryItems(val label: String) { ALL("All items"), FOLDERS("Folders only"), RECORDINGS("Recordings only") }
internal enum class LibraryStatus(val label: String) { ALL("All statuses"), READY("Map ready"), NO_MAP("No map yet") }
internal enum class LibrarySort(val label: String) { NEWEST("Newest first"), OLDEST("Oldest first"), NAME("Name A–Z"), LONGEST("Longest first") }

internal data class LibraryResults(val folders: List<RecordingFolder>, val recordings: List<Session>)

internal fun libraryResults(
    sessions: List<Session>, folders: List<RecordingFolder>, membership: Map<String, String>,
    folderId: String?, search: String, itemType: LibraryItems, status: LibraryStatus,
    sort: LibrarySort, ready: Set<String>, title: (Session) -> String,
): LibraryResults {
    val query = search.trim()
    val root = folderId == null
    val visibleFolders = if (root && itemType != LibraryItems.RECORDINGS) {
        folders.filter { it.name.contains(query, ignoreCase = true) }
    } else emptyList()
    val flat = root && (query.isNotEmpty() || itemType == LibraryItems.RECORDINGS)
    val recordings = if (root && itemType == LibraryItems.FOLDERS) emptyList() else sessions.filter { session ->
        (flat || membership[session.id] == folderId) &&
            title(session).contains(query, ignoreCase = true) &&
            when (status) {
                LibraryStatus.ALL -> true
                LibraryStatus.READY -> session.id in ready
                LibraryStatus.NO_MAP -> session.id !in ready
            }
    }
    val order = when (sort) {
        LibrarySort.NEWEST -> compareByDescending<Session> { it.createdAt }
        LibrarySort.OLDEST -> compareBy<Session> { it.createdAt }
        LibrarySort.NAME -> compareBy<Session, String>(String.CASE_INSENSITIVE_ORDER, title)
        LibrarySort.LONGEST -> compareByDescending<Session> { it.durationMs }
    }
    return LibraryResults(visibleFolders, recordings.sortedWith(order.thenBy { it.id }))
}

internal fun Session.deletableFromLibrary() =
    status != RecordingStatus.RECORDING && transcriptionStatus != TranscriptionStatus.RUNNING

@Composable
internal fun RecordingLibraryScreen(
    app: IdeaMapApp,
    sessions: List<Session>?,
    actionsEnabled: Boolean,
    deleting: Boolean,
    onHome: () -> Unit,
    onOpen: (Session) -> Unit,
    onDelete: (List<String>) -> Unit,
    failedDeletionIds: Set<String> = emptySet(),
    deleteMessage: String? = null,
) {
    val folders by app.folders.folders.collectAsStateWithLifecycle(initialValue = null)
    val members by app.folders.memberships.collectAsStateWithLifecycle(initialValue = null)
    val drafts by app.redactions.drafts.collectAsStateWithLifecycle(initialValue = null)
    val membership = remember(members) { members.orEmpty().associate { it.sessionId to it.folderId } }
    val folderNames = remember(folders) { folders.orEmpty().associate { it.id to it.name } }
    val ready = remember(drafts) { drafts.orEmpty().filter { it.state == "SUCCEEDED" }.mapTo(mutableSetOf()) { it.sessionId } }

    var folderId by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var itemType by rememberSaveable { mutableStateOf(LibraryItems.ALL) }
    var status by rememberSaveable { mutableStateOf(LibraryStatus.ALL) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.NEWEST) }
    var filters by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var moveDestination by rememberSaveable { mutableStateOf<String?>(null) }
    var folderMenu by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val loaded = sessions != null && folders != null && members != null && drafts != null
    val canEdit = loaded && actionsEnabled && !saving && !deleting
    val root = folderId == null
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val results = remember(sessions, folders, members, folderId, search, itemType, status, sort, ready) {
        libraryResults(sessions.orEmpty(), folders.orEmpty(), membership, folderId, search, itemType, status, sort, ready, ::recordingTitle)
    }

    fun clearSelection() {
        selecting = false
        selectedIds = arrayListOf()
    }
    fun openFolder(id: String?, keepSearch: Boolean = false) {
        folderId = id
        if (!keepSearch) search = ""
        clearSelection()
        filters = false
    }
    fun saveFolderChange(operation: suspend () -> Unit, onSaved: () -> Unit = {}) {
        if (!canEdit) return
        saving = true
        error = null
        scope.launch {
            try {
                operation()
                editor = null
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                error = e.message ?: "Check the folder name."
            } catch (e: IllegalStateException) {
                error = e.message ?: "Could not update Library. Try again."
            } catch (_: Exception) {
                error = "Could not update Library. Try again."
            } finally {
                saving = false
            }
        }
    }
    fun back() {
        when {
            selecting -> clearSelection()
            !root -> openFolder(null)
            else -> onHome()
        }
    }

    LaunchedEffect(folders, folderId) {
        val current = folderId
        if (folders != null && current != null && current !in folderNames) openFolder(null)
    }
    val eligibleIds = results.recordings.filter { it.deletableFromLibrary() }.mapTo(mutableSetOf()) { it.id }
    val visibleSelection = selectedIds.filter { it in eligibleIds }
    LaunchedEffect(eligibleIds, loaded, deleting) {
        if (loaded && !deleting && visibleSelection.size != selectedIds.size) {
            if (visibleSelection.isEmpty()) clearSelection()
            else selectedIds = ArrayList(visibleSelection)
        }
    }
    BackHandler(!deleting && !saving) { back() }

    if (editor == "create" || editor == "rename") {
        val id = editingId
        AlertDialog(
            onDismissRequest = { if (!saving) { editor = null; error = null } },
            title = { Text(if (id == null) "New folder" else "Rename folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Folder name") }, singleLine = true, enabled = !saving)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = canEdit && name.isNotBlank(), onClick = {
                    saveFolderChange({ if (id == null) app.folders.create(name) else app.folders.rename(id, name) })
                }) { Text(if (id == null) "Create" else "Save") }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = { editor = null; error = null }) { Text("Cancel") } },
        )
    }
    if (editor == "delete-folder") {
        val id = editingId
        AlertDialog(
            onDismissRequest = { if (!saving) { editor = null; error = null } },
            title = { Text("Delete folder?") },
            text = {
                Column {
                    Text("Recordings in this folder will return to Library.")
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = canEdit && id != null, onClick = { id?.let { saveFolderChange({ app.folders.delete(it) }) } }) { Text("Delete folder") }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = { editor = null; error = null }) { Text("Cancel") } },
        )
    }
    if (editor == "move") {
        AlertDialog(
            onDismissRequest = { if (!saving) { editor = null; error = null } },
            title = { Text("Move to folder") },
            text = {
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    for ((id, title) in listOf(null to "Unfiled") + folders.orEmpty().map { it.id to it.name }) {
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !saving) { moveDestination = id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = moveDestination == id, onClick = null, modifier = Modifier.padding(12.dp))
                            Text(title)
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = canEdit && visibleSelection.isNotEmpty(), onClick = {
                    val targets = visibleSelection
                    val destination = moveDestination
                    saveFolderChange({ app.folders.move(targets, destination) }, ::clearSelection)
                }) { Text("Move") }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = { editor = null; error = null }) { Text("Cancel") } },
        )
    }

    Scaffold(bottomBar = {
        if (selecting) {
            SelectionActions(
                selectedCount = visibleSelection.size, enabled = canEdit,
                onDelete = { onDelete(visibleSelection) },
                onMove = { moveDestination = folderId; editor = "move"; error = null },
            )
        } else {
            RecordingDestinations(
                librarySelected = true,
                enabled = !deleting && !saving,
                onOtherDestination = onHome,
            )
        }
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item {
                if (!root && !selecting) {
                    TextButton(enabled = !deleting && !saving, onClick = ::back) { Text("← Library") }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = if (root) 12.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        folderNames[folderId] ?: "Library",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (selecting) {
                        TextButton(enabled = !deleting && !saving, onClick = ::clearSelection) { Text("Done") }
                    } else if (loaded && eligibleIds.isNotEmpty()) {
                        TextButton(enabled = canEdit, onClick = { selecting = true }) { Text("Select") }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it; clearSelection() },
                    label = { Text(if (root) "Search Library" else "Search this folder") },
                    singleLine = !largeText,
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    enabled = !deleting && !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!root && search.isNotBlank()) {
                    TextButton(enabled = !deleting && !saving, onClick = {
                        itemType = LibraryItems.ALL
                        openFolder(null, keepSearch = true)
                    }) { Text("Search all of Library") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !deleting && !saving, onClick = { filters = !filters }) {
                        Text(if (filters) "Hide filters" else "Filter & sort")
                    }
                    if (root && !selecting) TextButton(enabled = canEdit, onClick = {
                        editor = "create"; editingId = null; name = ""; error = null
                    }) { Text("New folder") }
                }
                if (filters) {
                    if (root) LibraryChoice("Items", itemType, LibraryItems.entries, { it.label }, !deleting && !saving) {
                        itemType = it; clearSelection()
                    }
                    if (!root || itemType != LibraryItems.FOLDERS) {
                        LibraryChoice("Status", status, LibraryStatus.entries, { it.label }, !deleting && !saving) {
                            status = it; clearSelection()
                        }
                        LibraryChoice("Sort", sort, LibrarySort.entries, { it.label }, !deleting && !saving) { sort = it }
                    }
                } else if (root && itemType != LibraryItems.ALL) {
                    Text(itemType.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                deleteMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
            if (!loaded || deleting) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (results.folders.isEmpty() && results.recordings.isEmpty()) item {
                Text(if (search.isNotBlank()) "No matches" else if (root) "No items to show" else "This folder is empty",
                    style = MaterialTheme.typography.bodyMedium)
            }
            items(if (loaded) results.folders else emptyList(), key = { "folder-" + it.id }) { folder ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).heightIn(min = 56.dp).clickable(enabled = !deleting && !saving, role = Role.Button) { openFolder(folder.id) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_recording_folder), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            folder.name,
                            modifier = Modifier.weight(1f),
                            maxLines = if (largeText) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box {
                        IconButton(enabled = canEdit && !selecting, onClick = { folderMenu = folder.id }) {
                            Icon(painterResource(R.drawable.ic_more), contentDescription = "Options for " + folder.name)
                        }
                        DropdownMenu(expanded = folderMenu == folder.id, onDismissRequest = { folderMenu = null }) {
                            DropdownMenuItem(text = { Text("Rename") }, onClick = {
                                folderMenu = null; editingId = folder.id; name = folder.name; error = null; editor = "rename"
                            })
                            DropdownMenuItem(text = { Text("Delete folder") }, onClick = {
                                folderMenu = null; editingId = folder.id; error = null; editor = "delete-folder"
                            })
                        }
                    }
                }
                HorizontalDivider()
            }
            items(if (loaded) results.recordings else emptyList(), key = { "recording-" + it.id }) { session ->
                val path = if (root) folderNames[membership[session.id]] else null
                RecordingRow(
                    session, 0,
                    enabled = !deleting && !saving && (!selecting || canEdit && session.deletableFromLibrary()),
                    checked = if (selecting) session.id in selectedIds else null,
                    contextLabel = if (session.id in failedDeletionIds) "Deletion needs attention" else path,
                    onOpen = {
                        if (selecting) {
                            val id = session.id
                            selectedIds = ArrayList(if (id in selectedIds) selectedIds - id else selectedIds + id)
                        } else onOpen(session)
                    },
                )
            }
        }
    }
}

@Composable
internal fun SelectionActions(selectedCount: Int, enabled: Boolean, onDelete: () -> Unit, onMove: (() -> Unit)? = null) {
    Surface(shadowElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("$selectedCount selected", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            onMove?.let {
                TextButton(enabled = enabled && selectedCount > 0, onClick = it) { Text("Move") }
            }
            TextButton(
                enabled = enabled && selectedCount > 0,
                onClick = onDelete,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Delete") }
        }
    }
}

@Composable
private fun <T> LibraryChoice(label: String, value: T, options: List<T>, title: (T) -> String, enabled: Boolean, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(enabled = enabled, onClick = { expanded = true }) { Text("$label · " + title(value)) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in options) {
                DropdownMenuItem(text = { Text(title(option)) }, onClick = { expanded = false; onSelect(option) })
            }
        }
    }
}
