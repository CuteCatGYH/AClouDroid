package app.acloudroid.qwq.feature.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesJsonParserTest {

    @Test
    fun parseChangesBatch_decodesAllEntityTypesAndDocument() {
        val raw = """
            {
              "success": true,
              "scope": "private",
              "zoneName": "Notes",
              "syncToken": "tok-10",
              "moreComing": false,
              "rawCount": 6,
              "folders": [
                {
                  "recordName": "DefaultFolder-CloudKit",
                  "recordType": "Folder",
                  "folderRole": "default",
                  "title": "Notes"
                }
              ],
              "notes": [
                {
                  "recordName": "note-abc",
                  "recordType": "Note",
                  "title": "测试备忘录",
                  "snippet": "第一段摘要",
                  "folderId": "DefaultFolder-CloudKit",
                  "isLocked": false,
                  "isTrashed": false,
                  "creationTime": 1796000000000,
                  "modTime": 1796000005000,
                  "firstAttachmentThumbUrl": "https://cvws.example.com/thumb.jpg",
                  "firstAttachmentThumbSize": 256,
                  "plainText": "测试备忘录\n待办内容",
                  "document": {
                    "plainText": "测试备忘录\n待办内容",
                    "paragraphs": [
                      {
                        "styleType": 0,
                        "spans": [{"text": "测试备忘录", "bold": true}]
                      },
                      {
                        "styleType": 103,
                        "todoUuid": "11-22",
                        "todoDone": true,
                        "spans": [
                          {"text": "待办内容"},
                          {"attachmentId": "inline-1", "attachmentUti": "com.apple.notes.inlinetextattachment.hashtag"}
                        ]
                      }
                    ]
                  }
                },
                {
                  "recordName": "note-trash",
                  "recordType": "Note",
                  "title": "回收站",
                  "folderId": "TrashFolder-CloudKit",
                  "isTrashed": true,
                  "deletedFlag": false
                },
                {
                  "recordName": "note-locked",
                  "recordType": "PasswordProtectedNote",
                  "title": "锁定备忘录测试",
                  "isLocked": true
                }
              ],
              "userSpecifics": [
                {
                  "recordName": "Note_UserSpecific::owner/Private::Notes::owner::note-abc",
                  "recordType": "Note_UserSpecific",
                  "targetNoteId": "note-abc",
                  "isPinned": true,
                  "hostAppId": "com.apple.mobilenotes"
                }
              ],
              "attachments": [
                {
                  "recordName": "att-draw",
                  "noteId": "note-abc",
                  "uti": "com.apple.paper",
                  "previewImages": [
                    {"url": "https://cvws.example.com/light.png", "size": 10, "appearance": 0},
                    {"url": "https://cvws.example.com/dark.png", "size": 20, "appearance": 1}
                  ]
                },
                {
                  "recordName": "att-table",
                  "noteId": "note-abc",
                  "uti": "com.apple.notes.table",
                  "fallbackTitle": "表格",
                  "tablePreviewLines": ["表格 1", "表格 2"]
                }
              ],
              "media": [
                {
                  "recordName": "media-1",
                  "filename": "voice.m4a",
                  "assetUrl": "https://cvws.example.com/voice.m4a",
                  "assetSize": 4096
                }
              ],
              "inlineAttachments": [
                {
                  "recordName": "inline-1",
                  "noteId": "note-abc",
                  "uti": "com.apple.notes.inlinetextattachment.hashtag",
                  "altText": "#那我还能说啥",
                  "tokenContentIdentifier": "那我还能说啥"
                }
              ],
              "deleted": [
                {"recordName": "gone-1", "recordType": "Note"}
              ]
            }
        """.trimIndent()

        val batch = NotesJsonParser.parseChangesBatch(raw, fetchedAtMs = 123456L)
        assertTrue(batch.success)
        assertEquals("tok-10", batch.syncToken)
        assertEquals(1, batch.folders.size)
        assertEquals(3, batch.notes.size)
        assertEquals(1, batch.userSpecifics.size)
        assertEquals(2, batch.attachments.size)
        assertEquals(1, batch.media.size)
        assertEquals(1, batch.inlineAttachments.size)
        assertEquals(1, batch.deleted.size)

        val mainNote = batch.notes.first { it.recordName == "note-abc" }
        assertTrue(mainNote.hasNoteBody)
        assertFalse(mainNote.isTrashed)
        assertEquals(123456L, mainNote.thumbUpdatedAt)

        val trashed = batch.notes.first { it.recordName == "note-trash" }
        assertTrue(trashed.isTrashed)
        assertEquals(NoteFolderEntity.TRASH_FOLDER_ID, trashed.folderId)

        val locked = batch.notes.first { it.recordName == "note-locked" }
        assertTrue(locked.isLocked)

        val doc = NotesJsonParser.parseDocumentJson(mainNote.documentJson, mainNote.plainText)
        assertEquals(2, doc.paragraphs.size)
        assertEquals(NoteParagraphStyles.TITLE, doc.paragraphs[0].styleType)
        assertTrue(doc.paragraphs[0].spans[0].bold)
        assertEquals(NoteParagraphStyles.CHECKLIST, doc.paragraphs[1].styleType)
        assertTrue(doc.paragraphs[1].todoDone)
        assertEquals("inline-1", doc.paragraphs[1].spans[1].attachmentId)

        val previews = NotesJsonParser.parsePreviewImagesJson(batch.attachments[0].previewImagesJson)
        assertEquals(2, previews.size)
        assertEquals(NotePreviewImageModel.APPEARANCE_DARK, previews[1].appearance)
        assertEquals(listOf("表格 1", "表格 2"), NotesJsonParser.parseTablePreviewLinesJson(batch.attachments[1].tablePreviewLinesJson))
    }

    @Test
    fun parseChangesBatch_preservesStructuredError() {
        val raw = """{"success":false,"errorCode":"AUTH_EXPIRED","httpStatus":401,"errorMessage":"expired"}"""
        val batch = NotesJsonParser.parseChangesBatch(raw)
        assertFalse(batch.success)
        assertEquals("AUTH_EXPIRED", batch.errorCode)
        assertEquals(401, batch.httpStatus)
    }

    @Test
    fun parseNoteWriteResult_parsesN2FieldsAndConflictError() {
        val okRaw = """
            {
              "success": true,
              "note": {
                "recordName": "note-new-1",
                "changeTag": "ct-2",
                "ownerUserRecordName": "_user123",
                "title": "标题",
                "snippet": "正文",
                "plainText": "标题\n正文",
                "textDataRawBase64": "AQID",
                "folderId": "DefaultFolder-CloudKit",
                "modTime": 1796000010000,
                "foldersModTime": 1796000009000,
                "document": {
                  "plainText": "标题\n正文",
                  "paragraphs": [
                    {"styleType": 0, "spans": [{"text": "标题"}]},
                    {"styleType": -1, "spans": [{"text": "正文"}]}
                  ]
                }
              }
            }
        """.trimIndent()
        val okRes = NotesJsonParser.parseNoteWriteResult(okRaw)
        assertTrue(okRes.isSuccess)
        val entity = okRes.getOrThrow()
        assertEquals("ct-2", entity.changeTag)
        assertEquals("_user123", entity.ownerUserRecordName)
        assertEquals("AQID", entity.textDataRawBase64)
        assertEquals(1796000009000L, entity.foldersModTime)

        val conflictRaw = """{"success":false,"errorCode":"CONFLICT","httpStatus":200,"errorMessage":"server conflict"}"""
        val conflictRes = NotesJsonParser.parseNoteWriteResult(conflictRaw)
        assertTrue(conflictRes.isFailure)
        val apiErr = conflictRes.exceptionOrNull() as NotesApiException
        assertEquals("CONFLICT", apiErr.errorCode)
    }

    @Test
    fun parseFolderPinUploadAndInlineWriteResults() {
        val folderRaw = """
            {
              "success": true,
              "deleted": false,
              "folder": {
                "recordName": "folder-custom-1",
                "recordType": "Folder",
                "changeTag": "fct-1",
                "ownerUserRecordName": "_user123",
                "title": "工作"
              }
            }
        """.trimIndent()
        val (folder, deleted) = NotesJsonParser.parseFolderWriteResult(folderRaw).getOrThrow()
        assertFalse(deleted)
        assertEquals("工作", folder?.title)
        assertEquals("_user123", folder?.ownerUserRecordName)

        val pinRaw = """
            {
              "success": true,
              "userSpecific": {
                "recordName": "Note_UserSpecific::_user123/Private::Notes::_user123::note-1",
                "recordType": "Note_UserSpecific",
                "changeTag": "us-1",
                "targetNoteId": "note-1",
                "isPinned": true
              }
            }
        """.trimIndent()
        val pinPatch = NotesJsonParser.parsePinWriteResult(pinRaw).getOrThrow()
        assertTrue(pinPatch.isPinned)
        assertEquals("us-1", pinPatch.changeTag)

        val uploadRaw = """
            {
              "success": true,
              "media": {
                "recordName": "media-u1",
                "filename": "photo.jpg",
                "assetUrl": "https://cvws.example.com/photo.jpg",
                "assetSize": 2048
              },
              "attachment": {
                "recordName": "att-u1",
                "noteId": "note-1",
                "mediaId": "media-u1",
                "uti": "public.jpeg",
                "width": 1200,
                "height": 900
              }
            }
        """.trimIndent()
        val (media, att) = NotesJsonParser.parseUploadAttachmentResult(uploadRaw).getOrThrow()
        assertEquals("media-u1", media.recordName)
        assertEquals("att-u1", att.recordName)
        assertEquals(1200.0, att.width, 0.01)

        val inlineRaw = """
            {
              "success": true,
              "inlineAttachment": {
                "recordName": "inline-tag-1",
                "noteId": "note-1",
                "uti": "com.apple.notes.inlinetextattachment.hashtag",
                "altText": "#工作",
                "tokenContentIdentifier": "工作"
              }
            }
        """.trimIndent()
        val inline = NotesJsonParser.parseInlineWriteResult(inlineRaw).getOrThrow()
        assertEquals("#工作", inline.altText)
    }

    @Test
    fun notesDaoMergeServerNote_preservesBodyOnPartialMoveOrTrashResponse() {
        val existing = NoteEntity(
            recordName = "note-1",
            title = "购物清单",
            snippet = "牛奶",
            plainText = "购物清单\n牛奶",
            documentJson = """{"plainText":"购物清单\n牛奶","paragraphs":[]}""",
            textDataRawBase64 = "RAWB64",
            folderId = NoteFolderEntity.DEFAULT_FOLDER_ID,
            isPinned = true,
            creationTime = 1000L,
            hasNoteBody = true,
        )
        val serverPatch = NoteEntity(
            recordName = "note-1",
            folderId = NoteFolderEntity.TRASH_FOLDER_ID,
            isTrashed = true,
            deletedFlag = true,
            modTime = 2000L,
            foldersModTime = 2000L,
            changeTag = "ct-moved",
        )
        val merged = NotesDao.mergeServerNote(serverPatch, existing)
        assertEquals("购物清单", merged.title)
        assertEquals("""{"plainText":"购物清单\n牛奶","paragraphs":[]}""", merged.documentJson)
        assertEquals("RAWB64", merged.textDataRawBase64)
        assertTrue(merged.isTrashed)
        assertTrue(merged.isPinned)
        assertEquals(NoteFolderEntity.TRASH_FOLDER_ID, merged.folderId)
        assertEquals("ct-moved", merged.changeTag)
        assertFalse(merged.localDirty)
    }

    @Test
    fun parseTableJson_andTableMutations_roundTripCleanly() {
        val initial = NoteTableModel.empty(rows = 2, cols = 2)
            .withEditedCell(0, 0, "表格 1")
            .withEditedCell(0, 1, "表格 2")
            .withAddedRow()
            .withEditedCell(2, 0, "新行")
            .withAddedColumn()
            .withEditedCell(1, 2, "右列")
        assertEquals(3, initial.rowCount)
        assertEquals(3, initial.colCount)
        assertEquals("新行", initial.rows[2][0].plainText)
        assertEquals("右列", initial.rows[1][2].plainText)

        val serialized = NotesRichDocumentSerializer.tableToJsonObject(initial).toString()
        val decoded = NotesJsonParser.parseTableJson(serialized)
        assertEquals(3, decoded?.rowCount)
        assertEquals(3, decoded?.colCount)
        assertEquals("表格 1", decoded?.rows?.get(0)?.get(0)?.plainText)
        assertEquals("表格 2", decoded?.rows?.get(0)?.get(1)?.plainText)

        val trimmed = initial.withRemovedRow(2).withRemovedColumn(2)
        assertEquals(2, trimmed.rowCount)
        assertEquals(2, trimmed.colCount)
    }

    @Test
    fun parseUnlockResult_andAttachmentWriteResult_decodeMode1AndMode2Errors() {
        val okRaw = """
            {
              "success": true,
              "plainText": "秘密标题\n机密内容",
              "document": {
                "plainText": "秘密标题\n机密内容",
                "paragraphs": [
                  {"styleType": 0, "spans": [{"text": "秘密标题"}]},
                  {"styleType": 3, "spans": [{"text": "机密内容"}]}
                ]
              }
            }
        """.trimIndent()
        val okDoc = NotesJsonParser.parseUnlockResult(okRaw).getOrThrow()
        assertEquals(2, okDoc.paragraphs.size)
        assertEquals("机密内容", okDoc.paragraphs[1].spans.first().text)

        val mode2Raw = """
            {
              "success": false,
              "errorCode": "ERR_NOTE_MODE2_DEVICE_E2EE",
              "errorMessage": "Device passcode E2EE note cannot be decrypted offline"
            }
        """.trimIndent()
        val mode2Err = NotesJsonParser.parseUnlockResult(mode2Raw).exceptionOrNull() as NotesApiException
        assertEquals("ERR_NOTE_MODE2_DEVICE_E2EE", mode2Err.errorCode)

        val attRaw = """
            {
              "success": true,
              "attachment": {
                "recordName": "att-tbl-99",
                "noteId": "note-1",
                "uti": "com.apple.notes.table",
                "fallbackTitle": "表格",
                "mergeableDataRawBase64": "H4sIAAAAAAAAAw==",
                "table": {
                  "rowUuids": ["r1", "r2"],
                  "colUuids": ["c1", "c2"],
                  "isRightToLeft": false,
                  "rows": [
                    [{"plainText": "A"}, {"plainText": "B"}],
                    [{"plainText": "C"}, {"plainText": "D"}]
                  ]
                }
              }
            }
        """.trimIndent()
        val att = NotesJsonParser.parseAttachmentWriteResult(attRaw).getOrThrow()
        assertEquals("att-tbl-99", att.recordName)
        assertEquals("com.apple.notes.table", att.uti)
        assertEquals("H4sIAAAAAAAAAw==", att.mergeableDataRawBase64)
        val parsedTbl = NotesJsonParser.parseTableJson(att.tableJson)
        assertEquals("D", parsedTbl?.rows?.get(1)?.get(1)?.plainText)
    }

    @Test
    fun notesShareIntentHelper_andDatabaseMigration_areValid() {
        val textOnly = NotesShareIntentHelper.normalizeSharedNoteInput(
            subject = "  网页摘录 ",
            bodyText = "https://example.com\n正文内容\n",
            attachmentsCount = 0,
        )
        assertEquals("网页摘录", textOnly.title)
        assertEquals("https://example.com\n正文内容", textOnly.bodyText)

        val imageOnly = NotesShareIntentHelper.normalizeSharedNoteInput(
            subject = "",
            bodyText = "",
            attachmentsCount = 2,
        )
        assertEquals("", imageOnly.title)
        assertEquals("", imageOnly.bodyText)

        val deletedAtt = NotesJsonParser.parseAttachmentObject(
            org.json.JSONObject(
                """
                {
                  "recordName": "att-del-1",
                  "noteId": "note-1",
                  "uti": "com.apple.m4a-audio",
                  "title": "新录音",
                  "deletedFlag": true
                }
                """.trimIndent()
            )
        )
        assertEquals(true, deletedAtt?.deletedFlag)

        assertEquals(2, NotesDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, NotesDatabase.MIGRATION_2_3.endVersion)
        assertEquals(3, NotesDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, NotesDatabase.MIGRATION_3_4.endVersion)
        assertEquals(4, NotesDatabase.MIGRATION_4_5.startVersion)
        assertEquals(5, NotesDatabase.MIGRATION_4_5.endVersion)
    }

    @Test
    fun parseChangesBatch_decodesSharedRecordsAndHelpers() {
        val raw = """
            {
              "success": true,
              "scope": "shared",
              "zoneName": "Notes",
              "syncToken": "tok-shared",
              "moreComing": false,
              "folders": [
                {
                  "recordName": "folder-shared-1",
                  "recordType": "Folder",
                  "scope": "shared",
                  "zoneName": "Notes",
                  "ownerRecordName": "_owner123",
                  "title": "回游",
                  "shareRecordName": "Share-Folder-1"
                }
              ],
              "notes": [
                {
                  "recordName": "note-in-shared-folder",
                  "recordType": "Note",
                  "scope": "shared",
                  "zoneName": "Notes",
                  "ownerRecordName": "_owner123",
                  "folderId": "folder-shared-1",
                  "title": "回家天天发货"
                },
                {
                  "recordName": "note-shared-standalone",
                  "recordType": "Note",
                  "scope": "shared",
                  "zoneName": "Notes",
                  "ownerRecordName": "_owner123",
                  "folderId": "DefaultFolder-CloudKit",
                  "title": "背一背",
                  "shareRecordName": "Share-Note-1"
                }
              ],
              "shares": [
                {
                  "recordName": "Share-Folder-1",
                  "changeTag": "st1",
                  "scope": "shared",
                  "zoneName": "Notes",
                  "ownerRecordName": "_owner123",
                  "rootRecordName": "folder-shared-1",
                  "rootRecordType": "Folder",
                  "title": "回游",
                  "sharePermission": "READ_ONLY",
                  "publicPermission": "NONE",
                  "ownerDisplayName": "喵浣",
                  "ownerUserRecordName": "_owner123",
                  "participantCount": 2,
                  "participantsSummary": "喵浣, syh"
                },
                {
                  "recordName": "Share-Note-1",
                  "changeTag": "st2",
                  "scope": "shared",
                  "zoneName": "Notes",
                  "ownerRecordName": "_owner123",
                  "rootRecordName": "note-shared-standalone",
                  "rootRecordType": "Note",
                  "title": "背一背",
                  "sharePermission": "READ_WRITE",
                  "publicPermission": "NONE",
                  "ownerDisplayName": "喵浣",
                  "ownerUserRecordName": "_owner123",
                  "participantCount": 2,
                  "participantsSummary": "喵浣, syh",
                  "shortGUID": "07cYQd-MtuQT2Zyh5FPy9Bm2Q",
                  "shareUrl": "https://www.icloud.com.cn/notes/07cYQd-MtuQT2Zyh5FPy9Bm2Q"
                }
              ]
            }
        """.trimIndent()

        val batch = NotesJsonParser.parseChangesBatch(raw)
        assertTrue(batch.success)
        assertEquals("shared", batch.scope)
        assertEquals(1, batch.folders.size)
        assertEquals(2, batch.notes.size)
        assertEquals(2, batch.shares.size)

        val sharedFolder = batch.folders[0].copy(
            shareOwnerName = batch.shares[0].ownerDisplayName,
            sharePermission = batch.shares[0].sharePermission,
            shareParticipantsSummary = batch.shares[0].participantsSummary,
            shareUrl = "https://www.icloud.com.cn/notes/083osInOZMiyuKCxwvbxhTHIQ",
        )
        assertTrue(sharedFolder.isSharedFolder())
        assertTrue(sharedFolder.isReadOnlyShared())

        val folderChildNote = batch.notes[0]
        assertTrue(folderChildNote.isSharedNote(sharedFolder))
        assertEquals("喵浣", folderChildNote.effectiveShareOwner(sharedFolder))
        assertEquals("READ_ONLY", folderChildNote.effectiveSharePermission(sharedFolder))
        assertTrue(folderChildNote.isReadOnlyShared(sharedFolder))
        assertEquals(
            "https://www.icloud.com.cn/notes/083osInOZMiyuKCxwvbxhTHIQ",
            folderChildNote.effectiveShareUrl(sharedFolder),
        )
        assertTrue(folderChildNote.isFolderLevelShareUrl(sharedFolder))

        val standaloneNote = batch.notes[1].copy(
            shareOwnerName = batch.shares[1].ownerDisplayName,
            sharePermission = batch.shares[1].sharePermission,
            shareUrl = batch.shares[1].shareUrl,
        )
        assertEquals("Share-Note-1", standaloneNote.shareRecordName)
        assertTrue(standaloneNote.isSharedNote(null))
        assertFalse(standaloneNote.isReadOnlyShared(null))
        assertEquals("喵浣", standaloneNote.effectiveShareOwner(null))
        assertEquals(
            "https://www.icloud.com.cn/notes/07cYQd-MtuQT2Zyh5FPy9Bm2Q",
            standaloneNote.effectiveShareUrl(null),
        )
        assertFalse(standaloneNote.isFolderLevelShareUrl(null))
        assertEquals("", NoteEntity(recordName = "plain-priv").effectiveShareUrl(null))
        assertFalse(NoteEntity(recordName = "plain-priv").isFolderLevelShareUrl(null))
        assertEquals(5, NotesDatabase.MIGRATION_5_6.startVersion)
        assertEquals(6, NotesDatabase.MIGRATION_5_6.endVersion)
    }

    @Test
    fun exportHelper_sanitizeFileName_andBuildMarkdown_preserveStructure() {
        assertEquals("我的_备忘录", NotesExportHelper.sanitizeExportFileName("  我的/备忘录:  "))
        assertEquals("iCloud_Note", NotesExportHelper.sanitizeExportFileName("///..."))
        assertEquals(64, NotesExportHelper.sanitizeExportFileName("a".repeat(120)).length)

        val tbl = NoteTableModel.empty(rows = 2, cols = 2)
            .withEditedCell(0, 0, "项目")
            .withEditedCell(0, 1, "状态")
            .withEditedCell(1, 0, "A|B")
            .withEditedCell(1, 1, "完成")
        val tableAtt = NoteAttachmentEntity(
            recordName = "att-table",
            noteId = "note-export",
            uti = "com.apple.notes.table",
            tableJson = NotesRichDocumentSerializer.tableToJsonObject(tbl).toString(),
        )
        val imgAtt = NoteAttachmentEntity(
            recordName = "att-img",
            noteId = "note-export",
            mediaId = "med-img",
            uti = "public.jpeg",
            title = "灯塔",
        )
        val audioAtt = NoteAttachmentEntity(
            recordName = "att-aud",
            noteId = "note-export",
            uti = "com.apple.m4a-audio",
            title = "新录音",
            durationSec = 65.0,
        )
        val drawingAtt = NoteAttachmentEntity(
            recordName = "att-draw",
            noteId = "note-export",
            uti = "com.apple.paper",
            handwritingSummary = "手写笔记",
        )
        val tagInline = NoteInlineAttachmentEntity(
            recordName = "tag-1",
            noteId = "note-export",
            uti = "com.apple.notes.inlinetextattachment.hashtag",
            altText = "#工作",
        )
        val media = NoteMediaEntity(
            recordName = "med-img",
            filename = "lighthouse.jpg",
        )

        val doc = NoteDocumentModel(
            plainText = "",
            paragraphs = listOf(
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.TITLE,
                    spans = listOf(NoteSpanModel(text = "周报")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.HEADING,
                    spans = listOf(NoteSpanModel(text = "重点进展")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    spans = listOf(
                        NoteSpanModel(text = "完成"),
                        NoteSpanModel(text = "核心", bold = true),
                        NoteSpanModel(text = "与"),
                        NoteSpanModel(text = "重点", highlight = 1),
                        NoteSpanModel(text = "，参见"),
                        NoteSpanModel(text = "文档", link = "https://example.com"),
                        NoteSpanModel(attachmentId = "tag-1"),
                    ),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.CHECKLIST,
                    todoDone = true,
                    spans = listOf(NoteSpanModel(text = "PDF 导出")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.CHECKLIST,
                    todoDone = false,
                    spans = listOf(NoteSpanModel(text = "Markdown 导出")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.NUMBER_LIST,
                    spans = listOf(NoteSpanModel(text = "第一步")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.NUMBER_LIST,
                    spans = listOf(NoteSpanModel(text = "第二步")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    blockquote = true,
                    spans = listOf(NoteSpanModel(text = "引用摘录")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.MONOSPACE,
                    spans = listOf(NoteSpanModel(text = "val ok = true")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    spans = listOf(NoteSpanModel(attachmentId = "att-table")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    spans = listOf(NoteSpanModel(attachmentId = "att-img")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    spans = listOf(NoteSpanModel(attachmentId = "att-aud")),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    spans = listOf(NoteSpanModel(attachmentId = "att-draw")),
                ),
            ),
        )

        val md = NotesExportHelper.buildMarkdown(
            note = NoteEntity(recordName = "note-export", title = "周报"),
            document = doc,
            attachmentsById = listOf(tableAtt, imgAtt, audioAtt, drawingAtt).associateBy { it.recordName },
            mediaById = mapOf(media.recordName to media),
            inlineById = mapOf(tagInline.recordName to tagInline),
        )

        assertTrue(md.contains("# 周报"))
        assertTrue(md.contains("## 重点进展"))
        assertTrue(md.contains("完成**核心**与==重点==，参见[文档](https://example.com)#工作"))
        assertTrue(md.contains("- [x] PDF 导出"))
        assertTrue(md.contains("- [ ] Markdown 导出"))
        assertTrue(md.contains("1. 第一步"))
        assertTrue(md.contains("2. 第二步"))
        assertTrue(md.contains("> 引用摘录"))
        assertTrue(md.contains("```\nval ok = true\n```"))
        assertTrue(md.contains("| 项目 | 状态 |"))
        assertTrue(md.contains("| A\\|B | 完成 |"))
        assertTrue(md.contains("![灯塔](lighthouse.jpg)"))
        assertTrue(md.contains("> [音频: 新录音 (1:05)]"))
        assertTrue(md.contains("> [手绘 / 涂鸦] 手写笔记"))

        // Verify whitespace/newline spans carrying italic/bold styling do not emit dangling * markers.
        val newlineItalicDoc = NoteDocumentModel(
            paragraphs = listOf(
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    spans = listOf(
                        NoteSpanModel(text = "比萨斜塔\n", italic = true),
                        NoteSpanModel(text = "\n", italic = true),
                        NoteSpanModel(attachmentId = "tag-1"),
                        NoteSpanModel(text = "\n", italic = true),
                    ),
                ),
            ),
        )
        val cleanMd = NotesExportHelper.buildMarkdown(
            note = NoteEntity(recordName = "note-nl", title = ""),
            document = newlineItalicDoc,
            attachmentsById = emptyMap(),
            mediaById = emptyMap(),
            inlineById = mapOf(tagInline.recordName to tagInline),
        )
        assertTrue(cleanMd.contains("*比萨斜塔*"))
        assertTrue(cleanMd.contains("#工作"))
        assertFalse(cleanMd.contains("*\n*"))
        assertFalse(cleanMd.contains("*#工作*"))
    }
}
