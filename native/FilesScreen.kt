// Ported from rushiranpise/Shizuku-Next @ acf26ca97515449a6d831fd1ae352090fa12d4a7 (Apache-2.0); adapted for QTools Domain.
package com.qtools.originos

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.MenuDefaults
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.qtools.originos.BuildConfig
import com.qtools.originos.R

/** How the rows of a folder are ordered. Folders are always first, whatever this says. */
private enum class Sort {
    NAME,
    SIZE,
    MODIFIED
}

/** A question the screen has to ask before it can do something: a name, usually. */
private sealed interface Ask {
    val title: Int
    val initial: String

    data class Rename(override val initial: String) : Ask {
        override val title = R.string.files_action_rename
    }

    data class Folder(override val initial: String = "") : Ask {
        override val title = R.string.files_action_new_folder
    }

    data class Backup(override val initial:String="") : Ask { override val title=R.string.files_backup }
    data class Restore(override val initial:String="") : Ask { override val title=R.string.files_restore }
    data class Archive(override val initial: String) : Ask {
        override val title = R.string.files_dialog_compress
    }
}

/**
 * The filesystem, as the shell sees it.
 *
 * The purpose is the directories this app cannot open by itself. `Android/data` is the one
 * everybody wants - an app's own files, where a game keeps its saves and a messenger keeps its
 * downloads - and on any modern Android it is readable only by that app, the shell, and root.
 * Shizuku is the shell, so this screen shows it, and everything it can do it does there too.
 *
 * Tapping a file hands it to whatever app owns that kind of file, through a grant that lasts as
 * long as the intent. That matters more here than in an ordinary file manager: the file is one
 * this app cannot read, so "open with" is the only way to do anything with it at all.
 *
 * The operations are the app's own work over the service's descriptors - see [FileOperations] -
 * which is what lets a copy of a two-gigabyte folder show how far it has got and take no for an
 * answer part way through.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(bottomPadding: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val tap=fileTap()
    val compactHeight=LocalConfiguration.current.screenHeightDp<480
    var path by rememberSaveable { mutableStateOf(Internal) }
    var storage by remember { mutableStateOf<PrivilegedFiles.Listing?>(null) }
    var properties by remember { mutableStateOf<Pair<String,PrivilegedFiles.Entry>?>(null) }
    var listingPath by remember { mutableStateOf<String?>(null) }
    var listedEntries by remember { mutableStateOf<List<PrivilegedFiles.Entry>?>(null) }
    val entries=if(listingPath==path)listedEntries else null
    var failure by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var sort by remember { mutableStateOf(Sort.NAME) }
    var descending by remember { mutableStateOf(false) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var installPaths by remember { mutableStateOf<List<String>>(emptyList()) }

    // Selected by full path rather than by name: two folders in one pane can hold the same name,
    // and a selection that survives a rename has to be about the file, not the row.
    var selected by remember { mutableStateOf(setOf<String>()) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var actionsMenu by remember { mutableStateOf(false) }

    // What was copied or cut, and whether the originals are still there. Kept across a folder
    // change, because that is the whole point of a clipboard: copy in one place, paste in another.
    var clipboard by remember { mutableStateOf<Pair<List<String>, Boolean>?>(null) }

    var progress by remember { mutableStateOf<FileOperations.Progress?>(null) }
    val cancelling = remember { AtomicBoolean(false) }

    // Installing is the one thing a package is for, so tapping one goes to the installer rather
    // than through "open with" - which would offer a package installer the system has to ask
    // about, where this runs the command itself.
    var archiveSources by remember { mutableStateOf<List<String>>(emptyList()) }
    var restoreSource by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled=progress!=null||selected.isNotEmpty()||path!=Internal){
        if(progress!=null)cancelling.set(true) else if(selected.isNotEmpty())selected=emptySet() else path=parentPath(path)?:Internal
    }

    val selecting = selected.isNotEmpty()

    /**
     * Runs one operation, with the progress and the cancelling it needs.
     *
     * The state the operation reports into is written from the worker thread deliberately: it is
     * the operation's own thread that knows how far it has got, and every write here is a single
     * assignment of an immutable value.
     */
    fun start(
        stage: FileOperations.Stage,
        work: suspend ((FileOperations.Progress) -> Unit, () -> Boolean) -> FileOperations.Outcome
    ) {
        if (progress != null) return
        cancelling.set(false)
        progress = FileOperations.Progress(stage, "", 0, 0)
        scope.launch {
            val result=try{withContext(Dispatchers.IO){work({ report -> progress = report },{ cancelling.get() })}}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){FileOperations.Outcome.Failed(e.message?:"Operation failed")}
            progress = null
            when(result){
                is FileOperations.Outcome.Failed -> Toast.makeText(context,result.message,Toast.LENGTH_LONG).show()
                is FileOperations.Outcome.DoneWithMessage -> Toast.makeText(context,result.message,Toast.LENGTH_LONG).show()
                else -> Unit
            }
            version++
        }
    }

    fun selectedPaths(): List<String> = entries.orEmpty()
        .filter { join(path, it.name) in selected }
        .map { join(path, it.name) }

    fun putClipboard(cut:Boolean){
        val targets=selectedPaths()
        if(targets.isNotEmpty()){clipboard=targets to cut;selected=emptySet()}
        actionsMenu=false
    }
    fun pasteClipboard(){
        val (targets,cut)=clipboard?:return
        val destination=path
        if(progress!=null||entries==null)return
        start(if(cut)FileOperations.Stage.MOVING else FileOperations.Stage.COPYING){report,cancelled->
            if(cut)FileOperations.move(targets,destination,report,cancelled) else FileOperations.copy(targets,destination,report,cancelled)
        }
        if(cut)clipboard=null
        selected=emptySet()
    }
    fun archiveSelection(){
        actionsMenu=false
        val only=selectedPaths()
        val destination=path
        if(only.size==1&&only.first().endsWith(".zip",ignoreCase=true)){
            val archive=only.first()
            val folder=archive.substringAfterLast('/').dropLast(4).ifBlank{"archive-extracted"}
            start(FileOperations.Stage.EXTRACTING){report,cancelled->
                FileOperations.extract(archive,join(destination,folder),report,cancelled)
            }
        }else if(only.isNotEmpty()){
            archiveSources=only
            ask=Ask.Archive(defaultArchiveName(only))
        }
        selected=emptySet()
    }
    fun openEntry(full:String,entry:PrivilegedFiles.Entry){
        if(entry.directory){path=full;selected=emptySet();return}
        if(NativeFileInstaller.supported(full))installPaths=listOf(full)
        else scope.launch{if(!openWith(context,full,entry.name))preview=Preview.Loading(full)}
    }

    LaunchedEffect(path, version) {
        val requested=path
        listingPath=null
        listedEntries=null
        storage=null
        failure=null
        val loaded=withContext(Dispatchers.IO){runCatching{PrivilegedFiles.list(requested)}}
        val listing=loaded.getOrNull()
        listedEntries=listing?.entries
        listingPath=requested
        storage=listing
        // The platform's own words when it gave any: "Permission denied" is the answer to why
        // somebody cannot see a folder, and a generic failure would throw that away.
        failure = loaded.exceptionOrNull()?.message
    }

    // A selection belongs to the folder it was made in; nothing below this is about the old one.
    LaunchedEffect(path) { selected=emptySet();actionsMenu=false }
    LaunchedEffect(selecting){if(!selecting)actionsMenu=false}

    val shown = remember(entries, sort, descending, showHidden) {
        val visible = entries.orEmpty().filter { showHidden || !it.name.startsWith(".") }
        val by = when (sort) {
            Sort.NAME -> compareBy<PrivilegedFiles.Entry> { it.name.lowercase() }
            Sort.SIZE -> compareBy { it.size }
            Sort.MODIFIED -> compareBy { it.modified }
        }
        visible.sortedWith(
            compareByDescending<PrivilegedFiles.Entry> { it.directory }
                .then(if (descending) by.reversed() else by)
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selecting) {
            TopAppBar(
                // One line, and room for it: six action icons in this bar left the title about
                // seventy points wide, which broke "1 selected" across three lines. They live in
                // the overflow now and the count is the only thing up here.
                title = {
                    Text(
                        stringResource(R.string.files_selected_count, selected.size),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.background),
                windowInsets = watchTopAppBarInsets(),
                navigationIcon = {
                    IconButton(onClick = { tap();selected = emptySet() }) {
                        Icon(Icons.Outlined.Close, contentDescription = null)
                    }
                },
                actions = {
                    // Delete is out here on its own because it is the one that cannot be undone,
                    // so it should not be a menu away from the finger that just selected things.
                    IconButton(onClick = { tap();confirmingDelete = true }) {
                        Icon(
                            FileGlyphs.icon("trash"),
                            tint=MaterialTheme.colorScheme.error,
                            contentDescription = stringResource(R.string.files_action_delete)
                        )
                    }
                    IconButton(onClick = { tap();actionsMenu = true }) {
                        Icon(FileGlyphs.icon("more"), contentDescription = "More file actions")
                    }
                    FileActionMenu(expanded = actionsMenu, onDismissRequest = { actionsMenu = false }, title="${selected.size} selected") {
                        FileMenuItem(
                            text = { Text(stringResource(R.string.files_action_select_all)) },
                            leadingIcon = { Icon(Icons.Outlined.SelectAll, contentDescription = null) },
                            onClick = {
                                actionsMenu = false
                                selected = shown.map { join(path, it.name) }.toSet()
                            }
                        )
                        val apkSelection=selectedPaths()
                        if(apkSelection.isNotEmpty()&&apkSelection.size<=128&&apkSelection.all{it.endsWith(".apk",true)}) FileMenuItem(
                            text={Text("Install selected APKs")},
                            onClick={actionsMenu=false;installPaths=apkSelection;selected=emptySet()}
                        )
                        if (selected.size == 1) {
                            val single=selectedPaths().firstOrNull()
                            val entry=entries.orEmpty().firstOrNull{join(path,it.name)==single}
                            if(single!=null&&entry!=null){
                                FileMenuItem(text={Text("Open")},leadingIcon={Icon(FileGlyphs.icon("next"),null)},onClick={actionsMenu=false;selected=emptySet();openEntry(single,entry)})
                                FileMenuItem(text={Text("Properties")},leadingIcon={Icon(FileGlyphs.icon("info"),null)},onClick={actionsMenu=false;properties=single to entry})
                            }
                            if(single?.endsWith(".zip",true)==true&&entry?.directory==false) FileMenuItem(
                                text={Text(stringResource(R.string.files_restore))},
                                onClick={actionsMenu=false;restoreSource=single;ask=Ask.Restore()}
                            )
                            if(single!=null&&entries.orEmpty().any{join(path,it.name)==single&&!it.directory}) FileMenuItem(
                                text={Text("Text preview")},
                                onClick={actionsMenu=false;selected=emptySet();preview=Preview.Loading(single)}
                            )
                            FileMenuItem(
                                text = { Text(stringResource(R.string.files_action_rename)) },
                                leadingIcon = {
                                    Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = null)
                                },
                                onClick = {
                                    actionsMenu = false
                                    val only = selectedPaths().firstOrNull() ?: return@FileMenuItem
                                    ask = Ask.Rename(only.substringAfterLast('/'))
                                }
                            )
                        }
                        FileMenuItem(
                            text = { Text(stringResource(R.string.files_action_copy)) },
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                            onClick = { putClipboard(false) }
                        )
                        FileMenuItem(
                            text = { Text(stringResource(R.string.files_action_cut)) },
                            leadingIcon = { Icon(Icons.Outlined.ContentCut, contentDescription = null) },
                            onClick = { putClipboard(true) }
                        )
                        FileMenuItem(
                            text = { Text(stringResource(R.string.files_action_compress)) },
                            leadingIcon = { Icon(Icons.Outlined.FolderZip, contentDescription = null) },
                            onClick = { archiveSelection() }
                        )
                        FileMenuItem(text={Text("Delete")},leadingIcon={Icon(FileGlyphs.icon("trash"),null)},destructive=true,onClick={actionsMenu=false;confirmingDelete=true})
                    }
                }
            )
        } else {
            TopAppBar(
                title = { Text("File Manager",maxLines=1,overflow=TextOverflow.Ellipsis) },
                colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.background),
                windowInsets = watchTopAppBarInsets(),
                navigationIcon = {
                    IconButton(onClick = { tap();val parent=parentPath(path);if(path==Internal||parent==null)onBack() else path=parent }) {
                        Icon(FileGlyphs.icon("back"), contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick={tap();version++}){
                        Icon(FileGlyphs.icon("refresh"),stringResource(R.string.device_refresh))
                    }
                    IconButton(onClick={tap();sortMenu=true}){
                        Icon(FileGlyphs.icon("more"),"File options")
                    }
                    FileActionMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false },title="File options") {
                        FileMenuItem(text={Text(stringResource(R.string.files_action_new_folder))},leadingIcon={Icon(FileGlyphs.icon("plus"),null)},onClick={sortMenu=false;ask=Ask.Folder()})
                        FileMenuItem(text={Text(stringResource(R.string.files_backup))},onClick={sortMenu=false;ask=Ask.Backup()})
                        Sort.entries.forEach { option ->
                            FileMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            when (option) {
                                                Sort.NAME -> R.string.files_sort_name
                                                Sort.SIZE -> R.string.files_sort_size
                                                Sort.MODIFIED -> R.string.files_sort_modified
                                            }
                                        )
                                    )
                                },
                                onClick = { sort = option; sortMenu = false }
                            )
                        }
                        FileMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (descending) R.string.files_sort_ascending
                                        else R.string.files_sort_descending
                                    )
                                )
                            },
                            onClick = { descending = !descending; sortMenu = false }
                        )
                        FileMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (showHidden) R.string.files_hide_hidden
                                        else R.string.files_show_hidden
                                    )
                                )
                            },
                            onClick = { showHidden = !showHidden; sortMenu = false }
                        )
                    }
                }
            )
        }

        if(!selecting&&!compactHeight&&path==Internal&&listingPath==path&&storage!=null)StorageSummary(storage!!)
        if(!selecting){
            Row(
                modifier=Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=6.dp),
                horizontalArrangement=Arrangement.spacedBy(6.dp)
            ){
                Roots.forEach{root->RootChip(stringResource(root.label),path==root.path){tap();selected=emptySet();path=root.path}}
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
            Icon(FileGlyphs.icon("folder"),contentDescription=null,tint=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically){
                Breadcrumbs(path){next->tap();selected=emptySet();path=next}
            }
            if(entries!=null)Text("${shown.size}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(!selecting){
                IconButton(onClick={tap();ask=Ask.Folder()}){Icon(FileGlyphs.icon("plus"),stringResource(R.string.files_action_new_folder))}
                IconButton(onClick={tap();sortMenu=true}){Icon(FileGlyphs.icon("sliders"),stringResource(R.string.files_sort))}
            }
        }
        if(!selecting&&clipboard!=null){
            Surface(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),shape=FileActionShape,color=MaterialTheme.colorScheme.surfaceContainerHighest){
                Row(Modifier.padding(horizontal=12.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                    Text("${clipboard!!.first.size} item(s) ready to ${if(clipboard!!.second)"move" else "copy"}",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    IconButton(enabled=entries!=null&&progress==null,onClick={tap();pasteClipboard()}){Icon(Icons.Outlined.ContentPaste,"Paste here",tint=MaterialTheme.colorScheme.primary)}
                    IconButton(onClick={tap();clipboard=null}){Icon(Icons.Outlined.Close,"Clear clipboard")}
                }
            }
        }

        val current = entries
        when {
            current == null && failure == null -> CenteredMessage { CircularProgressIndicator() }

            !PrivilegedFiles.isAvailable() -> CenteredMessage {
                Text(
                    text = stringResource(R.string.files_needs_shizuku),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }

            // A refusal is the platform's, and it is worth showing rather than flattening into
            // "empty": /data as the shell is denied, and saying so is the answer to the question
            // that sent somebody here.
            failure != null -> CenteredMessage {
                Text(
                    text = stringResource(R.string.files_failed, path) +
                        "\n\n" + failure.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            shown.isEmpty() -> CenteredMessage {
                Text(
                    text = stringResource(
                        if (!showHidden && current.orEmpty().isNotEmpty()) {
                            R.string.files_all_hidden
                        } else {
                            R.string.files_empty
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 4.dp,
                    end = 16.dp,
                    bottom = bottomPadding
                ),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                parentPath(path)?.let { parent ->
                    item {
                        FileRow(
                            // The app's own back arrow rather than an up arrow: this row and the
                            // button in the bar do the same thing one level apart, and they read
                            // as the same control when they are drawn as the same mark.
                            //
                            // Where it goes is not written beside it: the path at the top of the
                            // screen is where you are, and its last part is the folder this row
                            // leaves for - saying it twice is what made this row read as a second
                            // heading rather than as a way out.
                            icon = FileGlyphs.icon("back"),
                            name = "..",
                            detail = null,
                            selected = false,
                            selecting = selecting,
                            onClick = { tap();selected=emptySet();path = parent },
                            onLongClick = {},
                            first=true,last=true
                        )
                    }
                }

                itemsIndexed(shown, key = { _,entry -> entry.name }) { index,entry ->
                    val full = join(path, entry.name)
                    FileRow(
                        icon = kindOf(entry.name, entry.directory).icon,
                        name = entry.name,
                        detail = if (entry.directory) "Folder" else detail(entry),
                        selected = full in selected,
                        selecting = selecting,
                        onClick = {
                            tap()
                            if(selecting)selected=toggle(selected,full) else openEntry(full,entry)
                        },
                        onLongClick = { tap();selected = toggle(selected, full) },
                        onMore={tap();selected=setOf(full);actionsMenu=true},
                        first=index==0,last=index==shown.lastIndex,folder=entry.directory
                    )
                }
            }

            ScrollToTopButton(
                listState = listState,
                bottomPadding = bottomPadding,
                modifier = Modifier.align(Alignment.BottomEnd)
            )
            }
            }
        }
        if(selecting){
            FileSelectionBar(
                onCopy={tap();putClipboard(false)},onCut={tap();putClipboard(true)},
                onZip={tap();archiveSelection()},onDelete={tap();confirmingDelete=true},onMore={tap();actionsMenu=true}
            )
        }
    }

    properties?.let{(full,entry)->
        AppAlertDialog(onDismissRequest={properties=null},title={Text("Properties")},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(entry.name,style=MaterialTheme.typography.titleSmall)
                Text(full)
                Text(if(entry.directory)"Folder" else "${sizeText(entry.size)} · ${entry.size} bytes")
                Text("Modified: "+DateFormat.getDateTimeInstance().format(Date(entry.modified)))
            }
        },confirmButton={PillButton(onClick={properties=null}){Text("Close")}})
    }
    if(installPaths.isNotEmpty())FileInstallerDialog(installPaths){installPaths=emptyList();version++}

    preview?.let { shown ->
        PreviewDialog(
            preview = shown,
            onDismiss = { preview = null },
            onLoaded = { loaded -> preview = loaded }
        )
    }

    progress?.let { running ->
        ProgressDialog(progress = running, onCancel = { cancelling.set(true) })
    }

    ask?.let { question ->
        NameDialog(
            ask = question,
            onDismiss = { ask = null },
            onConfirm = { name ->
                ask = null
                val trimmed = name.trim()
                if (trimmed.isEmpty()) return@NameDialog
                when (question) {
                    is Ask.Rename -> {
                        val from = selectedPaths().firstOrNull() ?: return@NameDialog
                        val to = join(path, trimmed)
                        start(FileOperations.Stage.MOVING) { _, _ ->
                            runCatching {
                                if (PrivilegedFiles.rename(from, to)) {
                                    FileOperations.Outcome.Done
                                } else {
                                    FileOperations.Outcome.Failed("could not rename to $trimmed")
                                }
                            }.getOrElse { FileOperations.Outcome.Failed(it.message ?: "rename failed") }
                        }
                        selected = emptySet()
                    }

                    is Ask.Folder -> start(FileOperations.Stage.MOVING) { _, _ ->
                        runCatching {
                            PrivilegedFiles.mkdir(join(path, trimmed))
                            FileOperations.Outcome.Done
                        }.getOrElse {
                            FileOperations.Outcome.Failed(it.message ?: "could not make the folder")
                        }
                    }

                    is Ask.Backup -> {
                        val dest=path
                        start(FileOperations.Stage.BACKUP){report,cancelled->FileOperations.backup(trimmed,dest,report,cancelled)}
                    }
                    is Ask.Restore -> {
                        val archive=restoreSource?:return@NameDialog
                        restoreSource=null;selected=emptySet()
                        start(FileOperations.Stage.RESTORE){report,cancelled->FileOperations.restore(trimmed,archive,report,cancelled)}
                    }
                    is Ask.Archive -> {
                        val target = join(path, ensureZipSuffix(trimmed))
                        val sources = archiveSources
                        archiveSources = emptyList()
                        start(FileOperations.Stage.COMPRESSING) { report, cancelled ->
                            FileOperations.compress(sources, target, report, cancelled)
                        }
                    }
                }
            }
        )
    }

    if (confirmingDelete) {
        val count = selected.size
        AppAlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.files_dialog_delete_title, count)) },
            text = { Text(stringResource(R.string.files_dialog_delete_message)) },
            confirmButton = {
                PillButtonQuiet(colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.surfaceContainerHighest,contentColor=MaterialTheme.colorScheme.error),onClick = {
                    confirmingDelete = false
                    val targets = selectedPaths()
                    selected = emptySet()
                    start(FileOperations.Stage.DELETING) { report, cancelled ->
                        FileOperations.remove(targets, report, cancelled)
                    }
                }) { Text(stringResource(R.string.files_action_delete)) }
            },
            dismissButton = {
                PillButtonQuiet(onClick = { confirmingDelete = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
}

/** One row: the mark for what it is, what it is called, and what is worth knowing about it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    icon:ImageVector,name:String,detail:String?,selected:Boolean,selecting:Boolean,
    onClick:()->Unit,onLongClick:()->Unit,
    first:Boolean=false,last:Boolean=false,folder:Boolean=false,onMore:(()->Unit)?=null
) {
    val top=if(first)16.dp else 0.dp
    val bottom=if(last)16.dp else 0.dp
    val shape=RoundedCornerShape(topStart=top,topEnd=top,bottomStart=bottom,bottomEnd=bottom)
    Surface(
        modifier=Modifier.fillMaxWidth(),
        shape=shape,
        color=if(selected)MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface,
        border=BorderStroke(0.5.dp,MaterialTheme.colorScheme.outlineVariant)
    ){
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight=56.dp)
                .combinedClickable(onClick=onClick,onLongClick=onLongClick)
                .padding(start=16.dp,end=8.dp,top=6.dp,bottom=6.dp),
            verticalAlignment=Alignment.CenterVertically
        ){
            Icon(icon,contentDescription=null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)){
                Text(name,style=MaterialTheme.typography.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(detail!=null)Text(detail,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            if(selecting)Checkbox(checked=selected,onCheckedChange=null,modifier=Modifier.padding(10.dp))
            else if(folder)Icon(FileGlyphs.icon("next"),null,tint=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(10.dp).size(18.dp))
            else if(onMore!=null)IconButton(onClick=onMore){Icon(FileGlyphs.icon("more"),"Actions for $name",tint=MaterialTheme.colorScheme.onSurfaceVariant)}
        }
    }
    if(name=="..")Spacer(Modifier.height(8.dp))
}

@Composable private fun StorageSummary(listing:PrivilegedFiles.Listing){
    val total=listing.total
    val free=listing.free
    val fraction=if(total!=null&&free!=null&&total>0)(1.0-free.toDouble()/total).toFloat().coerceIn(0f,1f) else null
    Surface(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),shape=FileCardShape,border=BorderStroke(0.5.dp,MaterialTheme.colorScheme.outlineVariant)){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Icon(FileGlyphs.icon("storage"),null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(26.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)){
                    Text("Internal storage",style=MaterialTheme.typography.titleSmall)
                    Text(if(total!=null&&free!=null)"${sizeText(free)} free of ${sizeText(total)}" else "Capacity unavailable",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if(fraction!=null)Text("${(fraction*100).toInt()}%",style=MaterialTheme.typography.titleMedium)
            }
            if(fraction!=null)LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth().height(5.dp),trackColor=MaterialTheme.colorScheme.surfaceContainerHighest)
        }
    }
}

@Composable private fun Breadcrumbs(path:String,onNavigate:(String)->Unit){
    val parts=remember(path){
        val segments=path.trim('/').split('/').filter{it.isNotEmpty()}
        val all=mutableListOf("/" to "Root")
        var candidate=""
        for(part in segments){
            candidate+="/$part"
            if(FileManagerPolicy.canList(candidate))all.add(candidate to if(candidate==Internal)"Internal" else part)
        }
        all.toList()
    }
    for((index,part) in parts.withIndex()){
        if(index>0)Icon(FileGlyphs.icon("next"),null,tint=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.size(12.dp))
        Text(part.second,modifier=Modifier.clickable{onNavigate(part.first)}.padding(horizontal=4.dp,vertical=8.dp),
            style=MaterialTheme.typography.bodySmall,color=if(part.first==path)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun FileSelectionBar(onCopy:()->Unit,onCut:()->Unit,onZip:()->Unit,onDelete:()->Unit,onMore:()->Unit){
    Surface(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),shape=FileCardShape,border=BorderStroke(0.5.dp,MaterialTheme.colorScheme.outlineVariant),color=MaterialTheme.colorScheme.surface){
        Row(Modifier.padding(4.dp),verticalAlignment=Alignment.CenterVertically){
            SelectionAction("Copy",FileGlyphs.icon("copy"),onCopy,Modifier.weight(1f))
            SelectionAction("Cut",Icons.Outlined.ContentCut,onCut,Modifier.weight(1f))
            SelectionAction("ZIP",FileGlyphs.icon("archive"),onZip,Modifier.weight(1f))
            SelectionAction("Delete",FileGlyphs.icon("trash"),onDelete,Modifier.weight(1f),true)
            SelectionAction("More",FileGlyphs.icon("more"),onMore,Modifier.weight(1f))
        }
    }
}
@Composable private fun SelectionAction(label:String,icon:ImageVector,onClick:()->Unit,modifier:Modifier,destructive:Boolean=false){
    val color=if(destructive)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Column(modifier.defaultMinSize(minHeight=56.dp).clip(FileActionShape).clickable(role=Role.Button,onClick=onClick).padding(4.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
        Icon(icon,null,tint=color,modifier=Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        Text(label,style=MaterialTheme.typography.bodySmall,color=color,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable private fun FileMenuItem(text:@Composable ()->Unit,onClick:()->Unit,leadingIcon:(@Composable ()->Unit)?=null,destructive:Boolean=false){
    val tap=fileTap()
    val color=if(destructive)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(text=text,onClick={tap();onClick()},leadingIcon=leadingIcon,
        colors=MenuDefaults.itemColors(textColor=color,leadingIconColor=if(destructive)color else MaterialTheme.colorScheme.onSurfaceVariant))
}

/** App-themed contextual action sheet. Preserve the upstream actions and their confirmation paths. */
@Composable private fun FileActionMenu(expanded:Boolean,onDismissRequest:()->Unit,title:String,content:@Composable ()->Unit){
    if(!expanded)return
    AppAlertDialog(onDismissRequest=onDismissRequest,title={Text(title)},text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())){content()}
    },confirmButton={PillButtonQuiet(onClick=onDismissRequest){Text("Close")}})
}

/**
 * A place to start from.
 *
 * The chips the app's lists use carry a count of what they hold, which is the wrong shape here -
 * a folder's size is not known until it is listed, and a chip reading "0" beside "Internal" says
 * something untrue about it.
 */
@Composable
private fun RootChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .height(48.dp)
            .clip(FileActionShape)
            .selectable(selected = selected, onClick = onClick),
        shape = FileActionShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        border = BorderStroke(
            1.dp,
            if (selected) Color.Transparent else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

/** What an operation is doing, with the one thing a long operation has to offer: stopping it. */
@Composable
private fun ProgressDialog(progress: FileOperations.Progress, onCancel: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = {},
        title = {
            Text(
                stringResource(
                    when (progress.stage) {
                        FileOperations.Stage.COPYING -> R.string.files_working_copying
                        FileOperations.Stage.MOVING -> R.string.files_working_moving
                        FileOperations.Stage.DELETING -> R.string.files_working_deleting
                        FileOperations.Stage.COMPRESSING -> R.string.files_working_compressing
                        FileOperations.Stage.EXTRACTING -> R.string.files_working_extracting
                        FileOperations.Stage.BACKUP -> R.string.files_backup
                        FileOperations.Stage.RESTORE -> R.string.files_restore
                    }
                )
            )
        },
        text = {
            Column {
                Text(progress.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(modifier = Modifier.height(12.dp))
                val fraction = progress.fraction
                if (fraction == null) {
                    // Nothing knows the total yet: the walk that counts the work is itself the
                    // first part of the work, and a bar at zero would say it had not started.
                    CircularProgressIndicator()
                } else {
                    Text("${(fraction*100).toInt()}%",style=MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth().height(6.dp),trackColor=MaterialTheme.colorScheme.surfaceContainerHighest)
                    Spacer(Modifier.height(6.dp))
                    Text("${sizeText(progress.done)} / ${sizeText(progress.total)}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            PillButtonQuiet(onClick = onCancel) { Text("Cancel operation") }
        }
    )
}

/** A name to type: the three operations that need one, and nothing else about them. */
@Composable
private fun NameDialog(ask: Ask, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember(ask) { mutableStateOf(ask.initial) }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(ask.title)) },
        text = {
            Column {
                if(ask is Ask.Backup||ask is Ask.Restore)Text(if(ask is Ask.Backup)"The selected app will be force-stopped. External data and OBB will be backed up to this folder." else "The selected app will be force-stopped and its archived external data replaced. Prior data is retained in adjacent recovery folders. Do not reopen the app until finished.")
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(if(ask is Ask.Backup||ask is Ask.Restore)"Package name" else stringResource(R.string.files_field_name)) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            PillButton(onClick = { onConfirm(value) }) { Text(if(ask is Ask.Restore)"Stop & restore" else if(ask is Ask.Backup)"Stop & backup" else stringResource(android.R.string.ok)) }
        },
        dismissButton = {
            PillButtonQuiet(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    )
}

/**
 * Hands the file to another app.
 *
 * The uri points at this app's own provider, and the flag is what lets the receiving app read
 * through it - the grant is scoped to the uri and lasts as long as the intent, so nothing is
 * exposed to anybody the user did not just hand a file to.
 *
 * Returns whether anything took it, so the caller can fall back to showing the file.
 */
private suspend fun openWith(context: Context, path: String, name: String): Boolean {
    val uri = withContext(Dispatchers.IO) { runCatching { DomainFileProvider.issue(context, path) }.getOrNull() } ?: return false
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(name))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = android.content.ClipData.newRawUri(name, uri)
    return runCatching { context.startActivity(Intent.createChooser(intent, "Open with")); true }.getOrDefault(false)
}

/**
 * Reads the start of a file for the preview dialog.
 *
 * Off the main thread and capped, because this is a path the app has no idea about: a directory
 * entry saying 40 GB is a real thing in `/proc` and reading it would be the end of the app.
 */
private fun loadPreview(path: String): Preview = try {
    val bytes = PrivilegedFiles.readHead(path, PreviewLimit)
    readHead(bytes.inputStream(), path)
} catch (_: Exception) { Preview.Unreadable(path) }

/** The first [PreviewLimit] bytes, or fewer if that is all there is. */
private fun readHead(input: java.io.InputStream, path: String): Preview {
    val buffer = ByteArray(PreviewLimit)
    var filled = 0
    while (filled < buffer.size) {
        val read = input.read(buffer, filled, buffer.size - filled)
        if (read <= 0) break
        filled += read
    }

    val text = buffer.copyOf(filled).toString(Charsets.UTF_8)
    // A NUL is what tells a text file from a photo, and it is what every viewer uses.
    return if (text.contains('\u0000')) {
        Preview.NotText(path)
    } else {
        Preview.Shown(path, text, filled == PreviewLimit)
    }
}

/**
 * What the preview dialog is showing, including the two states before there is anything to.
 *
 * The names avoid `Text`, which in this file would be the Material composable rather than the
 * state: a state called Text inside a @Composable reads as the thing that draws it.
 */
private sealed interface Preview {
    val path: String

    data class Loading(override val path: String) : Preview
    data class Shown(override val path: String, val text: String, val truncated: Boolean) : Preview
    data class NotText(override val path: String) : Preview
    data class Unreadable(override val path: String) : Preview
}

@Composable
private fun PreviewDialog(preview: Preview, onDismiss: () -> Unit, onLoaded: (Preview) -> Unit) {
    // The read belongs to the dialog that asked for it: it is the thing on screen while the file
    // is being opened, and the state it lands in - text, not text, unreadable - is its own to
    // show. Keyed by path, so opening a second file replaces the first rather than racing it.
    LaunchedEffect(preview.path) {
        if (preview !is Preview.Loading) return@LaunchedEffect
        onLoaded(withContext(Dispatchers.IO) { loadPreview(preview.path) })
    }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                preview.path.substringAfterLast('/'),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            when (preview) {
                is Preview.Loading -> CircularProgressIndicator()

                is Preview.Shown -> Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = preview.text,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    if (preview.truncated) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.files_preview_truncated),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is Preview.NotText -> Text(stringResource(R.string.files_preview_binary))

                is Preview.Unreadable -> Text(stringResource(R.string.files_preview_failed))
            }
        },
        confirmButton = {
            PillButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) }
        }
    )
}

/** A place to start from, which is most of what a file browser's roots are for. */
private data class Root(val path: String, val label: Int)

private val Internal = "/storage/emulated/0"

private val Roots = listOf(
    Root(Internal, R.string.files_root_internal),
    Root("/storage/emulated/0/Android/data", R.string.files_root_app_data),
    Root("/storage/emulated/0/Android/obb", R.string.files_root_app_obb),
    // Where the shell itself keeps things, and where every instruction that starts a daemon or
    // pushes a binary into place points: somewhere an app can neither read nor write.
    Root("/data/local/tmp", R.string.files_root_tmp),
    Root("/system", R.string.files_root_system),
    Root("/", R.string.files_root_root)
)

/** How much of a file the preview reads. Enough for a config, a log tail or a script. */
private const val PreviewLimit = 64 * 1024

private fun parentPath(path:String):String? = when(path){"/"->null;Internal,"/data/local/tmp","/system"->"/";else->File(path).parent?.takeIf{FileManagerPolicy.canList(it)}?:Internal}

private fun join(parent: String, name: String): String =
    if (parent.endsWith("/")) parent + name else "$parent/$name"

private fun toggle(selection: Set<String>, path: String): Set<String> =
    if (path in selection) selection - path else selection + path

/** What to call a new zip: one item's name, or the count when several were picked. */
private fun defaultArchiveName(paths: List<String>): String = when {
    paths.isEmpty() -> "archive"
    paths.size == 1 -> paths.first().substringAfterLast('/')
    else -> "${paths.size} items"
}

private fun ensureZipSuffix(name: String): String =
    if (name.endsWith(".zip", ignoreCase = true)) name else "$name.zip"

/** Size and date on one line: the two things that decide whether a file is the one you want. */
private fun detail(entry: PrivilegedFiles.Entry): String {
    val date = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(entry.modified))
    return "${sizeText(entry.size)} · $date"
}

/** Sizes as a person reads them, because a byte count in a list is a number nobody parses. */
private fun sizeText(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024 * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
    else -> String.format(java.util.Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
}
