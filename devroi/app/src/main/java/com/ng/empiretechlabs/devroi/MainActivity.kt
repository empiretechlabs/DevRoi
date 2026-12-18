package com.ng.empiretechlabs.devroi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_UPDATES = "com.ng.empiretechlabs.devroi.UPDATES"
    }

    private var openUpdates: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as DevRoiApp
        runCatching {
            SelfUpdate.schedule(applicationContext)
            SelfUpdate.load(applicationContext)
        }
        setContent {
            DevRoiTheme {
                var wantUpdates by remember { mutableStateOf(intent?.action == ACTION_UPDATES) }
                openUpdates = { wantUpdates = true }
                LaunchedEffect(Unit) {
                    Installer.events.collect { ev ->
                        when (ev) {
                            is InstallEvent.NeedsConfirmation -> startActivity(ev.confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            is InstallEvent.Failure -> if (ev.packageName == packageName) SelfUpdate.failed(ev.message)
                            is InstallEvent.Success -> Unit
                        }
                    }
                }
                AppRoot(
                    store = app.store,
                    mongo = app.mongo,
                    openUpdates = wantUpdates,
                    onUpdatesConsumed = { wantUpdates = false },
                )
            }
        }
        if (intent?.action == ACTION_UPDATES) openUpdates?.invoke()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_UPDATES) openUpdates?.invoke()
    }
}

private sealed class Screen {
    data object Hub : Screen()
    data object Updates : Screen()
    data object MongoHome : Screen()
    data object Databases : Screen()
    data class Collections(val db: String) : Screen()
    data class Documents(val db: String, val coll: String) : Screen()
    data class Document(val db: String, val coll: String, val json: String, val isNew: Boolean) : Screen()
    data class Indexes(val db: String, val coll: String) : Screen()
}

@Composable
private fun AppRoot(
    store: ConnectionStore,
    mongo: MongoSession,
    openUpdates: Boolean,
    onUpdatesConsumed: () -> Unit,
) {
    var screen by remember { mutableStateOf<Screen>(Screen.Hub) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val saved by store.connections.collectAsState(initial = emptyList())
    val updateState by SelfUpdate.state.collectAsState()

    LaunchedEffect(openUpdates) {
        if (openUpdates) {
            screen = Screen.Updates
            onUpdatesConsumed()
        }
    }

    val ctx = LocalContext.current
    fun run(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            message = ""
            try {
                block()
            } catch (t: Throwable) {
                // LinkageError (missing JNDI on Android) is not an Exception — must not crash the app.
                val text = (t.message ?: t.javaClass.simpleName).take(240)
                message = text
                Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    if (about) {
        AlertDialog(
            onDismissRequest = { about = false },
            title = { Text(stringResource(R.string.app_name)) },
            text = { Text(stringResource(R.string.about_text)) },
            confirmButton = { TextButton(onClick = { about = false }) { Text("OK") } },
        )
    }

    when (val s = screen) {
        Screen.Hub -> HubScreen(
            updateAvailable = updateState.available,
            onAbout = { about = true },
            onUpdates = { screen = Screen.Updates },
            onOpenMongo = { screen = Screen.MongoHome },
        )
        Screen.Updates -> SelfUpdateScreen(onBack = { screen = Screen.Hub })
        Screen.MongoHome -> MongoHomeScreen(
            saved = saved, busy = busy, message = message,
            onBack = { screen = Screen.Hub },
            onConnect = { uri, name, doSave ->
                run {
                    mongo.connect(uri)
                    if (doSave) store.save(name, uri)
                    screen = Screen.Databases
                    tick++
                }
            },
            onOpenSaved = { c ->
                run {
                    mongo.connect(c.uri)
                    screen = Screen.Databases
                    tick++
                }
            },
            onForget = { id -> scope.launch { store.forget(id) } },
        )
        Screen.Databases -> DatabasesScreen(
            busy = busy, message = message, showSystem = showSystem, reloadKey = tick,
            onShowSystem = { showSystem = it; tick++ },
            onBack = { run { mongo.disconnect(); screen = Screen.MongoHome } },
            onReload = { tick++ },
            load = { mongo.databases(showSystem) },
            onOpen = { screen = Screen.Collections(it); tick++ },
            run = ::run,
        )
        is Screen.Collections -> CollectionsScreen(
            db = s.db, busy = busy, message = message, reloadKey = tick,
            onBack = { screen = Screen.Databases; tick++ },
            onReload = { tick++ },
            load = { mongo.collections(s.db) },
            onOpen = { screen = Screen.Documents(s.db, it); tick++ },
            run = ::run,
        )
        is Screen.Documents -> DocumentsScreen(
            db = s.db, coll = s.coll, busy = busy, message = message, reloadKey = tick,
            onBack = { screen = Screen.Collections(s.db); tick++ },
            onReload = { tick++ },
            onOpen = { row -> screen = Screen.Document(s.db, s.coll, row.json, false) },
            onNew = { screen = Screen.Document(s.db, s.coll, "{\n  \n}", true) },
            onIndexes = { screen = Screen.Indexes(s.db, s.coll); tick++ },
            count = { f -> mongo.count(s.db, s.coll, f) },
            load = { f, skip, limit -> mongo.documents(s.db, s.coll, f, skip, limit) },
            run = ::run,
        )
        is Screen.Document -> DocumentScreen(
            initial = s.json, isNew = s.isNew, busy = busy, message = message,
            onBack = { screen = Screen.Documents(s.db, s.coll); tick++ },
            onSave = { json ->
                run {
                    mongo.replaceOrInsert(s.db, s.coll, json)
                    screen = Screen.Documents(s.db, s.coll)
                    tick++
                }
            },
            onDelete = if (s.isNew) null else { json ->
                run {
                    mongo.delete(s.db, s.coll, json)
                    screen = Screen.Documents(s.db, s.coll)
                    tick++
                }
            },
        )
        is Screen.Indexes -> IndexesScreen(
            busy = busy, message = message, reloadKey = tick,
            onBack = { screen = Screen.Documents(s.db, s.coll) },
            load = { mongo.indexes(s.db, s.coll) },
            run = ::run,
        )
    }
}

@Composable
private fun HubScreen(
    updateAvailable: SelfUpdate.Release?,
    onAbout: () -> Unit,
    onUpdates: () -> Unit,
    onOpenMongo: () -> Unit,
) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val version = remember { SelfUpdate.installedVersion(ctx) }

    LazyColumn(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(Modifier.padding(top = 20.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                        Text(
                            stringResource(R.string.hub_tagline),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.hub_version, version),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, stringResource(R.string.more_options))
                        }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.upd_menu)) },
                                leadingIcon = { Icon(Icons.Default.Download, null) },
                                onClick = { menu = false; onUpdates() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.about)) },
                                leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                onClick = { menu = false; onAbout() },
                            )
                        }
                    }
                }
            }
        }

        updateAvailable?.let { r ->
            item(key = "update") {
                Card(
                    Modifier.fillMaxWidth().clickable(onClick = onUpdates),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Default.Download, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.upd_available, r.version),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                stringResource(R.string.upd_banner_action),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }

        item {
            Text(
                stringResource(R.string.hub_tools),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        item {
            ToolTile(
                title = stringResource(R.string.tool_mongo_title),
                subtitle = stringResource(R.string.tool_mongo_desc),
                icon = Icons.Default.Storage,
                onClick = onOpenMongo,
            )
        }

        item {
            ToolTile(
                title = stringResource(R.string.tool_coming_title),
                subtitle = stringResource(R.string.tool_coming_desc),
                icon = Icons.Default.Add,
                enabled = false,
                onClick = {},
            )
        }
    }
}

@Composable
private fun ToolTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val container = if (enabled) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    Card(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    null,
                    tint = if (enabled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (enabled) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MongoHomeScreen(
    saved: List<SavedConnection>,
    busy: Boolean,
    message: String,
    onBack: () -> Unit,
    onConnect: (String, String, Boolean) -> Unit,
    onOpenSaved: (SavedConnection) -> Unit,
    onForget: (String) -> Unit,
) {
    var uri by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var save by remember { mutableStateOf(true) }
    var adding by remember { mutableStateOf(saved.isEmpty()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.tool_mongo_title))
                        Text(
                            stringResource(R.string.tool_mongo_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (adding || saved.isEmpty()) {
                        Text(stringResource(R.string.home_intro), style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(
                            value = uri, onValueChange = { uri = it },
                            label = { Text(stringResource(R.string.uri_label)) },
                            placeholder = { Text(stringResource(R.string.uri_hint)) },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        OutlinedTextField(
                            value = name, onValueChange = { name = it },
                            label = { Text(stringResource(R.string.name_optional)) },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Switch(checked = save, onCheckedChange = { save = it })
                            Text(stringResource(R.string.save_connection), style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy && uri.isNotBlank(), onClick = { onConnect(uri.trim(), name, save) }) {
                                Text(stringResource(R.string.connect))
                            }
                            if (saved.isNotEmpty()) TextButton(onClick = { adding = false; uri = ""; name = "" }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    } else {
                        Button(onClick = { adding = true }) { Text(stringResource(R.string.connect)) }
                    }
                    StatusLine(busy, message)
                }
            }
            if (saved.isNotEmpty()) {
                item { Text(stringResource(R.string.saved), style = MaterialTheme.typography.titleMedium) }
                items(saved, key = { it.id }) { c ->
                    ListCard(
                        title = c.name,
                        subtitle = maskUri(c.uri),
                        icon = { Icon(Icons.Default.Storage, null, tint = MaterialTheme.colorScheme.primary) },
                        onClick = { onOpenSaved(c) },
                        trailing = {
                            IconButton(onClick = { onForget(c.id) }) {
                                Icon(Icons.Default.Delete, stringResource(R.string.forget))
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatabasesScreen(
    busy: Boolean, message: String, showSystem: Boolean, reloadKey: Int,
    onShowSystem: (Boolean) -> Unit, onBack: () -> Unit, onReload: () -> Unit,
    load: suspend () -> List<DbInfo>, onOpen: (String) -> Unit, run: ((suspend () -> Unit) -> Unit),
) {
    var rows by remember { mutableStateOf<List<DbInfo>>(emptyList()) }
    LaunchedEffect(reloadKey, showSystem) {
        run { rows = load() }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.databases)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
                actions = {
                    IconButton(onClick = onReload) { Icon(Icons.Default.Refresh, stringResource(R.string.reload)) }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(checked = showSystem, onCheckedChange = onShowSystem)
                    Text(stringResource(R.string.show_system), style = MaterialTheme.typography.bodyMedium)
                }
                Text(stringResource(R.string.system_db_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StatusLine(busy, message)
            }
            if (!busy && rows.isEmpty() && message.isEmpty()) {
                item { Text(stringResource(R.string.empty_dbs), style = MaterialTheme.typography.bodyMedium) }
            }
            items(rows, key = { it.name }) { db ->
                ListCard(
                    title = db.name,
                    subtitle = db.sizeOnDisk?.let { formatBytes(it) },
                    icon = { Icon(Icons.Default.Storage, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = { onOpen(db.name) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollectionsScreen(
    db: String, busy: Boolean, message: String, reloadKey: Int,
    onBack: () -> Unit, onReload: () -> Unit,
    load: suspend () -> List<CollInfo>, onOpen: (String) -> Unit, run: ((suspend () -> Unit) -> Unit),
) {
    var rows by remember { mutableStateOf<List<CollInfo>>(emptyList()) }
    LaunchedEffect(reloadKey, db) { run { rows = load() } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Column {
                    Text(stringResource(R.string.collections))
                    Text(db, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
                actions = { IconButton(onClick = onReload) { Icon(Icons.Default.Refresh, null) } },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { StatusLine(busy, message) }
            if (!busy && rows.isEmpty() && message.isEmpty()) {
                item { Text(stringResource(R.string.empty_cols), style = MaterialTheme.typography.bodyMedium) }
            }
            items(rows, key = { it.name }) { col ->
                ListCard(
                    title = col.name,
                    subtitle = col.type,
                    icon = { Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = { onOpen(col.name) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentsScreen(
    db: String, coll: String, busy: Boolean, message: String, reloadKey: Int,
    onBack: () -> Unit, onReload: () -> Unit,
    onOpen: (DocRow) -> Unit, onNew: () -> Unit, onIndexes: () -> Unit,
    count: suspend (String?) -> Long,
    load: suspend (String?, Int, Int) -> List<DocRow>,
    run: ((suspend () -> Unit) -> Unit),
) {
    var filter by remember { mutableStateOf("") }
    var applied by remember { mutableStateOf<String?>(null) }
    var rows by remember { mutableStateOf<List<DocRow>>(emptyList()) }
    var total by remember { mutableStateOf<Long?>(null) }
    var skip by remember { mutableIntStateOf(0) }
    val page = 50
    fun refresh(fromStart: Boolean) {
        run {
            if (fromStart) skip = 0
            total = count(applied)
            val next = load(applied, skip, page)
            rows = if (fromStart) next else rows + next
        }
    }
    LaunchedEffect(reloadKey, db, coll, applied) { refresh(true) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Column {
                    Text(coll)
                    Text(db, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
                actions = {
                    IconButton(onClick = onIndexes) { Icon(Icons.Default.Storage, stringResource(R.string.indexes)) }
                    IconButton(onClick = onNew) { Icon(Icons.Default.Add, stringResource(R.string.new_document)) }
                    IconButton(onClick = { refresh(true); onReload() }) { Icon(Icons.Default.Refresh, null) }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it },
                    label = { Text(stringResource(R.string.filter)) },
                    placeholder = { Text(stringResource(R.string.filter_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2, maxLines = 4,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(onClick = { applied = filter.trim().ifEmpty { null }; skip = 0 }) {
                        Text(stringResource(R.string.apply_filter))
                    }
                    TextButton(onClick = { filter = ""; applied = null; skip = 0 }) {
                        Text(stringResource(R.string.clear_filter))
                    }
                }
                total?.let {
                    Text(stringResource(R.string.count_docs, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusLine(busy, message)
            }
            if (!busy && rows.isEmpty() && message.isEmpty()) {
                item { Text(stringResource(R.string.empty_docs), style = MaterialTheme.typography.bodyMedium) }
            }
            items(rows, key = { it.id + it.json.hashCode() }) { row ->
                ListCard(
                    title = row.id,
                    subtitle = row.preview,
                    icon = { Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = { onOpen(row) },
                )
            }
            if (rows.isNotEmpty() && (total == null || rows.size < total!!)) {
                item {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = { skip = rows.size; refresh(false) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.load_more)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentScreen(
    initial: String, isNew: Boolean, busy: Boolean, message: String,
    onBack: () -> Unit, onSave: (String) -> Unit, onDelete: ((String) -> Unit)?,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    val ctx = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) stringResource(R.string.new_document) else "Document") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
                actions = {
                    IconButton(onClick = {
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        cm.setPrimaryClip(ClipData.newPlainText("json", text))
                        Toast.makeText(ctx, R.string.copy_json, Toast.LENGTH_SHORT).show()
                    }) { Icon(Icons.Default.Description, stringResource(R.string.copy_json)) }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 200.dp),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            )
            StatusLine(busy, message)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && text.isNotBlank(), onClick = { onSave(text) }) {
                    Text(stringResource(R.string.save_document))
                }
                onDelete?.let { del ->
                    OutlinedButton(enabled = !busy, onClick = { del(text) }) {
                        Text(stringResource(R.string.delete_document))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IndexesScreen(
    busy: Boolean, message: String, reloadKey: Int,
    onBack: () -> Unit, load: suspend () -> List<String>, run: ((suspend () -> Unit) -> Unit),
) {
    var rows by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(reloadKey) { run { rows = load() } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.indexes)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { StatusLine(busy, message) }
            items(rows) { json ->
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Text(
                        json,
                        Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        }
    }
}

@Composable
private fun ListCard(
    title: String,
    subtitle: String?,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Card(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { icon() }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun StatusLine(busy: Boolean, message: String) {
    if (busy) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.connecting), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (message.isNotEmpty()) {
        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

private fun maskUri(uri: String): String = try {
    val scheme = uri.substringBefore("://", "mongodb")
    val rest = uri.substringAfter("://")
    val hostPart = if ("@" in rest.substringBefore("/")) rest.substringAfter("@") else rest
    "$scheme://•••@${hostPart.take(48)}"
} catch (_: Exception) {
    "mongodb://•••"
}

private fun formatBytes(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "${n / 1024} KB"
    else -> "${n / (1024 * 1024)} MB"
}
