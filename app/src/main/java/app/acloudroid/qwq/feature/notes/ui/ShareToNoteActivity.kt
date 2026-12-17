package app.acloudroid.qwq.feature.notes.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigationevent.setViewTreeNavigationEventDispatcherOwner
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.MainActivity
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.notes.data.NoteEntity
import app.acloudroid.qwq.feature.notes.data.NoteFolderEntity
import app.acloudroid.qwq.feature.notes.data.NotesRepository
import app.acloudroid.qwq.feature.notes.data.NotesShareIntentHelper
import app.acloudroid.qwq.feature.photos.data.ShareUploadHandler
import app.acloudroid.qwq.ui.design.AppBottomSheet
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppTextField
import app.acloudroid.qwq.ui.theme.IClouDroidTheme
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import kotlinx.coroutines.launch

/**
 * Dedicated Android Share Sheet target ("保存到备忘录") with distinct Notes branding.
 * Receives shared text, URLs, images, or files and lets the user create a new iCloud note
 * or append directly to any existing unlocked note.
 */
class ShareToNoteActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.decorView.setViewTreeNavigationEventDispatcherOwner(this)

        val sharedUris = ShareUploadHandler.extractUrisFromIntent(intent, this)
        val rawSubject = NotesShareIntentHelper.extractSharedSubject(intent)
        val rawText = NotesShareIntentHelper.extractSharedText(intent)
        val normalized = NotesShareIntentHelper.normalizeSharedNoteInput(
            subject = rawSubject,
            bodyText = rawText,
            attachmentsCount = sharedUris.size,
        )

        if (normalized.title.isBlank() && normalized.bodyText.isBlank() && sharedUris.isEmpty()) {
            Toast.makeText(this, R.string.share_to_note_no_content, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val container = (applicationContext as IClouDroidApp).container
        val sessionManager = container.sessionManager
        val appSettings = container.appSettings
        val notesRepository = container.notesRepository
        val isLoggedIn = !sessionManager.getDsid().isNullOrBlank() &&
            !sessionManager.getCookieString().isNullOrBlank()

        setContent {
            val themeMode by appSettings.themeMode.collectAsStateWithLifecycle()
            val useDynamicColor by appSettings.useDynamicColor.collectAsStateWithLifecycle()
            val colorPalette by appSettings.colorPalette.collectAsStateWithLifecycle()
            val customThemeColor by appSettings.customThemeColor.collectAsStateWithLifecycle()
            val uiStyle by appSettings.uiStyle.collectAsStateWithLifecycle()

            IClouDroidTheme(
                themeMode = themeMode,
                dynamicColor = useDynamicColor,
                colorPalette = colorPalette,
                customSeedArgb = customThemeColor,
                uiStyle = uiStyle,
            ) {
                if (!isLoggedIn) {
                    ShareToNoteNotLoggedInSheet(
                        onLoginClick = {
                            startActivity(
                                Intent(this@ShareToNoteActivity, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                }
                            )
                            finish()
                        },
                        onDismiss = { finish() },
                    )
                } else {
                    ShareToNoteBottomSheet(
                        initialTitle = normalized.title,
                        initialBody = normalized.bodyText,
                        sharedUris = sharedUris,
                        notesRepository = notesRepository,
                        onSaved = { note, openInApp ->
                            Toast.makeText(
                                this@ShareToNoteActivity,
                                R.string.share_to_note_saved,
                                Toast.LENGTH_SHORT,
                            ).show()
                            if (openInApp) {
                                startActivity(
                                    Intent(this@ShareToNoteActivity, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                        putExtra(MainActivity.EXTRA_OPEN_NOTE_ID, note.recordName)
                                    }
                                )
                            }
                            finish()
                        },
                        onDismiss = { finish() },
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareToNoteNotLoggedInSheet(
    onLoginClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isMiuix = LocalUiStyle.current == UiStyle.MIUIX
    AppBottomSheet(
        onDismissRequest = onDismiss,
        title = if (isMiuix) stringResource(R.string.share_to_note_title) else null,
        skipPartiallyExpanded = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = if (isMiuix) 8.dp else 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!isMiuix) {
                Text(
                    text = stringResource(R.string.share_to_note_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = noteTextColor(),
                )
            }
            Text(
                text = stringResource(R.string.share_upload_not_logged_in),
                style = MaterialTheme.typography.bodyMedium,
                color = noteSecondaryTextColor(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppSecondaryButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.share_upload_cancel))
                }
                AppPrimaryButton(
                    onClick = onLoginClick,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.share_upload_login_now))
                }
            }
        }
    }
}

@Composable
private fun ShareToNoteBottomSheet(
    initialTitle: String,
    initialBody: String,
    sharedUris: List<Uri>,
    notesRepository: NotesRepository,
    onSaved: (NoteEntity, openInApp: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val isMiuix = LocalUiStyle.current == UiStyle.MIUIX
    val accent = noteAccentColor()
    val textColor = noteTextColor()
    val secondary = noteSecondaryTextColor()
    val cardBg = noteCardBackgroundColor()
    val outline = noteOutlineColor()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = New Note, 1 = Append to Existing
    var titleDraft by rememberSaveable { mutableStateOf(initialTitle) }
    var bodyDraft by rememberSaveable { mutableStateOf(initialBody) }
    var selectedFolderId by rememberSaveable { mutableStateOf(NoteFolderEntity.DEFAULT_FOLDER_ID) }
    var existingSearch by rememberSaveable { mutableStateOf("") }
    var existingNotes by remember { mutableStateOf<List<NoteEntity>>(emptyList()) }
    var selectedTargetNoteId by rememberSaveable { mutableStateOf<String?>(null) }
    var openAfterSave by rememberSaveable { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val folders by notesRepository.observeActiveFolders().collectAsStateWithLifecycle(initialValue = emptyList())
    val selectableFolders = remember(folders) {
        buildList {
            if (folders.none { it.recordName == NoteFolderEntity.DEFAULT_FOLDER_ID }) {
                add(
                    NoteFolderEntity(
                        recordName = NoteFolderEntity.DEFAULT_FOLDER_ID,
                        title = "",
                        folderRole = "default",
                    )
                )
            }
            addAll(folders.filter { it.recordName != NoteFolderEntity.TRASH_FOLDER_ID })
        }
    }

    LaunchedEffect(Unit) {
        existingNotes = notesRepository.getUnlockedEditableNotes()
    }

    val filteredNotes = remember(existingNotes, existingSearch) {
        val q = existingSearch.trim()
        if (q.isEmpty()) existingNotes else existingNotes.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.snippet.contains(q, ignoreCase = true) ||
                it.plainText.contains(q, ignoreCase = true)
        }
    }

    AppBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = if (isMiuix) stringResource(R.string.share_to_note_title) else null,
        skipPartiallyExpanded = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = if (isMiuix) 8.dp else 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!isMiuix) {
                Text(
                    text = stringResource(R.string.share_to_note_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                )
            }

            if (sharedUris.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.10f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.AttachFile,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "${sharedUris.size}",
                            color = accent,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Mode Tabs: Create New vs Append to Existing
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(cardBg)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ShareModeTabButton(
                    icon = Icons.Default.Add,
                    label = stringResource(R.string.share_to_note_tab_new),
                    selected = selectedTab == 0,
                    onClick = { if (!isSaving) selectedTab = 0 },
                    modifier = Modifier.weight(1f),
                )
                ShareModeTabButton(
                    icon = Icons.Default.Description,
                    label = stringResource(R.string.share_to_note_tab_append),
                    selected = selectedTab == 1,
                    onClick = { if (!isSaving) selectedTab = 1 },
                    modifier = Modifier.weight(1f),
                )
            }

            if (selectedTab == 0) {
                AppTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    placeholder = stringResource(R.string.share_to_note_title_label),
                    enabled = !isSaving,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                AppTextField(
                    value = bodyDraft,
                    onValueChange = { bodyDraft = it },
                    placeholder = stringResource(R.string.notes_body_placeholder),
                    enabled = !isSaving,
                    singleLine = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 84.dp, max = 140.dp),
                )

                Text(
                    text = stringResource(R.string.share_to_note_folder_label),
                    color = secondary,
                    style = MaterialTheme.typography.labelMedium,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    selectableFolders.forEach { folder ->
                        val isSelected = selectedFolderId == folder.recordName ||
                            (selectedFolderId.isBlank() && folder.recordName == NoteFolderEntity.DEFAULT_FOLDER_ID)
                        val label = resolveFolderEntityTitle(folder)
                        Surface(
                            shape = RoundedCornerShape(100),
                            color = if (isSelected) accent.copy(alpha = 0.16f) else cardBg,
                            border = BorderStroke(1.dp, if (isSelected) accent else outline.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(100))
                                .clickable(enabled = !isSaving) { selectedFolderId = folder.recordName },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = if (isSelected) accent else secondary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = label,
                                    color = if (isSelected) accent else textColor,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            } else {
                AppTextField(
                    value = existingSearch,
                    onValueChange = { existingSearch = it },
                    placeholder = stringResource(R.string.share_to_note_search_existing),
                    enabled = !isSaving,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (filteredNotes.isEmpty()) {
                    Text(
                        text = stringResource(R.string.share_to_note_no_existing),
                        color = secondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                    ) {
                        items(filteredNotes, key = { it.recordName }) { candidate ->
                            val isChosen = selectedTargetNoteId == candidate.recordName
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isChosen) accent.copy(alpha = 0.12f) else cardBg.copy(alpha = 0.0f))
                                    .clickable(enabled = !isSaving) { selectedTargetNoteId = candidate.recordName }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = candidate.title.ifBlank { stringResource(R.string.notes_untitled) },
                                        color = if (isChosen) accent else textColor,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sub = candidate.snippet.ifBlank { candidate.plainText }
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            color = secondary,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (isChosen) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            HorizontalDivider(color = outline.copy(alpha = 0.25f))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !isSaving) { openAfterSave = !openAfterSave }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (openAfterSave) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                    contentDescription = null,
                    tint = if (openAfterSave) accent else outline,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.share_to_note_open_after),
                    color = textColor,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            errorMsg?.let { err ->
                Text(
                    text = stringResource(R.string.share_to_note_failed, err),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            val canSubmit = if (selectedTab == 0) {
                titleDraft.isNotBlank() || bodyDraft.isNotBlank() || sharedUris.isNotEmpty()
            } else {
                !selectedTargetNoteId.isNullOrBlank() && (bodyDraft.isNotBlank() || titleDraft.isNotBlank() || sharedUris.isNotEmpty())
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AppSecondaryButton(
                    onClick = onDismiss,
                    enabled = !isSaving,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
                AppPrimaryButton(
                    onClick = {
                        isSaving = true
                        errorMsg = null
                        scope.launch {
                            val res = if (selectedTab == 0) {
                                notesRepository.createNoteFromSharedContent(
                                    folderId = selectedFolderId,
                                    title = titleDraft,
                                    bodyText = bodyDraft,
                                    uris = sharedUris,
                                )
                            } else {
                                val targetId = selectedTargetNoteId.orEmpty()
                                val appendText = listOf(titleDraft.trim(), bodyDraft.trimEnd())
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n")
                                notesRepository.appendSharedContentToNote(
                                    noteId = targetId,
                                    text = appendText,
                                    uris = sharedUris,
                                )
                            }
                            res.fold(
                                onSuccess = { saved ->
                                    isSaving = false
                                    onSaved(saved, openAfterSave)
                                },
                                onFailure = { err ->
                                    isSaving = false
                                    errorMsg = err.message ?: err.javaClass.simpleName
                                },
                            )
                        }
                    },
                    enabled = canSubmit && !isSaving,
                    modifier = Modifier.weight(1.4f),
                ) {
                    if (isSaving) {
                        AppCircularProgressIndicator(modifier = Modifier.size(16.dp))
                    } else {
                        Text(
                            text = stringResource(
                                if (selectedTab == 0) R.string.share_to_note_confirm_new
                                else R.string.share_to_note_confirm_append
                            ),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ShareModeTabButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = noteAccentColor()
    val textColor = noteTextColor()
    val secondary = noteSecondaryTextColor()
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else secondary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                color = if (selected) accent else textColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
