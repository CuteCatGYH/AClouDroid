package icloudcore

import (
	"bytes"
	"compress/gzip"
	"encoding/base64"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
	"unicode/utf16"

	"google.golang.org/protobuf/encoding/protowire"
)

func buildTestAttributeRun(utf16Len int, styleType *int32, indent int32, blockquote bool, todoUUID []byte, todoDone bool, fontHints uint64, underline, strike bool, link string, highlight uint64, attachID, attachUTI string) []byte {
	var ps []byte
	if styleType != nil {
		ps = protowire.AppendTag(ps, 1, protowire.VarintType)
		ps = protowire.AppendVarint(ps, uint64(uint32(*styleType)))
	}
	if indent != 0 {
		ps = protowire.AppendTag(ps, 4, protowire.VarintType)
		ps = protowire.AppendVarint(ps, uint64(indent))
	}
	if len(todoUUID) > 0 || todoDone {
		var todo []byte
		if len(todoUUID) > 0 {
			todo = protowire.AppendTag(todo, 1, protowire.BytesType)
			todo = protowire.AppendBytes(todo, todoUUID)
		}
		if todoDone {
			todo = protowire.AppendTag(todo, 2, protowire.VarintType)
			todo = protowire.AppendVarint(todo, 1)
		}
		ps = protowire.AppendTag(ps, 5, protowire.BytesType)
		ps = protowire.AppendBytes(ps, todo)
	}
	if blockquote {
		ps = protowire.AppendTag(ps, 8, protowire.VarintType)
		ps = protowire.AppendVarint(ps, 1)
	}

	var run []byte
	run = protowire.AppendTag(run, 1, protowire.VarintType)
	run = protowire.AppendVarint(run, uint64(utf16Len))
	run = protowire.AppendTag(run, 2, protowire.BytesType)
	run = protowire.AppendBytes(run, ps)
	if fontHints != 0 {
		run = protowire.AppendTag(run, 5, protowire.VarintType)
		run = protowire.AppendVarint(run, fontHints)
	}
	if underline {
		run = protowire.AppendTag(run, 6, protowire.VarintType)
		run = protowire.AppendVarint(run, 1)
	}
	if strike {
		run = protowire.AppendTag(run, 7, protowire.VarintType)
		run = protowire.AppendVarint(run, 1)
	}
	if link != "" {
		run = protowire.AppendTag(run, 9, protowire.BytesType)
		run = protowire.AppendString(run, link)
	}
	if attachID != "" || attachUTI != "" {
		var att []byte
		att = protowire.AppendTag(att, 1, protowire.BytesType)
		att = protowire.AppendString(att, attachID)
		att = protowire.AppendTag(att, 2, protowire.BytesType)
		att = protowire.AppendString(att, attachUTI)
		run = protowire.AppendTag(run, 12, protowire.BytesType)
		run = protowire.AppendBytes(run, att)
	}
	if highlight != 0 {
		run = protowire.AppendTag(run, 14, protowire.VarintType)
		run = protowire.AppendVarint(run, highlight)
	}
	return run
}

func encodeGzippedTopotext(fullText string, runs [][]byte) string {
	var ms []byte
	ms = protowire.AppendTag(ms, 2, protowire.BytesType)
	ms = protowire.AppendString(ms, fullText)
	for _, r := range runs {
		ms = protowire.AppendTag(ms, 5, protowire.BytesType)
		ms = protowire.AppendBytes(ms, r)
	}

	var nc []byte
	nc = protowire.AppendTag(nc, 1, protowire.VarintType)
	nc = protowire.AppendVarint(nc, 0)
	nc = protowire.AppendTag(nc, 3, protowire.BytesType)
	nc = protowire.AppendBytes(nc, ms)

	var doc []byte
	doc = protowire.AppendTag(doc, 1, protowire.VarintType)
	doc = protowire.AppendVarint(doc, 0)
	doc = protowire.AppendTag(doc, 2, protowire.BytesType)
	doc = protowire.AppendBytes(doc, nc)

	var buf bytes.Buffer
	gz := gzip.NewWriter(&buf)
	_, _ = gz.Write(doc)
	_ = gz.Close()
	return base64.StdEncoding.EncodeToString(buf.Bytes())
}

func utf16Len(s string) int {
	return len(utf16.Encode([]rune(s)))
}

func TestDecodeNoteTextDataUTF16FormattingAndAttachments(t *testing.T) {
	title := NoteStyleTitle
	checklist := NoteStyleChecklist
	bullet := NoteStyleBulletList

	seg1 := "标题🎉\n"
	seg2 := "加粗"
	seg3 := "链接"
	seg4 := " 软换行\u2028下一小行\n"
	seg5 := "待办事项"
	seg6 := "\ufffc" // hashtag placeholder
	seg7 := "\n"
	seg8 := "\ufffc" // image attachment
	fullText := seg1 + seg2 + seg3 + seg4 + seg5 + seg6 + seg7 + seg8

	todoUUID := make([]byte, 16)
	todoUUID[0] = 0x11
	todoUUID[15] = 0x99

	b64 := encodeGzippedTopotext(fullText, [][]byte{
		buildTestAttributeRun(utf16Len(seg1), &title, 0, false, nil, false, 0, false, false, "", 0, "", ""),
		buildTestAttributeRun(utf16Len(seg2), nil, 0, true, nil, false, 1, false, true, "", 2, "", ""),
		buildTestAttributeRun(utf16Len(seg3), nil, 0, true, nil, false, 2, true, false, "https://apple.com", 0, "", ""),
		buildTestAttributeRun(utf16Len(seg4), nil, 0, true, nil, false, 0, false, false, "", 0, "", ""),
		buildTestAttributeRun(utf16Len(seg5), &checklist, 1, false, todoUUID, true, 0, false, false, "", 0, "", ""),
		buildTestAttributeRun(utf16Len(seg6), &checklist, 1, false, todoUUID, true, 0, false, false, "", 0, "inline-1", "com.apple.notes.inlinetextattachment.hashtag"),
		buildTestAttributeRun(utf16Len(seg7), &checklist, 1, false, todoUUID, true, 0, false, false, "", 0, "", ""),
		buildTestAttributeRun(utf16Len(seg8), &bullet, 0, false, nil, false, 0, false, false, "", 0, "att-img-1", "public.heic"),
	})

	doc, err := DecodeNoteTextData(b64)
	if err != nil {
		t.Fatalf("DecodeNoteTextData returned error: %v", err)
	}
	if len(doc.Paragraphs) != 4 {
		t.Fatalf("expected 4 paragraphs, got %d: %+v", len(doc.Paragraphs), doc.Paragraphs)
	}

	// Paragraph 0: Title with supplementary-plane emoji (must slice intact!)
	if doc.Paragraphs[0].StyleType != NoteStyleTitle || doc.Paragraphs[0].Spans[0].Text != "标题🎉" {
		t.Errorf("unexpected p0: %+v", doc.Paragraphs[0])
	}

	// Paragraph 1: blockquote with bold+strike+highlight, italic+underline+link, and \u2028 -> \n
	p1 := doc.Paragraphs[1]
	if !p1.Blockquote || len(p1.Spans) != 3 {
		t.Fatalf("unexpected p1: %+v", p1)
	}
	if !p1.Spans[0].Bold || !p1.Spans[0].Strikethrough || p1.Spans[0].Highlight != 2 {
		t.Errorf("unexpected p1 span0 formatting: %+v", p1.Spans[0])
	}
	if p1.Spans[1].Link != "https://apple.com" || !p1.Spans[1].Italic || !p1.Spans[1].Underline {
		t.Errorf("unexpected p1 span1 link/style: %+v", p1.Spans[1])
	}
	if p1.Spans[2].Text != " 软换行\n下一小行" {
		t.Errorf("expected soft break normalized to \\n, got %q", p1.Spans[2].Text)
	}

	// Paragraph 2: Checklist + Indent=1 + TodoDone=true + inline hashtag span
	p2 := doc.Paragraphs[2]
	if p2.StyleType != NoteStyleChecklist || p2.Indent != 1 || !p2.TodoDone || p2.TodoUUID == "" {
		t.Errorf("unexpected p2 todo metadata: %+v", p2)
	}
	if len(p2.Spans) != 2 || p2.Spans[1].AttachmentID != "inline-1" || p2.Spans[1].AttachmentUTI != "com.apple.notes.inlinetextattachment.hashtag" {
		t.Errorf("unexpected p2 spans: %+v", p2.Spans)
	}

	// Paragraph 3: Image attachment placeholder
	p3 := doc.Paragraphs[3]
	if len(p3.Spans) != 1 || p3.Spans[0].AttachmentID != "att-img-1" || p3.Spans[0].AttachmentUTI != "public.heic" {
		t.Errorf("unexpected p3 attachment span: %+v", p3)
	}

	if !strings.Contains(doc.PlainText, "标题🎉") || !strings.Contains(doc.PlainText, "待办事项") {
		t.Errorf("unexpected plainText: %q", doc.PlainText)
	}
}

func TestDecodeNoteTextDataRejectsLockedCiphertext(t *testing.T) {
	cipher := base64.StdEncoding.EncodeToString([]byte("not-gzipped-aes-gcm-ciphertext-bytes"))
	if _, err := DecodeNoteTextData(cipher); err == nil {
		t.Fatal("expected error decoding raw encrypted bytes")
	}
}

func TestFetchNotesChangesAndLookup(t *testing.T) {
	b64 := func(s string) string {
		return base64.StdEncoding.EncodeToString([]byte(s))
	}
	title := NoteStyleTitle
	noteTextB64 := encodeGzippedTopotext("正文第一行\n", [][]byte{
		buildTestAttributeRun(utf16Len("正文第一行\n"), &title, 0, false, nil, false, 0, false, false, "", 0, "", ""),
	})

	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case strings.Contains(r.URL.Path, "/private/zones/list"):
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{"zones":[{"zoneID":{"zoneName":"Notes"},"syncToken":"tok-init"}]}`))
		case strings.Contains(r.URL.Path, "/shared/zones/list"):
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{"zones":null}`))
		case strings.Contains(r.URL.Path, "/records/changes"):
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{
				"syncToken": "tok-2",
				"moreComing": false,
				"records": [
					{
						"recordName": "DefaultFolder-CloudKit",
						"recordType": "Folder",
						"recordChangeTag": "f1",
						"fields": {}
					},
					{
						"recordName": "note-1",
						"recordType": "Note",
						"recordChangeTag": "n1",
						"fields": {
							"TitleEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("测试标题") + `"},
							"SnippetEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("摘要") + `"},
							"TextDataEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + noteTextB64 + `"},
							"Folder": {"type":"REFERENCE","value":{"recordName":"DefaultFolder-CloudKit"}},
							"CreationDate": {"type":"TIMESTAMP","value":1796000000000},
							"ModificationDate": {"type":"TIMESTAMP","value":1796000005000},
							"Deleted": {"type":"INT64","value":0}
						}
					},
					{
						"recordName": "Note_UserSpecific::owner/Private::Notes::owner::note-1",
						"recordType": "Note_UserSpecific",
						"recordChangeTag": "u1",
						"fields": {
							"Note": {"type":"REFERENCE","value":{"recordName":"note-1"}},
							"IsPinned": {"type":"INT64","value":1},
							"LastViewedModificationDate": {"type":"TIMESTAMP","value":437078220000}
						}
					},
					{
						"recordName": "note-trashed",
						"recordType": "Note",
						"fields": {
							"TitleEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("回收站笔记") + `"},
							"Folder": {"type":"REFERENCE","value":{"recordName":"TrashFolder-CloudKit"}},
							"Deleted": {"type":"INT64","value":0}
						}
					},
					{
						"recordName": "note-locked",
						"recordType": "PasswordProtectedNote",
						"fields": {
							"TitleEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("锁定标题") + `"},
							"TextDataEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("opaque-cipher") + `"},
							"CryptoWrappedKey": {"type":"BYTES","value":"` + b64("key") + `"}
						}
					},
					{
						"recordName": "att-paper",
						"recordType": "Attachment",
						"fields": {
							"Note": {"type":"REFERENCE","value":{"recordName":"note-1"}},
							"UTIEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("com.apple.paper") + `"},
							"PreviewImages": {"type":"ASSETID_LIST","value":[{"downloadURL":"https://cvws.example.com/light.png","size":100},{"downloadURL":"https://cvws.example.com/dark.png","size":120}]},
							"PreviewAppearances": {"type":"INT64_LIST","value":[0,1]}
						}
					},
					{
						"recordName": "att-table",
						"recordType": "Attachment",
						"fields": {
							"Note": {"type":"REFERENCE","value":{"recordName":"note-1"}},
							"UTIEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("com.apple.notes.table") + `"},
							"SummaryEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("A1\nB1\n") + `"},
							"FallbackTitle": {"type":"STRING","value":"表格"}
						}
					},
					{
						"recordName": "att-deleted-audio",
						"recordType": "Attachment",
						"fields": {
							"Note": {"type":"REFERENCE","value":{"recordName":"note-1"}},
							"UTIEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("com.apple.m4a-audio") + `"},
							"TitleEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("新录音") + `"},
							"Deleted": {"type":"INT64","value":1}
						}
					},
					{
						"recordName": "media-1",
						"recordType": "Media",
						"fields": {
							"FilenameEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("photo.heic") + `"},
							"Asset": {"type":"ASSETID","value":{"downloadURL":"https://cvws.example.com/photo.heic","size":4096,"fileChecksum":"abc"}}
						}
					},
					{
						"recordName": "inline-hash",
						"recordType": "InlineAttachment",
						"fields": {
							"Note": {"type":"REFERENCE","value":{"recordName":"note-1"}},
							"UTIEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("com.apple.notes.inlinetextattachment.hashtag") + `"},
							"AltTextEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("#标签测试") + `"},
							"TokenContentIdentifierEncrypted": {"type":"ENCRYPTED_BYTES","value":"` + b64("标签测试") + `"}
						}
					},
					{
						"recordName": "purged-1",
						"recordType": "Note",
						"deleted": true
					}
				]
			}`))
		case strings.Contains(r.URL.Path, "/records/lookup"):
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{
				"records": [
					{
						"recordName": "media-1",
						"recordType": "Media",
						"fields": {
							"Asset": {"type":"ASSETID","value":{"downloadURL":"https://cvws.example.com/fresh.heic","size":4096}}
						}
					}
				]
			}`))
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	defer ts.Close()

	session := newTestSession(t)
	session.CKDatabaseURL = ts.URL
	session.DSID = "20118126497"
	installSessionForTest(t, session)

	zoneRaw := CheckNotesZone()
	var zoneRes notesZonesListResult
	if err := json.Unmarshal([]byte(zoneRaw), &zoneRes); err != nil {
		t.Fatalf("zone unmarshal failed: %v", err)
	}
	if !zoneRes.Success || !zoneRes.Ready || zoneRes.SyncToken != "tok-init" {
		t.Fatalf("unexpected zoneRes: %+v", zoneRes)
	}

	changesRaw := FetchNotesChanges("private", "Notes", "", "", 100)
	var changes notesChangesResult
	if err := json.Unmarshal([]byte(changesRaw), &changes); err != nil {
		t.Fatalf("changes unmarshal failed: %v", err)
	}
	if !changes.Success || changes.SyncToken != "tok-2" || changes.RawCount != 11 {
		t.Fatalf("unexpected changes envelope: %+v", changes)
	}
	if len(changes.Notes) != 3 {
		t.Fatalf("expected 3 notes, got %d", len(changes.Notes))
	}

	var normal, trashed, locked *NoteDTO
	for i := range changes.Notes {
		n := &changes.Notes[i]
		switch n.RecordName {
		case "note-1":
			normal = n
		case "note-trashed":
			trashed = n
		case "note-locked":
			locked = n
		}
	}
	if normal == nil || normal.Title != "测试标题" || normal.PlainText != "正文第一行" {
		t.Fatalf("unexpected normal note: %+v", normal)
	}
	if trashed == nil || !trashed.IsTrashed || trashed.FolderID != notesTrashFolder {
		t.Fatalf("expected trashed note when folder=TrashFolder-CloudKit even with Deleted=0, got %+v", trashed)
	}
	if locked == nil || !locked.IsLocked || locked.Title != "锁定标题" || locked.TextDecodeError != "" {
		t.Fatalf("expected locked note with plaintext title and skipped decode, got %+v", locked)
	}
	if len(changes.UserSpecifics) != 1 || !changes.UserSpecifics[0].IsPinned || changes.UserSpecifics[0].TargetNoteID != "note-1" {
		t.Fatalf("unexpected userSpecifics: %+v", changes.UserSpecifics)
	}
	if len(changes.Attachments) != 3 || len(changes.Attachments[0].PreviewImages) != 2 || changes.Attachments[0].PreviewImages[1].Appearance != 1 {
		t.Fatalf("unexpected attachments: %+v", changes.Attachments)
	}
	if changes.Attachments[0].DeletedFlag || !changes.Attachments[2].DeletedFlag {
		t.Fatalf("expected attachment deletedFlag parsing (att0=%v att2=%v)", changes.Attachments[0].DeletedFlag, changes.Attachments[2].DeletedFlag)
	}
	if len(changes.Attachments[1].TablePreviewLines) != 2 {
		t.Fatalf("expected table preview lines, got %+v", changes.Attachments[1].TablePreviewLines)
	}
	if len(changes.Deleted) != 1 || changes.Deleted[0].RecordName != "purged-1" {
		t.Fatalf("unexpected deleted list: %+v", changes.Deleted)
	}

	lookupRaw := LookupNotesRecords("private", "Notes", "", `["media-1"]`)
	var lookup notesChangesResult
	if err := json.Unmarshal([]byte(lookupRaw), &lookup); err != nil {
		t.Fatalf("lookup unmarshal failed: %v", err)
	}
	if !lookup.Success || len(lookup.Media) != 1 || lookup.Media[0].AssetURL != "https://cvws.example.com/fresh.heic" {
		t.Fatalf("unexpected lookup media result: %+v", lookup)
	}
}

func TestNotesErrorClassification(t *testing.T) {
	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusUnauthorized)
		_, _ = w.Write([]byte(`{"error":"Authentication required"}`))
	}))
	defer ts.Close()

	session := newTestSession(t)
	session.CKDatabaseURL = ts.URL
	installSessionForTest(t, session)

	raw := FetchNotesChanges("private", "Notes", "", "", 50)
	var res notesChangesResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatalf("unmarshal failed: %v", err)
	}
	if res.Success || res.ErrorCode != ErrCodeAuthExpired || res.HttpStatus != http.StatusUnauthorized {
		t.Fatalf("expected ErrCodeAuthExpired on 401, got %+v", res.ResultBase)
	}
}

func TestEncodeNoteDocumentCRDTAndChecklistToggle(t *testing.T) {
	doc := &DecodedNoteDocument{
		Paragraphs: []NoteParagraph{
			{
				StyleType: NoteStyleTitle,
				Spans:     []NoteSpan{{Text: "标题🎉"}},
			},
			{
				StyleType: NoteStyleChecklist,
				Indent:    1,
				TodoUUID:  "11111111-2222-4333-8444-555555555555",
				TodoDone:  false,
				Spans: []NoteSpan{
					{Text: "买牛奶", Bold: true},
					{AttachmentID: "inline-tag-1", AttachmentUTI: "com.apple.notes.inlinetextattachment.hashtag"},
				},
			},
			{
				StyleType:  NoteStyleBody,
				Blockquote: true,
				Spans: []NoteSpan{
					{Text: "引用文字", Italic: true, Underline: true, Strikethrough: true, Highlight: 2, Link: "https://apple.com"},
				},
			},
			{
				StyleType: NoteStyleBody,
				Spans: []NoteSpan{
					{AttachmentID: "att-photo-1", AttachmentUTI: "public.jpeg"},
				},
			},
		},
	}

	replica1 := "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"
	compB64, rawB64, err := encodeNoteDocumentToTopotext(doc, "", replica1)
	if err != nil {
		t.Fatalf("EncodeNoteDocumentToTopotext failed: %v", err)
	}

	decoded, err := DecodeNoteTextData(compB64)
	if err != nil {
		t.Fatalf("DecodeNoteTextData roundtrip failed: %v", err)
	}
	if len(decoded.Paragraphs) != 4 {
		t.Fatalf("expected 4 paragraphs, got %d", len(decoded.Paragraphs))
	}
	if decoded.Paragraphs[0].StyleType != NoteStyleTitle || decoded.Paragraphs[0].Spans[0].Text != "标题🎉" {
		t.Fatalf("title roundtrip mismatch: %+v", decoded.Paragraphs[0])
	}
	if decoded.Paragraphs[1].StyleType != NoteStyleChecklist || decoded.Paragraphs[1].TodoDone || decoded.Paragraphs[1].Indent != 1 {
		t.Fatalf("checklist roundtrip mismatch: %+v", decoded.Paragraphs[1])
	}
	if decoded.Paragraphs[1].Spans[1].AttachmentID != "inline-tag-1" {
		t.Fatalf("inline attachment lost: %+v", decoded.Paragraphs[1].Spans)
	}
	if !decoded.Paragraphs[2].Blockquote || decoded.Paragraphs[2].Spans[0].Highlight != 2 || decoded.Paragraphs[2].Spans[0].Link != "https://apple.com" {
		t.Fatalf("blockquote/formatting mismatch: %+v", decoded.Paragraphs[2])
	}
	if decoded.Paragraphs[3].Spans[0].AttachmentID != "att-photo-1" {
		t.Fatalf("attachment span lost: %+v", decoded.Paragraphs[3])
	}

	// 1. Toggle checklist item #1 in place via toggleTodoInTopotext
	toggledComp, toggledRaw, err := toggleTodoInTopotext(rawB64, "99999999-2222-4333-8444-555555555555", 1, true)
	if err != nil {
		t.Fatalf("ToggleTodoInTopotext failed: %v", err)
	}
	toggledDec, err := DecodeNoteTextData(toggledComp)
	if err != nil {
		t.Fatalf("decode toggled failed: %v", err)
	}
	if !toggledDec.Paragraphs[1].TodoDone {
		t.Fatalf("expected checklist p1 todoDone=true after toggle")
	}
	if toggledDec.Paragraphs[3].Spans[0].AttachmentID != "att-photo-1" {
		t.Fatalf("attachment altered during toggle")
	}

	// 2. Incremental CRDT edit from second replica modifying "买牛奶" -> "买咖啡"
	editedDoc := &DecodedNoteDocument{
		Paragraphs: []NoteParagraph{
			doc.Paragraphs[0],
			{
				StyleType: NoteStyleChecklist,
				Indent:    1,
				TodoUUID:  doc.Paragraphs[1].TodoUUID,
				TodoDone:  true,
				Spans: []NoteSpan{
					{Text: "买咖啡", Bold: true},
					doc.Paragraphs[1].Spans[1],
				},
			},
			doc.Paragraphs[2],
			doc.Paragraphs[3],
		},
	}
	editedComp, editedRaw, err := encodeNoteDocumentToTopotext(editedDoc, toggledRaw, "12121212-3434-4567-89ab-cdef01234567")
	if err != nil {
		t.Fatalf("incremental edit encode failed: %v", err)
	}
	editedRawBytes, _ := decodeBase64Flexible(editedRaw)
	rawParsed, err := parseFullTopotextRaw(editedRawBytes)
	if err != nil {
		t.Fatalf("parseFullTopotextRaw failed: %v", err)
	}
	hasTombstone := false
	activeU16 := 0
	for _, s := range rawParsed.substrings {
		if s.deleted {
			hasTombstone = true
		} else {
			activeU16 += s.length
		}
	}
	if !hasTombstone {
		t.Fatalf("expected CRDT tombstone for replaced text")
	}
	if activeU16 != len(utf16.Encode([]rune(rawParsed.fullText))) {
		t.Fatalf("CRDT active UTF-16 length %d != fullText length %d", activeU16, len(utf16.Encode([]rune(rawParsed.fullText))))
	}
	if len(rawParsed.vectorTimestamps) < 2 {
		t.Fatalf("expected >=2 CRDT replica entries in VectorTimestamp, got %d", len(rawParsed.vectorTimestamps))
	}
	assertValidTopotextRawB64(t, "initial encode", rawB64)
	assertValidTopotextRawB64(t, "toggled todo", toggledRaw)
	assertValidTopotextRawB64(t, "incremental edit", editedRaw)
	finalDec, err := DecodeNoteTextData(editedComp)
	if err != nil || !strings.Contains(finalDec.PlainText, "买咖啡") || strings.Contains(finalDec.PlainText, "买牛奶") {
		t.Fatalf("final incremental decode failed: err=%v plain=%q", err, finalDec.PlainText)
	}
}

func assertValidTopotextRawB64(t *testing.T, label string, rawB64 string) *parsedTopotextRaw {
	t.Helper()
	rawBytes, err := decodeBase64Flexible(rawB64)
	if err != nil {
		t.Fatalf("%s decode b64 failed: %v", label, err)
	}
	p, err := parseFullTopotextRaw(rawBytes)
	if err != nil {
		t.Fatalf("%s parseFullTopotextRaw failed: %v", label, err)
	}
	u16Len := len(utf16.Encode([]rune(p.fullText)))
	if err := validateSubstringsAndClocks(u16Len, p.substrings, p.vectorTimestamps); err != nil {
		t.Fatalf("%s failed Apple CRDT invariant check: %v", label, err)
	}
	return p
}

func TestTopotextCRDT1BasedReplicaAndSelfHeal(t *testing.T) {
	repHigh := "ffffffff-1111-4222-8333-444444444444"
	repLow := "11111111-2222-4333-8444-555555555555"
	repMid := "88888888-3333-4444-8555-666666666666"

	doc := &DecodedNoteDocument{
		Paragraphs: []NoteParagraph{
			{StyleType: NoteStyleTitle, Spans: []NoteSpan{{Text: "Title"}}},
			{StyleType: NoteStyleChecklist, TodoUUID: "aaaa1111-2222-4333-8444-555555555555", Spans: []NoteSpan{{Text: "Item1"}}},
		},
	}
	_, raw1, err := encodeNoteDocumentToTopotext(doc, "", repHigh)
	if err != nil {
		t.Fatalf("encode fresh failed: %v", err)
	}
	p1 := assertValidTopotextRawB64(t, "fresh 1-based replica", raw1)
	if len(p1.substrings) != 3 || p1.substrings[1].charID.replicaIdx != 1 || p1.substrings[1].charID.clock != 0 {
		t.Fatalf("expected 1-based replicaIdx=1 start substring, got %+v", p1.substrings)
	}
	if p1.substrings[1].timestamp.replicaIdx != 1 || p1.substrings[1].timestamp.clock != 0 || p1.vectorTimestamps[0].attrC != 1 {
		t.Fatalf("expected timestamp {1,0} < attrC=1, got ts=%+v clk=%+v", p1.substrings[1].timestamp, p1.vectorTimestamps[0])
	}

	// Simulate chained multi-replica edits where new replicas sort before/between existing UUIDs.
	_, raw2, err := toggleTodoInTopotext(raw1, repLow, 1, true)
	if err != nil {
		t.Fatalf("toggle low replica failed: %v", err)
	}
	p2 := assertValidTopotextRawB64(t, "toggle sorted insert", raw2)
	if len(p2.vectorTimestamps) != 2 || bytes.Compare(p2.vectorTimestamps[0].uuid, p2.vectorTimestamps[1].uuid) >= 0 {
		t.Fatalf("expected sorted 2-entry VectorTimestamp, got %+v", p2.vectorTimestamps)
	}

	editedDoc := &DecodedNoteDocument{
		Paragraphs: []NoteParagraph{
			{StyleType: NoteStyleTitle, Spans: []NoteSpan{{Text: "Title"}}},
			{StyleType: NoteStyleChecklist, TodoUUID: "aaaa1111-2222-4333-8444-555555555555", TodoDone: true, Spans: []NoteSpan{{Text: "ItemOne"}}},
		},
	}
	_, raw3, err := encodeNoteDocumentToTopotext(editedDoc, raw2, repMid)
	if err != nil {
		t.Fatalf("edit mid replica failed: %v", err)
	}
	p3 := assertValidTopotextRawB64(t, "edit mid sorted insert", raw3)
	if len(p3.vectorTimestamps) != 3 {
		t.Fatalf("expected 3 replicas in VT, got %d", len(p3.vectorTimestamps))
	}

	// Self-heal test: synthesize a legacy broken payload where non-sentinel substring used replicaIdx=0.
	_, runs := buildFullTextAndAttributeRuns(doc, 1700000000)
	fullText := "Title\nItem1\n"
	brokenSubs := []crdtSubstring{
		{charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0}, children: []int{1}},
		{charID: crdtTopoID{0, 0}, length: len(utf16.Encode([]rune(fullText))), timestamp: crdtTopoID{0, 1}, children: []int{2}},
		{charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1}},
	}
	brokenClks := []crdtClockEntry{{uuid: parseOrRandomUUIDBytes(repHigh), charC: uint64(len(utf16.Encode([]rune(fullText)))), attrC: 1}}
	brokenProto := marshalTopotextDocumentRaw(0, 0, 0, fullText, brokenSubs, brokenClks, runs)
	brokenRawB64 := base64.StdEncoding.EncodeToString(brokenProto)

	if err := validateSubstringsAndClocks(len(utf16.Encode([]rune(fullText))), brokenSubs, brokenClks); err == nil {
		t.Fatalf("expected legacy replicaIdx=0 payload to fail invariant validator")
	}
	_, healedToggleRaw, err := toggleTodoInTopotext(brokenRawB64, repHigh, 1, true)
	if err != nil {
		t.Fatalf("toggle heal failed: %v", err)
	}
	assertValidTopotextRawB64(t, "healed toggle", healedToggleRaw)

	_, healedEditRaw, err := encodeNoteDocumentToTopotext(editedDoc, brokenRawB64, repHigh)
	if err != nil {
		t.Fatalf("edit heal failed: %v", err)
	}
	assertValidTopotextRawB64(t, "healed edit", healedEditRaw)
}

func TestNotesWriteCloudKitOpsAndConflict(t *testing.T) {
	var serverURL string
	conflictMode := false
	lastModifyPath := ""
	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case strings.Contains(r.URL.Path, "/records/lookup"):
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{
				"records": [
					{
						"recordName": "DefaultFolder-CloudKit",
						"recordType": "Folder",
						"created": {"timestamp": 1700000000000, "userRecordName": "_owner123"}
					}
				]
			}`))
		case strings.Contains(r.URL.Path, "/assets/upload"):
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{"tokens":[{"fieldName":"Asset","url":"` + serverURL + `/mmcs-put"}]}`))
		case strings.Contains(r.URL.Path, "/mmcs-put"):
			_, _ = io.ReadAll(r.Body)
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{
				"singleFile": {
					"fileChecksum": "chk-1",
					"referenceChecksum": "ref-1",
					"wrappingKey": "wrap-1",
					"receipt": "rcpt-1",
					"size": 5
				}
			}`))
		case strings.Contains(r.URL.Path, "/records/modify"):
			lastModifyPath = r.URL.Path
			body, _ := io.ReadAll(r.Body)
			if conflictMode {
				w.WriteHeader(http.StatusOK)
				_, _ = w.Write([]byte(`{"records":[{"recordName":"note-1","serverErrorCode":"CONFLICT","reason":"tag mismatch"}]}`))
				return
			}
			var req struct {
				Operations []struct {
					Op     string                 `json:"operationType"`
					Record map[string]interface{} `json:"record"`
				} `json:"operations"`
			}
			_ = json.Unmarshal(body, &req)
			var outRecs []map[string]interface{}
			for _, op := range req.Operations {
				outRecs = append(outRecs, map[string]interface{}{
					"recordName":      op.Record["recordName"],
					"recordType":      op.Record["recordType"],
					"recordChangeTag": "tag-server-2",
					"fields":          op.Record["fields"],
				})
			}
			resBytes, _ := json.Marshal(map[string]interface{}{"records": outRecs})
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write(resBytes)
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	defer ts.Close()
	serverURL = ts.URL

	session := newTestSession(t)
	session.CKDatabaseURL = ts.URL
	session.DSID = "20118126497"
	installSessionForTest(t, session)

	// 1. Folder upsert
	fRaw := UpsertNoteFolder("private", "Notes", "", `{"operation":"create","title":"工作笔记"}`)
	var fRes notesFolderWriteResult
	if err := json.Unmarshal([]byte(fRaw), &fRes); err != nil || !fRes.Success || fRes.Folder == nil || fRes.Folder.ChangeTag != "tag-server-2" {
		t.Fatalf("folder create failed: %s", fRaw)
	}

	// 2. Pin note creating Note_UserSpecific via DefaultFolder created.userRecordName
	pRaw := ToggleNotePin("private", "Notes", "", `{"targetNoteId":"note-1","isPinned":true}`)
	var pRes notesPinWriteResult
	if err := json.Unmarshal([]byte(pRaw), &pRes); err != nil || !pRes.Success || pRes.UserSpecific == nil || !strings.Contains(pRes.UserSpecific.RecordName, "_owner123") {
		t.Fatalf("pin create failed: %s", pRaw)
	}

	// 3. Save Note
	nRaw := SaveNote("private", "Notes", "", `{"recordName":"note-n2","isCreate":true,"title":"新笔记","folderId":"DefaultFolder-CloudKit","document":{"paragraphs":[{"styleType":0,"spans":[{"text":"新笔记"}]}]}}`)
	var nRes notesNoteWriteResult
	if err := json.Unmarshal([]byte(nRaw), &nRes); err != nil || !nRes.Success || nRes.Note == nil || nRes.Note.Title != "新笔记" {
		t.Fatalf("save note failed: %s", nRaw)
	}

	// 4. Upload attachment
	tmpF, err := os.CreateTemp("", "n2att-*.png")
	if err != nil {
		t.Fatal(err)
	}
	_, _ = tmpF.Write([]byte("12345"))
	tmpF.Close()
	defer os.Remove(tmpF.Name())

	upRaw := UploadNoteAttachment("private", "Notes", "", "note-n2", tmpF.Name(), "pic.png", "public.png", 100, 200)
	var upRes notesUploadAttachmentResult
	if err := json.Unmarshal([]byte(upRaw), &upRes); err != nil || !upRes.Success || upRes.Media == nil || upRes.Attachment == nil {
		t.Fatalf("upload attachment failed: %s", upRaw)
	}
	if upRes.Attachment.Width != 100 || upRes.Attachment.Height != 200 || upRes.Attachment.NoteID != "note-n2" {
		t.Fatalf("unexpected attachment fields: %+v", upRes.Attachment)
	}

	// 5. Conflict detection
	conflictMode = true
	cRaw := MoveOrTrashNote("private", "Notes", "", `{"recordName":"note-1","changeTag":"old","targetFolderId":"TrashFolder-CloudKit","deletedFlag":true}`)
	var cRes notesNoteWriteResult
	if err := json.Unmarshal([]byte(cRaw), &cRes); err != nil || cRes.Success || cRes.ErrorCode != ErrCodeConflict {
		t.Fatalf("expected ErrCodeConflict, got: %s", cRaw)
	}

	// 6. Shared zone Note_UserSpecific recordName uses <currentUser>/Shared::<zone>::<ownerRecordName>::<noteId>
	conflictMode = false
	sharedPinRaw := ToggleNotePin("shared", "Notes", "_sharer999", `{"targetNoteId":"shared-note-1","currentUserRecordName":"_me123","isPinned":true,"folderId":"DefaultFolder-CloudKit"}`)
	var sharedPinRes notesPinWriteResult
	if err := json.Unmarshal([]byte(sharedPinRaw), &sharedPinRes); err != nil || !sharedPinRes.Success || sharedPinRes.UserSpecific == nil {
		t.Fatalf("shared pin failed: %s", sharedPinRaw)
	}
	wantRec := "Note_UserSpecific::_me123/Shared::Notes::_sharer999::shared-note-1"
	if sharedPinRes.UserSpecific.RecordName != wantRec {
		t.Fatalf("shared Note_UserSpecific recordName = %q, want %q", sharedPinRes.UserSpecific.RecordName, wantRec)
	}
	if !strings.Contains(lastModifyPath, "/private/") {
		t.Fatalf("shared Note_UserSpecific must modify private DB, got path %q", lastModifyPath)
	}
}

func TestParseCloudKitShareAndShareRefs(t *testing.T) {
	payload := `{
		"syncToken": "tok-shared-1",
		"moreComing": false,
		"records": [
			{
				"recordName": "Share-FOLDER-1",
				"recordType": "cloudkit.share",
				"recordChangeTag": "s1",
				"publicPermission": "NONE",
				"shortGUID": "083osInOZMiyuKCxwvbxhTHIQ",
				"displayedHostname": "www.icloud.com.cn",
				"owner": {
					"type": "OWNER",
					"permission": "READ_WRITE",
					"userIdentity": {
						"userRecordName": "_ownerA",
						"nameComponents": {"familyName": "喵", "givenName": "浣"}
					}
				},
				"currentUserParticipant": {
					"type": "USER",
					"permission": "READ_ONLY",
					"acceptanceStatus": "ACCEPTED",
					"userIdentity": {
						"userRecordName": "_userB",
						"nameComponents": {"familyName": "雨", "givenName": "雨"}
					}
				},
				"participants": [
					{
						"type": "OWNER",
						"permission": "READ_WRITE",
						"userIdentity": {"userRecordName": "_ownerA", "nameComponents": {"familyName": "喵", "givenName": "浣"}}
					},
					{
						"type": "USER",
						"permission": "READ_ONLY",
						"userIdentity": {"userRecordName": "_userB", "nameComponents": {"familyName": "雨", "givenName": "雨"}}
					}
				],
				"fields": {
					"RootRecord": {"type": "REFERENCE", "value": {"recordName": "folder-shared-1"}},
					"RootRecordType": {"type": "STRING", "value": "Folder"},
					"cloudkit.title": {"type": "STRING", "value": "回游"}
				}
			},
			{
				"recordName": "folder-shared-1",
				"recordType": "Folder",
				"recordChangeTag": "f1",
				"share": {"recordName": "Share-FOLDER-1"},
				"fields": {
					"TitleEncrypted": {"type": "ENCRYPTED_BYTES", "value": "` + base64.StdEncoding.EncodeToString([]byte("回游")) + `"}
				}
			}
		]
	}`
	var raw rawCKChangesResponse
	if err := json.Unmarshal([]byte(payload), &raw); err != nil {
		t.Fatalf("unmarshal failed: %v", err)
	}
	out := notesChangesResult{ResultBase: okBase(), Scope: "shared", ZoneName: "Notes"}
	parseNotesRecordsInto(&out, "shared", "Notes", "_ownerA", raw.Records)
	if len(out.Folders) != 1 || out.Folders[0].ShareRecordName != "Share-FOLDER-1" {
		t.Fatalf("expected folder ShareRecordName, got %+v", out.Folders)
	}
	if len(out.Shares) != 1 {
		t.Fatalf("expected 1 parsed share, got %+v", out.Shares)
	}
	sh := out.Shares[0]
	if sh.RootRecordName != "folder-shared-1" || sh.SharePermission != "READ_ONLY" || sh.OwnerDisplayName != "喵浣" || sh.ParticipantsSummary != "喵浣, 雨雨" || sh.ShareURL != "https://www.icloud.com.cn/notes/083osInOZMiyuKCxwvbxhTHIQ" {
		t.Fatalf("unexpected parsed share: %+v", sh)
	}
}
