package icloudcore

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strconv"
	"strings"
	"unicode/utf8"
)

const (
	notesContainerID    = "com.apple.notes"
	notesDefaultZone    = "Notes"
	notesDefaultFolder  = "DefaultFolder-CloudKit"
	notesTrashFolder    = "TrashFolder-CloudKit"
	notesMaxLookupBatch = 100
)

type notesZoneIDPayload struct {
	ZoneName        string `json:"zoneName"`
	OwnerRecordName string `json:"ownerRecordName,omitempty"`
}

type notesZoneDTO struct {
	ZoneName        string `json:"zoneName"`
	OwnerRecordName string `json:"ownerRecordName,omitempty"`
	SyncToken       string `json:"syncToken,omitempty"`
}

type notesZonesListResult struct {
	ResultBase
	Ready     bool           `json:"ready"`
	SyncToken string         `json:"syncToken,omitempty"`
	Zones     []notesZoneDTO `json:"zones,omitempty"`
}

type NoteFolderDTO struct {
	RecordName          string `json:"recordName"`
	RecordType          string `json:"recordType"`
	ChangeTag           string `json:"changeTag,omitempty"`
	Scope               string `json:"scope"`
	ZoneName            string `json:"zoneName"`
	OwnerRecordName     string `json:"ownerRecordName,omitempty"`
	OwnerUserRecordName string `json:"ownerUserRecordName,omitempty"`
	TargetFolderID      string `json:"targetFolderId,omitempty"`
	ParentFolderID      string `json:"parentFolderId,omitempty"`
	Title               string `json:"title,omitempty"`
	FolderRole          string `json:"folderRole,omitempty"` // "", "default", "trash"
	ShareRecordName     string `json:"shareRecordName,omitempty"`
	DeletedFlag         bool   `json:"deletedFlag,omitempty"`
	SortOrder           int64  `json:"sortOrder,omitempty"`
	CreationTime        int64  `json:"creationTime,omitempty"`
	ModTime             int64  `json:"modTime,omitempty"`
}

type NoteDTO struct {
	RecordName                 string               `json:"recordName"`
	RecordType                 string               `json:"recordType"`
	ChangeTag                  string               `json:"changeTag,omitempty"`
	Scope                      string               `json:"scope"`
	ZoneName                   string               `json:"zoneName"`
	OwnerRecordName            string               `json:"ownerRecordName,omitempty"`
	OwnerUserRecordName        string               `json:"ownerUserRecordName,omitempty"`
	Title                      string               `json:"title,omitempty"`
	Snippet                    string               `json:"snippet,omitempty"`
	FolderID                   string               `json:"folderId,omitempty"`
	ShareRecordName            string               `json:"shareRecordName,omitempty"`
	IsLocked                   bool                 `json:"isLocked,omitempty"`
	LockedNotesMode            int64                `json:"lockedNotesMode,omitempty"`
	CryptoSaltB64              string               `json:"cryptoSaltB64,omitempty"`
	CryptoIVB64                string               `json:"cryptoIvB64,omitempty"`
	CryptoTagB64               string               `json:"cryptoTagB64,omitempty"`
	CryptoWrappedKeyB64        string               `json:"cryptoWrappedKeyB64,omitempty"`
	CryptoIterations           int64                `json:"cryptoIterations,omitempty"`
	LockedTextDataB64          string               `json:"lockedTextDataB64,omitempty"`
	IsTrashed                  bool                 `json:"isTrashed,omitempty"`
	DeletedFlag                bool                 `json:"deletedFlag,omitempty"`
	CreationTime               int64                `json:"creationTime,omitempty"`
	ModTime                    int64                `json:"modTime,omitempty"`
	FoldersModTime             int64                `json:"foldersModTime,omitempty"`
	AttachmentViewType         int64                `json:"attachmentViewType,omitempty"`
	PaperStyleType             int64                `json:"paperStyleType,omitempty"`
	MinSupportedNotesVersion   int64                `json:"minSupportedNotesVersion,omitempty"`
	FirstAttachmentThumbURL    string               `json:"firstAttachmentThumbUrl,omitempty"`
	FirstAttachmentThumbSize   int64                `json:"firstAttachmentThumbSize,omitempty"`
	FirstAttachmentThumbOrient int64                `json:"firstAttachmentThumbOrient,omitempty"`
	FirstAttachmentUTI         string               `json:"firstAttachmentUti,omitempty"`
	PlainText                  string               `json:"plainText,omitempty"`
	Document                   *DecodedNoteDocument `json:"document,omitempty"`
	TextDataRawBase64          string               `json:"textDataRawBase64,omitempty"`
	TextDecodeError            string               `json:"textDecodeError,omitempty"`
}

type NoteUserSpecificDTO struct {
	RecordName        string `json:"recordName"`
	RecordType        string `json:"recordType"`
	ChangeTag         string `json:"changeTag,omitempty"`
	TargetNoteID      string `json:"targetNoteId"`
	FolderID          string `json:"folderId,omitempty"`
	IsPinned          bool   `json:"isPinned,omitempty"`
	IsSystemPaper     bool   `json:"isSystemPaper,omitempty"`
	DeletedFlag       bool   `json:"deletedFlag,omitempty"`
	LastViewedModTime int64  `json:"lastViewedModTime,omitempty"`
	HostAppID         string `json:"hostAppId,omitempty"`
}

type NotePreviewImageDTO struct {
	URL        string  `json:"url"`
	Size       int64   `json:"size,omitempty"`
	Checksum   string  `json:"checksum,omitempty"`
	Appearance int64   `json:"appearance"` // 0=light, 1=dark
	Width      float64 `json:"width,omitempty"`
	Height     float64 `json:"height,omitempty"`
	Scale      float64 `json:"scale,omitempty"`
}

type NoteAttachmentDTO struct {
	RecordName               string                `json:"recordName"`
	ChangeTag                string                `json:"changeTag,omitempty"`
	Scope                    string                `json:"scope"`
	ZoneName                 string                `json:"zoneName"`
	OwnerRecordName          string                `json:"ownerRecordName,omitempty"`
	NoteID                   string                `json:"noteId,omitempty"`
	ParentAttachmentID       string                `json:"parentAttachmentId,omitempty"`
	MediaID                  string                `json:"mediaId,omitempty"`
	UTI                      string                `json:"uti,omitempty"`
	Title                    string                `json:"title,omitempty"`
	Summary                  string                `json:"summary,omitempty"`
	OcrSummary               string                `json:"ocrSummary,omitempty"`
	ImageClassificationText  string                `json:"imageClassificationText,omitempty"`
	HandwritingSummary       string                `json:"handwritingSummary,omitempty"`
	FallbackTitle            string                `json:"fallbackTitle,omitempty"`
	FallbackSubtitle         string                `json:"fallbackSubtitle,omitempty"`
	FallbackImageURL         string                `json:"fallbackImageUrl,omitempty"`
	FallbackImageSize        int64                 `json:"fallbackImageSize,omitempty"`
	PreviewImages            []NotePreviewImageDTO `json:"previewImages,omitempty"`
	TablePreviewLines        []string              `json:"tablePreviewLines,omitempty"`
	MergeableDataRawBase64   string                `json:"mergeableDataRawBase64,omitempty"`
	Table                    *NoteTableModel       `json:"table,omitempty"`
	Width                    float64               `json:"width,omitempty"`
	Height                   float64               `json:"height,omitempty"`
	Orientation              int64                 `json:"orientation,omitempty"`
	DurationSec              float64               `json:"durationSec,omitempty"`
	FileSize                 int64                 `json:"fileSize,omitempty"`
	MinSupportedNotesVersion int64                 `json:"minSupportedNotesVersion,omitempty"`
	DeletedFlag              bool                  `json:"deletedFlag,omitempty"`
}

type NoteMediaDTO struct {
	RecordName      string `json:"recordName"`
	ChangeTag       string `json:"changeTag,omitempty"`
	Scope           string `json:"scope"`
	ZoneName        string `json:"zoneName"`
	OwnerRecordName string `json:"ownerRecordName,omitempty"`
	Filename        string `json:"filename,omitempty"`
	AssetURL        string `json:"assetUrl,omitempty"`
	AssetSize       int64  `json:"assetSize,omitempty"`
	AssetCheck      string `json:"assetChecksum,omitempty"`
	DeletedFlag     bool   `json:"deletedFlag,omitempty"`
}

type NoteInlineAttachmentDTO struct {
	RecordName             string `json:"recordName"`
	ChangeTag              string `json:"changeTag,omitempty"`
	Scope                  string `json:"scope"`
	ZoneName               string `json:"zoneName"`
	NoteID                 string `json:"noteId,omitempty"`
	UTI                    string `json:"uti,omitempty"`
	AltText                string `json:"altText,omitempty"`
	TokenContentIdentifier string `json:"tokenContentIdentifier,omitempty"`
	DeletedFlag            bool   `json:"deletedFlag,omitempty"`
}

type NoteHashtagDTO struct {
	RecordName          string `json:"recordName"`
	ChangeTag           string `json:"changeTag,omitempty"`
	DisplayText         string `json:"displayText,omitempty"`
	StandardizedContent string `json:"standardizedContent,omitempty"`
	CreationTime        int64  `json:"creationTime,omitempty"`
	DeletedFlag         bool   `json:"deletedFlag,omitempty"`
}

type NoteShareDTO struct {
	RecordName          string `json:"recordName"`
	ChangeTag           string `json:"changeTag,omitempty"`
	Scope               string `json:"scope"`
	ZoneName            string `json:"zoneName"`
	OwnerRecordName     string `json:"ownerRecordName,omitempty"`
	RootRecordName      string `json:"rootRecordName,omitempty"`
	RootRecordType      string `json:"rootRecordType,omitempty"`
	Title               string `json:"title,omitempty"`
	SharePermission     string `json:"sharePermission,omitempty"`
	PublicPermission    string `json:"publicPermission,omitempty"`
	OwnerDisplayName    string `json:"ownerDisplayName,omitempty"`
	OwnerUserRecordName string `json:"ownerUserRecordName,omitempty"`
	ParticipantCount    int    `json:"participantCount,omitempty"`
	ParticipantsSummary string `json:"participantsSummary,omitempty"`
	ShortGUID           string `json:"shortGUID,omitempty"`
	ShareURL            string `json:"shareUrl,omitempty"`
}

type NoteDeletedDTO struct {
	RecordName string `json:"recordName"`
	RecordType string `json:"recordType,omitempty"`
}

type notesChangesResult struct {
	ResultBase
	Scope           string                    `json:"scope"`
	ZoneName        string                    `json:"zoneName"`
	SyncToken       string                    `json:"syncToken,omitempty"`
	MoreComing      bool                      `json:"moreComing"`
	RawCount        int                       `json:"rawCount"`
	LockedNotesMode int64                     `json:"lockedNotesMode,omitempty"`
	Folders         []NoteFolderDTO           `json:"folders,omitempty"`
	Notes           []NoteDTO                 `json:"notes,omitempty"`
	UserSpecifics   []NoteUserSpecificDTO     `json:"userSpecifics,omitempty"`
	Attachments     []NoteAttachmentDTO       `json:"attachments,omitempty"`
	Media           []NoteMediaDTO            `json:"media,omitempty"`
	InlineItems     []NoteInlineAttachmentDTO `json:"inlineAttachments,omitempty"`
	Hashtags        []NoteHashtagDTO          `json:"hashtags,omitempty"`
	Shares          []NoteShareDTO            `json:"shares,omitempty"`
	Deleted         []NoteDeletedDTO          `json:"deleted,omitempty"`
}

type rawCKTimestamp struct {
	Timestamp      int64  `json:"timestamp"`
	UserRecordName string `json:"userRecordName,omitempty"`
}

type rawCKShareRef struct {
	RecordName string `json:"recordName,omitempty"`
}

type rawCKShareUserIdentity struct {
	UserRecordName string `json:"userRecordName,omitempty"`
	NameComponents *struct {
		GivenName  string `json:"givenName,omitempty"`
		FamilyName string `json:"familyName,omitempty"`
	} `json:"nameComponents,omitempty"`
	LookupInfo *struct {
		EmailAddress string `json:"emailAddress,omitempty"`
		PhoneNumber  string `json:"phoneNumber,omitempty"`
	} `json:"lookupInfo,omitempty"`
}

type rawCKShareParticipant struct {
	ParticipantID    string                  `json:"participantId,omitempty"`
	Type             string                  `json:"type,omitempty"`
	Permission       string                  `json:"permission,omitempty"`
	AcceptanceStatus string                  `json:"acceptanceStatus,omitempty"`
	UserIdentity     *rawCKShareUserIdentity `json:"userIdentity,omitempty"`
}

type rawCKRecord struct {
	RecordName             string                  `json:"recordName"`
	RecordType             string                  `json:"recordType"`
	RecordChangeTag        string                  `json:"recordChangeTag,omitempty"`
	Deleted                bool                    `json:"deleted,omitempty"`
	Created                *rawCKTimestamp         `json:"created,omitempty"`
	Modified               *rawCKTimestamp         `json:"modified,omitempty"`
	Share                  *rawCKShareRef          `json:"share,omitempty"`
	Owner                  *rawCKShareParticipant  `json:"owner,omitempty"`
	CurrentUserParticipant *rawCKShareParticipant  `json:"currentUserParticipant,omitempty"`
	Participants           []rawCKShareParticipant `json:"participants,omitempty"`
	PublicPermission       string                  `json:"publicPermission,omitempty"`
	ShortGUID              string                  `json:"shortGUID,omitempty"`
	DisplayedHostname      string                  `json:"displayedHostname,omitempty"`
	Fields                 map[string]CKField      `json:"fields,omitempty"`
}

type rawCKChangesResponse struct {
	Records    []rawCKRecord `json:"records"`
	SyncToken  string        `json:"syncToken,omitempty"`
	MoreComing bool          `json:"moreComing,omitempty"`
}

type rawCKZoneWithOwner struct {
	ZoneID    notesZoneIDPayload `json:"zoneID"`
	SyncToken string             `json:"syncToken,omitempty"`
}

type rawCKZonesResponse struct {
	Zones []rawCKZoneWithOwner `json:"zones"`
}

func (s *Session) notesBaseURL(scope string, path string) string {
	if scope != "shared" {
		scope = "private"
	}
	s.mu.RLock()
	ckURL := s.CKDatabaseURL
	dsid := s.DSID
	clientID := s.ClientID
	if clientID == "" {
		clientID = generateClientID()
	}
	s.mu.RUnlock()

	return fmt.Sprintf(
		"%s/database/1/%s/production/%s/%s?clientBuildNumber=2508Project51&clientMasteringNumber=2508Project51&clientId=%s&dsid=%s&remapEnums=true&getCurrentSyncToken=true",
		strings.TrimRight(ckURL, "/"),
		notesContainerID,
		scope,
		path,
		clientID,
		dsid,
	)
}

func marshalNotesZonesResult(base ResultBase, ready bool, syncToken string, zones []notesZoneDTO) string {
	b, _ := json.Marshal(notesZonesListResult{
		ResultBase: base,
		Ready:      ready,
		SyncToken:  syncToken,
		Zones:      zones,
	})
	return string(b)
}

func marshalNotesChangesResult(res notesChangesResult) string {
	b, _ := json.Marshal(res)
	return string(b)
}

// CheckNotesZone verifies whether the private Notes CloudKit zone is accessible.
func CheckNotesZone() string {
	return ListNotesZones("private")
}

// ListNotesZones lists CloudKit zones for com.apple.notes under the given scope ("private" or "shared").
func ListNotesZones(scope string) string {
	if scope != "shared" {
		scope = "private"
	}
	s := GetSession()
	if s == nil {
		return marshalNotesZonesResult(failBase(ErrCodeAuthExpired, 0, "No active session"), false, "", nil)
	}
	s.mu.RLock()
	ckURL := s.CKDatabaseURL
	s.mu.RUnlock()
	if ckURL == "" {
		return marshalNotesZonesResult(failBase(ErrCodeAuthExpired, 0, "CloudKit database URL is not set"), false, "", nil)
	}

	req, err := s.NewRequest(http.MethodPost, s.notesBaseURL(scope, "zones/list"), "{}")
	if err != nil {
		return marshalNotesZonesResult(failBase(ClassifyNetErr(err), 0, err.Error()), false, "", nil)
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return marshalNotesZonesResult(failBase(ClassifyNetErr(err), 0, err.Error()), false, "", nil)
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return marshalNotesZonesResult(failBase(ErrCodeNetwork, 0, err.Error()), false, "", nil)
	}
	if resp.StatusCode != http.StatusOK {
		return marshalNotesZonesResult(
			failBase(ClassifyHTTPStatus(resp.StatusCode), resp.StatusCode, formatHTTPFailure("notes zones/list", resp.StatusCode, bodyBytes)),
			false, "", nil,
		)
	}

	var parsed rawCKZonesResponse
	if err := json.Unmarshal(bodyBytes, &parsed); err != nil {
		return marshalNotesZonesResult(failBase(ErrCodeParse, resp.StatusCode, "Failed to parse notes zones JSON: "+err.Error()), false, "", nil)
	}

	var zones []notesZoneDTO
	ready := scope == "shared"
	syncToken := ""
	for _, z := range parsed.Zones {
		zones = append(zones, notesZoneDTO{
			ZoneName:        z.ZoneID.ZoneName,
			OwnerRecordName: z.ZoneID.OwnerRecordName,
			SyncToken:       z.SyncToken,
		})
		if scope == "private" && z.ZoneID.ZoneName == notesDefaultZone {
			ready = true
			syncToken = z.SyncToken
		}
	}
	return marshalNotesZonesResult(okBase(), ready, syncToken, zones)
}

// FetchNotesChanges performs full or incremental CloudKit sync for com.apple.notes via records/changes.
func FetchNotesChanges(scope string, zoneName string, ownerRecordName string, syncToken string, limit int) string {
	if scope != "shared" {
		scope = "private"
	}
	if scope == "private" && zoneName == "" {
		zoneName = notesDefaultZone
	}
	out := notesChangesResult{
		ResultBase: okBase(),
		Scope:      scope,
		ZoneName:   zoneName,
	}
	s := GetSession()
	if s == nil {
		out.ResultBase = failBase(ErrCodeAuthExpired, 0, "No active session")
		return marshalNotesChangesResult(out)
	}
	s.mu.RLock()
	ckURL := s.CKDatabaseURL
	s.mu.RUnlock()
	if ckURL == "" {
		out.ResultBase = failBase(ErrCodeAuthExpired, 0, "CloudKit database URL is not set")
		return marshalNotesChangesResult(out)
	}
	if zoneName == "" {
		out.ResultBase = failBase(ErrCodeParse, 0, "zoneName is required for shared scope")
		return marshalNotesChangesResult(out)
	}
	if limit <= 0 || limit > 200 {
		limit = 100
	}

	payload := struct {
		ZoneID       notesZoneIDPayload `json:"zoneID"`
		ResultsLimit int                `json:"resultsLimit"`
		SyncToken    string             `json:"syncToken,omitempty"`
	}{
		ZoneID: notesZoneIDPayload{
			ZoneName:        zoneName,
			OwnerRecordName: ownerRecordName,
		},
		ResultsLimit: limit,
		SyncToken:    syncToken,
	}
	reqBytes, err := json.Marshal(payload)
	if err != nil {
		out.ResultBase = failBase(ErrCodeParse, 0, err.Error())
		return marshalNotesChangesResult(out)
	}

	req, err := s.NewRequest(http.MethodPost, s.notesBaseURL(scope, "records/changes"), string(reqBytes))
	if err != nil {
		out.ResultBase = failBase(ClassifyNetErr(err), 0, err.Error())
		return marshalNotesChangesResult(out)
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		out.ResultBase = failBase(ClassifyNetErr(err), 0, err.Error())
		return marshalNotesChangesResult(out)
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		out.ResultBase = failBase(ErrCodeNetwork, 0, err.Error())
		return marshalNotesChangesResult(out)
	}
	if resp.StatusCode != http.StatusOK {
		out.ResultBase = failBase(ClassifyHTTPStatus(resp.StatusCode), resp.StatusCode, formatHTTPFailure("notes records/changes", resp.StatusCode, bodyBytes))
		return marshalNotesChangesResult(out)
	}

	var parsed rawCKChangesResponse
	if err := json.Unmarshal(bodyBytes, &parsed); err != nil {
		out.ResultBase = failBase(ErrCodeParse, resp.StatusCode, "Failed to parse notes changes JSON: "+err.Error())
		return marshalNotesChangesResult(out)
	}

	out.SyncToken = parsed.SyncToken
	out.MoreComing = parsed.MoreComing
	out.RawCount = len(parsed.Records)
	parseNotesRecordsInto(&out, scope, zoneName, ownerRecordName, parsed.Records)
	return marshalNotesChangesResult(out)
}

// LookupNotesRecords fetches full CloudKit records (including fresh cvws download URLs) by recordName array JSON.
func LookupNotesRecords(scope string, zoneName string, ownerRecordName string, recordNamesJSON string) string {
	if scope != "shared" {
		scope = "private"
	}
	if scope == "private" && zoneName == "" {
		zoneName = notesDefaultZone
	}
	out := notesChangesResult{
		ResultBase: okBase(),
		Scope:      scope,
		ZoneName:   zoneName,
	}
	s := GetSession()
	if s == nil {
		out.ResultBase = failBase(ErrCodeAuthExpired, 0, "No active session")
		return marshalNotesChangesResult(out)
	}
	s.mu.RLock()
	ckURL := s.CKDatabaseURL
	s.mu.RUnlock()
	if ckURL == "" {
		out.ResultBase = failBase(ErrCodeAuthExpired, 0, "CloudKit database URL is not set")
		return marshalNotesChangesResult(out)
	}

	var recordNames []string
	if err := json.Unmarshal([]byte(recordNamesJSON), &recordNames); err != nil {
		out.ResultBase = failBase(ErrCodeParse, 0, "Invalid recordNamesJSON: "+err.Error())
		return marshalNotesChangesResult(out)
	}
	if len(recordNames) == 0 {
		return marshalNotesChangesResult(out)
	}

	for start := 0; start < len(recordNames); start += notesMaxLookupBatch {
		end := start + notesMaxLookupBatch
		if end > len(recordNames) {
			end = len(recordNames)
		}
		batch := recordNames[start:end]
		type lookupItem struct {
			RecordName string `json:"recordName"`
		}
		items := make([]lookupItem, 0, len(batch))
		for _, rn := range batch {
			if rn != "" {
				items = append(items, lookupItem{RecordName: rn})
			}
		}
		if len(items) == 0 {
			continue
		}
		payload := struct {
			ZoneID  notesZoneIDPayload `json:"zoneID"`
			Records []lookupItem       `json:"records"`
		}{
			ZoneID: notesZoneIDPayload{
				ZoneName:        zoneName,
				OwnerRecordName: ownerRecordName,
			},
			Records: items,
		}
		reqBytes, err := json.Marshal(payload)
		if err != nil {
			out.ResultBase = failBase(ErrCodeParse, 0, err.Error())
			return marshalNotesChangesResult(out)
		}

		req, err := s.NewRequest(http.MethodPost, s.notesBaseURL(scope, "records/lookup"), string(reqBytes))
		if err != nil {
			out.ResultBase = failBase(ClassifyNetErr(err), 0, err.Error())
			return marshalNotesChangesResult(out)
		}
		resp, err := s.Client.Do(req)
		if err != nil {
			out.ResultBase = failBase(ClassifyNetErr(err), 0, err.Error())
			return marshalNotesChangesResult(out)
		}
		s.ExtractAndSaveCookies(resp)
		bodyBytes, readErr := io.ReadAll(resp.Body)
		resp.Body.Close()
		if readErr != nil {
			out.ResultBase = failBase(ErrCodeNetwork, 0, readErr.Error())
			return marshalNotesChangesResult(out)
		}
		if resp.StatusCode != http.StatusOK {
			out.ResultBase = failBase(ClassifyHTTPStatus(resp.StatusCode), resp.StatusCode, formatHTTPFailure("notes records/lookup", resp.StatusCode, bodyBytes))
			return marshalNotesChangesResult(out)
		}

		var parsed rawCKChangesResponse
		if err := json.Unmarshal(bodyBytes, &parsed); err != nil {
			out.ResultBase = failBase(ErrCodeParse, resp.StatusCode, "Failed to parse notes lookup JSON: "+err.Error())
			return marshalNotesChangesResult(out)
		}
		out.RawCount += len(parsed.Records)
		parseNotesRecordsInto(&out, scope, zoneName, ownerRecordName, parsed.Records)
	}

	return marshalNotesChangesResult(out)
}

func formatHTTPFailure(op string, status int, body []byte) string {
	preview := string(body)
	if len(preview) > 256 {
		preview = preview[:256]
	}
	return fmt.Sprintf("%s failed with status %d: %s", op, status, preview)
}

func parseNotesRecordsInto(out *notesChangesResult, scope string, zoneName string, ownerRecordName string, records []rawCKRecord) {
	for _, rec := range records {
		if rec.Deleted {
			out.Deleted = append(out.Deleted, NoteDeletedDTO{
				RecordName: rec.RecordName,
				RecordType: rec.RecordType,
			})
			continue
		}

		switch rec.RecordType {
		case "AccountData":
			if mode := rec.Fields["LockedNotesMode"].AsInt64(); mode > 0 {
				out.LockedNotesMode = mode
			}
		case "Folder", "Folder_UserSpecific":
			f := parseFolderRecord(rec, scope, zoneName)
			f.OwnerRecordName = ownerRecordName
			out.Folders = append(out.Folders, f)
		case "Note", "PasswordProtectedNote":
			out.Notes = append(out.Notes, parseNoteRecord(rec, scope, zoneName, ownerRecordName))
		case "Note_UserSpecific", "PasswordProtectedNote_UserSpecific":
			out.UserSpecifics = append(out.UserSpecifics, parseNoteUserSpecificRecord(rec))
		case "Attachment":
			a := parseAttachmentRecord(rec, scope, zoneName)
			a.OwnerRecordName = ownerRecordName
			out.Attachments = append(out.Attachments, a)
		case "Media":
			m := parseMediaRecord(rec, scope, zoneName)
			m.OwnerRecordName = ownerRecordName
			out.Media = append(out.Media, m)
		case "InlineAttachment":
			out.InlineItems = append(out.InlineItems, parseInlineAttachmentRecord(rec, scope, zoneName))
		case "Hashtag":
			out.Hashtags = append(out.Hashtags, parseHashtagRecord(rec))
		case "cloudkit.share":
			out.Shares = append(out.Shares, parseShareRecord(rec, scope, zoneName, ownerRecordName))
		}
	}
	if out.LockedNotesMode > 0 {
		for i := range out.Notes {
			if out.Notes[i].IsLocked && out.Notes[i].LockedNotesMode == 0 {
				out.Notes[i].LockedNotesMode = out.LockedNotesMode
			}
		}
	}
}

func parseFolderRecord(rec rawCKRecord, scope string, zoneName string) NoteFolderDTO {
	f := rec.Fields
	role := ""
	switch rec.RecordName {
	case notesDefaultFolder:
		role = "default"
	case notesTrashFolder:
		role = "trash"
	}
	targetFolderID := f["Folder"].AsMasterRef()
	if rec.RecordType == "Folder_UserSpecific" && targetFolderID == "" {
		targetFolderID = trailingRecordSegment(rec.RecordName)
	}
	creationTime := f["CreationDate"].AsInt64()
	if creationTime == 0 && rec.Created != nil {
		creationTime = rec.Created.Timestamp
	}
	modTime := f["ModificationDate"].AsInt64()
	if modTime == 0 && rec.Modified != nil {
		modTime = rec.Modified.Timestamp
	}
	ownerUser := ""
	if rec.Created != nil && rec.Created.UserRecordName != "" {
		ownerUser = rec.Created.UserRecordName
	} else if rec.Modified != nil && rec.Modified.UserRecordName != "" {
		ownerUser = rec.Modified.UserRecordName
	}
	return NoteFolderDTO{
		RecordName:          rec.RecordName,
		RecordType:          rec.RecordType,
		ChangeTag:           rec.RecordChangeTag,
		Scope:               scope,
		ZoneName:            zoneName,
		OwnerUserRecordName: ownerUser,
		TargetFolderID:      targetFolderID,
		ParentFolderID:      f["Parent"].AsMasterRef(),
		Title:               decodeEncryptedUTF8(f["TitleEncrypted"]),
		FolderRole:          role,
		ShareRecordName:     shareRecordName(rec),
		DeletedFlag:         f["Deleted"].AsBool(),
		SortOrder:           f["SortOrder"].AsInt64(),
		CreationTime:        creationTime,
		ModTime:             modTime,
	}
}

func parseNoteRecord(rec rawCKRecord, scope string, zoneName string, ownerRecordName string) NoteDTO {
	f := rec.Fields
	folderID := f["Folder"].AsMasterRef()
	if folderID == "" {
		folderRefs := decodeReferenceList(f["Folders"])
		if len(folderRefs) > 0 {
			folderID = folderRefs[0]
		}
	}
	deletedFlag := f["Deleted"].AsBool()
	isTrashed := deletedFlag || folderID == notesTrashFolder

	isLocked := rec.RecordType == "PasswordProtectedNote"
	if _, hasKey := f["CryptoWrappedKey"]; hasKey {
		isLocked = true
	}

	creationTime := f["CreationDate"].AsInt64()
	if creationTime == 0 && rec.Created != nil {
		creationTime = rec.Created.Timestamp
	}
	modTime := f["ModificationDate"].AsInt64()
	if modTime == 0 && rec.Modified != nil {
		modTime = rec.Modified.Timestamp
	}

	thumbRes := f["FirstAttachmentThumbnail"].AsResource()
	ownerUser := ""
	if rec.Created != nil && rec.Created.UserRecordName != "" {
		ownerUser = rec.Created.UserRecordName
	} else if rec.Modified != nil && rec.Modified.UserRecordName != "" {
		ownerUser = rec.Modified.UserRecordName
	}

	dto := NoteDTO{
		RecordName:                 rec.RecordName,
		RecordType:                 rec.RecordType,
		ChangeTag:                  rec.RecordChangeTag,
		Scope:                      scope,
		ZoneName:                   zoneName,
		OwnerRecordName:            ownerRecordName,
		OwnerUserRecordName:        ownerUser,
		Title:                      decodeEncryptedUTF8(f["TitleEncrypted"]),
		Snippet:                    decodeEncryptedUTF8(f["SnippetEncrypted"]),
		FolderID:                   folderID,
		ShareRecordName:            shareRecordName(rec),
		IsLocked:                   isLocked,
		IsTrashed:                  isTrashed,
		DeletedFlag:                deletedFlag,
		CreationTime:               creationTime,
		ModTime:                    modTime,
		FoldersModTime:             f["FoldersModificationDate"].AsInt64(),
		AttachmentViewType:         f["AttachmentViewType"].AsInt64(),
		PaperStyleType:             f["PaperStyleType"].AsInt64(),
		MinSupportedNotesVersion:   f["MinimumSupportedNotesVersion"].AsInt64(),
		FirstAttachmentThumbURL:    thumbRes.DownloadURL,
		FirstAttachmentThumbSize:   thumbRes.Size,
		FirstAttachmentThumbOrient: f["FirstAttachmentThumbnailOrientation"].AsInt64(),
		FirstAttachmentUTI:         decodeEncryptedUTF8(f["FirstAttachmentUTIEncrypted"]),
	}

	if !isLocked {
		if textData := f["TextDataEncrypted"].AsString(); textData != "" {
			doc, err := DecodeNoteTextData(textData)
			if err != nil {
				dto.TextDecodeError = err.Error()
			} else if doc != nil {
				dto.Document = doc
				dto.PlainText = doc.PlainText
				if rawB64, rErr := extractRawTopotextBase64(textData); rErr == nil {
					dto.TextDataRawBase64 = rawB64
				}
			}
		}
	} else {
		iters := f["CryptoIterationCount"].AsInt64()
		dto.CryptoIterations = iters
		dto.CryptoSaltB64 = f["CryptoSalt"].AsString()
		dto.CryptoIVB64 = f["CryptoInitializationVector"].AsString()
		dto.CryptoTagB64 = f["CryptoTag"].AsString()
		dto.CryptoWrappedKeyB64 = f["CryptoWrappedKey"].AsString()
		dto.LockedTextDataB64 = f["TextDataEncrypted"].AsString()
		if iters > 0 {
			dto.LockedNotesMode = 1
		} else {
			dto.LockedNotesMode = 2
		}
	}
	return dto
}

func parseNoteUserSpecificRecord(rec rawCKRecord) NoteUserSpecificDTO {
	f := rec.Fields
	targetNoteID := f["Note"].AsMasterRef()
	if targetNoteID == "" {
		targetNoteID = trailingRecordSegment(rec.RecordName)
	}
	return NoteUserSpecificDTO{
		RecordName:        rec.RecordName,
		RecordType:        rec.RecordType,
		ChangeTag:         rec.RecordChangeTag,
		TargetNoteID:      targetNoteID,
		FolderID:          f["Folder"].AsMasterRef(),
		IsPinned:          f["IsPinned"].AsBool(),
		IsSystemPaper:     f["IsSystemPaper"].AsBool(),
		DeletedFlag:       f["Deleted"].AsBool(),
		LastViewedModTime: f["LastViewedModificationDate"].AsInt64(),
		HostAppID:         decodeEncryptedUTF8(f["HostApplicationIdentifierEncrypted"]),
	}
}

func parseAttachmentRecord(rec rawCKRecord, scope string, zoneName string) NoteAttachmentDTO {
	f := rec.Fields
	uti := decodeEncryptedUTF8(f["UTIEncrypted"])
	if uti == "" {
		uti = f["UTI"].AsString()
	}
	if uti == "" {
		uti = f["TypeUTI"].AsString()
	}

	fallbackRes := f["FallbackImage"].AsResource()
	fallbackTitle := f["FallbackTitle"].AsString()
	if fallbackTitle == "" {
		fallbackTitle = decodeEncryptedUTF8(f["FallbackTitleEncrypted"])
	}
	fallbackSubtitle := f["FallbackSubtitleIOS"].AsString()
	if fallbackSubtitle == "" {
		fallbackSubtitle = f["FallbackSubtitleMac"].AsString()
	}

	previewResources := decodeAssetList(f["PreviewImages"])
	appearances := decodeInt64List(f["PreviewAppearances"])
	widths := decodeFloat64List(f["PreviewWidths"])
	heights := decodeFloat64List(f["PreviewHeights"])
	scales := decodeFloat64List(f["PreviewScales"])
	var previews []NotePreviewImageDTO
	for i, res := range previewResources {
		if res.DownloadURL == "" {
			continue
		}
		p := NotePreviewImageDTO{
			URL:      res.DownloadURL,
			Size:     res.Size,
			Checksum: res.FileChecksum,
		}
		if i < len(appearances) {
			p.Appearance = appearances[i]
		}
		if i < len(widths) {
			p.Width = widths[i]
		}
		if i < len(heights) {
			p.Height = heights[i]
		}
		if i < len(scales) {
			p.Scale = scales[i]
		}
		previews = append(previews, p)
	}

	summary := decodeEncryptedUTF8(f["SummaryEncrypted"])
	var tablePreviewLines []string
	var rawMergeableB64 string
	var decodedTable *NoteTableModel
	if uti == "com.apple.notes.table" {
		rawMergeableB64 = f["MergeableDataEncrypted"].AsString()
		if rawMergeableB64 != "" {
			if tbl, tErr := DecodeTableMergeableData(rawMergeableB64); tErr == nil && tbl != nil {
				decodedTable = tbl
				_, tablePreviewLines = BuildTableSummary(tbl)
			}
		}
		if len(tablePreviewLines) == 0 {
			if summary != "" {
				for _, line := range strings.Split(summary, "\n") {
					if trimmed := strings.TrimSpace(line); trimmed != "" {
						tablePreviewLines = append(tablePreviewLines, trimmed)
					}
				}
			} else if rawMergeableB64 != "" {
				tablePreviewLines = ExtractStringsFromMergeableData(rawMergeableB64)
			}
		}
	}

	return NoteAttachmentDTO{
		RecordName:               rec.RecordName,
		ChangeTag:                rec.RecordChangeTag,
		Scope:                    scope,
		ZoneName:                 zoneName,
		NoteID:                   f["Note"].AsMasterRef(),
		ParentAttachmentID:       f["ParentAttachment"].AsMasterRef(),
		MediaID:                  f["Media"].AsMasterRef(),
		UTI:                      uti,
		Title:                    decodeEncryptedUTF8(f["TitleEncrypted"]),
		Summary:                  summary,
		OcrSummary:               decodeEncryptedUTF8(f["OcrSummaryEncrypted"]),
		ImageClassificationText:  decodeEncryptedUTF8(f["ImageClassificationSummaryEncrypted"]),
		HandwritingSummary:       decodeEncryptedUTF8(f["HandwritingSummaryEncrypted"]),
		FallbackTitle:            fallbackTitle,
		FallbackSubtitle:         fallbackSubtitle,
		FallbackImageURL:         fallbackRes.DownloadURL,
		FallbackImageSize:        fallbackRes.Size,
		PreviewImages:            previews,
		TablePreviewLines:        tablePreviewLines,
		MergeableDataRawBase64:   rawMergeableB64,
		Table:                    decodedTable,
		Width:                    fieldAsFloat64(f["Width"]),
		Height:                   fieldAsFloat64(f["Height"]),
		Orientation:              f["Orientation"].AsInt64(),
		DurationSec:              fieldAsFloat64(f["Duration"]),
		FileSize:                 f["FileSize"].AsInt64(),
		MinSupportedNotesVersion: f["MinimumSupportedNotesVersion"].AsInt64(),
		DeletedFlag:              f["Deleted"].AsBool(),
	}
}

func parseMediaRecord(rec rawCKRecord, scope string, zoneName string) NoteMediaDTO {
	f := rec.Fields
	asset := decodeAssetWithChecksum(f["Asset"])
	return NoteMediaDTO{
		RecordName:  rec.RecordName,
		ChangeTag:   rec.RecordChangeTag,
		Scope:       scope,
		ZoneName:    zoneName,
		Filename:    decodeEncryptedUTF8(f["FilenameEncrypted"]),
		AssetURL:    asset.DownloadURL,
		AssetSize:   asset.Size,
		AssetCheck:  asset.FileChecksum,
		DeletedFlag: f["Deleted"].AsBool(),
	}
}

func parseInlineAttachmentRecord(rec rawCKRecord, scope string, zoneName string) NoteInlineAttachmentDTO {
	f := rec.Fields
	return NoteInlineAttachmentDTO{
		RecordName:             rec.RecordName,
		ChangeTag:              rec.RecordChangeTag,
		Scope:                  scope,
		ZoneName:               zoneName,
		NoteID:                 f["Note"].AsMasterRef(),
		UTI:                    decodeEncryptedUTF8(f["UTIEncrypted"]),
		AltText:                decodeEncryptedUTF8(f["AltTextEncrypted"]),
		TokenContentIdentifier: decodeEncryptedUTF8(f["TokenContentIdentifierEncrypted"]),
		DeletedFlag:            f["Deleted"].AsBool(),
	}
}

func parseHashtagRecord(rec rawCKRecord) NoteHashtagDTO {
	f := rec.Fields
	return NoteHashtagDTO{
		RecordName:          rec.RecordName,
		ChangeTag:           rec.RecordChangeTag,
		DisplayText:         decodeEncryptedUTF8(f["DisplayTextEncrypted"]),
		StandardizedContent: decodeEncryptedUTF8(f["StandardizedContentEncrypted"]),
		CreationTime:        f["CreationDate"].AsInt64(),
		DeletedFlag:         f["Deleted"].AsBool(),
	}
}

func shareRecordName(rec rawCKRecord) string {
	if rec.Share != nil {
		return strings.TrimSpace(rec.Share.RecordName)
	}
	return ""
}

func isASCIIOnly(s string) bool {
	for _, r := range s {
		if r > 0x7F {
			return false
		}
	}
	return true
}

func formatShareParticipantName(p rawCKShareParticipant) string {
	if p.UserIdentity == nil {
		return ""
	}
	if nc := p.UserIdentity.NameComponents; nc != nil {
		fam := strings.TrimSpace(nc.FamilyName)
		giv := strings.TrimSpace(nc.GivenName)
		if fam != "" && giv != "" {
			if isASCIIOnly(fam) && isASCIIOnly(giv) {
				return giv + " " + fam
			}
			return fam + giv
		}
		if fam != "" {
			return fam
		}
		if giv != "" {
			return giv
		}
	}
	if li := p.UserIdentity.LookupInfo; li != nil {
		if email := strings.TrimSpace(li.EmailAddress); email != "" {
			return email
		}
		if phone := strings.TrimSpace(li.PhoneNumber); phone != "" {
			return phone
		}
	}
	return ""
}

func parseShareRecord(rec rawCKRecord, scope string, zoneName string, ownerRecordName string) NoteShareDTO {
	f := rec.Fields
	perm := ""
	if rec.CurrentUserParticipant != nil {
		perm = strings.TrimSpace(rec.CurrentUserParticipant.Permission)
		if perm == "" && strings.EqualFold(rec.CurrentUserParticipant.Type, "OWNER") {
			perm = "READ_WRITE"
		}
	}
	ownerName := ""
	ownerUser := ""
	if rec.Owner != nil {
		ownerName = formatShareParticipantName(*rec.Owner)
		if rec.Owner.UserIdentity != nil {
			ownerUser = rec.Owner.UserIdentity.UserRecordName
		}
	}
	seenNames := map[string]bool{}
	var participantNames []string
	for _, p := range rec.Participants {
		name := formatShareParticipantName(p)
		if name != "" && !seenNames[name] {
			seenNames[name] = true
			participantNames = append(participantNames, name)
		}
	}
	shortGUID := strings.TrimSpace(rec.ShortGUID)
	shareURL := ""
	if shortGUID != "" {
		host := strings.TrimSpace(rec.DisplayedHostname)
		if host == "" {
			host = "www.icloud.com"
		}
		shareURL = fmt.Sprintf("https://%s/notes/%s", host, shortGUID)
	}
	return NoteShareDTO{
		RecordName:          rec.RecordName,
		ChangeTag:           rec.RecordChangeTag,
		Scope:               scope,
		ZoneName:            zoneName,
		OwnerRecordName:     ownerRecordName,
		RootRecordName:      f["RootRecord"].AsMasterRef(),
		RootRecordType:      f["RootRecordType"].AsString(),
		Title:               f["cloudkit.title"].AsString(),
		SharePermission:     perm,
		PublicPermission:    rec.PublicPermission,
		OwnerDisplayName:    ownerName,
		OwnerUserRecordName: ownerUser,
		ParticipantCount:    len(rec.Participants),
		ParticipantsSummary: strings.Join(participantNames, ", "),
		ShortGUID:           shortGUID,
		ShareURL:            shareURL,
	}
}

func trailingRecordSegment(recordName string) string {
	idx := strings.LastIndex(recordName, "::")
	if idx >= 0 && idx+2 < len(recordName) {
		return recordName[idx+2:]
	}
	return ""
}

func decodeEncryptedUTF8(f CKField) string {
	s := f.AsString()
	if s == "" {
		return ""
	}
	b, err := decodeBase64Flexible(s)
	if err != nil {
		return ""
	}
	if !utf8.Valid(b) {
		return ""
	}
	return string(b)
}

func decodeReferenceList(f CKField) []string {
	if len(f.Value) == 0 {
		return nil
	}
	var refs []struct {
		RecordName string `json:"recordName"`
	}
	if err := json.Unmarshal(f.Value, &refs); err != nil {
		return nil
	}
	out := make([]string, 0, len(refs))
	for _, r := range refs {
		if r.RecordName != "" {
			out = append(out, r.RecordName)
		}
	}
	return out
}

type noteCKAsset struct {
	DownloadURL  string `json:"downloadURL"`
	Size         int64  `json:"size"`
	FileChecksum string `json:"fileChecksum,omitempty"`
}

func decodeAssetWithChecksum(f CKField) noteCKAsset {
	if len(f.Value) == 0 {
		return noteCKAsset{}
	}
	var a noteCKAsset
	_ = json.Unmarshal(f.Value, &a)
	return a
}

func decodeAssetList(f CKField) []noteCKAsset {
	if len(f.Value) == 0 {
		return nil
	}
	var assets []noteCKAsset
	if err := json.Unmarshal(f.Value, &assets); err != nil {
		return nil
	}
	return assets
}

func decodeInt64List(f CKField) []int64 {
	if len(f.Value) == 0 {
		return nil
	}
	var ints []int64
	if err := json.Unmarshal(f.Value, &ints); err == nil {
		return ints
	}
	var floats []float64
	if err := json.Unmarshal(f.Value, &floats); err == nil {
		out := make([]int64, len(floats))
		for i, v := range floats {
			out[i] = int64(v)
		}
		return out
	}
	return nil
}

func decodeFloat64List(f CKField) []float64 {
	if len(f.Value) == 0 {
		return nil
	}
	var floats []float64
	if err := json.Unmarshal(f.Value, &floats); err != nil {
		return nil
	}
	return floats
}

func fieldAsFloat64(f CKField) float64 {
	if len(f.Value) == 0 {
		return 0
	}
	var fl float64
	if err := json.Unmarshal(f.Value, &fl); err == nil {
		return fl
	}
	var s string
	if err := json.Unmarshal(f.Value, &s); err == nil {
		v, _ := strconv.ParseFloat(s, 64)
		return v
	}
	return 0
}
