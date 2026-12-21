package app.acloudroid.qwq.feature.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.notes.data.NoteAttachmentEntity
import app.acloudroid.qwq.feature.notes.data.NoteMediaEntity
import app.acloudroid.qwq.feature.notes.data.NoteParagraphModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphStyles
import app.acloudroid.qwq.feature.notes.data.NoteSpanModel
import app.acloudroid.qwq.feature.notes.data.NotesJsonParser
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import coil.compose.AsyncImage
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.util.Locale
import kotlin.math.roundToLong

@Composable
internal fun noteAccentColor(): Color = if (LocalUiStyle.current == UiStyle.MIUIX) {
    MiuixTheme.colorScheme.primary
} else {
    MaterialTheme.colorScheme.primary
}

@Composable
internal fun noteOnAccentColor(): Color = if (LocalUiStyle.current == UiStyle.MIUIX) {
    MiuixTheme.colorScheme.onPrimary
} else {
    MaterialTheme.colorScheme.onPrimary
}

@Composable
internal fun noteCanvasBackgroundColor(): Color = if (LocalUiStyle.current == UiStyle.MIUIX) {
    MiuixTheme.colorScheme.surface
} else {
    MaterialTheme.colorScheme.background
}

@Composable
internal fun noteSelectedContainerColor(): Color = when (LocalUiStyle.current) {
    UiStyle.MIUIX -> MiuixTheme.colorScheme.primaryContainer
    UiStyle.ONE_UI -> MaterialTheme.colorScheme.primaryContainer
    UiStyle.MATERIAL, UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.secondaryContainer
}

@Composable
internal fun noteSelectedContentColor(): Color = when (LocalUiStyle.current) {
    UiStyle.MIUIX -> MiuixTheme.colorScheme.onPrimaryContainer
    UiStyle.ONE_UI -> MaterialTheme.colorScheme.onPrimaryContainer
    UiStyle.MATERIAL, UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.onSecondaryContainer
}

@Composable
internal fun noteTextColor(): Color = if (LocalUiStyle.current == UiStyle.MIUIX) {
    MiuixTheme.colorScheme.onSurface
} else {
    MaterialTheme.colorScheme.onSurface
}

@Composable
internal fun noteSecondaryTextColor(): Color = if (LocalUiStyle.current == UiStyle.MIUIX) {
    MiuixTheme.colorScheme.onSurfaceVariantSummary
} else {
    MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
internal fun noteCardBackgroundColor(): Color = if (LocalUiStyle.current == UiStyle.MIUIX) {
    MiuixTheme.colorScheme.surfaceContainer
} else {
    MaterialTheme.colorScheme.surfaceContainerLow
}

@Composable
internal fun noteOutlineColor(): Color = if (LocalUiStyle.current == UiStyle.MIUIX) {
    MiuixTheme.colorScheme.outline
} else {
    MaterialTheme.colorScheme.outlineVariant
}

internal fun computeNoteGroupCornerRadiiDp(
    index: Int,
    count: Int,
    radiusDp: Float,
): Pair<Float, Float> {
    if (count <= 0) return 0f to 0f
    val top = if (index <= 0) radiusDp else 0f
    val bottom = if (index >= count - 1) radiusDp else 0f
    return top to bottom
}

internal fun noteGroupItemShape(
    index: Int,
    count: Int,
    radius: androidx.compose.ui.unit.Dp = app.acloudroid.qwq.ui.theme.OneUITokens.CardCornerRadius,
): RoundedCornerShape {
    val (topDp, bottomDp) = computeNoteGroupCornerRadiiDp(index, count, radius.value)
    return RoundedCornerShape(
        topStart = topDp.dp,
        topEnd = topDp.dp,
        bottomStart = bottomDp.dp,
        bottomEnd = bottomDp.dp,
    )
}

@Composable
internal fun noteDividerColor(): Color = when (LocalUiStyle.current) {
    UiStyle.MIUIX -> MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.55f)
    UiStyle.ONE_UI -> MaterialTheme.colorScheme.outlineVariant
    UiStyle.MATERIAL, UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoteRichContentBody(
    bundle: SelectedNoteBundle,
    cachedMediaPaths: Map<String, String>,
    failedMediaKeys: Set<String>,
    audioPlayerState: NoteAudioPlayerState,
    onRequestMediaDownload: (NoteMediaEntity, String, Boolean) -> Unit,
    onRequestPreviewDownload: (NoteAttachmentEntity, Boolean, Boolean) -> Unit,
    onToggleAudio: (NoteMediaEntity, String, String, Long) -> Unit,
    onSeekAudio: (Long) -> Unit,
    onOpenImageLightbox: (File, String) -> Unit,
    onOpenWebFallback: () -> Unit,
    onToggleChecklist: ((paragraphIndex: Int, newDone: Boolean) -> Unit)? = null,
    onRequestEnterTableEdit: (() -> Unit)? = null,
    unlockState: NoteUnlockUiState = NoteUnlockUiState(),
    onUnlockWithPassword: ((String) -> Unit)? = null,
    onRelockSession: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val note = bundle.note
    if (note.isLocked && !bundle.isSessionUnlocked) {
        LockedNoteCard(
            note = note,
            unlockState = unlockState,
            onUnlockWithPassword = onUnlockWithPassword,
            onOpenWebFallback = onOpenWebFallback,
            modifier = modifier,
        )
        return
    }

    val document = bundle.document
    val isDark = isSystemInDarkTheme()
    val accent = noteAccentColor()
    val textColor = noteTextColor()
    val secondaryColor = noteSecondaryTextColor()
    val cardBg = noteCardBackgroundColor()
    val outline = noteOutlineColor()
    val uriHandler = LocalUriHandler.current

    // Track rendered attachment IDs per composition so deleted/unlinked orphans aren't resurrected.
    val renderedAttachmentIds = linkedSetOf<String>()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (note.isLocked && bundle.isSessionUnlocked) {
            AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = stringResource(R.string.notes_unlocked_session_badge),
                            color = secondaryColor,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (onRelockSession != null) {
                        AppTextActionButton(
                            onClick = onRelockSession,
                            text = stringResource(R.string.notes_relock),
                        )
                    }
                }
            }
        }
        if (document.paragraphs.isEmpty()) {
            val fallbackBody = note.plainText.ifBlank { note.title }
            if (fallbackBody.isNotBlank()) {
                SelectionContainer {
                    Text(
                        text = fallbackBody,
                        color = textColor,
                        style = MaterialTheme.typography.bodyLarge,
                        lineHeight = 25.sp,
                    )
                }
            }
        } else {
            val listCounters = mutableMapOf<Int, Int>()
            document.paragraphs.forEachIndexed { index, paragraph ->
                if (paragraph.styleType == NoteParagraphStyles.NUMBER_LIST) {
                    val nextNum = (listCounters[paragraph.indent] ?: 0) + 1
                    listCounters[paragraph.indent] = nextNum
                    // Reset deeper indent counters when outer list advances.
                    listCounters.keys.filter { it > paragraph.indent }.forEach { listCounters.remove(it) }
                } else {
                    listCounters.clear()
                }
                val numberIndex = if (paragraph.styleType == NoteParagraphStyles.NUMBER_LIST) {
                    listCounters[paragraph.indent] ?: 1
                } else {
                    0
                }

                // Collect hashtag inline chips + text spans + block attachments cleanly.
                val blockAttachments = paragraph.spans
                    .mapNotNull { sp -> sp.attachmentId.takeIf { it.isNotBlank() }?.let { id -> id to sp.attachmentUti } }
                    .filter { (id, _) -> bundle.attachmentsById.containsKey(id) }

                val hasTextOrInline = paragraph.spans.any { sp ->
                    sp.text.isNotEmpty() || bundle.inlineById.containsKey(sp.attachmentId)
                }

                if (hasTextOrInline || (blockAttachments.isEmpty() && index > 0)) {
                    val interactiveChecklist = !note.isTrashed && !note.isLocked &&
                        paragraph.styleType == NoteParagraphStyles.CHECKLIST &&
                        onToggleChecklist != null
                    ParagraphTextRow(
                        paragraph = paragraph,
                        numberIndex = numberIndex,
                        inlineById = bundle.inlineById,
                        accentColor = accent,
                        textColor = textColor,
                        secondaryColor = secondaryColor,
                        surfaceTint = cardBg,
                        onOpenLink = { url -> runCatching { uriHandler.openUri(url) } },
                        onToggleTodo = if (interactiveChecklist) {
                            { onToggleChecklist.invoke(index, !paragraph.todoDone) }
                        } else {
                            null
                        },
                    )
                }

                for ((attId, _) in blockAttachments) {
                    renderedAttachmentIds.add(attId)
                    val att = bundle.attachmentsById[attId] ?: continue
                    NoteAttachmentBlock(
                        attachment = att,
                        attachmentsByNote = bundle.attachments,
                        mediaById = bundle.mediaById,
                        cachedMediaPaths = cachedMediaPaths,
                        failedMediaKeys = failedMediaKeys,
                        audioPlayerState = audioPlayerState,
                        darkMode = isDark,
                        onRequestMediaDownload = onRequestMediaDownload,
                        onRequestPreviewDownload = onRequestPreviewDownload,
                        onToggleAudio = onToggleAudio,
                        onSeekAudio = onSeekAudio,
                        onOpenImageLightbox = onOpenImageLightbox,
                        onOpenWebFallback = onOpenWebFallback,
                        canEditTable = !note.isLocked && !note.isTrashed,
                        onRequestEnterTableEdit = onRequestEnterTableEdit,
                    )
                }
            }
        }

        // Render unreferenced top-level attachments ONLY when no structured CRDT paragraphs exist;
        // once paragraphs exist, removed/orphaned CloudKit Attachment records (e.g. deleted recordings) must stay hidden.
        val unrenderedAttachments = if (document.paragraphs.isEmpty()) {
            bundle.attachments.filter { att ->
                !att.deletedFlag &&
                    !renderedAttachmentIds.contains(att.recordName) &&
                    att.parentAttachmentId.isBlank()
            }
        } else {
            emptyList()
        }
        if (unrenderedAttachments.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            for (att in unrenderedAttachments) {
                NoteAttachmentBlock(
                    attachment = att,
                    attachmentsByNote = bundle.attachments,
                    mediaById = bundle.mediaById,
                    cachedMediaPaths = cachedMediaPaths,
                    failedMediaKeys = failedMediaKeys,
                    audioPlayerState = audioPlayerState,
                    darkMode = isDark,
                    onRequestMediaDownload = onRequestMediaDownload,
                    onRequestPreviewDownload = onRequestPreviewDownload,
                    onToggleAudio = onToggleAudio,
                    onSeekAudio = onSeekAudio,
                    onOpenImageLightbox = onOpenImageLightbox,
                    onOpenWebFallback = onOpenWebFallback,
                    canEditTable = !note.isLocked && !note.isTrashed,
                    onRequestEnterTableEdit = onRequestEnterTableEdit,
                )
            }
        }

        // Also surface any note hashtags in a compact wrap bar if none appeared inline.
        val hashtags = bundle.inlineById.values.filter {
            it.uti.contains("hashtag", ignoreCase = true) && it.altText.isNotBlank()
        }.distinctBy { it.altText }
        if (hashtags.isNotEmpty() && document.paragraphs.isEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                hashtags.forEach { tag ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100))
                            .background(accent.copy(alpha = 0.14f))
                            .border(1.dp, outline.copy(alpha = 0.4f), RoundedCornerShape(100))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = tag.altText,
                            color = accent,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParagraphTextRow(
    paragraph: NoteParagraphModel,
    numberIndex: Int,
    inlineById: Map<String, app.acloudroid.qwq.feature.notes.data.NoteInlineAttachmentEntity>,
    accentColor: Color,
    textColor: Color,
    secondaryColor: Color,
    surfaceTint: Color,
    onOpenLink: (String) -> Unit,
    onToggleTodo: (() -> Unit)? = null,
) {
    val indentPadding = (paragraph.indent.coerceIn(0, 6) * 20).dp
    val baseStyle = when (paragraph.styleType) {
        NoteParagraphStyles.TITLE -> MaterialTheme.typography.headlineMedium.copy(
            fontWeight = FontWeight.Bold,
            fontSize = 25.sp,
            lineHeight = 32.sp,
        )
        NoteParagraphStyles.HEADING -> MaterialTheme.typography.titleLarge.copy(
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 27.sp,
        )
        NoteParagraphStyles.SUBHEADING -> MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = 17.sp,
            lineHeight = 24.sp,
        )
        NoteParagraphStyles.MONOSPACE -> MaterialTheme.typography.bodyMedium.copy(
            fontFamily = FontFamily.Monospace,
            fontSize = 14.sp,
            lineHeight = 21.sp,
        )
        else -> MaterialTheme.typography.bodyLarge.copy(
            fontSize = 16.sp,
            lineHeight = 24.sp,
        )
    }

    val effectiveTextColor = if (paragraph.styleType == NoteParagraphStyles.CHECKLIST && paragraph.todoDone) {
        secondaryColor.copy(alpha = 0.72f)
    } else {
        textColor
    }

    val annotated = buildParagraphAnnotatedString(
        spans = paragraph.spans,
        inlineById = inlineById,
        accentColor = accentColor,
        textColor = effectiveTextColor,
        todoDone = paragraph.styleType == NoteParagraphStyles.CHECKLIST && paragraph.todoDone,
        onOpenLink = onOpenLink,
    )

    val rowModifier = Modifier
        .fillMaxWidth()
        .padding(start = indentPadding)
        .let { m ->
            when {
                paragraph.styleType == NoteParagraphStyles.MONOSPACE -> m
                    .clip(RoundedCornerShape(8.dp))
                    .background(surfaceTint)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                paragraph.blockquote -> m
                    .clip(RoundedCornerShape(6.dp))
                    .background(surfaceTint.copy(alpha = 0.65f))
                    .padding(end = 10.dp, top = 4.dp, bottom = 4.dp)
                else -> m
            }
        }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.Top,
    ) {
        if (paragraph.blockquote) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accentColor)
            )
            Spacer(modifier = Modifier.width(10.dp))
        }

        when (paragraph.styleType) {
            NoteParagraphStyles.CHECKLIST -> {
                val tapModifier = if (onToggleTodo != null) {
                    Modifier.clickable(onClick = onToggleTodo)
                } else {
                    Modifier
                }
                Box(
                    modifier = Modifier
                        .then(tapModifier)
                        .padding(top = 1.dp, end = 6.dp, bottom = 2.dp)
                        .size(26.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (paragraph.todoDone) accentColor else Color.Transparent)
                            .border(
                                width = 1.6.dp,
                                color = if (paragraph.todoDone) accentColor else secondaryColor.copy(alpha = 0.6f),
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (paragraph.todoDone) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = noteOnAccentColor(),
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }
            NoteParagraphStyles.BULLET_LIST -> {
                Text(
                    text = "•",
                    color = effectiveTextColor,
                    style = baseStyle,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
            NoteParagraphStyles.DASH_LIST -> {
                Text(
                    text = "—",
                    color = secondaryColor,
                    style = baseStyle,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
            NoteParagraphStyles.NUMBER_LIST -> {
                Text(
                    text = "$numberIndex.",
                    color = secondaryColor,
                    style = baseStyle.copy(fontWeight = FontWeight.Medium),
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }

        SelectionContainer(modifier = Modifier.weight(1f)) {
            Text(
                text = annotated,
                style = baseStyle,
            )
        }
    }
}

private fun buildParagraphAnnotatedString(
    spans: List<NoteSpanModel>,
    inlineById: Map<String, app.acloudroid.qwq.feature.notes.data.NoteInlineAttachmentEntity>,
    accentColor: Color,
    textColor: Color,
    todoDone: Boolean,
    onOpenLink: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    for (span in spans) {
        val inline = span.attachmentId.takeIf { it.isNotBlank() }?.let { inlineById[it] }
        val textToRender = when {
            inline != null && inline.altText.isNotBlank() -> inline.altText
            span.text.isNotEmpty() -> span.text
            else -> ""
        }
        if (textToRender.isEmpty()) continue

        val decoration = when {
            (span.underline || span.link.isNotBlank()) && (span.strikethrough || todoDone) ->
                TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
            span.underline || span.link.isNotBlank() -> TextDecoration.Underline
            span.strikethrough || todoDone -> TextDecoration.LineThrough
            else -> TextDecoration.None
        }

        val spanColor = when {
            inline != null -> accentColor
            span.link.isNotBlank() -> accentColor
            else -> textColor
        }

        val bgColor = when {
            inline != null -> accentColor.copy(alpha = 0.14f)
            span.highlight > 0 -> Color(0xFFFFD60A).copy(alpha = 0.28f)
            else -> Color.Unspecified
        }

        val style = SpanStyle(
            color = spanColor,
            fontWeight = if (span.bold || inline != null) FontWeight.SemiBold else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
            textDecoration = decoration,
            background = bgColor,
        )

        if (span.link.isNotBlank()) {
            val linkAnnotation = LinkAnnotation.Url(
                url = span.link,
                styles = TextLinkStyles(style = style),
                linkInteractionListener = { onOpenLink(span.link) },
            )
            pushLink(linkAnnotation)
            append(textToRender)
            pop()
        } else {
            pushStyle(style)
            append(textToRender)
            pop()
        }
    }
}

@Composable
internal fun NoteAttachmentBlock(
    attachment: NoteAttachmentEntity,
    attachmentsByNote: List<NoteAttachmentEntity>,
    mediaById: Map<String, NoteMediaEntity>,
    cachedMediaPaths: Map<String, String>,
    failedMediaKeys: Set<String>,
    audioPlayerState: NoteAudioPlayerState,
    darkMode: Boolean,
    onRequestMediaDownload: (NoteMediaEntity, String, Boolean) -> Unit,
    onRequestPreviewDownload: (NoteAttachmentEntity, Boolean, Boolean) -> Unit,
    onToggleAudio: (NoteMediaEntity, String, String, Long) -> Unit,
    onSeekAudio: (Long) -> Unit,
    onOpenImageLightbox: (File, String) -> Unit,
    onOpenWebFallback: () -> Unit,
    isEditingTable: Boolean = false,
    canEditTable: Boolean = false,
    onTableCommit: ((attachmentId: String, updated: app.acloudroid.qwq.feature.notes.data.NoteTableModel) -> Unit)? = null,
    onRequestEnterTableEdit: (() -> Unit)? = null,
) {
    val uti = attachment.uti.lowercase(Locale.ROOT)
    when {
        uti == "com.apple.notes.table" -> {
            NativeTableCard(
                attachment = attachment,
                isEditing = isEditingTable,
                canEdit = canEditTable,
                onTableCommit = onTableCommit,
                onRequestEnterEdit = onRequestEnterTableEdit,
                onOpenWebFallback = onOpenWebFallback,
            )
        }
        uti == "com.apple.paper" || uti.contains("drawing") -> {
            PaperKitDrawingCard(
                attachment = attachment,
                darkMode = darkMode,
                cachedMediaPaths = cachedMediaPaths,
                failedMediaKeys = failedMediaKeys,
                onRequestPreviewDownload = onRequestPreviewDownload,
                onOpenImageLightbox = onOpenImageLightbox,
                onOpenWebFallback = onOpenWebFallback,
            )
        }
        uti.contains("audio") || uti.contains("m4a") -> {
            // Audio attachment may keep Media on itself OR on its child public.mpeg-4-audio attachment.
            val directMedia = attachment.mediaId.takeIf { it.isNotBlank() }?.let { mediaById[it] }
            val childWithMedia = attachmentsByNote.firstOrNull {
                it.parentAttachmentId == attachment.recordName && it.mediaId.isNotBlank()
            }
            val playableMedia = directMedia ?: childWithMedia?.mediaId?.let { mediaById[it] }
            AudioAttachmentCard(
                attachment = attachment,
                media = playableMedia,
                audioPlayerState = audioPlayerState,
                onToggleAudio = onToggleAudio,
                onSeekAudio = onSeekAudio,
            )
        }
        uti.startsWith("public.heic") || uti.startsWith("public.jpeg") ||
            uti.startsWith("public.png") || uti.startsWith("public.webp") ||
            uti == "public.image" -> {
            val media = attachment.mediaId.takeIf { it.isNotBlank() }?.let { mediaById[it] }
            if (media != null) {
                ImageAttachmentCard(
                    attachment = attachment,
                    media = media,
                    cachedMediaPaths = cachedMediaPaths,
                    failedMediaKeys = failedMediaKeys,
                    onRequestMediaDownload = onRequestMediaDownload,
                    onOpenImageLightbox = onOpenImageLightbox,
                )
            } else {
                GenericAttachmentCard(attachment = attachment, onOpenWebFallback = onOpenWebFallback)
            }
        }
        else -> {
            GenericAttachmentCard(attachment = attachment, onOpenWebFallback = onOpenWebFallback)
        }
    }
}

@Composable
private fun ImageAttachmentCard(
    attachment: NoteAttachmentEntity,
    media: NoteMediaEntity,
    cachedMediaPaths: Map<String, String>,
    failedMediaKeys: Set<String>,
    onRequestMediaDownload: (NoteMediaEntity, String, Boolean) -> Unit,
    onOpenImageLightbox: (File, String) -> Unit,
) {
    val cacheKey = "media:${media.recordName}"
    val localPath = cachedMediaPaths[cacheKey]
    val hasFailed = failedMediaKeys.contains(cacheKey)

    LaunchedEffect(media.recordName, localPath, hasFailed) {
        if (localPath == null && !hasFailed) {
            onRequestMediaDownload(media, attachment.uti, false)
        }
    }

    val previews = remember(attachment.previewImagesJson) {
        NotesJsonParser.parsePreviewImagesJson(attachment.previewImagesJson)
    }
    val previewDims = previews.firstOrNull { it.width > 10 && it.height > 10 }
    val aspect = when {
        attachment.width > 10 && attachment.height > 10 ->
            (attachment.width / attachment.height).toFloat().coerceIn(0.45f, 2.5f)
        previewDims != null ->
            (previewDims.width / previewDims.height).toFloat().coerceIn(0.45f, 2.5f)
        else -> 4f / 3f
    }

    AppGroupedCard(
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .clip(RoundedCornerShape(12.dp))
                    .background(noteOutlineColor().copy(alpha = 0.14f))
                    .clickable(enabled = localPath != null) {
                        if (localPath != null) {
                            onOpenImageLightbox(
                                File(localPath),
                                attachment.title.ifBlank { media.filename },
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    localPath != null -> {
                        AsyncImage(
                            model = File(localPath),
                            contentDescription = attachment.title.ifBlank { media.filename },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    hasFailed -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .clickable { onRequestMediaDownload(media, attachment.uti, true) }
                                .padding(16.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = noteSecondaryTextColor(),
                            )
                            Text(
                                text = stringResource(R.string.notes_image_error),
                                color = noteSecondaryTextColor(),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    else -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppCircularProgressIndicator(size = 24.dp)
                            Text(
                                text = stringResource(R.string.notes_image_loading),
                                color = noteSecondaryTextColor(),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            if (attachment.ocrSummary.isNotBlank()) {
                Text(
                    text = stringResource(R.string.notes_ocr_prefix) + attachment.ocrSummary.trim(),
                    color = noteSecondaryTextColor(),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun PaperKitDrawingCard(
    attachment: NoteAttachmentEntity,
    darkMode: Boolean,
    cachedMediaPaths: Map<String, String>,
    failedMediaKeys: Set<String>,
    onRequestPreviewDownload: (NoteAttachmentEntity, Boolean, Boolean) -> Unit,
    onOpenImageLightbox: (File, String) -> Unit,
    onOpenWebFallback: () -> Unit,
) {
    val cacheKey = "preview:${attachment.recordName}:${if (darkMode) 1 else 0}"
    val localPath = cachedMediaPaths[cacheKey]
    val hasFailed = failedMediaKeys.contains(cacheKey)

    LaunchedEffect(attachment.recordName, darkMode, localPath, hasFailed) {
        if (localPath == null && !hasFailed) {
            onRequestPreviewDownload(attachment, darkMode, false)
        }
    }

    val previews = remember(attachment.previewImagesJson) {
        NotesJsonParser.parsePreviewImagesJson(attachment.previewImagesJson)
    }
    val picked = previews.firstOrNull { it.appearance == (if (darkMode) 1 else 0) } ?: previews.firstOrNull()
    val aspect = if (picked != null && picked.width > 10 && picked.height > 10) {
        (picked.width / picked.height).toFloat().coerceIn(0.6f, 2.5f)
    } else {
        4f / 3f
    }

    AppGroupedCard(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .background(noteCardBackgroundColor())
                    .clickable(enabled = localPath != null) {
                        if (localPath != null) {
                            onOpenImageLightbox(
                                File(localPath),
                                attachment.title.ifBlank { "Sketch" },
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    localPath != null -> {
                        AsyncImage(
                            model = File(localPath),
                            contentDescription = attachment.handwritingSummary,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    hasFailed -> {
                        AppTextActionButton(
                            onClick = { onRequestPreviewDownload(attachment, darkMode, true) },
                            text = stringResource(R.string.notes_retry),
                        )
                    }
                    else -> {
                        AppCircularProgressIndicator(size = 24.dp)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.Brush,
                        contentDescription = null,
                        tint = noteAccentColor(),
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.notes_paper_badge),
                        color = noteSecondaryTextColor(),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AppTextActionButton(
                    onClick = onOpenWebFallback,
                    text = stringResource(R.string.notes_open_in_web),
                )
            }
        }
    }
}

@Composable
private fun AudioAttachmentCard(
    attachment: NoteAttachmentEntity,
    media: NoteMediaEntity?,
    audioPlayerState: NoteAudioPlayerState,
    onToggleAudio: (NoteMediaEntity, String, String, Long) -> Unit,
    onSeekAudio: (Long) -> Unit,
) {
    val defaultTitle = stringResource(R.string.notes_audio_default_title)
    val displayTitle = attachment.title.ifBlank { media?.filename?.substringBeforeLast('.') ?: defaultTitle }
    val isCurrent = media != null && audioPlayerState.mediaId == media.recordName
    val isPlaying = isCurrent && audioPlayerState.isPlaying
    val isLoading = isCurrent && audioPlayerState.isLoading
    val expectedDurationMs = (attachment.durationSec * 1000.0).roundToLong().coerceAtLeast(0L)
    val totalMs = if (isCurrent && audioPlayerState.durationMs > 0L) audioPlayerState.durationMs else expectedDurationMs
    val currentMs = if (isCurrent) audioPlayerState.currentPositionMs else 0L

    AppGroupedCard(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (media != null) noteAccentColor().copy(alpha = 0.16f)
                            else noteOutlineColor().copy(alpha = 0.2f)
                        )
                        .clickable(enabled = media != null) {
                            if (media != null) {
                                onToggleAudio(media, displayTitle, attachment.uti, expectedDurationMs)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isLoading) {
                        AppCircularProgressIndicator(size = 20.dp, color = noteAccentColor())
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(
                                if (isPlaying) R.string.notes_audio_pause else R.string.notes_audio_play
                            ),
                            tint = if (media != null) noteAccentColor() else noteSecondaryTextColor().copy(alpha = 0.5f),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = noteAccentColor(),
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = displayTitle,
                            color = noteTextColor(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = buildString {
                            if (totalMs > 0L) {
                                append("${formatAudioTime(currentMs)} / ${formatAudioTime(totalMs)}")
                            } else if (attachment.fileSize > 0L) {
                                append("${attachment.fileSize / 1024} KB")
                            }
                            if (isCurrent && audioPlayerState.errorMessage != null) {
                                append(" · ")
                                append(audioPlayerState.errorMessage)
                            }
                        },
                        color = noteSecondaryTextColor(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (totalMs > 0L && (isCurrent || expectedDurationMs > 0L)) {
                Slider(
                    value = currentMs.toFloat().coerceIn(0f, totalMs.toFloat()),
                    onValueChange = { pos ->
                        if (isCurrent) onSeekAudio(pos.roundToLong())
                    },
                    valueRange = 0f..totalMs.toFloat().coerceAtLeast(1f),
                    enabled = isCurrent && !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (attachment.summary.isNotBlank()) {
                Text(
                    text = attachment.summary.trim(),
                    color = noteSecondaryTextColor(),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun GenericAttachmentCard(
    attachment: NoteAttachmentEntity,
    onOpenWebFallback: () -> Unit,
) {
    AppGroupedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.AttachFile,
                contentDescription = null,
                tint = noteAccentColor(),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = attachment.title.ifBlank {
                        attachment.fallbackTitle.ifBlank { stringResource(R.string.notes_attachment_fallback) }
                    },
                    color = noteTextColor(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = attachment.fallbackSubtitle.ifBlank {
                    attachment.summary.ifBlank { attachment.uti }
                }
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        color = noteSecondaryTextColor(),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            AppIconButton(
                onClick = onOpenWebFallback,
                tooltip = stringResource(R.string.notes_open_in_web)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = stringResource(R.string.notes_open_in_web),
                )
            }
        }
    }
}

@Composable
private fun LockedNoteCard(
    note: app.acloudroid.qwq.feature.notes.data.NoteEntity,
    unlockState: NoteUnlockUiState,
    onUnlockWithPassword: ((String) -> Unit)?,
    onOpenWebFallback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isMode2 = note.lockedNotesMode == 2 || note.cryptoIterations <= 0L
    var passwordDraft by remember(note.recordName) { mutableStateOf("") }
    val isUnlockingThis = unlockState.isUnlocking && unlockState.unlockingNoteId == note.recordName
    val errForThis = unlockState.errorMessage?.takeIf { unlockState.unlockingNoteId == note.recordName }

    AppGroupedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(noteAccentColor().copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = noteAccentColor(),
                    modifier = Modifier.size(28.dp),
                )
            }
            if (note.title.isNotBlank()) {
                Text(
                    text = note.title,
                    color = noteTextColor(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = stringResource(R.string.notes_locked_title),
                color = noteTextColor(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(
                    if (isMode2) R.string.notes_locked_mode2_desc else R.string.notes_locked_desc
                ),
                color = noteSecondaryTextColor(),
                style = MaterialTheme.typography.bodyMedium,
            )

            if (!isMode2 && onUnlockWithPassword != null) {
                AppTextField(
                    value = passwordDraft,
                    onValueChange = { passwordDraft = it },
                    placeholder = stringResource(R.string.notes_unlock_password_hint),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!errForThis.isNullOrBlank()) {
                    Text(
                        text = errForThis,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                AppPrimaryButton(
                    onClick = { onUnlockWithPassword(passwordDraft) },
                    enabled = passwordDraft.isNotEmpty() && !isUnlockingThis,
                ) {
                    if (isUnlockingThis) {
                        AppCircularProgressIndicator(modifier = Modifier.size(16.dp))
                    } else {
                        Text(text = stringResource(R.string.notes_unlock_submit))
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(4.dp))
                AppPrimaryButton(
                    onClick = onOpenWebFallback,
                ) {
                    Text(text = stringResource(R.string.notes_locked_open_web))
                }
            }
        }
    }
}

@Composable
fun NotesImageLightboxDialog(
    imageFile: File,
    title: String,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            decorFitsSystemWindows = false,
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = imageFile,
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(imageFile.absolutePath) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = nextScale
                                offset = if (nextScale > 1f) {
                                    offset + pan
                                } else {
                                    Offset.Zero
                                }
                            }
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = CircleShape,
                    ) {
                        AppIconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.action_close),
                                tint = Color.White,
                            )
                        }
                    }

                    if (title.isNotBlank()) {
                        Text(
                            text = title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                        )
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = CircleShape,
                    ) {
                        AppIconButton(
                            onClick = onShare,
                            tooltip = stringResource(R.string.notes_share)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = stringResource(R.string.notes_share),
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatAudioTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
