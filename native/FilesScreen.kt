// Ported from rushiranpise/Shizuku-Next @ acf26ca97515449a6d831fd1ae352090fa12d4a7 (Apache-2.0); adapted for QTools Domain.
package com.qtools.originos

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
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
    var deletionTargets by remember { mutableStateOf<List<String>>(emptyList()) }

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
    androidx.activity.compose.BackHandler(enabled=progress!=null||selected.isNotEmpty()||(path!=Internal&&parentPath(path)!=null)){
        if(progress!=null)cancelling.set(true) else if(selected.isNotEmpty())selected=emptySet() else parentPath(path)?.let{path=it}
    }

    val selecting = selected.isNotEmpty()
    var measuredDockHeight by remember { mutableIntStateOf(0) }
    val density=LocalDensity.current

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
    }
    fun pasteClipboard(){
        val (targets,cut)=clipboard?:return
        val destination=path
        if(progress!=null||entries==null||!FileSelectionUiPolicy.canCreateIn(destination))return
        start(if(cut)FileOperations.Stage.MOVING else FileOperations.Stage.COPYING){report,cancelled->
            if(cut)FileOperations.move(targets,destination,report,cancelled) else FileOperations.copy(targets,destination,report,cancelled)
        }
        if(cut)clipboard=null
        selected=emptySet()
    }
    fun archiveSelection(){
        val only=selectedPaths()
        val destination=path
        if(only.size==1&&entries.orEmpty().any{join(path,it.name)==only.first()&&!it.directory&&it.name.endsWith(".zip",ignoreCase=true)}){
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
    LaunchedEffect(path) { selected=emptySet();sortMenu=false }
    LaunchedEffect(entries){
        if(entries!=null)selected=selected.intersect(entries.map{join(path,it.name)}.toSet())
    }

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

    val selectionItems=remember(entries,selected,path){
        entries.orEmpty().mapNotNull{entry->
            val full=join(path,entry.name)
            if(full in selected)FileSelectionItem(full,entry.directory,NativeFileInstaller.supported(full)) else null
        }
    }
    val selectionReady=entries!=null&&selectionItems.size==selected.size&&progress==null&&PrivilegedFiles.isAvailable()
    val allowed=remember(selectionItems,selectionReady,path,shown,selected){
        FileSelectionUiPolicy.available(selectionItems,selectionReady,path,
            shown.any{join(path,it.name) !in selected},ApkSetValidator.MAX_PARTS)
    }

    fun doSelection(action:FileSelectionAction){
        if(action !in allowed||progress!=null)return
        val targets=selectedPaths()
        if(targets.isEmpty()||targets.size!=selected.size)return
        val single=targets.singleOrNull()
        val entry=entries.orEmpty().firstOrNull{join(path,it.name)==single}
        tap()
        when(action){
            FileSelectionAction.COPY->putClipboard(false)
            FileSelectionAction.CUT->putClipboard(true)
            FileSelectionAction.ZIP->archiveSelection()
            FileSelectionAction.DELETE->{deletionTargets=targets;confirmingDelete=true}
            FileSelectionAction.RENAME->if(single!=null){ask=Ask.Rename(single.substringAfterLast('/'))}
            FileSelectionAction.OPEN->if(single!=null&&entry!=null){selected=emptySet();openEntry(single,entry)}
            FileSelectionAction.PROPERTIES->if(single!=null&&entry!=null){properties=single to entry}
            FileSelectionAction.PREVIEW->if(single!=null){selected=emptySet();preview=Preview.Loading(single)}
            FileSelectionAction.INSTALL->{installPaths=targets;selected=emptySet()}
            FileSelectionAction.SELECT_ALL->{selected=shown.map{join(path,it.name)}.toSet()}
            FileSelectionAction.RESTORE->if(single!=null){restoreSource=single;ask=Ask.Restore()}
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (selecting) {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.files_selected_count, selected.size),maxLines=1,overflow=TextOverflow.Ellipsis)
                },
                colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.background),
                windowInsets = watchTopAppBarInsets(),
                navigationIcon = {
                    IconButton(onClick = { tap();selected = emptySet() }) {
                        Icon(FileGlyphs.icon("close"), contentDescription = "Clear selection")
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
                    IconButton(enabled=entries!=null&&progress==null&&FileSelectionUiPolicy.canCreateIn(path),onClick={tap();ask=Ask.Folder()}){
                        Icon(FileGlyphs.icon("plus"),stringResource(R.string.files_action_new_folder))
                    }
                }
            )
        }

        if(!selecting&&!compactHeight&&path==Internal&&listingPath==path&&storage!=null)StorageSummary(storage!!)
        if(!selecting){
            BoxWithConstraints(Modifier.fillMaxWidth()){
                val viewport=maxWidth
                Row(
                    modifier=Modifier.horizontalScroll(rememberScrollState()).widthIn(min=viewport).padding(horizontal=16.dp,vertical=6.dp),
                    horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally)
                ){
                    Roots.forEach{root->RootChip(stringResource(root.label),path==root.path){tap();selected=emptySet();path=root.path}}
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
            Icon(FileGlyphs.icon("folder"),contentDescription=null,tint=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically){
                Breadcrumbs(path){next->tap();selected=emptySet();path=next}
            }
            if(!selecting){
                IconButton(onClick={tap();sortMenu=true}){Icon(FileGlyphs.icon("sliders"),stringResource(R.string.files_sort))}
            }
        }
        parentPath(path)?.let { parent ->
            Surface(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),shape=FileActionShape,
                color=MaterialTheme.colorScheme.surface,border=BorderStroke(0.5.dp,MaterialTheme.colorScheme.outlineVariant)){
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight=48.dp).clickable(enabled=progress==null,role=Role.Button){
                    tap();selected=emptySet();path=parent
                }.padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically){
                    Icon(FileGlyphs.icon("back"),null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("..",style=MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(8.dp))
                    Text("Back directory",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if(!selecting&&clipboard!=null){
            Surface(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),shape=FileActionShape,color=MaterialTheme.colorScheme.surfaceContainerHighest){
                Row(Modifier.padding(horizontal=12.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                    Text("${clipboard!!.first.size} item(s) ready to ${if(clipboard!!.second)"move" else "copy"}",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    IconButton(enabled=entries!=null&&progress==null&&FileSelectionUiPolicy.canCreateIn(path),onClick={tap();pasteClipboard()}){Icon(FileGlyphs.icon("paste"),"Paste here",tint=MaterialTheme.colorScheme.primary)}
                    IconButton(onClick={tap();clipboard=null}){Icon(FileGlyphs.icon("close"),"Clear clipboard")}
                }
            }
        }

        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)){
            val listViewportHeight=maxHeight
            val maxDockHeight=listViewportHeight*.65f
            val expectedHeight=minOf(maxDockHeight,if(selectionItems.any{it.isZip})220.dp else 156.dp)
            val dockClearance=if(selecting){
                if(measuredDockHeight>0)minOf(maxDockHeight,with(density){measuredDockHeight.toDp()}) else expectedHeight
            }else 0.dp
            val listBottomPadding=bottomPadding+dockClearance
            Column(Modifier.fillMaxSize()){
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
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                            val listState = rememberLazyListState()
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    top = 24.dp,
                                    end = 16.dp,
                                    bottom = listBottomPadding
                                ),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                itemsIndexed(shown, key = { _,entry -> entry.name }) { _,entry ->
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
                                        folder=entry.directory
                                    )
                                }
                            }

                            // The pinned path and controls remain solid; scrolling files fade beneath them.
                            val background=MaterialTheme.colorScheme.background
                            Box(Modifier.fillMaxWidth().height(24.dp).align(Alignment.TopCenter)
                                .background(Brush.verticalGradient(
                                    0f to background,
                                    .30f to background.copy(alpha=.8f),
                                    .70f to background.copy(alpha=.25f),
                                    1f to background.copy(alpha=0f)
                                )))
                            if(!selecting||listViewportHeight-dockClearance>=96.dp)ScrollToTopButton(
                                listState = listState,
                                bottomPadding = listBottomPadding,
                                modifier = Modifier.align(Alignment.BottomEnd)
                            )
                        }
                    }
                }
            }
            if(selecting){
                FileSelectionBar(
                    modifier=Modifier.align(Alignment.BottomCenter).onSizeChanged{measuredDockHeight=it.height},
                    maxHeight=maxDockHeight,allowed=allowed,extractZip=selectionItems.singleOrNull()?.isZip==true,
                    showRestore=selectionItems.any{it.isZip},
                    showLimit=selected.size>FileSelectionUiPolicy.MAX_TRANSFER_ITEMS,onAction=::doSelection
                )
            }
        }
    }

    if(sortMenu&&!selecting)FileOptionsDialog(
        sort=sort,descending=descending,showHidden=showHidden,
        canBackup=entries!=null&&progress==null&&FileSelectionUiPolicy.canCreateIn(path),
        onSort={sort=it},onOrder={descending=it},onHidden={showHidden=it},
        onBackup={sortMenu=false;ask=Ask.Backup()},onClose={sortMenu=false}
    )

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
        val count = deletionTargets.size
        AppAlertDialog(
            onDismissRequest = { confirmingDelete = false;deletionTargets=emptyList() },
            title = { Text(stringResource(R.string.files_dialog_delete_title, count)) },
            text = { Text(stringResource(R.string.files_dialog_delete_message)) },
            confirmButton = {
                PillButtonQuiet(colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.surfaceContainerHighest,contentColor=MaterialTheme.colorScheme.error),onClick = {
                    confirmingDelete = false
                    val targets = deletionTargets
                    deletionTargets=emptyList()
                    if(targets.isEmpty()||targets.toSet()!=selectedPaths().toSet()||FileSelectionAction.DELETE !in allowed)return@PillButtonQuiet
                    selected = emptySet()
                    start(FileOperations.Stage.DELETING) { report, cancelled ->
                        FileOperations.remove(targets, report, cancelled)
                    }
                }) { Text(stringResource(R.string.files_action_delete)) }
            },
            dismissButton = {
                PillButtonQuiet(onClick = { confirmingDelete = false;deletionTargets=emptyList() }) {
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
    folder:Boolean=false
) {
    Surface(
        modifier=Modifier.fillMaxWidth(),
        shape=FileActionShape,
        color=if(selected)MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface,
        border=BorderStroke(if(selected)1.dp else 0.5.dp,if(selected)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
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
        }
    }
}

@Composable private fun StorageSummary(listing:PrivilegedFiles.Listing){
    val total=listing.total
    val free=listing.free
    val fraction=if(total!=null&&free!=null&&total>0)(1.0-free.toDouble()/total).toFloat().coerceIn(0f,1f) else null
    Surface(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),shape=FileActionShape,border=BorderStroke(0.5.dp,MaterialTheme.colorScheme.outlineVariant)){
        Column(Modifier.padding(horizontal=24.dp,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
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

private data class SelectionControl(val action:FileSelectionAction,val label:String,val glyph:String)

@Composable private fun FileSelectionBar(
    modifier:Modifier,maxHeight:Dp,allowed:Set<FileSelectionAction>,extractZip:Boolean,showRestore:Boolean,
    showLimit:Boolean,onAction:(FileSelectionAction)->Unit
){
    val controls=buildList{
        add(SelectionControl(FileSelectionAction.COPY,"Copy","copy"))
        add(SelectionControl(FileSelectionAction.CUT,"Cut","cut"))
        add(SelectionControl(FileSelectionAction.ZIP,if(extractZip)"Extract" else "ZIP","archive"))
        add(SelectionControl(FileSelectionAction.DELETE,"Delete","trash"))
        add(SelectionControl(FileSelectionAction.RENAME,"Rename","note"))
        add(SelectionControl(FileSelectionAction.OPEN,"Open","next"))
        add(SelectionControl(FileSelectionAction.PROPERTIES,"Properties","info"))
        add(SelectionControl(FileSelectionAction.PREVIEW,"Preview","file"))
        add(SelectionControl(FileSelectionAction.INSTALL,"Install","package"))
        add(SelectionControl(FileSelectionAction.SELECT_ALL,"Select all","selectall"))
        if(showRestore)add(SelectionControl(FileSelectionAction.RESTORE,"Restore","download"))
    }
    // Match FloatingNav's three real translucent colors; the underlying list remains visible.
    val light=LocalFileTheme.current.resolve(!isSystemInDarkTheme()).light
    val dockColor=when{
        light->Color.White.copy(alpha=.92f)
        LocalAmoledTheme.current->Color(0xFF141414).copy(alpha=.86f)
        else->Color(0xFF222222).copy(alpha=.90f)
    }
    val gap=minOf(20.dp,maxHeight*.18f)
    Surface(modifier.fillMaxWidth().heightIn(max=maxHeight).padding(start=16.dp,end=16.dp,bottom=gap),
        shape=FileCardShape,border=BorderStroke(0.5.dp,MaterialTheme.colorScheme.outlineVariant),color=dockColor){
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp)){
            val cell=maxWidth/5
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(4.dp)){
                if(showLimit)Text("File operations support up to ${FileSelectionUiPolicy.MAX_TRANSFER_ITEMS} items at a time.",
                    Modifier.fillMaxWidth().padding(horizontal=4.dp),style=MaterialTheme.typography.bodySmall,
                    color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center)
                controls.chunked(5).forEach{row->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
                        row.forEach{control->
                            SelectionAction(control.label,FileGlyphs.icon(control.glyph),{onAction(control.action)},
                                Modifier.width(cell),enabled=control.action in allowed,destructive=control.action==FileSelectionAction.DELETE)
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun SelectionAction(label:String,icon:ImageVector,onClick:()->Unit,modifier:Modifier,enabled:Boolean,destructive:Boolean=false){
    val color=(if(destructive)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface).copy(alpha=if(enabled)1f else .28f)
    Column(modifier.defaultMinSize(minHeight=60.dp).clip(FileActionShape).clickable(enabled=enabled,role=Role.Button,onClick=onClick).padding(horizontal=2.dp,vertical=6.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
        Icon(icon,null,tint=color,modifier=Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        Text(label,style=MaterialTheme.typography.bodySmall,color=color,maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
    }
}

/** Sorting and display preferences stay visible while the user changes them. */
@Composable private fun FileOptionsDialog(
    sort:Sort,descending:Boolean,showHidden:Boolean,canBackup:Boolean,
    onSort:(Sort)->Unit,onOrder:(Boolean)->Unit,onHidden:(Boolean)->Unit,
    onBackup:()->Unit,onClose:()->Unit
){
    val tap=fileTap()
    AppAlertDialog(onDismissRequest=onClose,title={Text("File options")},text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("Sort by",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Sort.entries.forEach{option->
                val label=stringResource(when(option){Sort.NAME->R.string.files_sort_name;Sort.SIZE->R.string.files_sort_size;Sort.MODIFIED->R.string.files_sort_modified})
                FileOptionChoice(label,sort==option,Modifier.fillMaxWidth()){tap();onSort(option)}
            }
            Text("Order",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                FileOptionChoice(stringResource(R.string.files_sort_ascending),!descending,Modifier.weight(1f)){tap();onOrder(false)}
                FileOptionChoice(stringResource(R.string.files_sort_descending),descending,Modifier.weight(1f)){tap();onOrder(true)}
            }
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(stringResource(R.string.files_show_hidden),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                Switch(checked=showHidden,onCheckedChange={tap();onHidden(it)})
            }
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
            Surface(shape=FileActionShape,color=MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier=Modifier.fillMaxWidth().clickable(enabled=canBackup,role=Role.Button){tap();onBackup()}){
                Row(Modifier.padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
                    val color=MaterialTheme.colorScheme.onSurface.copy(alpha=if(canBackup)1f else .38f)
                    Icon(FileGlyphs.icon("archive"),null,tint=color,modifier=Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.files_backup),color=color,modifier=Modifier.weight(1f))
                    Icon(FileGlyphs.icon("next"),null,tint=color,modifier=Modifier.size(18.dp))
                }
            }
        }
    },confirmButton={PillButtonQuiet(onClick=onClose){Text("Close")}})
}

@Composable private fun FileOptionChoice(label:String,active:Boolean,modifier:Modifier,onClick:()->Unit){
    val colors=MaterialTheme.colorScheme
    Surface(modifier=modifier.clip(FileActionShape).selectable(selected=active,role=Role.RadioButton,onClick=onClick),
        shape=FileActionShape,color=if(active)colors.primary.copy(alpha=.12f) else colors.surfaceContainerHighest,
        border=BorderStroke(1.dp,if(active)colors.primary else colors.outlineVariant)){
        Row(Modifier.defaultMinSize(minHeight=48.dp).padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
            Text(label,Modifier.weight(1f),color=if(active)colors.primary else colors.onSurface,style=MaterialTheme.typography.bodyMedium)
            if(active){Spacer(Modifier.width(4.dp));Icon(FileGlyphs.icon("check"),"Selected",tint=colors.primary,modifier=Modifier.size(16.dp))}
        }
    }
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
