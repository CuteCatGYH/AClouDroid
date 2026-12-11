package icloudcore

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
)

const (
	remindersContainerID    = "com.apple.reminders"
	remindersDefaultZone    = "Reminders"
	remindersMaxLookupBatch = 100
)

type remindersZoneDTO struct {
	ZoneName        string `json:"zoneName"`
	OwnerRecordName string `json:"ownerRecordName,omitempty"`
	SyncToken       string `json:"syncToken,omitempty"`
}

type remindersZonesListResult struct {
	ResultBase
	Ready     bool               `json:"ready"`
	SyncToken string             `json:"syncToken,omitempty"`
	Zones     []remindersZoneDTO `json:"zones,omitempty"`
}

type ReminderAccountDTO struct {
	RecordName             string `json:"recordName"`
	ChangeTag              string `json:"changeTag,omitempty"`
	DidChooseToMigrate     bool   `json:"didChooseToMigrate,omitempty"`
	DidFinishMigration     bool   `json:"didFinishMigration,omitempty"`
	PersonIDSalt           string `json:"personIdSalt,omitempty"`
	ResolutionTokenMapJSON string `json:"resolutionTokenMapJson,omitempty"`
}

type ReminderListDTO struct {
	RecordName             string   `json:"recordName"`
	UUID                   string   `json:"uuid"`
	ChangeTag              string   `json:"changeTag,omitempty"`
	Scope                  string   `json:"scope"`
	ZoneName               string   `json:"zoneName"`
	OwnerRecordName        string   `json:"ownerRecordName,omitempty"`
	Name                   string   `json:"name"`
	ColorHex               string   `json:"colorHex,omitempty"`
	SymbolicColor          string   `json:"symbolicColor,omitempty"`
	ColorJSON              string   `json:"colorJson,omitempty"`
	BadgeEmblem            string   `json:"badgeEmblem,omitempty"`
	BadgeEmoji             string   `json:"badgeEmoji,omitempty"`
	IsGroup                bool     `json:"isGroup,omitempty"`
	IsGroceryList          bool     `json:"isGroceryList,omitempty"`
	ParentListID           string   `json:"parentListId,omitempty"`
	ReminderIDs            []string `json:"reminderIds,omitempty"`
	SortingStyle           string   `json:"sortingStyle,omitempty"`
	ShareRecordName        string   `json:"shareRecordName,omitempty"`
	ShareURL               string   `json:"shareUrl,omitempty"`
	DeletedFlag            bool     `json:"deletedFlag,omitempty"`
	ResolutionTokenMapJSON string   `json:"resolutionTokenMapJson,omitempty"`
	CreationTime           int64    `json:"creationTime,omitempty"`
	ModTime                int64    `json:"modTime,omitempty"`
}

type ReminderItemDTO struct {
	RecordName             string   `json:"recordName"`
	UUID                   string   `json:"uuid"`
	ChangeTag              string   `json:"changeTag,omitempty"`
	Scope                  string   `json:"scope"`
	ZoneName               string   `json:"zoneName"`
	OwnerRecordName        string   `json:"ownerRecordName,omitempty"`
	ListRecordName         string   `json:"listRecordName,omitempty"`
	ParentReminderID       string   `json:"parentReminderId,omitempty"`
	Title                  string   `json:"title"`
	Notes                  string   `json:"notes,omitempty"`
	TitleRawBase64         string   `json:"titleRawBase64,omitempty"`
	NotesRawBase64         string   `json:"notesRawBase64,omitempty"`
	Completed              bool     `json:"completed,omitempty"`
	CompletionDate         int64    `json:"completionDate,omitempty"`
	AllDay                 bool     `json:"allDay,omitempty"`
	StartDate              int64    `json:"startDate,omitempty"`
	DueDate                int64    `json:"dueDate,omitempty"`
	TimeZone               string   `json:"timeZone,omitempty"`
	Flagged                bool     `json:"flagged,omitempty"`
	Priority               int64    `json:"priority,omitempty"`
	AlarmIDs               []string `json:"alarmIds,omitempty"`
	AttachmentIDs          []string `json:"attachmentIds,omitempty"`
	RecurrenceRuleIDs      []string `json:"recurrenceRuleIds,omitempty"`
	HashtagIDs             []string `json:"hashtagIds,omitempty"`
	AssignmentIDs          []string `json:"assignmentIds,omitempty"`
	EarlyAlertMinutes      int64    `json:"earlyAlertMinutes,omitempty"`
	EarlyAlertUnit         int64    `json:"earlyAlertUnit,omitempty"`
	EarlyAlertCount        int64    `json:"earlyAlertCount,omitempty"`
	DueDateDeltaAlertsJSON string   `json:"dueDateDeltaAlertsJson,omitempty"`
	ContactHandlesJSON     string   `json:"contactHandlesJson,omitempty"`
	PrefersUrgentAlarm     bool     `json:"prefersUrgentAlarm,omitempty"`
	UrgentAlarmsJSON       string   `json:"urgentAlarmsJson,omitempty"`
	UrgentAlarmsAssetURL   string   `json:"-"`
	CreationDate           int64    `json:"creationDate,omitempty"`
	LastModifiedDate       int64    `json:"lastModifiedDate,omitempty"`
	DeletedFlag            bool     `json:"deletedFlag,omitempty"`
	ResolutionTokenMapJSON string   `json:"resolutionTokenMapJson,omitempty"`
}

type ReminderAlarmDTO struct {
	RecordName                    string  `json:"recordName"`
	UUID                          string  `json:"uuid"`
	ChangeTag                     string  `json:"changeTag,omitempty"`
	ReminderRecordName            string  `json:"reminderRecordName,omitempty"`
	AlarmUID                      string  `json:"alarmUid,omitempty"`
	TriggerID                     string  `json:"triggerId,omitempty"`
	DueDateResolutionTokenAsNonce float64 `json:"dueDateResolutionTokenAsNonce,omitempty"`
	DeletedFlag                   bool    `json:"deletedFlag,omitempty"`
}

type ReminderAlarmTriggerDTO struct {
	RecordName         string  `json:"recordName"`
	UUID               string  `json:"uuid"`
	ChangeTag          string  `json:"changeTag,omitempty"`
	AlarmRecordName    string  `json:"alarmRecordName,omitempty"`
	TriggerType        string  `json:"triggerType,omitempty"` // "Date", "Location", "Vehicle"
	DateComponentsJSON string  `json:"dateComponentsJson,omitempty"`
	Year               int     `json:"year,omitempty"`
	Month              int     `json:"month,omitempty"`
	Day                int     `json:"day,omitempty"`
	Hour               int     `json:"hour,omitempty"`
	Minute             int     `json:"minute,omitempty"`
	Second             int     `json:"second,omitempty"`
	TimeZone           string  `json:"timeZone,omitempty"`
	LocationTitle      string  `json:"locationTitle,omitempty"`
	LocationAddress    string  `json:"locationAddress,omitempty"`
	LocationLat        float64 `json:"locationLat,omitempty"`
	LocationLon        float64 `json:"locationLon,omitempty"`
	LocationRadius     float64 `json:"locationRadius,omitempty"`
	Proximity          int64   `json:"proximity,omitempty"`    // 1=arrive, 2=leave
	VehicleEvent       int64   `json:"vehicleEvent,omitempty"` // 1=getting in, 2=getting out
	DeletedFlag        bool    `json:"deletedFlag,omitempty"`
}

type ReminderAttachmentDTO struct {
	RecordName         string `json:"recordName"`
	UUID               string `json:"uuid"`
	ChangeTag          string `json:"changeTag,omitempty"`
	ReminderRecordName string `json:"reminderRecordName,omitempty"`
	AttachmentType     string `json:"attachmentType,omitempty"` // "Image", "URL", ...
	FileName           string `json:"fileName,omitempty"`
	UTI                string `json:"uti,omitempty"`
	FileSize           int64  `json:"fileSize,omitempty"`
	Width              int64  `json:"width,omitempty"`
	Height             int64  `json:"height,omitempty"`
	DownloadURL        string `json:"downloadUrl,omitempty"`
	URLString          string `json:"urlString,omitempty"`
	DeletedFlag        bool   `json:"deletedFlag,omitempty"`
}

type ReminderRecurrenceRuleDTO struct {
	RecordName         string `json:"recordName"`
	UUID               string `json:"uuid"`
	ChangeTag          string `json:"changeTag,omitempty"`
	ReminderRecordName string `json:"reminderRecordName,omitempty"`
	Frequency          int64  `json:"frequency,omitempty"` // 0=daily,1=weekly,2=monthly,3=yearly
	Interval           int64  `json:"interval,omitempty"`
	EndDate            int64  `json:"endDate,omitempty"`
	OccurrenceCount    int64  `json:"occurrenceCount,omitempty"`
	FirstDayOfTheWeek  int64  `json:"firstDayOfTheWeek,omitempty"`
	DaysOfWeekJSON     string `json:"daysOfWeekJson,omitempty"`
	DaysOfMonthJSON    string `json:"daysOfMonthJson,omitempty"`
	MonthsOfYearJSON   string `json:"monthsOfYearJson,omitempty"`
	DeletedFlag        bool   `json:"deletedFlag,omitempty"`
}

type ReminderHashtagDTO struct {
	RecordName         string `json:"recordName"`
	UUID               string `json:"uuid"`
	ChangeTag          string `json:"changeTag,omitempty"`
	ReminderRecordName string `json:"reminderRecordName,omitempty"`
	Name               string `json:"name"`
	Type               int64  `json:"type,omitempty"`
	CreationDate       int64  `json:"creationDate,omitempty"`
	IsSharedToMe       bool   `json:"isSharedToMe,omitempty"`
	DeletedFlag        bool   `json:"deletedFlag,omitempty"`
}

type ReminderShareParticipantDTO struct {
	ParticipantID    string `json:"participantId,omitempty"`
	UserRecordName   string `json:"userRecordName,omitempty"`
	DisplayName      string `json:"displayName,omitempty"`
	Type             string `json:"type,omitempty"`
	Permission       string `json:"permission,omitempty"`
	AcceptanceStatus string `json:"acceptanceStatus,omitempty"`
}

type ReminderShareDTO struct {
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
	ParticipantsJSON    string `json:"participantsJson,omitempty"`
	ShortGUID           string `json:"shortGUID,omitempty"`
	ShareURL            string `json:"shareUrl,omitempty"`
	DeletedFlag         bool   `json:"deletedFlag,omitempty"`
}

type ReminderAssignmentDTO struct {
	RecordName              string `json:"recordName"`
	UUID                    string `json:"uuid"`
	ChangeTag               string `json:"changeTag,omitempty"`
	ReminderRecordName      string `json:"reminderRecordName,omitempty"`
	AssigneeParticipantID   string `json:"assigneeParticipantId,omitempty"`
	OriginatorParticipantID string `json:"originatorParticipantId,omitempty"`
	Status                  int64  `json:"status,omitempty"`
	AssignedDate            int64  `json:"assignedDate,omitempty"`
	DeletedFlag             bool   `json:"deletedFlag,omitempty"`
}

type remindersChangesResult struct {
	ResultBase
	Scope           string                      `json:"scope"`
	ZoneName        string                      `json:"zoneName"`
	SyncToken       string                      `json:"syncToken,omitempty"`
	MoreComing      bool                        `json:"moreComing"`
	Account         *ReminderAccountDTO         `json:"account,omitempty"`
	Lists           []ReminderListDTO           `json:"lists,omitempty"`
	Reminders       []ReminderItemDTO           `json:"reminders,omitempty"`
	Alarms          []ReminderAlarmDTO          `json:"alarms,omitempty"`
	AlarmTriggers   []ReminderAlarmTriggerDTO   `json:"alarmTriggers,omitempty"`
	Attachments     []ReminderAttachmentDTO     `json:"attachments,omitempty"`
	RecurrenceRules []ReminderRecurrenceRuleDTO `json:"recurrenceRules,omitempty"`
	Hashtags        []ReminderHashtagDTO        `json:"hashtags,omitempty"`
	Shares          []ReminderShareDTO          `json:"shares,omitempty"`
	Assignments     []ReminderAssignmentDTO     `json:"assignments,omitempty"`
	DeletedRecords  []string                    `json:"deletedRecords,omitempty"`
}

func (s *Session) remindersBaseURL(scope string, path string) string {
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
		remindersContainerID,
		scope,
		path,
		clientID,
		dsid,
	)
}

func normalizeRemindersZone(scope, zoneName string) string {
	if scope != "shared" && strings.TrimSpace(zoneName) == "" {
		return remindersDefaultZone
	}
	return zoneName
}

func stripReminderRecordPrefix(recordName, prefix string) string {
	if strings.HasPrefix(recordName, prefix) {
		return strings.TrimPrefix(recordName, prefix)
	}
	if idx := strings.Index(recordName, "/"); idx >= 0 && idx+1 < len(recordName) {
		return recordName[idx+1:]
	}
	return recordName
}

// CheckRemindersZone verifies whether the private Reminders CloudKit zone is accessible.
func CheckRemindersZone() string {
	return ListRemindersZones("private")
}

// ListRemindersZones lists CloudKit zones for com.apple.reminders under "private" or "shared".
func ListRemindersZones(scope string) string {
	if scope != "shared" {
		scope = "private"
	}
	s := GetSession()
	if s == nil {
		return marshalJSONString(remindersZonesListResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session"),
		})
	}
	s.mu.RLock()
	ckURL := s.CKDatabaseURL
	s.mu.RUnlock()
	if ckURL == "" {
		return marshalJSONString(remindersZonesListResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "CloudKit database URL is not set"),
		})
	}

	req, err := s.NewRequest(http.MethodPost, s.remindersBaseURL(scope, "zones/list"), "{}")
	if err != nil {
		return marshalJSONString(remindersZonesListResult{
			ResultBase: failBase(ClassifyNetErr(err), 0, err.Error()),
		})
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return marshalJSONString(remindersZonesListResult{
			ResultBase: failBase(ClassifyNetErr(err), 0, err.Error()),
		})
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return marshalJSONString(remindersZonesListResult{
			ResultBase: failBase(ErrCodeNetwork, resp.StatusCode, err.Error()),
		})
	}
	if resp.StatusCode != http.StatusOK {
		return marshalJSONString(remindersZonesListResult{
			ResultBase: failBase(ClassifyHTTPStatus(resp.StatusCode), resp.StatusCode, formatHTTPFailure("reminders zones/list", resp.StatusCode, bodyBytes)),
		})
	}

	var parsed rawCKZonesResponse
	if err := json.Unmarshal(bodyBytes, &parsed); err != nil {
		return marshalJSONString(remindersZonesListResult{
			ResultBase: failBase(ErrCodeParse, resp.StatusCode, "Failed to parse reminders zones JSON: "+err.Error()),
		})
	}

	var zones []remindersZoneDTO
	ready := scope == "shared"
	syncToken := ""
	for _, z := range parsed.Zones {
		zones = append(zones, remindersZoneDTO{
			ZoneName:        z.ZoneID.ZoneName,
			OwnerRecordName: z.ZoneID.OwnerRecordName,
			SyncToken:       z.SyncToken,
		})
		if scope == "private" && z.ZoneID.ZoneName == remindersDefaultZone {
			ready = true
			syncToken = z.SyncToken
		}
	}
	return marshalJSONString(remindersZonesListResult{
		ResultBase: okBase(),
		Ready:      ready,
		SyncToken:  syncToken,
		Zones:      zones,
	})
}

// FetchRemindersChanges performs full or incremental sync for com.apple.reminders via records/changes.
func FetchRemindersChanges(scope string, zoneName string, ownerRecordName string, syncToken string, limit int) string {
	if scope != "shared" {
		scope = "private"
	}
	zoneName = normalizeRemindersZone(scope, zoneName)
	out := remindersChangesResult{
		ResultBase: okBase(),
		Scope:      scope,
		ZoneName:   zoneName,
	}
	s := GetSession()
	if s == nil {
		out.ResultBase = failBase(ErrCodeAuthExpired, 0, "No active session")
		return marshalJSONString(out)
	}
	s.mu.RLock()
	ckURL := s.CKDatabaseURL
	s.mu.RUnlock()
	if ckURL == "" {
		out.ResultBase = failBase(ErrCodeAuthExpired, 0, "CloudKit database URL is not set")
		return marshalJSONString(out)
	}
	if limit <= 1 || limit > 200 {
		limit = 100
	}

	payload := map[string]interface{}{
		"zoneID": notesZoneIDPayload{
			ZoneName:        zoneName,
			OwnerRecordName: ownerRecordName,
		},
		"resultsLimit": limit,
	}
	if strings.TrimSpace(syncToken) != "" {
		payload["syncToken"] = syncToken
	}
	reqBytes, _ := json.Marshal(payload)

	req, err := s.NewRequest(http.MethodPost, s.remindersBaseURL(scope, "records/changes"), string(reqBytes))
	if err != nil {
		out.ResultBase = failBase(ClassifyNetErr(err), 0, err.Error())
		return marshalJSONString(out)
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		out.ResultBase = failBase(ClassifyNetErr(err), 0, err.Error())
		return marshalJSONString(out)
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		out.ResultBase = failBase(ErrCodeNetwork, resp.StatusCode, err.Error())
		return marshalJSONString(out)
	}
	if resp.StatusCode != http.StatusOK {
		out.ResultBase = failBase(ClassifyHTTPStatus(resp.StatusCode), resp.StatusCode, formatHTTPFailure("reminders records/changes", resp.StatusCode, bodyBytes))
		return marshalJSONString(out)
	}

	var parsed rawCKChangesResponse
	if err := json.Unmarshal(bodyBytes, &parsed); err != nil {
		out.ResultBase = failBase(ErrCodeParse, resp.StatusCode, "Failed to parse reminders changes JSON: "+err.Error())
		return marshalJSONString(out)
	}

	out.SyncToken = parsed.SyncToken
	out.MoreComing = parsed.MoreComing
	populateRemindersResult(&out, parsed.Records, scope, zoneName, ownerRecordName)
	hydrateUrgentAlarms(s, &out, ownerRecordName)
	return marshalJSONString(out)
}

// LookupRemindersRecords fetches specific records by recordName from com.apple.reminders.
func LookupRemindersRecords(scope string, zoneName string, ownerRecordName string, recordNamesJSON string) string {
	if scope != "shared" {
		scope = "private"
	}
	zoneName = normalizeRemindersZone(scope, zoneName)
	out := remindersChangesResult{
		ResultBase: okBase(),
		Scope:      scope,
		ZoneName:   zoneName,
	}
	s := GetSession()
	if s == nil {
		out.ResultBase = failBase(ErrCodeAuthExpired, 0, "No active session")
		return marshalJSONString(out)
	}
	var names []string
	if err := json.Unmarshal([]byte(recordNamesJSON), &names); err != nil {
		out.ResultBase = failBase(ErrCodeParse, 0, "Invalid recordNames JSON: "+err.Error())
		return marshalJSONString(out)
	}
	if len(names) == 0 {
		return marshalJSONString(out)
	}
	if len(names) > remindersMaxLookupBatch {
		names = names[:remindersMaxLookupBatch]
	}

	recordsReq := make([]map[string]string, 0, len(names))
	for _, rn := range names {
		rn = strings.TrimSpace(rn)
		if rn != "" {
			recordsReq = append(recordsReq, map[string]string{"recordName": rn})
		}
	}
	payload := map[string]interface{}{
		"zoneID": notesZoneIDPayload{
			ZoneName:        zoneName,
			OwnerRecordName: ownerRecordName,
		},
		"records": recordsReq,
	}
	reqBytes, _ := json.Marshal(payload)

	req, err := s.NewRequest(http.MethodPost, s.remindersBaseURL(scope, "records/lookup"), string(reqBytes))
	if err != nil {
		out.ResultBase = failBase(ClassifyNetErr(err), 0, err.Error())
		return marshalJSONString(out)
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		out.ResultBase = failBase(ClassifyNetErr(err), 0, err.Error())
		return marshalJSONString(out)
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		out.ResultBase = failBase(ErrCodeNetwork, resp.StatusCode, err.Error())
		return marshalJSONString(out)
	}
	if resp.StatusCode != http.StatusOK {
		out.ResultBase = failBase(ClassifyHTTPStatus(resp.StatusCode), resp.StatusCode, formatHTTPFailure("reminders records/lookup", resp.StatusCode, bodyBytes))
		return marshalJSONString(out)
	}

	var parsed struct {
		Records []rawCKRecord `json:"records"`
	}
	if err := json.Unmarshal(bodyBytes, &parsed); err != nil {
		out.ResultBase = failBase(ErrCodeParse, resp.StatusCode, "Failed to parse reminders lookup JSON: "+err.Error())
		return marshalJSONString(out)
	}

	populateRemindersResult(&out, parsed.Records, scope, zoneName, ownerRecordName)
	hydrateUrgentAlarms(s, &out, ownerRecordName)
	return marshalJSONString(out)
}

func populateRemindersResult(out *remindersChangesResult, records []rawCKRecord, scope, zoneName, ownerRecordName string) {
	for _, rec := range records {
		if rec.Deleted {
			if rec.RecordName != "" {
				out.DeletedRecords = append(out.DeletedRecords, rec.RecordName)
			}
			continue
		}
		switch rec.RecordType {
		case "Account":
			acc := parseReminderAccountRecord(rec)
			out.Account = &acc
		case "List":
			out.Lists = append(out.Lists, parseReminderListRecord(rec, scope, zoneName, ownerRecordName))
		case "Reminder":
			out.Reminders = append(out.Reminders, parseReminderItemRecord(rec, scope, zoneName, ownerRecordName))
		case "Alarm":
			out.Alarms = append(out.Alarms, parseReminderAlarmRecord(rec))
		case "AlarmTrigger":
			out.AlarmTriggers = append(out.AlarmTriggers, parseReminderAlarmTriggerRecord(rec))
		case "Attachment":
			out.Attachments = append(out.Attachments, parseReminderAttachmentRecord(rec))
		case "RecurrenceRule":
			out.RecurrenceRules = append(out.RecurrenceRules, parseReminderRecurrenceRuleRecord(rec))
		case "Hashtag":
			out.Hashtags = append(out.Hashtags, parseReminderHashtagRecord(rec))
		case "cloudkit.share":
			out.Shares = append(out.Shares, parseReminderShareRecord(rec, scope, zoneName, ownerRecordName))
		case "Assignment":
			out.Assignments = append(out.Assignments, parseReminderAssignmentRecord(rec))
		}
	}
}

func decodeStringListField(f CKField) []string {
	if len(f.Value) == 0 {
		return nil
	}
	var list []string
	if err := json.Unmarshal(f.Value, &list); err == nil {
		return list
	}
	var rawStr string
	if err := json.Unmarshal(f.Value, &rawStr); err == nil && strings.HasPrefix(strings.TrimSpace(rawStr), "[") {
		var parsed []string
		if err := json.Unmarshal([]byte(rawStr), &parsed); err == nil {
			return parsed
		}
	}
	return nil
}

func parseReminderAccountRecord(rec rawCKRecord) ReminderAccountDTO {
	f := rec.Fields
	return ReminderAccountDTO{
		RecordName:             rec.RecordName,
		ChangeTag:              rec.RecordChangeTag,
		DidChooseToMigrate:     f["DidChooseToMigrate"].AsInt64() != 0,
		DidFinishMigration:     f["DidFinishMigration"].AsInt64() != 0,
		PersonIDSalt:           f["PersonIDSalt"].AsString(),
		ResolutionTokenMapJSON: f["ResolutionTokenMap"].AsString(),
	}
}

// ComputeReminderPersonID derives Apple Reminders' per-account personID used inside
// UrgentPresentationAlarmsAsData: Base64(HMAC-SHA256(key=Base64Decode(PersonIDSalt), msg=ownerRecordName)).
func ComputeReminderPersonID(personIDSaltB64, ownerRecordName string) string {
	saltB64 := strings.TrimSpace(personIDSaltB64)
	owner := strings.TrimSpace(ownerRecordName)
	if saltB64 == "" || owner == "" {
		return ""
	}
	saltBytes, err := decodeBase64Flexible(saltB64)
	if err != nil || len(saltBytes) == 0 {
		return ""
	}
	mac := hmac.New(sha256.New, saltBytes)
	mac.Write([]byte(owner))
	return base64.StdEncoding.EncodeToString(mac.Sum(nil))
}

type urgentAlarmAccountEntry struct {
	PersonID   string  `json:"personID"`
	IsEnabled  bool    `json:"isEnabled"`
	ModifiedOn float64 `json:"modifiedOn"`
}

type urgentAlarmsPayload struct {
	Account                 []urgentAlarmAccountEntry `json:"account"`
	MinimumSupportedVersion int64                     `json:"minimumSupportedVersion"`
}

func resolveUrgentEnabledFromJSON(rawJSON string, myPersonID string) (enabled bool, found bool) {
	if strings.TrimSpace(rawJSON) == "" {
		return false, false
	}
	var p urgentAlarmsPayload
	if err := json.Unmarshal([]byte(rawJSON), &p); err != nil {
		return false, false
	}
	if strings.TrimSpace(myPersonID) != "" {
		for _, entry := range p.Account {
			if entry.PersonID == myPersonID {
				return entry.IsEnabled, true
			}
		}
		return false, true
	}
	for _, entry := range p.Account {
		if entry.IsEnabled {
			return true, true
		}
	}
	return false, len(p.Account) > 0
}

func hydrateUrgentAlarms(s *Session, out *remindersChangesResult, ownerRecordName string) {
	if s == nil || out == nil {
		return
	}
	myPersonID := ""
	if out.Account != nil && out.Account.PersonIDSalt != "" && ownerRecordName != "" {
		myPersonID = ComputeReminderPersonID(out.Account.PersonIDSalt, ownerRecordName)
	}
	for i := range out.Reminders {
		urlStr := strings.TrimSpace(out.Reminders[i].UrgentAlarmsAssetURL)
		if urlStr == "" {
			continue
		}
		dlURL := strings.ReplaceAll(urlStr, "${f}", "urgent.dat")
		req, err := http.NewRequest(http.MethodGet, dlURL, nil)
		if err != nil {
			continue
		}
		resp, err := s.Client.Do(req)
		if err != nil {
			continue
		}
		body, rerr := io.ReadAll(io.LimitReader(resp.Body, 64*1024))
		resp.Body.Close()
		if rerr != nil || resp.StatusCode != http.StatusOK || len(body) == 0 {
			continue
		}
		rawJSON := strings.TrimSpace(string(body))
		out.Reminders[i].UrgentAlarmsJSON = rawJSON
		if enabled, ok := resolveUrgentEnabledFromJSON(rawJSON, myPersonID); ok {
			out.Reminders[i].PrefersUrgentAlarm = enabled
		}
	}
}

func parseReminderColorJSON(colorJSON string) (hex string, symbolic string) {
	if strings.TrimSpace(colorJSON) == "" {
		return "", ""
	}
	var c struct {
		DAHexString         string `json:"daHexString"`
		CKSymbolicColorName string `json:"ckSymbolicColorName"`
		DASymbolicColorName string `json:"daSymbolicColorName"`
	}
	if err := json.Unmarshal([]byte(colorJSON), &c); err != nil {
		return "", ""
	}
	hex = strings.TrimSpace(c.DAHexString)
	symbolic = strings.TrimSpace(c.CKSymbolicColorName)
	if symbolic == "" {
		symbolic = strings.TrimSpace(c.DASymbolicColorName)
	}
	return hex, symbolic
}

func parseBadgeEmoji(badgeEmblem string) string {
	trimmed := strings.TrimSpace(badgeEmblem)
	if !strings.HasPrefix(trimmed, "{") {
		return ""
	}
	var obj struct {
		Emoji string `json:"Emoji"`
	}
	if err := json.Unmarshal([]byte(trimmed), &obj); err == nil {
		return strings.TrimSpace(obj.Emoji)
	}
	return ""
}

func parseReminderListRecord(rec rawCKRecord, scope, zoneName, ownerRecordName string) ReminderListDTO {
	f := rec.Fields
	colorJSON := f["Color"].AsString()
	colorHex, symColor := parseReminderColorJSON(colorJSON)
	badgeEmblem := f["BadgeEmblem"].AsString()
	badgeEmoji := parseBadgeEmoji(badgeEmblem)

	var createdMs, modMs int64
	if rec.Created != nil {
		createdMs = rec.Created.Timestamp
	}
	if rec.Modified != nil {
		modMs = rec.Modified.Timestamp
	}

	shareRecordName := ""
	if rec.Share != nil {
		shareRecordName = strings.TrimSpace(rec.Share.RecordName)
	}
	shareURL := ""
	if guid := strings.TrimSpace(rec.ShortGUID); guid != "" {
		host := strings.TrimSpace(rec.DisplayedHostname)
		if host == "" {
			host = "www.icloud.com"
		}
		shareURL = fmt.Sprintf("https://%s/reminders/%s", host, guid)
	}

	return ReminderListDTO{
		RecordName:             rec.RecordName,
		UUID:                   stripReminderRecordPrefix(rec.RecordName, "List/"),
		ChangeTag:              rec.RecordChangeTag,
		Scope:                  scope,
		ZoneName:               zoneName,
		OwnerRecordName:        ownerRecordName,
		Name:                   f["Name"].AsString(),
		ColorHex:               colorHex,
		SymbolicColor:          symColor,
		ColorJSON:              colorJSON,
		BadgeEmblem:            badgeEmblem,
		BadgeEmoji:             badgeEmoji,
		IsGroup:                f["IsGroup"].AsInt64() != 0,
		IsGroceryList:          f["ShouldCategorizeGroceryItems"].AsInt64() != 0,
		ParentListID:           f["ParentList"].AsMasterRef(),
		ReminderIDs:            decodeStringListField(f["ReminderIDs"]),
		SortingStyle:           f["SortingStyle"].AsString(),
		ShareRecordName:        shareRecordName,
		ShareURL:               shareURL,
		DeletedFlag:            f["Deleted"].AsInt64() != 0,
		ResolutionTokenMapJSON: f["ResolutionTokenMap"].AsString(),
		CreationTime:           createdMs,
		ModTime:                modMs,
	}
}

func decodeReminderTopotextField(b64 string) (plainText string, rawB64 string) {
	b64 = strings.TrimSpace(b64)
	if b64 == "" {
		return "", ""
	}
	if raw, err := extractRawTopotextBase64(b64); err == nil {
		rawB64 = raw
	}
	if doc, err := DecodeNoteTextData(b64); err == nil && doc != nil {
		return doc.PlainText, rawB64
	}
	if rawBytes, err := decodeBase64Flexible(b64); err == nil && len(rawBytes) > 0 {
		if decomp, derr := gunzipIfNeeded(rawBytes); derr == nil && len(decomp) > 0 {
			rawBytes = decomp
		}
		s := strings.TrimSpace(string(rawBytes))
		if isLikelyHumanText(s) {
			return s, rawB64
		}
	}
	return "", rawB64
}

// parseEarlyAlertDelta parses Apple ReminderKit's DueDateDeltaAlertsData JSON
// (e.g. {"dueDateDeltaAlerts":[{"dueDateDeltaUnit":0,"dueDateDeltaCount":-30}]}).
// Returns (minutesBeforeDue > 0, unit, count, rawJson).
func parseEarlyAlertDelta(rawJSON string) (minutesBefore int64, unit int64, count int64) {
	if strings.TrimSpace(rawJSON) == "" {
		return 0, 0, 0
	}
	var payload struct {
		Alerts []struct {
			Unit  int64 `json:"dueDateDeltaUnit"`
			Count int64 `json:"dueDateDeltaCount"`
		} `json:"dueDateDeltaAlerts"`
	}
	if err := json.Unmarshal([]byte(rawJSON), &payload); err != nil || len(payload.Alerts) == 0 {
		return 0, 0, 0
	}
	first := payload.Alerts[0]
	absCount := first.Count
	if absCount < 0 {
		absCount = -absCount
	}
	if absCount == 0 {
		return 0, first.Unit, first.Count
	}
	switch first.Unit {
	case 0: // minutes
		return absCount, first.Unit, first.Count
	case 1: // hours
		return absCount * 60, first.Unit, first.Count
	case 2: // days
		return absCount * 24 * 60, first.Unit, first.Count
	case 3: // weeks
		return absCount * 7 * 24 * 60, first.Unit, first.Count
	case 4: // months (approx 30 days)
		return absCount * 30 * 24 * 60, first.Unit, first.Count
	default:
		return absCount, first.Unit, first.Count
	}
}

func parseReminderItemRecord(rec rawCKRecord, scope, zoneName, ownerRecordName string) ReminderItemDTO {
	f := rec.Fields
	title, titleRawB64 := decodeReminderTopotextField(f["TitleDocument"].AsString())
	notes, notesRawB64 := decodeReminderTopotextField(f["NotesDocument"].AsString())

	listRef := f["List"].AsMasterRef()
	parentReminderRef := f["ParentReminder"].AsMasterRef()

	creationDate := f["CreationDate"].AsInt64()
	if creationDate == 0 && rec.Created != nil {
		creationDate = rec.Created.Timestamp
	}
	lastModDate := f["LastModifiedDate"].AsInt64()
	if lastModDate == 0 && rec.Modified != nil {
		lastModDate = rec.Modified.Timestamp
	}

	deltaAlertsJSON := decodeEncryptedUTF8(f["DueDateDeltaAlertsData"])
	earlyMinutes, earlyUnit, earlyCount := parseEarlyAlertDelta(deltaAlertsJSON)

	// iOS 26 / macOS 26 Urgent alarm indicator (live-verified):
	// UrgentPresentationAlarmsAsData (ASSETID JSON with per-personID isEnabled) + UrgentPresentationAlarmsChecksum.
	urgentAsset := decodeAssetWithChecksum(f["UrgentPresentationAlarmsAsData"])
	hasUrgentChecksum := strings.TrimSpace(f["UrgentPresentationAlarmsChecksum"].AsString()) != ""
	hasUrgentAsset := urgentAsset.DownloadURL != ""
	prefersUrgent := f["PrefersUrgentPresentationStyleForDateAlarms"].AsInt64() != 0 || hasUrgentChecksum || hasUrgentAsset

	return ReminderItemDTO{
		RecordName:             rec.RecordName,
		UUID:                   stripReminderRecordPrefix(rec.RecordName, "Reminder/"),
		ChangeTag:              rec.RecordChangeTag,
		Scope:                  scope,
		ZoneName:               zoneName,
		OwnerRecordName:        ownerRecordName,
		ListRecordName:         listRef,
		ParentReminderID:       parentReminderRef,
		Title:                  title,
		Notes:                  notes,
		TitleRawBase64:         titleRawB64,
		NotesRawBase64:         notesRawB64,
		Completed:              f["Completed"].AsInt64() != 0,
		CompletionDate:         f["CompletionDate"].AsInt64(),
		AllDay:                 f["AllDay"].AsInt64() != 0,
		StartDate:              f["StartDate"].AsInt64(),
		DueDate:                f["DueDate"].AsInt64(),
		TimeZone:               f["TimeZone"].AsString(),
		Flagged:                f["Flagged"].AsInt64() != 0,
		Priority:               f["Priority"].AsInt64(),
		AlarmIDs:               decodeStringListField(f["AlarmIDs"]),
		AttachmentIDs:          decodeStringListField(f["AttachmentIDs"]),
		RecurrenceRuleIDs:      decodeStringListField(f["RecurrenceRuleIDs"]),
		HashtagIDs:             decodeStringListField(f["HashtagIDs"]),
		AssignmentIDs:          decodeStringListField(f["AssignmentIDs"]),
		EarlyAlertMinutes:      earlyMinutes,
		EarlyAlertUnit:         earlyUnit,
		EarlyAlertCount:        earlyCount,
		DueDateDeltaAlertsJSON: deltaAlertsJSON,
		ContactHandlesJSON:     f["ContactHandles"].AsString(),
		PrefersUrgentAlarm:     prefersUrgent,
		UrgentAlarmsAssetURL:   urgentAsset.DownloadURL,
		CreationDate:           creationDate,
		LastModifiedDate:       lastModDate,
		DeletedFlag:            f["Deleted"].AsInt64() != 0,
		ResolutionTokenMapJSON: f["ResolutionTokenMap"].AsString(),
	}
}

func parseReminderAlarmRecord(rec rawCKRecord) ReminderAlarmDTO {
	f := rec.Fields
	return ReminderAlarmDTO{
		RecordName:                    rec.RecordName,
		UUID:                          stripReminderRecordPrefix(rec.RecordName, "Alarm/"),
		ChangeTag:                     rec.RecordChangeTag,
		ReminderRecordName:            f["Reminder"].AsMasterRef(),
		AlarmUID:                      f["AlarmUID"].AsString(),
		TriggerID:                     f["TriggerID"].AsString(),
		DueDateResolutionTokenAsNonce: fieldAsFloat64(f["DueDateResolutionTokenAsNonce"]),
		DeletedFlag:                   f["Deleted"].AsInt64() != 0,
	}
}

func parseReminderAlarmTriggerRecord(rec rawCKRecord) ReminderAlarmTriggerDTO {
	f := rec.Fields
	dto := ReminderAlarmTriggerDTO{
		RecordName:      rec.RecordName,
		UUID:            stripReminderRecordPrefix(rec.RecordName, "AlarmTrigger/"),
		ChangeTag:       rec.RecordChangeTag,
		AlarmRecordName: f["Alarm"].AsMasterRef(),
		TriggerType:     f["Type"].AsString(),
		Proximity:       f["Proximity"].AsInt64(),
		VehicleEvent:    f["Event"].AsInt64(),
		DeletedFlag:     f["Deleted"].AsInt64() != 0,
	}

	if dcStr := decodeEncryptedUTF8(f["DateComponentsData"]); dcStr != "" {
		dto.DateComponentsJSON = dcStr
		var dc struct {
			Year     int `json:"year"`
			Month    int `json:"month"`
			Day      int `json:"day"`
			Hour     int `json:"hour"`
			Minute   int `json:"minute"`
			Second   int `json:"second"`
			TimeZone struct {
				Identifier string `json:"identifier"`
			} `json:"timeZone"`
		}
		if err := json.Unmarshal([]byte(dcStr), &dc); err == nil {
			dto.Year = dc.Year
			dto.Month = dc.Month
			dto.Day = dc.Day
			dto.Hour = dc.Hour
			dto.Minute = dc.Minute
			dto.Second = dc.Second
			dto.TimeZone = dc.TimeZone.Identifier
		}
	}

	if locStr := decodeEncryptedUTF8(f["StructuredLocationData"]); locStr != "" {
		var loc struct {
			Title     string  `json:"title"`
			Address   string  `json:"address"`
			Latitude  float64 `json:"latitude"`
			Longitude float64 `json:"longitude"`
			Radius    float64 `json:"radius"`
		}
		if err := json.Unmarshal([]byte(locStr), &loc); err == nil {
			dto.LocationTitle = loc.Title
			dto.LocationAddress = loc.Address
			dto.LocationLat = loc.Latitude
			dto.LocationLon = loc.Longitude
			dto.LocationRadius = loc.Radius
		}
	}
	if dto.LocationTitle == "" {
		dto.LocationTitle = f["Title"].AsString()
	}
	if dto.LocationAddress == "" {
		dto.LocationAddress = f["Address"].AsString()
	}
	if dto.LocationLat == 0 {
		dto.LocationLat = fieldAsFloat64(f["Latitude"])
	}
	if dto.LocationLon == 0 {
		dto.LocationLon = fieldAsFloat64(f["Longitude"])
	}
	if dto.LocationRadius == 0 {
		dto.LocationRadius = fieldAsFloat64(f["Radius"])
	}

	return dto
}

func parseReminderAttachmentRecord(rec rawCKRecord) ReminderAttachmentDTO {
	f := rec.Fields
	asset := decodeAssetWithChecksum(f["FileAsset"])
	fileSize := f["FileSize"].AsInt64()
	if fileSize == 0 {
		fileSize = asset.Size
	}
	urlStr := f["URL"].AsString()
	if urlStr == "" {
		urlStr = decodeEncryptedUTF8(f["URLData"])
	}
	return ReminderAttachmentDTO{
		RecordName:         rec.RecordName,
		UUID:               stripReminderRecordPrefix(rec.RecordName, "Attachment/"),
		ChangeTag:          rec.RecordChangeTag,
		ReminderRecordName: f["Reminder"].AsMasterRef(),
		AttachmentType:     f["Type"].AsString(),
		FileName:           f["FileName"].AsString(),
		UTI:                f["UTI"].AsString(),
		FileSize:           fileSize,
		Width:              f["Width"].AsInt64(),
		Height:             f["Height"].AsInt64(),
		DownloadURL:        asset.DownloadURL,
		URLString:          urlStr,
		DeletedFlag:        f["Deleted"].AsInt64() != 0,
	}
}

func parseReminderRecurrenceRuleRecord(rec rawCKRecord) ReminderRecurrenceRuleDTO {
	f := rec.Fields
	var daysOfWeekJSON, daysOfMonthJSON, monthsOfYearJSON string
	if raw := f["DaysOfTheWeek"].Value; len(raw) > 0 {
		daysOfWeekJSON = string(raw)
	}
	if raw := f["DaysOfTheMonth"].Value; len(raw) > 0 {
		daysOfMonthJSON = string(raw)
	}
	if raw := f["MonthsOfTheYear"].Value; len(raw) > 0 {
		monthsOfYearJSON = string(raw)
	}
	return ReminderRecurrenceRuleDTO{
		RecordName:         rec.RecordName,
		UUID:               stripReminderRecordPrefix(rec.RecordName, "RecurrenceRule/"),
		ChangeTag:          rec.RecordChangeTag,
		ReminderRecordName: f["Reminder"].AsMasterRef(),
		Frequency:          f["Frequency"].AsInt64(),
		Interval:           f["Interval"].AsInt64(),
		EndDate:            f["EndDate"].AsInt64(),
		OccurrenceCount:    f["OccurrenceCount"].AsInt64(),
		FirstDayOfTheWeek:  f["FirstDayOfTheWeek"].AsInt64(),
		DaysOfWeekJSON:     daysOfWeekJSON,
		DaysOfMonthJSON:    daysOfMonthJSON,
		MonthsOfYearJSON:   monthsOfYearJSON,
		DeletedFlag:        f["Deleted"].AsInt64() != 0,
	}
}

func parseReminderHashtagRecord(rec rawCKRecord) ReminderHashtagDTO {
	f := rec.Fields
	creationDate := f["CreationDate"].AsInt64()
	if creationDate == 0 && rec.Created != nil {
		creationDate = rec.Created.Timestamp
	}
	remRef := f["Reminder"].AsMasterRef()
	isSharedToMe := false
	if remRef == "" {
		if sharedUUID := strings.TrimSpace(f["SharedToMeReminderCKIdentifier"].AsString()); sharedUUID != "" {
			if strings.HasPrefix(sharedUUID, "Reminder/") {
				remRef = sharedUUID
			} else {
				remRef = "Reminder/" + sharedUUID
			}
			isSharedToMe = true
		}
	}
	return ReminderHashtagDTO{
		RecordName:         rec.RecordName,
		UUID:               stripReminderRecordPrefix(rec.RecordName, "Hashtag/"),
		ChangeTag:          rec.RecordChangeTag,
		ReminderRecordName: remRef,
		Name:               f["Name"].AsString(),
		Type:               f["Type"].AsInt64(),
		CreationDate:       creationDate,
		IsSharedToMe:       isSharedToMe,
		DeletedFlag:        f["Deleted"].AsInt64() != 0,
	}
}

func parseReminderShareRecord(rec rawCKRecord, scope, zoneName, ownerRecordName string) ReminderShareDTO {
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
	var participants []ReminderShareParticipantDTO
	for _, p := range rec.Participants {
		name := formatShareParticipantName(p)
		if name != "" && !seenNames[name] {
			seenNames[name] = true
			participantNames = append(participantNames, name)
		}
		userRec := ""
		if p.UserIdentity != nil {
			userRec = p.UserIdentity.UserRecordName
		}
		participants = append(participants, ReminderShareParticipantDTO{
			ParticipantID:    p.ParticipantID,
			UserRecordName:   userRec,
			DisplayName:      name,
			Type:             p.Type,
			Permission:       p.Permission,
			AcceptanceStatus: p.AcceptanceStatus,
		})
	}
	participantsJSON := "[]"
	if len(participants) > 0 {
		if b, err := json.Marshal(participants); err == nil {
			participantsJSON = string(b)
		}
	}
	shortGUID := strings.TrimSpace(rec.ShortGUID)
	shareURL := ""
	if shortGUID != "" {
		host := strings.TrimSpace(rec.DisplayedHostname)
		if host == "" {
			host = "www.icloud.com"
		}
		shareURL = fmt.Sprintf("https://%s/reminders/%s", host, shortGUID)
	}
	return ReminderShareDTO{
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
		ParticipantsJSON:    participantsJSON,
		ShortGUID:           shortGUID,
		ShareURL:            shareURL,
		DeletedFlag:         rec.Deleted,
	}
}

func parseReminderAssignmentRecord(rec rawCKRecord) ReminderAssignmentDTO {
	f := rec.Fields
	remRef := f["Reminder"].AsMasterRef()
	if remRef == "" {
		if owning := strings.TrimSpace(f["OwningReminderIdentifier"].AsString()); owning != "" {
			if strings.HasPrefix(owning, "Reminder/") {
				remRef = owning
			} else {
				remRef = "Reminder/" + owning
			}
		}
	}
	return ReminderAssignmentDTO{
		RecordName:              rec.RecordName,
		UUID:                    stripReminderRecordPrefix(rec.RecordName, "Assignment/"),
		ChangeTag:               rec.RecordChangeTag,
		ReminderRecordName:      remRef,
		AssigneeParticipantID:   f["EncryptedAssigneeIdentifier"].AsString(),
		OriginatorParticipantID: f["EncryptedOriginatorIdentifier"].AsString(),
		Status:                  f["Status"].AsInt64(),
		AssignedDate:            f["AssignedDate"].AsInt64(),
		DeletedFlag:             f["Deleted"].AsInt64() != 0,
	}
}
