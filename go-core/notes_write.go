package icloudcore

import (
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"os"
	"strings"
	"time"
)

type notesFolderWriteResult struct {
	ResultBase
	Folder  *NoteFolderDTO `json:"folder,omitempty"`
	Deleted bool           `json:"deleted,omitempty"`
}

type notesNoteWriteResult struct {
	ResultBase
	Note *NoteDTO `json:"note,omitempty"`
}

type notesPinWriteResult struct {
	ResultBase
	UserSpecific *NoteUserSpecificDTO `json:"userSpecific,omitempty"`
}

type notesUploadAttachmentResult struct {
	ResultBase
	Media      *NoteMediaDTO      `json:"media,omitempty"`
	Attachment *NoteAttachmentDTO `json:"attachment,omitempty"`
}

type notesInlineWriteResult struct {
	ResultBase
	InlineAttachment *NoteInlineAttachmentDTO `json:"inlineAttachment,omitempty"`
}

type notesAttachmentWriteResult struct {
	ResultBase
	Attachment *NoteAttachmentDTO `json:"attachment,omitempty"`
}

type rawModifyResponse struct {
	Records []struct {
		rawCKRecord
		ServerErrorCode string `json:"serverErrorCode,omitempty"`
		Reason          string `json:"reason,omitempty"`
	} `json:"records"`
}

func doNotesModify(s *Session, scope, zoneName, ownerRecordName string, atomic bool, operations []map[string]interface{}) (rawModifyResponse, ResultBase) {
	if scope != "shared" {
		scope = "private"
	}
	if scope == "private" && zoneName == "" {
		zoneName = notesDefaultZone
	}
	payload := map[string]interface{}{
		"zoneID": notesZoneIDPayload{
			ZoneName:        zoneName,
			OwnerRecordName: ownerRecordName,
		},
		"operations": operations,
		"atomic":     atomic,
	}
	reqBytes, err := json.Marshal(payload)
	if err != nil {
		return rawModifyResponse{}, failBase(ErrCodeParse, 0, err.Error())
	}

	req, err := s.NewRequest(http.MethodPost, s.notesBaseURL(scope, "records/modify"), string(reqBytes))
	if err != nil {
		return rawModifyResponse{}, failBase(ClassifyNetErr(err), 0, err.Error())
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return rawModifyResponse{}, failBase(ClassifyNetErr(err), 0, err.Error())
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return rawModifyResponse{}, failBase(ErrCodeNetwork, resp.StatusCode, err.Error())
	}

	var parsed rawModifyResponse
	_ = json.Unmarshal(bodyBytes, &parsed)

	if resp.StatusCode != http.StatusOK {
		code := ClassifyHTTPStatus(resp.StatusCode)
		if secCode, reason := firstServerRecordError(parsed); secCode != "" {
			code = classifyCKServerErrorCode(secCode, code)
			return parsed, failBase(code, resp.StatusCode, fmt.Sprintf("%s: %s", secCode, reason))
		}
		return parsed, failBase(code, resp.StatusCode, formatHTTPFailure("notes records/modify", resp.StatusCode, bodyBytes))
	}

	// CloudKit returns HTTP 200 even when individual record operations failed.
	if secCode, reason := firstServerRecordError(parsed); secCode != "" {
		code := classifyCKServerErrorCode(secCode, ErrCodeUnknown)
		return parsed, failBase(code, resp.StatusCode, fmt.Sprintf("%s: %s", secCode, reason))
	}

	return parsed, okBase()
}

func firstServerRecordError(resp rawModifyResponse) (string, string) {
	var atomicCode, atomicReason string
	for _, r := range resp.Records {
		if r.ServerErrorCode == "" {
			continue
		}
		if strings.EqualFold(r.ServerErrorCode, "ATOMIC_ERROR") {
			if atomicCode == "" {
				atomicCode = r.ServerErrorCode
				atomicReason = r.Reason
			}
			continue
		}
		detail := r.Reason
		if r.RecordName != "" {
			detail = fmt.Sprintf("[%s] %s", r.RecordName, r.Reason)
		}
		return r.ServerErrorCode, detail
	}
	return atomicCode, atomicReason
}

func classifyCKServerErrorCode(serverCode, fallback string) string {
	switch strings.ToUpper(strings.TrimSpace(serverCode)) {
	case "CONFLICT":
		return ErrCodeConflict
	case "AUTHENTICATION_FAILED", "AUTHENTICATION_REQUIRED":
		return ErrCodeAuthExpired
	case "QUOTA_EXCEEDED":
		return ErrCodeQuotaExceeded
	case "NOT_FOUND":
		return ErrCodeNotFound
	case "ZONE_NOT_FOUND":
		return ErrCodeZoneMissing
	case "THROTTLED":
		return ErrCodeRateLimited
	default:
		return fallback
	}
}

func marshalJSONString(v interface{}) string {
	b, _ := json.Marshal(v)
	return string(b)
}

func encodeUTF8ToB64Field(s string) map[string]interface{} {
	return map[string]interface{}{
		"value": base64.StdEncoding.EncodeToString([]byte(s)),
	}
}

func notesRefField(recordName string, action string) map[string]interface{} {
	if action == "" {
		action = "NONE"
	}
	return map[string]interface{}{
		"value": map[string]interface{}{
			"recordName": recordName,
			"action":     action,
		},
	}
}

// UpsertNoteFolder creates, updates (renames/moves), or deletes a CloudKit Notes Folder.
func UpsertNoteFolder(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(notesFolderWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		RecordName     string `json:"recordName"`
		ChangeTag      string `json:"changeTag"`
		Operation      string `json:"operation"` // create | update | forceDelete
		Title          string `json:"title"`
		ParentFolderID string `json:"parentFolderId"`
		DeletedFlag    bool   `json:"deletedFlag"`
		SortOrder      int64  `json:"sortOrder"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(notesFolderWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.RecordName) == "" {
		in.RecordName = strings.ToUpper(newUUIDv4())
	}
	op := in.Operation
	if op == "" {
		if in.ChangeTag == "" {
			op = "create"
		} else {
			op = "update"
		}
	}

	rec := map[string]interface{}{
		"recordName": in.RecordName,
		"recordType": "Folder",
	}
	if in.ChangeTag != "" && op != "create" {
		rec["recordChangeTag"] = in.ChangeTag
	}
	if op != "forceDelete" && op != "delete" {
		fields := map[string]interface{}{
			"TitleEncrypted":               encodeUTF8ToB64Field(in.Title),
			"MinimumSupportedNotesVersion": map[string]interface{}{"value": 0},
		}
		if in.ParentFolderID != "" {
			fields["Parent"] = notesRefField(in.ParentFolderID, "VALIDATE")
		}
		rec["fields"] = fields
	}

	resp, base := doNotesModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{
		{
			"operationType": op,
			"record":        rec,
		},
	})
	if !base.Success {
		return marshalJSONString(notesFolderWriteResult{ResultBase: base})
	}
	if op == "forceDelete" || op == "delete" {
		return marshalJSONString(notesFolderWriteResult{ResultBase: okBase(), Deleted: true})
	}

	var dto NoteFolderDTO
	if len(resp.Records) > 0 {
		dto = parseFolderRecord(resp.Records[0].rawCKRecord, normalizeScope(scope), normalizeZone(scope, zoneName))
		dto.OwnerRecordName = ownerRecordName
		if dto.Title == "" {
			dto.Title = in.Title
		}
	} else {
		dto = NoteFolderDTO{
			RecordName:      in.RecordName,
			RecordType:      "Folder",
			Scope:           normalizeScope(scope),
			ZoneName:        normalizeZone(scope, zoneName),
			OwnerRecordName: ownerRecordName,
			Title:           in.Title,
		}
	}
	return marshalJSONString(notesFolderWriteResult{ResultBase: okBase(), Folder: &dto})
}

// SaveNote creates or updates a Note record on CloudKit including topotext CRDT encoding.
func SaveNote(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(notesNoteWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		RecordName               string              `json:"recordName"`
		ChangeTag                string              `json:"changeTag"`
		IsCreate                 bool                `json:"isCreate"`
		Title                    string              `json:"title"`
		Snippet                  string              `json:"snippet"`
		FolderID                 string              `json:"folderId"`
		DeletedFlag              bool                `json:"deletedFlag"`
		CreationTimeMs           int64               `json:"creationTimeMs"`
		ModTimeMs                int64               `json:"modTimeMs"`
		FoldersModTimeMs         int64               `json:"foldersModTimeMs"`
		MinSupportedNotesVersion int64               `json:"minSupportedNotesVersion"`
		ExistingRawBase64        string              `json:"existingRawBase64"`
		ReplicaUUIDHex           string              `json:"replicaUuidHex"`
		Document                 DecodedNoteDocument `json:"document"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(notesNoteWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.RecordName) == "" {
		in.RecordName = strings.ToUpper(newUUIDv4())
		in.IsCreate = true
	}
	if strings.TrimSpace(in.FolderID) == "" {
		in.FolderID = notesDefaultFolder
	}
	nowMs := time.Now().UnixMilli()
	if in.ModTimeMs <= 0 {
		in.ModTimeMs = nowMs
	}
	if in.CreationTimeMs <= 0 {
		in.CreationTimeMs = in.ModTimeMs
	}
	if in.FoldersModTimeMs <= 0 {
		in.FoldersModTimeMs = in.ModTimeMs
	}

	compressedB64, rawB64, err := encodeNoteDocumentToTopotext(&in.Document, in.ExistingRawBase64, in.ReplicaUUIDHex)
	if err != nil {
		return marshalJSONString(notesNoteWriteResult{ResultBase: failBase(ErrCodeParse, 0, "topotext encode failed: "+err.Error())})
	}

	snippetText := strings.TrimSpace(in.Snippet)
	if snippetText == "" {
		snippetText = deriveNoteSnippet(in.Title, &in.Document)
	}

	minVersion := in.MinSupportedNotesVersion
	for _, p := range in.Document.Paragraphs {
		for _, sp := range p.Spans {
			u := strings.ToLower(strings.TrimSpace(sp.AttachmentUTI))
			if (u == "com.apple.notes.table" || u == "com.apple.paper") && minVersion < 14 {
				minVersion = 14
			}
		}
	}

	fields := map[string]interface{}{
		"TitleEncrypted":               encodeUTF8ToB64Field(in.Title),
		"SnippetEncrypted":             encodeUTF8ToB64Field(snippetText),
		"TextDataEncrypted":            map[string]interface{}{"value": compressedB64},
		"Folder":                       notesRefField(in.FolderID, "VALIDATE"),
		"Folders": map[string]interface{}{
			"value": []map[string]interface{}{
				{"recordName": in.FolderID, "action": "VALIDATE"},
			},
		},
		"FoldersModificationDate":      map[string]interface{}{"value": in.FoldersModTimeMs},
		"ModificationDate":             map[string]interface{}{"value": in.ModTimeMs},
		"Deleted":                      map[string]interface{}{"value": boolToInt64(in.DeletedFlag)},
		"MinimumSupportedNotesVersion": map[string]interface{}{"value": minVersion},
	}
	op := "update"
	if in.IsCreate || in.ChangeTag == "" {
		op = "create"
		fields["CreationDate"] = map[string]interface{}{"value": in.CreationTimeMs}
		fields["AttachmentViewType"] = map[string]interface{}{"value": 0}
		fields["PaperStyleType"] = map[string]interface{}{"value": 1}
	}

	rec := map[string]interface{}{
		"recordName": in.RecordName,
		"recordType": "Note",
		"fields":     fields,
	}
	if op == "create" && in.FolderID != "" && in.FolderID != notesDefaultFolder && normalizeScope(scope) == "shared" {
		rec["parent"] = map[string]interface{}{
			"recordName": in.FolderID,
			"action":     "NONE",
		}
	}
	if op == "update" && in.ChangeTag != "" {
		rec["recordChangeTag"] = in.ChangeTag
	}

	resp, base := doNotesModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{
		{
			"operationType": op,
			"record":        rec,
		},
	})
	if !base.Success {
		return marshalJSONString(notesNoteWriteResult{ResultBase: base})
	}

	var dto NoteDTO
	if len(resp.Records) > 0 {
		dto = parseNoteRecord(resp.Records[0].rawCKRecord, normalizeScope(scope), normalizeZone(scope, zoneName), ownerRecordName)
	} else {
		dto = NoteDTO{
			RecordName:   in.RecordName,
			RecordType:   "Note",
			Scope:        normalizeScope(scope),
			ZoneName:     normalizeZone(scope, zoneName),
			Title:        in.Title,
			Snippet:      snippetText,
			FolderID:     in.FolderID,
			CreationTime: in.CreationTimeMs,
			ModTime:      in.ModTimeMs,
		}
	}
	// CloudKit records/modify echoes fields back encrypted or omits optional fields; keep our clean decoded values.
	if dto.Title == "" {
		dto.Title = in.Title
	}
	if dto.Snippet == "" {
		dto.Snippet = snippetText
	}
	if dto.Document == nil {
		decoded, decErr := DecodeNoteTextData(compressedB64)
		if decErr == nil && decoded != nil {
			dto.Document = decoded
			dto.PlainText = decoded.PlainText
		}
	}
	if dto.TextDataRawBase64 == "" {
		dto.TextDataRawBase64 = rawB64
	}
	if dto.FolderID == "" {
		dto.FolderID = in.FolderID
	}
	return marshalJSONString(notesNoteWriteResult{ResultBase: okBase(), Note: &dto})
}

// ToggleNoteChecklist flips one Todo item inside existing Note TextDataEncrypted without touching
// unrelated paragraphs, CRDT substrings, or embedded attachments.
func ToggleNoteChecklist(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(notesNoteWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		RecordName        string `json:"recordName"`
		ChangeTag         string `json:"changeTag"`
		ExistingRawBase64 string `json:"existingRawBase64"`
		ReplicaUUIDHex    string `json:"replicaUuidHex"`
		ParagraphIndex    int    `json:"paragraphIndex"`
		Done              bool   `json:"done"`
		ModTimeMs         int64  `json:"modTimeMs"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(notesNoteWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if in.ModTimeMs <= 0 {
		in.ModTimeMs = time.Now().UnixMilli()
	}

	compressedB64, rawB64, err := toggleTodoInTopotext(in.ExistingRawBase64, in.ReplicaUUIDHex, in.ParagraphIndex, in.Done)
	if err != nil {
		return marshalJSONString(notesNoteWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}

	rec := map[string]interface{}{
		"recordName":      in.RecordName,
		"recordType":      "Note",
		"recordChangeTag": in.ChangeTag,
		"fields": map[string]interface{}{
			"TextDataEncrypted": map[string]interface{}{"value": compressedB64},
			"ModificationDate":  map[string]interface{}{"value": in.ModTimeMs},
		},
	}

	resp, base := doNotesModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{
		{
			"operationType": "update",
			"record":        rec,
		},
	})
	if !base.Success {
		return marshalJSONString(notesNoteWriteResult{ResultBase: base})
	}

	var dto NoteDTO
	if len(resp.Records) > 0 {
		dto = parseNoteRecord(resp.Records[0].rawCKRecord, normalizeScope(scope), normalizeZone(scope, zoneName), ownerRecordName)
	}
	dto.RecordName = in.RecordName
	if dto.TextDataRawBase64 == "" {
		dto.TextDataRawBase64 = rawB64
	}
	if dto.Document == nil {
		if decoded, decErr := DecodeNoteTextData(compressedB64); decErr == nil && decoded != nil {
			dto.Document = decoded
			dto.PlainText = decoded.PlainText
		}
	}
	return marshalJSONString(notesNoteWriteResult{ResultBase: okBase(), Note: &dto})
}

// ToggleNotePin creates or updates Note_UserSpecific.IsPinned cleanly without altering Note body.
func ToggleNotePin(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(notesPinWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		TargetNoteID           string `json:"targetNoteId"`
		UserSpecificRecordName string `json:"userSpecificRecordName"`
		UserSpecificChangeTag  string `json:"userSpecificChangeTag"`
		OwnerUserRecordName    string `json:"ownerUserRecordName"`
		CurrentUserRecordName  string `json:"currentUserRecordName"`
		IsPinned               bool   `json:"isPinned"`
		FolderID               string `json:"folderId"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(notesPinWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.TargetNoteID) == "" {
		return marshalJSONString(notesPinWriteResult{ResultBase: failBase(ErrCodeParse, 0, "targetNoteId required")})
	}
	if in.FolderID == "" {
		in.FolderID = notesDefaultFolder
	}

	normScope := normalizeScope(scope)
	normZone := normalizeZone(normScope, zoneName)
	op := "update"
	recName := in.UserSpecificRecordName
	if recName == "" {
		currentUser := strings.TrimSpace(in.CurrentUserRecordName)
		if currentUser == "" {
			if normScope == "shared" {
				currentUser = lookupNotesOwnerUserRecordName(s, "private", notesDefaultZone, "")
			} else {
				currentUser = strings.TrimSpace(in.OwnerUserRecordName)
				if currentUser == "" {
					currentUser = lookupNotesOwnerUserRecordName(s, normScope, normZone, ownerRecordName)
				}
			}
		}
		if currentUser == "" {
			return marshalJSONString(notesPinWriteResult{ResultBase: failBase(ErrCodeNotFound, 0, "Unable to resolve CloudKit ownerUserRecordName")})
		}
		if normScope == "shared" {
			recName = fmt.Sprintf("Note_UserSpecific::%s/Shared::%s::%s::%s", currentUser, normZone, ownerRecordName, in.TargetNoteID)
		} else {
			recName = fmt.Sprintf("Note_UserSpecific::%s/Private::%s::%s::%s", currentUser, normZone, currentUser, in.TargetNoteID)
		}
		op = "create"
	}

	fields := map[string]interface{}{
		"IsPinned": map[string]interface{}{"value": boolToInt64(in.IsPinned)},
	}
	if op == "create" {
		fields["Note"] = notesRefField(in.TargetNoteID, "NONE")
		fields["Folder"] = notesRefField(in.FolderID, "NONE")
		fields["IsSystemPaper"] = map[string]interface{}{"value": 0}
		fields["Deleted"] = map[string]interface{}{"value": 0}
		fields["LastViewedModificationDate"] = map[string]interface{}{"value": time.Now().UnixMilli()}
	}

	rec := map[string]interface{}{
		"recordName": recName,
		"recordType": "Note_UserSpecific",
		"fields":     fields,
	}
	if op == "update" && in.UserSpecificChangeTag != "" {
		rec["recordChangeTag"] = in.UserSpecificChangeTag
	}

	// Note_UserSpecific records always live in the signed-in user's own Private/Notes zone,
	// even when referencing a shared note whose recordName encodes `/Shared::<zone>::<owner>::<noteId>`.
	modifyScope := normScope
	modifyZone := normZone
	modifyOwner := ownerRecordName
	if normScope == "shared" || strings.Contains(recName, "/Shared::") {
		modifyScope = "private"
		modifyZone = notesDefaultZone
		modifyOwner = ""
	}
	resp, base := doNotesModify(s, modifyScope, modifyZone, modifyOwner, true, []map[string]interface{}{
		{
			"operationType": op,
			"record":        rec,
		},
	})
	if !base.Success {
		return marshalJSONString(notesPinWriteResult{ResultBase: base})
	}

	var dto NoteUserSpecificDTO
	if len(resp.Records) > 0 {
		dto = parseNoteUserSpecificRecord(resp.Records[0].rawCKRecord)
	}
	dto.RecordName = recName
	dto.TargetNoteID = in.TargetNoteID
	dto.IsPinned = in.IsPinned
	return marshalJSONString(notesPinWriteResult{ResultBase: okBase(), UserSpecific: &dto})
}

// MoveOrTrashNote moves a note between folders (including TrashFolder-CloudKit) cleanly without rewriting body.
func MoveOrTrashNote(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(notesNoteWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		RecordName       string `json:"recordName"`
		ChangeTag        string `json:"changeTag"`
		TargetFolderID   string `json:"targetFolderId"`
		DeletedFlag      bool   `json:"deletedFlag"`
		ModTimeMs        int64  `json:"modTimeMs"`
		FoldersModTimeMs int64  `json:"foldersModTimeMs"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(notesNoteWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if in.TargetFolderID == "" {
		in.TargetFolderID = notesDefaultFolder
	}
	nowMs := time.Now().UnixMilli()
	if in.ModTimeMs <= 0 {
		in.ModTimeMs = nowMs
	}
	if in.FoldersModTimeMs <= 0 {
		in.FoldersModTimeMs = in.ModTimeMs
	}

	rec := map[string]interface{}{
		"recordName": in.RecordName,
		"recordType": "Note",
		"fields": map[string]interface{}{
			"Folder": notesRefField(in.TargetFolderID, "VALIDATE"),
			"Folders": map[string]interface{}{
				"value": []map[string]interface{}{
					{"recordName": in.TargetFolderID, "action": "VALIDATE"},
				},
			},
			"FoldersModificationDate": map[string]interface{}{"value": in.FoldersModTimeMs},
			"ModificationDate":        map[string]interface{}{"value": in.ModTimeMs},
			"Deleted":                 map[string]interface{}{"value": boolToInt64(in.DeletedFlag)},
		},
	}
	if in.ChangeTag != "" {
		rec["recordChangeTag"] = in.ChangeTag
	}

	resp, base := doNotesModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{
		{
			"operationType": "update",
			"record":        rec,
		},
	})
	if !base.Success {
		return marshalJSONString(notesNoteWriteResult{ResultBase: base})
	}

	var dto NoteDTO
	if len(resp.Records) > 0 {
		dto = parseNoteRecord(resp.Records[0].rawCKRecord, normalizeScope(scope), normalizeZone(scope, zoneName), ownerRecordName)
	} else {
		dto.RecordName = in.RecordName
	}
	dto.FolderID = in.TargetFolderID
	dto.DeletedFlag = in.DeletedFlag
	dto.IsTrashed = in.DeletedFlag || in.TargetFolderID == notesTrashFolder
	return marshalJSONString(notesNoteWriteResult{ResultBase: okBase(), Note: &dto})
}

// DeleteNotesRecords permanently removes records via forceDelete (typically purged Trash notes + attachments).
func DeleteNotesRecords(scope string, zoneName string, ownerRecordName string, recordsJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(failBase(ErrCodeAuthExpired, 0, "No active session"))
	}
	var items []struct {
		RecordName string `json:"recordName"`
		RecordType string `json:"recordType"`
		ChangeTag  string `json:"changeTag,omitempty"`
	}
	if err := json.Unmarshal([]byte(recordsJSON), &items); err != nil {
		return marshalJSONString(failBase(ErrCodeParse, 0, err.Error()))
	}
	if len(items) == 0 {
		return marshalJSONString(okBase())
	}

	ops := make([]map[string]interface{}, 0, len(items))
	for _, it := range items {
		rt := it.RecordType
		if rt == "" {
			rt = "Note"
		}
		ops = append(ops, map[string]interface{}{
			"operationType": "forceDelete",
			"record": map[string]interface{}{
				"recordName": it.RecordName,
				"recordType": rt,
			},
		})
	}
	_, base := doNotesModify(s, scope, zoneName, ownerRecordName, true, ops)
	return marshalJSONString(base)
}

// UploadNoteAttachment uploads a local file via CloudKit assets/upload + MMCS and atomically
// creates linked Media + Attachment records under the target Note.
func UploadNoteAttachment(
	scope string,
	zoneName string,
	ownerRecordName string,
	noteID string,
	filePath string,
	filename string,
	uti string,
	width float64,
	height float64,
) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	if strings.TrimSpace(noteID) == "" || strings.TrimSpace(filePath) == "" {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ErrCodeParse, 0, "noteID and filePath are required")})
	}
	if uti == "" {
		uti = "public.data"
	}
	if filename == "" {
		filename = "attachment.bin"
	}

	f, err := os.Open(filePath)
	if err != nil {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ErrCodeNotFound, 0, "open file: "+err.Error())})
	}
	defer f.Close()

	st, err := f.Stat()
	if err != nil {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ErrCodeNotFound, 0, "stat file: "+err.Error())})
	}
	fileSize := st.Size()

	h := sha256.New()
	if _, err := io.Copy(h, f); err != nil {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ErrCodeUnknown, 0, "hash file: "+err.Error())})
	}
	sig := base64.StdEncoding.EncodeToString(h.Sum(nil))
	if _, err := f.Seek(0, io.SeekStart); err != nil {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ErrCodeUnknown, 0, err.Error())})
	}

	if scope != "shared" {
		scope = "private"
	}
	if scope == "private" && zoneName == "" {
		zoneName = notesDefaultZone
	}

	auPayload, _ := json.Marshal(map[string]interface{}{
		"zoneID": notesZoneIDPayload{ZoneName: zoneName, OwnerRecordName: ownerRecordName},
		"tokens": []map[string]interface{}{
			{
				"recordType": "Media",
				"fieldName":  "Asset",
				"signature":  sig,
			},
		},
	})
	reqAU, err := s.NewRequest(http.MethodPost, s.notesBaseURL(scope, "assets/upload"), string(auPayload))
	if err != nil {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())})
	}
	respAU, err := s.Client.Do(reqAU)
	if err != nil {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())})
	}
	s.ExtractAndSaveCookies(respAU)
	auBytes, readErr := io.ReadAll(respAU.Body)
	respAU.Body.Close()
	if readErr != nil {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ErrCodeNetwork, 0, readErr.Error())})
	}
	if respAU.StatusCode != http.StatusOK {
		return marshalJSONString(notesUploadAttachmentResult{
			ResultBase: failBase(ClassifyHTTPStatus(respAU.StatusCode), respAU.StatusCode, formatHTTPFailure("notes assets/upload", respAU.StatusCode, auBytes)),
		})
	}

	var auResp struct {
		Tokens []struct {
			URL string `json:"url"`
		} `json:"tokens"`
	}
	if err := json.Unmarshal(auBytes, &auResp); err != nil || len(auResp.Tokens) == 0 || auResp.Tokens[0].URL == "" {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ErrCodeParse, respAU.StatusCode, "Missing upload token URL")})
	}

	receipt, upErr := uploadFileToUrl(f, fileSize, auResp.Tokens[0].URL)
	if upErr != nil || receipt == nil {
		msg := "MMCS upload failed"
		if upErr != nil {
			msg = upErr.Error()
		}
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: failBase(ErrCodeNetwork, 0, msg)})
	}

	mediaID := strings.ToUpper(newUUIDv4())
	attID := strings.ToUpper(newUUIDv4())

	attFields := map[string]interface{}{
		"Note":                         notesRefField(noteID, "VALIDATE"),
		"Media":                        notesRefField(mediaID, "NONE"),
		"UTIEncrypted":                 encodeUTF8ToB64Field(uti),
		"TitleEncrypted":               encodeUTF8ToB64Field(filename),
		"FileSize":                     map[string]interface{}{"value": fileSize},
		"Orientation":                  map[string]interface{}{"value": 0},
		"Deleted":                      map[string]interface{}{"value": 0},
		"MinimumSupportedNotesVersion": map[string]interface{}{"value": 0},
	}
	if width > 0 {
		attFields["Width"] = map[string]interface{}{"value": width}
	}
	if height > 0 {
		attFields["Height"] = map[string]interface{}{"value": height}
	}

	ops := []map[string]interface{}{
		{
			"operationType": "create",
			"record": map[string]interface{}{
				"recordName": mediaID,
				"recordType": "Media",
				"fields": map[string]interface{}{
					"FilenameEncrypted":            encodeUTF8ToB64Field(filename),
					"Deleted":                      map[string]interface{}{"value": 0},
					"MinimumSupportedNotesVersion": map[string]interface{}{"value": 0},
					"Asset": map[string]interface{}{
						"value": map[string]interface{}{
							"size":              receipt.Size,
							"fileChecksum":      receipt.FileChecksum,
							"referenceChecksum": receipt.ReferenceChecksum,
							"wrappingKey":       receipt.WrappingKey,
							"receipt":           receipt.Receipt,
						},
					},
				},
			},
		},
		{
			"operationType": "create",
			"record": map[string]interface{}{
				"recordName": attID,
				"recordType": "Attachment",
				"fields":     attFields,
			},
		},
	}

	resp, base := doNotesModify(s, scope, zoneName, ownerRecordName, true, ops)
	if !base.Success {
		return marshalJSONString(notesUploadAttachmentResult{ResultBase: base})
	}

	var mediaDTO *NoteMediaDTO
	var attDTO *NoteAttachmentDTO
	for _, r := range resp.Records {
		switch r.RecordType {
		case "Media":
			m := parseMediaRecord(r.rawCKRecord, scope, zoneName)
			m.OwnerRecordName = ownerRecordName
			if m.Filename == "" {
				m.Filename = filename
			}
			mediaDTO = &m
		case "Attachment":
			a := parseAttachmentRecord(r.rawCKRecord, scope, zoneName)
			a.OwnerRecordName = ownerRecordName
			if a.UTI == "" {
				a.UTI = uti
			}
			if a.Title == "" {
				a.Title = filename
			}
			if a.NoteID == "" {
				a.NoteID = noteID
			}
			if a.MediaID == "" {
				a.MediaID = mediaID
			}
			attDTO = &a
		}
	}
	if mediaDTO == nil {
		mediaDTO = &NoteMediaDTO{
			RecordName:      mediaID,
			Scope:           scope,
			ZoneName:        zoneName,
			OwnerRecordName: ownerRecordName,
			Filename:        filename,
			AssetSize:       fileSize,
		}
	}
	if attDTO == nil {
		attDTO = &NoteAttachmentDTO{
			RecordName:      attID,
			Scope:           scope,
			ZoneName:        zoneName,
			OwnerRecordName: ownerRecordName,
			NoteID:          noteID,
			MediaID:         mediaID,
			UTI:             uti,
			Title:           filename,
			Width:           width,
			Height:          height,
			FileSize:        fileSize,
		}
	}

	return marshalJSONString(notesUploadAttachmentResult{
		ResultBase: okBase(),
		Media:      mediaDTO,
		Attachment: attDTO,
	})
}

// CreateNoteInlineHashtag creates an InlineAttachment hashtag record referencing noteID.
func CreateNoteInlineHashtag(scope string, zoneName string, ownerRecordName string, noteID string, tagText string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(notesInlineWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	cleanToken := strings.TrimPrefix(strings.TrimSpace(tagText), "#")
	if cleanToken == "" || strings.TrimSpace(noteID) == "" {
		return marshalJSONString(notesInlineWriteResult{ResultBase: failBase(ErrCodeParse, 0, "tag and noteID required")})
	}
	altText := "#" + cleanToken
	recName := strings.ToUpper(newUUIDv4())
	uti := "com.apple.notes.inlinetextattachment.hashtag"

	rec := map[string]interface{}{
		"recordName": recName,
		"recordType": "InlineAttachment",
		"fields": map[string]interface{}{
			"Note":                            notesRefField(noteID, "VALIDATE"),
			"UTIEncrypted":                    encodeUTF8ToB64Field(uti),
			"AltTextEncrypted":                encodeUTF8ToB64Field(altText),
			"TokenContentIdentifierEncrypted": encodeUTF8ToB64Field(cleanToken),
			"Deleted":                         map[string]interface{}{"value": 0},
		},
	}

	resp, base := doNotesModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{
		{
			"operationType": "create",
			"record":        rec,
		},
	})
	if !base.Success {
		return marshalJSONString(notesInlineWriteResult{ResultBase: base})
	}
	var dto NoteInlineAttachmentDTO
	if len(resp.Records) > 0 {
		dto = parseInlineAttachmentRecord(resp.Records[0].rawCKRecord, normalizeScope(scope), normalizeZone(scope, zoneName))
	} else {
		dto.RecordName = recName
	}
	if dto.UTI == "" {
		dto.UTI = uti
	}
	if dto.AltText == "" {
		dto.AltText = altText
	}
	if dto.TokenContentIdentifier == "" {
		dto.TokenContentIdentifier = cleanToken
	}
	if dto.NoteID == "" {
		dto.NoteID = noteID
	}
	return marshalJSONString(notesInlineWriteResult{ResultBase: okBase(), InlineAttachment: &dto})
}

func lookupNotesOwnerUserRecordName(s *Session, scope, zoneName, ownerRecordName string) string {
	payload, _ := json.Marshal(map[string]interface{}{
		"zoneID":  notesZoneIDPayload{ZoneName: normalizeZone(scope, zoneName), OwnerRecordName: ownerRecordName},
		"records": []map[string]string{{"recordName": notesDefaultFolder}},
	})
	req, err := s.NewRequest(http.MethodPost, s.notesBaseURL(normalizeScope(scope), "records/lookup"), string(payload))
	if err != nil {
		return ""
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return ""
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(resp.Body)
	var parsed rawCKChangesResponse
	if json.Unmarshal(body, &parsed) == nil {
		for _, r := range parsed.Records {
			if r.Created != nil && r.Created.UserRecordName != "" {
				return r.Created.UserRecordName
			}
			if r.Modified != nil && r.Modified.UserRecordName != "" {
				return r.Modified.UserRecordName
			}
		}
	}
	return ""
}

func deriveNoteSnippet(title string, doc *DecodedNoteDocument) string {
	if doc == nil {
		return ""
	}
	for _, p := range doc.Paragraphs {
		var line strings.Builder
		for _, sp := range p.Spans {
			line.WriteString(sp.Text)
		}
		trimmed := strings.TrimSpace(line.String())
		if trimmed != "" && trimmed != strings.TrimSpace(title) {
			runes := []rune(trimmed)
			if len(runes) > 120 {
				return string(runes[:120])
			}
			return trimmed
		}
	}
	return ""
}

func normalizeScope(scope string) string {
	if scope == "shared" {
		return "shared"
	}
	return "private"
}

func normalizeZone(scope, zone string) string {
	if zone != "" {
		return zone
	}
	if scope != "shared" {
		return notesDefaultZone
	}
	return ""
}

func boolToInt64(v bool) int64 {
	if v {
		return 1
	}
	return 0
}

// SaveNoteTableAttachment creates or updates a `com.apple.notes.table` Attachment record
// using validated ICTable CRDT serialization.
func SaveNoteTableAttachment(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(notesAttachmentWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		RecordName        string          `json:"recordName"`
		ChangeTag         string          `json:"changeTag"`
		IsCreate          bool            `json:"isCreate"`
		NoteID            string          `json:"noteId"`
		ReplicaUUIDHex    string          `json:"replicaUuidHex"`
		ExistingRawBase64 string          `json:"existingRawBase64"`
		ModTimeMs         int64           `json:"modTimeMs"`
		Table             *NoteTableModel `json:"table"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(notesAttachmentWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.NoteID) == "" {
		return marshalJSONString(notesAttachmentWriteResult{ResultBase: failBase(ErrCodeParse, 0, "noteId is required")})
	}
	if strings.TrimSpace(in.RecordName) == "" {
		in.RecordName = strings.ToUpper(newUUIDv4())
		in.IsCreate = true
	}
	updatedB64, summary, previewLines, err := UpdateTableMergeableData(in.ExistingRawBase64, in.ReplicaUUIDHex, in.Table)
	if err != nil {
		return marshalJSONString(notesAttachmentWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	nowMs := time.Now().UnixMilli()
	if in.ModTimeMs > 0 {
		nowMs = in.ModTimeMs
	}

	const tableUTI = "com.apple.notes.table"
	fields := map[string]interface{}{
		"Note":                         notesRefField(in.NoteID, "VALIDATE"),
		"UTI":                          map[string]interface{}{"value": tableUTI},
		"UTIEncrypted":                 encodeUTF8ToB64Field(tableUTI),
		"MergeableDataEncrypted":       map[string]interface{}{"value": updatedB64},
		"SummaryEncrypted":             encodeUTF8ToB64Field(summary),
		"FallbackTitle":                map[string]interface{}{"value": "表格"},
		"FallbackSubtitleIOS":          map[string]interface{}{"value": "升级iOS以查看此表格。"},
		"FallbackSubtitleMac":          map[string]interface{}{"value": "升级macOS以查看此表格。"},
		"Deleted":                      map[string]interface{}{"value": 0},
		"MinimumSupportedNotesVersion": map[string]interface{}{"value": 14},
		"LastModificationDate":         map[string]interface{}{"value": nowMs},
	}
	op := "update"
	if in.IsCreate || in.ChangeTag == "" {
		op = "create"
		fields["CreationDate"] = map[string]interface{}{"value": nowMs}
		fields["Orientation"] = map[string]interface{}{"value": 0}
	}

	rec := map[string]interface{}{
		"recordName": in.RecordName,
		"recordType": "Attachment",
		"fields":     fields,
	}
	if op == "update" && in.ChangeTag != "" {
		rec["recordChangeTag"] = in.ChangeTag
	}

	resp, base := doNotesModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{
		{
			"operationType": op,
			"record":        rec,
		},
	})
	if !base.Success {
		return marshalJSONString(notesAttachmentWriteResult{ResultBase: base})
	}

	var dto NoteAttachmentDTO
	if len(resp.Records) > 0 {
		dto = parseAttachmentRecord(resp.Records[0].rawCKRecord, normalizeScope(scope), normalizeZone(scope, zoneName))
	} else {
		dto = NoteAttachmentDTO{
			RecordName:               in.RecordName,
			Scope:                    normalizeScope(scope),
			ZoneName:                 normalizeZone(scope, zoneName),
			NoteID:                   in.NoteID,
			UTI:                      tableUTI,
			MinSupportedNotesVersion: 14,
		}
	}
	dto.OwnerRecordName = ownerRecordName
	if dto.UTI == "" {
		dto.UTI = tableUTI
	}
	if dto.NoteID == "" {
		dto.NoteID = in.NoteID
	}
	if dto.MergeableDataRawBase64 == "" {
		dto.MergeableDataRawBase64 = updatedB64
	}
	if dto.Summary == "" {
		dto.Summary = summary
	}
	if dto.Table == nil {
		dto.Table, _ = DecodeTableMergeableData(dto.MergeableDataRawBase64)
	}
	if len(dto.TablePreviewLines) == 0 {
		dto.TablePreviewLines = previewLines
	}
	return marshalJSONString(notesAttachmentWriteResult{ResultBase: okBase(), Attachment: &dto})
}

// MoveNoteAttachments rebinds one or more existing Attachment records (and optional child attachments)
// to `targetNoteId` on CloudKit via atomic records/modify, enabling cross-note block moves without re-upload.
func MoveNoteAttachments(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(notesChangesResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		TargetNoteID string `json:"targetNoteId"`
		ModTimeMs    int64  `json:"modTimeMs"`
		Items        []struct {
			RecordName string `json:"recordName"`
			ChangeTag  string `json:"changeTag"`
		} `json:"items"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(notesChangesResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.TargetNoteID) == "" || len(in.Items) == 0 {
		return marshalJSONString(notesChangesResult{ResultBase: failBase(ErrCodeParse, 0, "targetNoteId and items are required")})
	}
	nowMs := time.Now().UnixMilli()
	if in.ModTimeMs > 0 {
		nowMs = in.ModTimeMs
	}
	ops := make([]map[string]interface{}, 0, len(in.Items))
	for _, it := range in.Items {
		if strings.TrimSpace(it.RecordName) == "" {
			continue
		}
		rec := map[string]interface{}{
			"recordName": it.RecordName,
			"recordType": "Attachment",
			"fields": map[string]interface{}{
				"Note":                 notesRefField(in.TargetNoteID, "VALIDATE"),
				"LastModificationDate": map[string]interface{}{"value": nowMs},
			},
		}
		if it.ChangeTag != "" {
			rec["recordChangeTag"] = it.ChangeTag
		}
		ops = append(ops, map[string]interface{}{
			"operationType": "update",
			"record":        rec,
		})
	}
	if len(ops) == 0 {
		return marshalJSONString(notesChangesResult{ResultBase: okBase(), Scope: normalizeScope(scope), ZoneName: normalizeZone(scope, zoneName)})
	}
	resp, base := doNotesModify(s, scope, zoneName, ownerRecordName, true, ops)
	out := notesChangesResult{
		ResultBase: base,
		Scope:      normalizeScope(scope),
		ZoneName:   normalizeZone(scope, zoneName),
	}
	if !base.Success {
		return marshalJSONString(out)
	}
	for _, r := range resp.Records {
		a := parseAttachmentRecord(r.rawCKRecord, out.Scope, out.ZoneName)
		a.OwnerRecordName = ownerRecordName
		if a.NoteID == "" {
			a.NoteID = in.TargetNoteID
		}
		out.Attachments = append(out.Attachments, a)
	}
	return marshalJSONString(out)
}
