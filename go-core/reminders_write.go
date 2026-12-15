package icloudcore

import (
	"crypto/sha256"
	"crypto/sha512"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"os"
	"strconv"
	"strings"
	"time"
)

const cfAbsoluteTimeEpochOffset = 978307200.0 // Seconds between 1970-01-01 and 2001-01-01 (Apple CoreData / CFAbsoluteTime)

type resolutionTokenEntry struct {
	ReplicaID        string  `json:"replicaID"`
	Counter          int64   `json:"counter"`
	ModificationTime float64 `json:"modificationTime"`
}

type resolutionTokenMap struct {
	Map map[string]resolutionTokenEntry `json:"map"`
}

func parseResolutionTokenMap(raw string) resolutionTokenMap {
	res := resolutionTokenMap{Map: make(map[string]resolutionTokenEntry)}
	if strings.TrimSpace(raw) == "" {
		return res
	}
	_ = json.Unmarshal([]byte(raw), &res)
	if res.Map == nil {
		res.Map = make(map[string]resolutionTokenEntry)
	}
	return res
}

func cfAbsoluteTimeFromUnixMs(ms int64) float64 {
	return (float64(ms) / 1000.0) - cfAbsoluteTimeEpochOffset
}

func (m *resolutionTokenMap) bump(field string, nowCF float64, replicaID string) resolutionTokenEntry {
	if m.Map == nil {
		m.Map = make(map[string]resolutionTokenEntry)
	}
	if strings.TrimSpace(replicaID) == "" {
		replicaID = strings.ToUpper(newUUIDv4())
	}
	prev := m.Map[field]
	nextCounter := prev.Counter + 1
	if nextCounter < 1 {
		nextCounter = 1
	}
	nextMod := nowCF
	if nextMod <= prev.ModificationTime {
		nextMod = prev.ModificationTime + 0.001
	}
	entry := resolutionTokenEntry{
		ReplicaID:        replicaID,
		Counter:          nextCounter,
		ModificationTime: nextMod,
	}
	m.Map[field] = entry
	return entry
}

func (m *resolutionTokenMap) dueDateNonce() float64 {
	if m.Map == nil {
		return 0
	}
	tok, ok := m.Map["dueDate"]
	if !ok {
		return 0
	}
	return computeDueDateNonce(tok.Counter, tok.ModificationTime)
}

func computeDueDateNonce(counter int64, modificationTime float64) float64 {
	return float64(counter)*1e11 + modificationTime
}

func (m *resolutionTokenMap) toJSON() string {
	b, _ := json.Marshal(m)
	return string(b)
}

func encodePlainTextAsTopotext(text string, existingRawB64 string, replicaUUIDHex string) (compressedB64 string, rawB64 string, err error) {
	lines := strings.Split(text, "\n")
	paragraphs := make([]NoteParagraph, 0, len(lines))
	for _, line := range lines {
		var spans []NoteSpan
		if line != "" {
			spans = []NoteSpan{{Text: line}}
		}
		paragraphs = append(paragraphs, NoteParagraph{
			StyleType: NoteStyleBody,
			Spans:     spans,
		})
	}
	doc := &DecodedNoteDocument{
		PlainText:  text,
		Paragraphs: paragraphs,
	}
	return encodeNoteDocumentToTopotext(doc, existingRawB64, replicaUUIDHex)
}

func buildDueDateDeltaAlertsJSON(reminderUUID string, earlyMinutes int64, nowCF float64) string {
	if earlyMinutes <= 0 {
		return ""
	}
	unit := int64(0) // minutes
	count := -earlyMinutes
	switch {
	case earlyMinutes%(7*24*60) == 0:
		unit = 3
		count = -(earlyMinutes / (7 * 24 * 60))
	case earlyMinutes%(24*60) == 0:
		unit = 2
		count = -(earlyMinutes / (24 * 60))
	case earlyMinutes%60 == 0:
		unit = 1
		count = -(earlyMinutes / 60)
	}
	payload := map[string]interface{}{
		"reminderIdentifier": reminderUUID,
		"dueDateDeltaAlerts": []map[string]interface{}{
			{
				"identifier":                 strings.ToUpper(newUUIDv4()),
				"dueDateDeltaUnit":           unit,
				"dueDateDeltaCount":          count,
				"creationDate":               nowCF,
				"minimumSupportedAppVersion": 0,
			},
		},
	}
	b, _ := json.Marshal(payload)
	return string(b)
}

func buildUrgentPresentationAlarmsJSON(existingJSON string, myPersonID string, enabled bool, nowCF float64) string {
	var p urgentAlarmsPayload
	if strings.TrimSpace(existingJSON) != "" {
		_ = json.Unmarshal([]byte(existingJSON), &p)
	}
	if p.MinimumSupportedVersion == 0 {
		p.MinimumSupportedVersion = 20251103
	}
	updated := false
	for i := range p.Account {
		if p.Account[i].PersonID == myPersonID {
			p.Account[i].IsEnabled = enabled
			p.Account[i].ModifiedOn = nowCF
			updated = true
			break
		}
	}
	if !updated {
		p.Account = append(p.Account, urgentAlarmAccountEntry{
			PersonID:   myPersonID,
			IsEnabled:  enabled,
			ModifiedOn: nowCF,
		})
	}
	b, _ := json.Marshal(p)
	return string(b)
}

func uploadReminderAssetBytes(
	s *Session,
	scope, zoneName, ownerRecordName string,
	recordName, recordType, fieldName string,
	data []byte,
) (*mmcsReceipt, ResultBase) {
	sum256 := sha256.Sum256(data)
	sigB64 := base64.StdEncoding.EncodeToString(sum256[:])

	tokenPayload := map[string]interface{}{
		"zoneID": notesZoneIDPayload{
			ZoneName:        zoneName,
			OwnerRecordName: ownerRecordName,
		},
		"tokens": []map[string]interface{}{
			{
				"recordName": recordName,
				"recordType": recordType,
				"fieldName":  fieldName,
				"signature":  sigB64,
			},
		},
	}
	tokenReqBytes, _ := json.Marshal(tokenPayload)
	tReq, err := s.NewRequest(http.MethodPost, s.remindersBaseURL(scope, "assets/upload"), string(tokenReqBytes))
	if err != nil {
		return nil, failBase(ClassifyNetErr(err), 0, err.Error())
	}
	tResp, err := s.Client.Do(tReq)
	if err != nil {
		return nil, failBase(ClassifyNetErr(err), 0, err.Error())
	}
	defer tResp.Body.Close()
	s.ExtractAndSaveCookies(tResp)
	tBody, _ := io.ReadAll(tResp.Body)
	if tResp.StatusCode != http.StatusOK {
		return nil, failBase(ClassifyHTTPStatus(tResp.StatusCode), tResp.StatusCode, formatHTTPFailure("reminders assets/upload", tResp.StatusCode, tBody))
	}
	var tokenResp struct {
		Tokens []struct {
			URL string `json:"url"`
		} `json:"tokens"`
	}
	if err := json.Unmarshal(tBody, &tokenResp); err != nil || len(tokenResp.Tokens) == 0 || tokenResp.Tokens[0].URL == "" {
		return nil, failBase(ErrCodeParse, tResp.StatusCode, "Missing upload URL in assets/upload response")
	}

	tmpFile, err := os.CreateTemp("", "rem_urgent_*.json")
	if err != nil {
		return nil, failBase(ErrCodeUnknown, 0, err.Error())
	}
	tmpPath := tmpFile.Name()
	defer os.Remove(tmpPath)
	if _, err := tmpFile.Write(data); err != nil {
		tmpFile.Close()
		return nil, failBase(ErrCodeUnknown, 0, err.Error())
	}
	receipt, err := uploadFileToUrl(tmpFile, int64(len(data)), tokenResp.Tokens[0].URL)
	tmpFile.Close()
	if err != nil {
		return nil, failBase(ClassifyNetErr(err), 0, "MMCS urgent asset upload failed: "+err.Error())
	}
	return receipt, okBase()
}

func doRemindersModify(s *Session, scope, zoneName, ownerRecordName string, atomic bool, operations []map[string]interface{}) (rawModifyResponse, ResultBase) {
	if scope != "shared" {
		scope = "private"
	} else {
		// CloudKit shared zones advertise atomic=false; sending atomic=true fails on shared DBs.
		atomic = false
	}
	zoneName = normalizeRemindersZone(scope, zoneName)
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

	req, err := s.NewRequest(http.MethodPost, s.remindersBaseURL(scope, "records/modify"), string(reqBytes))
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
		return parsed, failBase(code, resp.StatusCode, formatHTTPFailure("reminders records/modify", resp.StatusCode, bodyBytes))
	}

	if secCode, reason := firstServerRecordError(parsed); secCode != "" {
		code := classifyCKServerErrorCode(secCode, ErrCodeUnknown)
		return parsed, failBase(code, resp.StatusCode, fmt.Sprintf("%s: %s", secCode, reason))
	}

	return parsed, okBase()
}

type reminderWriteResult struct {
	ResultBase
	Reminder       *ReminderItemDTO           `json:"reminder,omitempty"`
	Alarm          *ReminderAlarmDTO          `json:"alarm,omitempty"`
	AlarmTrigger   *ReminderAlarmTriggerDTO   `json:"alarmTrigger,omitempty"`
	RecurrenceRule *ReminderRecurrenceRuleDTO `json:"recurrenceRule,omitempty"`
	URLAttachment  *ReminderAttachmentDTO     `json:"urlAttachment,omitempty"`
	Hashtags       []ReminderHashtagDTO       `json:"hashtags,omitempty"`
	Assignment     *ReminderAssignmentDTO     `json:"assignment,omitempty"`
	List           *ReminderListDTO           `json:"list,omitempty"`
	Deleted        bool                       `json:"deleted,omitempty"`
}

type reminderListWriteResult struct {
	ResultBase
	List    *ReminderListDTO `json:"list,omitempty"`
	Deleted bool             `json:"deleted,omitempty"`
}

type reminderUploadAttachmentResult struct {
	ResultBase
	Attachment *ReminderAttachmentDTO `json:"attachment,omitempty"`
	Reminder   *ReminderItemDTO       `json:"reminder,omitempty"`
}

func remindersRefField(recordName string, zoneName string, ownerRecordName string) map[string]interface{} {
	ref := map[string]interface{}{
		"recordName": recordName,
		"action":     "VALIDATE",
	}
	if zoneName != "" {
		zid := map[string]interface{}{
			"zoneName": zoneName,
			"zoneType": "REGULAR_CUSTOM_ZONE",
		}
		if ownerRecordName != "" {
			zid["ownerRecordName"] = ownerRecordName
		}
		ref["zoneID"] = zid
	}
	return map[string]interface{}{"value": ref}
}

func buildDateComponentsJSON(year, month, day, hour, minute, second int, tz string, allDay bool) string {
	m := map[string]interface{}{
		"era":   1,
		"year":  year,
		"month": month,
		"day":   day,
	}
	if !allDay {
		m["hour"] = hour
		m["minute"] = minute
		m["second"] = second
		if strings.TrimSpace(tz) != "" {
			m["timeZone"] = map[string]string{"identifier": tz}
		}
	}
	b, _ := json.Marshal(m)
	return string(b)
}

func buildAppleColorJSON(hexStr string, symbolic string) string {
	h := strings.TrimPrefix(strings.TrimSpace(hexStr), "#")
	if len(h) == 8 {
		if strings.HasSuffix(strings.ToUpper(h), "FF") {
			h = h[:6]
		} else {
			h = h[2:]
		}
	}
	if len(h) != 6 {
		h = "007AFF"
	}
	rVal, _ := strconv.ParseUint(h[0:2], 16, 8)
	gVal, _ := strconv.ParseUint(h[2:4], 16, 8)
	bVal, _ := strconv.ParseUint(h[4:6], 16, 8)
	if strings.TrimSpace(symbolic) == "" {
		symbolic = "custom"
	}
	payload := map[string]interface{}{
		"red":                 math.Round((float64(rVal)/255.0)*1e6) / 1e6,
		"green":               math.Round((float64(gVal)/255.0)*1e6) / 1e6,
		"blue":                math.Round((float64(bVal)/255.0)*1e6) / 1e6,
		"alpha":               1,
		"colorRGBSpace":       2,
		"daHexString":         "#" + strings.ToUpper(h),
		"ckSymbolicColorName": symbolic,
		"daSymbolicColorName": symbolic,
	}
	b, _ := json.Marshal(payload)
	return string(b)
}

type existingHashtagRef struct {
	RecordName string `json:"recordName"`
	UUID       string `json:"uuid"`
	ChangeTag  string `json:"changeTag"`
	Name       string `json:"name"`
}

// SaveReminder creates or updates a Reminder record on CloudKit along with optional
// Alarm / AlarmTrigger / RecurrenceRule / URL Attachment / Hashtags / Early Alert / Subtask parent.
func SaveReminder(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		RecordName                 string               `json:"recordName"`
		ChangeTag                  string               `json:"changeTag"`
		ListRecordName             string               `json:"listRecordName"`
		ParentReminderID           string               `json:"parentReminderId"`
		Title                      string               `json:"title"`
		Notes                      string               `json:"notes"`
		ExistingTitleRawB64        string               `json:"existingTitleRawB64"`
		ExistingNotesRawB64        string               `json:"existingNotesRawB64"`
		Completed                  bool                 `json:"completed"`
		CompletionDate             int64                `json:"completionDate"`
		AllDay                     bool                 `json:"allDay"`
		HasDueDate                 bool                 `json:"hasDueDate"`
		DueDate                    int64                `json:"dueDate"`
		DueYear                    int                  `json:"dueYear"`
		DueMonth                   int                  `json:"dueMonth"`
		DueDay                     int                  `json:"dueDay"`
		DueHour                    int                  `json:"dueHour"`
		DueMinute                  int                  `json:"dueMinute"`
		TimeZone                   string               `json:"timeZone"`
		Flagged                    bool                 `json:"flagged"`
		Priority                   int64                `json:"priority"`
		EarlyAlertMinutes          int64                `json:"earlyAlertMinutes"`
		ExistingAlarmRecord        string               `json:"existingAlarmRecordName"`
		ExistingAlarmChangeTag     string               `json:"existingAlarmChangeTag"`
		ExistingTriggerRecord      string               `json:"existingTriggerRecordName"`
		ExistingTriggerTag         string               `json:"existingTriggerChangeTag"`
		ExistingOtherAlarmIDs      []string             `json:"existingOtherAlarmIds"`
		ExistingAttachmentIDs      []string             `json:"existingAttachmentIds"`
		URLString                  string               `json:"urlString"`
		ExistingURLAttRecordName   string               `json:"existingUrlAttachmentRecordName"`
		ExistingURLAttChangeTag    string               `json:"existingUrlAttachmentChangeTag"`
		HashtagNames               []string             `json:"hashtagNames"`
		ExistingHashtags           []existingHashtagRef `json:"existingHashtags"`
		ManageHashtags             bool                 `json:"manageHashtags"`
		PrivateOwnerRecordName     string               `json:"privateOwnerRecordName"`
		ManageAssignment           bool                 `json:"manageAssignment"`
		AssigneeParticipantID      string               `json:"assigneeParticipantId"`
		OriginatorParticipantID    string               `json:"originatorParticipantId"`
		ExistingAssignmentRecName  string               `json:"existingAssignmentRecordName"`
		ExistingAssignmentTag      string               `json:"existingAssignmentChangeTag"`
		ExistingAssignmentIDs      []string             `json:"existingAssignmentIds"`
		ManageUrgent               bool                 `json:"manageUrgent"`
		UrgentEnabled              bool                 `json:"urgentEnabled"`
		ExistingUrgentAlarmsJSON   string               `json:"existingUrgentAlarmsJson"`
		MyPersonID                 string               `json:"myPersonId"`
		ExistingRecurrenceIDs      []string             `json:"existingRecurrenceIds"`
		HasRecurrence              bool                 `json:"hasRecurrence"`
		RecurrenceFrequency        int64                `json:"recurrenceFrequency"`
		RecurrenceInterval         int64                `json:"recurrenceInterval"`
		RecurrenceEndDate          int64                `json:"recurrenceEndDate"`
		ExistingRuleRecordName     string               `json:"existingRuleRecordName"`
		ExistingRuleChangeTag      string               `json:"existingRuleChangeTag"`
		ExistingResolutionMap      string               `json:"existingResolutionTokenMapJson"`
		ReplicaUUID                string               `json:"replicaUuid"`
		ListChangeTag              string               `json:"listChangeTag"`
		ListReminderIDs            []string             `json:"listReminderIds"`
		ListResolutionMap          string               `json:"listResolutionTokenMapJson"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.ListRecordName) == "" {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeParse, 0, "listRecordName is required")})
	}
	if !strings.HasPrefix(in.ListRecordName, "List/") {
		in.ListRecordName = "List/" + strings.TrimSpace(in.ListRecordName)
	}
	if parentTrimmed := strings.TrimSpace(in.ParentReminderID); parentTrimmed != "" {
		if !strings.HasPrefix(parentTrimmed, "Reminder/") {
			in.ParentReminderID = "Reminder/" + parentTrimmed
		} else {
			in.ParentReminderID = parentTrimmed
		}
	}

	zoneName = normalizeRemindersZone(scope, zoneName)
	isCreate := strings.TrimSpace(in.ChangeTag) == ""
	remUUID := ""
	if strings.TrimSpace(in.RecordName) == "" {
		remUUID = strings.ToUpper(newUUIDv4())
		in.RecordName = "Reminder/" + remUUID
	} else {
		remUUID = stripReminderRecordPrefix(in.RecordName, "Reminder/")
	}

	nowMs := time.Now().UnixMilli()
	nowCF := cfAbsoluteTimeFromUnixMs(nowMs)
	replicaID := strings.ToUpper(strings.TrimSpace(in.ReplicaUUID))
	if replicaID == "" {
		replicaID = strings.ToUpper(newUUIDv4())
	}

	titleEncB64, titleRawB64, err := encodePlainTextAsTopotext(in.Title, in.ExistingTitleRawB64, replicaID)
	if err != nil {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeParse, 0, "encode title topotext: "+err.Error())})
	}
	var notesEncB64, notesRawB64 string
	if in.Notes != "" || in.ExistingNotesRawB64 != "" {
		notesEncB64, notesRawB64, err = encodePlainTextAsTopotext(in.Notes, in.ExistingNotesRawB64, replicaID)
		if err != nil {
			return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeParse, 0, "encode notes topotext: "+err.Error())})
		}
	}

	rtm := parseResolutionTokenMap(in.ExistingResolutionMap)
	if isCreate {
		rtm.bump("creationDate", nowCF, replicaID)
		rtm.bump("minimumSupportedVersion", nowCF, replicaID)
	}
	rtm.bump("titleDocument", nowCF, replicaID)
	rtm.bump("notesDocument", nowCF, replicaID)
	rtm.bump("list", nowCF, replicaID)
	rtm.bump("completed", nowCF, replicaID)
	rtm.bump("completionDate", nowCF, replicaID)
	rtm.bump("flagged", nowCF, replicaID)
	rtm.bump("priority", nowCF, replicaID)
	rtm.bump("allDay", nowCF, replicaID)
	rtm.bump("dueDate", nowCF, replicaID)
	rtm.bump("timeZone", nowCF, replicaID)
	rtm.bump("lastModifiedDate", nowCF, replicaID)
	if strings.TrimSpace(in.ParentReminderID) != "" {
		rtm.bump("parentReminder", nowCF, replicaID)
	}
	if in.HasRecurrence || len(in.ExistingRecurrenceIDs) > 0 {
		rtm.bump("recurrenceRuleIDs", nowCF, replicaID)
	}
	if in.EarlyAlertMinutes > 0 || !isCreate {
		rtm.bump("dueDateDeltaAlertsData", nowCF, replicaID)
	}
	var urgentWrittenJSON string
	var urgentAssetReceipt *mmcsReceipt
	var urgentChecksumHex string
	if in.ManageUrgent && strings.TrimSpace(in.MyPersonID) != "" {
		effectiveUrgent := in.UrgentEnabled && in.HasDueDate && !in.AllDay
		urgentWrittenJSON = buildUrgentPresentationAlarmsJSON(in.ExistingUrgentAlarmsJSON, strings.TrimSpace(in.MyPersonID), effectiveUrgent, nowCF)
		urgentBytes := []byte(urgentWrittenJSON)
		sum512 := sha512.Sum512(urgentBytes)
		urgentChecksumHex = hex.EncodeToString(sum512[:])
		receipt, upBase := uploadReminderAssetBytes(s, scope, zoneName, ownerRecordName, in.RecordName, "Reminder", "UrgentPresentationAlarmsAsData", urgentBytes)
		if !upBase.Success {
			return marshalJSONString(reminderWriteResult{ResultBase: upBase})
		}
		urgentAssetReceipt = receipt
		rtm.bump("urgentPresentationAlarmsChecksum", nowCF, replicaID)
	}

	completedInt := int64(0)
	if in.Completed {
		completedInt = 1
	}
	allDayInt := int64(0)
	if in.AllDay {
		allDayInt = 1
	}
	flaggedInt := int64(0)
	if in.Flagged {
		flaggedInt = 1
	}

	var operations []map[string]interface{}
	var alarmIDs []string
	alarmIDs = append(alarmIDs, in.ExistingOtherAlarmIDs...)
	wantAlarm := in.HasDueDate && !in.AllDay && in.DueYear > 0

	if wantAlarm {
		alarmUUID := strings.ToUpper(newUUIDv4())
		alarmOp := "create"
		if strings.TrimSpace(in.ExistingAlarmRecord) != "" && strings.TrimSpace(in.ExistingAlarmChangeTag) != "" {
			alarmUUID = stripReminderRecordPrefix(in.ExistingAlarmRecord, "Alarm/")
			alarmOp = "update"
		}
		triggerUUID := strings.ToUpper(newUUIDv4())
		triggerOp := "create"
		if strings.TrimSpace(in.ExistingTriggerRecord) != "" && strings.TrimSpace(in.ExistingTriggerTag) != "" {
			triggerUUID = stripReminderRecordPrefix(in.ExistingTriggerRecord, "AlarmTrigger/")
			triggerOp = "update"
		}
		alarmIDs = append([]string{alarmUUID}, in.ExistingOtherAlarmIDs...)

		alarmRecName := "Alarm/" + alarmUUID
		triggerRecName := "AlarmTrigger/" + triggerUUID

		alarmRec := map[string]interface{}{
			"recordName": alarmRecName,
			"recordType": "Alarm",
			"parent":     map[string]string{"recordName": in.RecordName},
			"fields": map[string]interface{}{
				"AlarmUID":                      map[string]interface{}{"value": alarmUUID},
				"Deleted":                       map[string]interface{}{"value": int64(0)},
				"DueDateResolutionTokenAsNonce": map[string]interface{}{"value": rtm.dueDateNonce()},
				"Imported":                      map[string]interface{}{"value": int64(0)},
				"Reminder":                      remindersRefField(in.RecordName, zoneName, ownerRecordName),
				"TriggerID":                     map[string]interface{}{"value": triggerUUID},
			},
		}
		if alarmOp == "update" {
			alarmRec["recordChangeTag"] = in.ExistingAlarmChangeTag
		}

		dcJSON := buildDateComponentsJSON(in.DueYear, in.DueMonth, in.DueDay, in.DueHour, in.DueMinute, 0, in.TimeZone, false)
		triggerRec := map[string]interface{}{
			"recordName": triggerRecName,
			"recordType": "AlarmTrigger",
			"parent":     map[string]string{"recordName": alarmRecName},
			"fields": map[string]interface{}{
				"Alarm":              remindersRefField(alarmRecName, zoneName, ownerRecordName),
				"DateComponentsData": encodeUTF8ToB64Field(dcJSON),
				"Deleted":            map[string]interface{}{"value": int64(0)},
				"Imported":           map[string]interface{}{"value": int64(0)},
				"Type":               map[string]interface{}{"value": "Date"},
			},
		}
		if triggerOp == "update" {
			triggerRec["recordChangeTag"] = in.ExistingTriggerTag
		}

		operations = append(operations,
			map[string]interface{}{"operationType": alarmOp, "record": alarmRec},
			map[string]interface{}{"operationType": triggerOp, "record": triggerRec},
		)
	} else if strings.TrimSpace(in.ExistingAlarmRecord) != "" && strings.TrimSpace(in.ExistingAlarmChangeTag) != "" {
		operations = append(operations, map[string]interface{}{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordName":      in.ExistingAlarmRecord,
				"recordType":      "Alarm",
				"recordChangeTag": in.ExistingAlarmChangeTag,
				"fields": map[string]interface{}{
					"Deleted": map[string]interface{}{"value": int64(1)},
				},
			},
		})
		if strings.TrimSpace(in.ExistingTriggerRecord) != "" && strings.TrimSpace(in.ExistingTriggerTag) != "" {
			operations = append(operations, map[string]interface{}{
				"operationType": "update",
				"record": map[string]interface{}{
					"recordName":      in.ExistingTriggerRecord,
					"recordType":      "AlarmTrigger",
					"recordChangeTag": in.ExistingTriggerTag,
					"fields": map[string]interface{}{
						"Deleted": map[string]interface{}{"value": int64(1)},
					},
				},
			})
		}
	}

	// RecurrenceRule (supports Frequency, Interval, EndDate)
	var recurrenceIDs []string
	if in.HasRecurrence && in.HasDueDate {
		ruleUUID := strings.ToUpper(newUUIDv4())
		ruleOp := "create"
		if strings.TrimSpace(in.ExistingRuleRecordName) != "" && strings.TrimSpace(in.ExistingRuleChangeTag) != "" {
			ruleUUID = stripReminderRecordPrefix(in.ExistingRuleRecordName, "RecurrenceRule/")
			ruleOp = "update"
		}
		interval := in.RecurrenceInterval
		if interval < 1 {
			interval = 1
		}
		ruleRecName := "RecurrenceRule/" + ruleUUID
		ruleFields := map[string]interface{}{
			"Deleted":           map[string]interface{}{"value": int64(0)},
			"Imported":          map[string]interface{}{"value": int64(0)},
			"FirstDayOfTheWeek": map[string]interface{}{"value": int64(0)},
			"OccurrenceCount":   map[string]interface{}{"value": int64(0)},
			"Frequency":         map[string]interface{}{"value": in.RecurrenceFrequency},
			"Interval":          map[string]interface{}{"value": interval},
			"Reminder":          remindersRefField(in.RecordName, zoneName, ownerRecordName),
		}
		if in.RecurrenceEndDate > 0 {
			ruleFields["EndDate"] = map[string]interface{}{"value": in.RecurrenceEndDate}
		}
		ruleRec := map[string]interface{}{
			"recordName": ruleRecName,
			"recordType": "RecurrenceRule",
			"parent":     map[string]string{"recordName": in.RecordName},
			"fields":     ruleFields,
		}
		if ruleOp == "update" {
			ruleRec["recordChangeTag"] = in.ExistingRuleChangeTag
		}
		recurrenceIDs = []string{ruleUUID}
		operations = append(operations, map[string]interface{}{"operationType": ruleOp, "record": ruleRec})
	} else if strings.TrimSpace(in.ExistingRuleRecordName) != "" && strings.TrimSpace(in.ExistingRuleChangeTag) != "" {
		operations = append(operations, map[string]interface{}{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordName":      in.ExistingRuleRecordName,
				"recordType":      "RecurrenceRule",
				"recordChangeTag": in.ExistingRuleChangeTag,
				"fields": map[string]interface{}{
					"Deleted": map[string]interface{}{"value": int64(1)},
				},
			},
		})
	} else {
		recurrenceIDs = in.ExistingRecurrenceIDs
	}

	// URL Attachment (Type="URL", UTI="public.url")
	attachmentIDs := append([]string{}, in.ExistingAttachmentIDs...)
	trimmedURL := strings.TrimSpace(in.URLString)
	existingURLAttUUID := ""
	if strings.TrimSpace(in.ExistingURLAttRecordName) != "" {
		existingURLAttUUID = stripReminderRecordPrefix(in.ExistingURLAttRecordName, "Attachment/")
	}
	if trimmedURL != "" {
		urlAttUUID := strings.ToUpper(newUUIDv4())
		urlAttOp := "create"
		if existingURLAttUUID != "" && strings.TrimSpace(in.ExistingURLAttChangeTag) != "" {
			urlAttUUID = existingURLAttUUID
			urlAttOp = "update"
		}
		urlAttRec := map[string]interface{}{
			"recordName": "Attachment/" + urlAttUUID,
			"recordType": "Attachment",
			"parent":     map[string]string{"recordName": in.RecordName},
			"fields": map[string]interface{}{
				"Deleted":  map[string]interface{}{"value": int64(0)},
				"Imported": map[string]interface{}{"value": int64(0)},
				"Type":     map[string]interface{}{"value": "URL"},
				"UTI":      map[string]interface{}{"value": "public.url"},
				"URL":      map[string]interface{}{"value": trimmedURL},
				"Reminder": remindersRefField(in.RecordName, zoneName, ownerRecordName),
			},
		}
		if urlAttOp == "update" {
			urlAttRec["recordChangeTag"] = in.ExistingURLAttChangeTag
		}
		operations = append(operations, map[string]interface{}{"operationType": urlAttOp, "record": urlAttRec})
		found := false
		for _, id := range attachmentIDs {
			if strings.EqualFold(id, urlAttUUID) {
				found = true
				break
			}
		}
		if !found {
			attachmentIDs = append(attachmentIDs, urlAttUUID)
		}
	} else if existingURLAttUUID != "" && strings.TrimSpace(in.ExistingURLAttChangeTag) != "" {
		operations = append(operations, map[string]interface{}{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordName":      in.ExistingURLAttRecordName,
				"recordType":      "Attachment",
				"recordChangeTag": in.ExistingURLAttChangeTag,
				"fields": map[string]interface{}{
					"Deleted": map[string]interface{}{"value": int64(1)},
				},
			},
		})
		filtered := attachmentIDs[:0]
		for _, id := range attachmentIDs {
			if !strings.EqualFold(id, existingURLAttUUID) {
				filtered = append(filtered, id)
			}
		}
		attachmentIDs = filtered
	}

	// Hashtags:
	// - Private reminders store Hashtag in the same private zone with Reminder REFERENCE + Reminder.HashtagIDs.
	// - Shared reminders store personal Hashtags in the user's PRIVATE Reminders zone with
	//   SharedToMeReminderCKIdentifier = <remUUID> (live-verified).
	var finalHashtagIDs []string
	var sharedPrivateHashtagOps []map[string]interface{}
	if in.ManageHashtags {
		desiredClean := make([]string, 0, len(in.HashtagNames))
		seenDesired := map[string]bool{}
		for _, rawTag := range in.HashtagNames {
			clean := strings.TrimSpace(strings.TrimPrefix(strings.TrimSpace(rawTag), "#"))
			if clean == "" {
				continue
			}
			key := strings.ToLower(clean)
			if !seenDesired[key] {
				seenDesired[key] = true
				desiredClean = append(desiredClean, clean)
			}
		}
		existingByLower := map[string]existingHashtagRef{}
		for _, eh := range in.ExistingHashtags {
			existingByLower[strings.ToLower(strings.TrimSpace(eh.Name))] = eh
		}
		keptUUIDs := map[string]bool{}
		for _, name := range desiredClean {
			if eh, ok := existingByLower[strings.ToLower(name)]; ok && eh.UUID != "" {
				finalHashtagIDs = append(finalHashtagIDs, eh.UUID)
				keptUUIDs[strings.ToUpper(eh.UUID)] = true
			} else {
				tagUUID := strings.ToUpper(newUUIDv4())
				finalHashtagIDs = append(finalHashtagIDs, tagUUID)
				tagFields := map[string]interface{}{
					"CreationDate": map[string]interface{}{"value": nowMs},
					"Deleted":      map[string]interface{}{"value": int64(0)},
					"Imported":     map[string]interface{}{"value": int64(0)},
					"Name":         map[string]interface{}{"value": name},
					"Type":         map[string]interface{}{"value": int64(0)},
				}
				if scope == "shared" {
					tagFields["SharedToMeReminderCKIdentifier"] = map[string]interface{}{"value": remUUID}
				} else {
					tagFields["Reminder"] = remindersRefField(in.RecordName, zoneName, ownerRecordName)
				}
				tagOp := map[string]interface{}{
					"operationType": "create",
					"record": map[string]interface{}{
						"recordName": "Hashtag/" + tagUUID,
						"recordType": "Hashtag",
						"fields":     tagFields,
					},
				}
				if scope == "shared" {
					sharedPrivateHashtagOps = append(sharedPrivateHashtagOps, tagOp)
				} else {
					operations = append(operations, tagOp)
				}
			}
		}
		for _, eh := range in.ExistingHashtags {
			if !keptUUIDs[strings.ToUpper(eh.UUID)] && strings.TrimSpace(eh.RecordName) != "" && strings.TrimSpace(eh.ChangeTag) != "" {
				delOp := map[string]interface{}{
					"operationType": "update",
					"record": map[string]interface{}{
						"recordName":      eh.RecordName,
						"recordType":      "Hashtag",
						"recordChangeTag": eh.ChangeTag,
						"fields": map[string]interface{}{
							"Deleted": map[string]interface{}{"value": int64(1)},
						},
					},
				}
				if scope == "shared" {
					sharedPrivateHashtagOps = append(sharedPrivateHashtagOps, delOp)
				} else {
					operations = append(operations, delOp)
				}
			}
		}
	}

	// Assignment (for shared list reminders)
	assignmentIDs := append([]string{}, in.ExistingAssignmentIDs...)
	if in.ManageAssignment {
		assignee := strings.TrimSpace(in.AssigneeParticipantID)
		originator := strings.TrimSpace(in.OriginatorParticipantID)
		if originator == "" {
			originator = assignee
		}
		if assignee != "" {
			assignUUID := strings.ToUpper(newUUIDv4())
			assignOp := "create"
			if strings.TrimSpace(in.ExistingAssignmentRecName) != "" && strings.TrimSpace(in.ExistingAssignmentTag) != "" {
				assignUUID = stripReminderRecordPrefix(in.ExistingAssignmentRecName, "Assignment/")
				assignOp = "update"
			}
			assignRec := map[string]interface{}{
				"recordName": "Assignment/" + assignUUID,
				"recordType": "Assignment",
				"parent":     map[string]string{"recordName": in.RecordName},
				"fields": map[string]interface{}{
					"AssignedDate":                  map[string]interface{}{"value": nowMs},
					"Deleted":                       map[string]interface{}{"value": int64(0)},
					"EncryptedAssigneeIdentifier":   map[string]interface{}{"value": assignee},
					"EncryptedOriginatorIdentifier": map[string]interface{}{"value": originator},
					"Imported":                      map[string]interface{}{"value": int64(0)},
					"OwningReminderIdentifier":      map[string]interface{}{"value": remUUID},
					"Reminder":                      remindersRefField(in.RecordName, zoneName, ownerRecordName),
					"Status":                        map[string]interface{}{"value": int64(1)},
				},
			}
			if assignOp == "update" {
				assignRec["recordChangeTag"] = in.ExistingAssignmentTag
			}
			operations = append(operations, map[string]interface{}{"operationType": assignOp, "record": assignRec})
			assignmentIDs = []string{assignUUID}
		} else {
			if strings.TrimSpace(in.ExistingAssignmentRecName) != "" && strings.TrimSpace(in.ExistingAssignmentTag) != "" {
				operations = append(operations, map[string]interface{}{
					"operationType": "update",
					"record": map[string]interface{}{
						"recordName":      in.ExistingAssignmentRecName,
						"recordType":      "Assignment",
						"recordChangeTag": in.ExistingAssignmentTag,
						"fields": map[string]interface{}{
							"Deleted": map[string]interface{}{"value": int64(1)},
						},
					},
				})
			}
			assignmentIDs = nil
		}
	}

	fields := map[string]interface{}{
		"TitleDocument":      map[string]interface{}{"value": titleEncB64},
		"List":               remindersRefField(in.ListRecordName, zoneName, ownerRecordName),
		"Completed":          map[string]interface{}{"value": completedInt},
		"AllDay":             map[string]interface{}{"value": allDayInt},
		"Flagged":            map[string]interface{}{"value": flaggedInt},
		"Priority":           map[string]interface{}{"value": in.Priority},
		"Deleted":            map[string]interface{}{"value": int64(0)},
		"Imported":           map[string]interface{}{"value": int64(0)},
		"LastModifiedDate":   map[string]interface{}{"value": nowMs},
		"TimeZone":           map[string]interface{}{"value": in.TimeZone},
		"ResolutionTokenMap": map[string]interface{}{"value": rtm.toJSON()},
	}
	if isCreate {
		fields["CreationDate"] = map[string]interface{}{"value": nowMs}
	}
	if notesEncB64 != "" {
		fields["NotesDocument"] = map[string]interface{}{"value": notesEncB64}
	}
	if in.Completed {
		compMs := in.CompletionDate
		if compMs <= 0 {
			compMs = nowMs
		}
		fields["CompletionDate"] = map[string]interface{}{"value": compMs}
	}
	if in.HasDueDate && in.DueDate > 0 {
		fields["DueDate"] = map[string]interface{}{"value": in.DueDate}
		fields["StartDate"] = map[string]interface{}{"value": in.DueDate}
		if in.EarlyAlertMinutes > 0 {
			deltaJSON := buildDueDateDeltaAlertsJSON(remUUID, in.EarlyAlertMinutes, nowCF)
			fields["DueDateDeltaAlertsData"] = encodeUTF8ToB64Field(deltaJSON)
		}
	}
	if len(alarmIDs) > 0 {
		fields["AlarmIDs"] = map[string]interface{}{"value": alarmIDs}
	} else if !isCreate {
		fields["AlarmIDs"] = map[string]interface{}{"value": []string{}}
	}
	if len(attachmentIDs) > 0 {
		fields["AttachmentIDs"] = map[string]interface{}{"value": attachmentIDs}
	} else if !isCreate {
		fields["AttachmentIDs"] = map[string]interface{}{"value": []string{}}
	}
	if len(recurrenceIDs) > 0 {
		fields["RecurrenceRuleIDs"] = map[string]interface{}{"value": recurrenceIDs}
	} else if !isCreate {
		fields["RecurrenceRuleIDs"] = map[string]interface{}{"value": []string{}}
	}
	if in.ManageHashtags && scope != "shared" {
		if len(finalHashtagIDs) > 0 {
			fields["HashtagIDs"] = map[string]interface{}{"value": finalHashtagIDs}
		} else if !isCreate {
			fields["HashtagIDs"] = map[string]interface{}{"value": []string{}}
		}
	}
	if in.ManageAssignment || len(assignmentIDs) > 0 {
		if len(assignmentIDs) > 0 {
			fields["AssignmentIDs"] = map[string]interface{}{"value": assignmentIDs}
		} else if !isCreate {
			fields["AssignmentIDs"] = map[string]interface{}{"value": []string{}}
		}
	}
	if strings.TrimSpace(in.ParentReminderID) != "" {
		fields["ParentReminder"] = remindersRefField(in.ParentReminderID, zoneName, ownerRecordName)
	}
	if urgentAssetReceipt != nil && urgentChecksumHex != "" {
		fields["UrgentPresentationAlarmsAsData"] = map[string]interface{}{"value": urgentAssetReceipt}
		fields["UrgentPresentationAlarmsChecksum"] = map[string]interface{}{"value": urgentChecksumHex}
	}

	remOp := "update"
	if isCreate {
		remOp = "create"
	}
	remRec := map[string]interface{}{
		"recordName": in.RecordName,
		"recordType": "Reminder",
		"parent":     map[string]string{"recordName": in.ListRecordName},
		"fields":     fields,
	}
	if !isCreate {
		remRec["recordChangeTag"] = in.ChangeTag
	}

	allOps := make([]map[string]interface{}, 0, len(operations)+2)
	allOps = append(allOps, map[string]interface{}{"operationType": remOp, "record": remRec})
	allOps = append(allOps, operations...)

	if isCreate && strings.TrimSpace(in.ListChangeTag) != "" {
		nextIDs := append([]string{}, in.ListReminderIDs...)
		found := false
		for _, id := range nextIDs {
			if strings.EqualFold(id, remUUID) {
				found = true
				break
			}
		}
		if !found {
			nextIDs = append(nextIDs, remUUID)
		}
		idsBytes, _ := json.Marshal(nextIDs)
		listRtm := parseResolutionTokenMap(in.ListResolutionMap)
		listRtm.bump("reminderIDsMergeableOrdering", nowCF, replicaID)
		allOps = append(allOps, map[string]interface{}{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordName":      in.ListRecordName,
				"recordType":      "List",
				"recordChangeTag": in.ListChangeTag,
				"fields": map[string]interface{}{
					"ReminderIDs":        map[string]interface{}{"value": string(idsBytes)},
					"ResolutionTokenMap": map[string]interface{}{"value": listRtm.toJSON()},
				},
			},
		})
	}

	resp, base := doRemindersModify(s, scope, zoneName, ownerRecordName, true, allOps)
	if !base.Success {
		return marshalJSONString(reminderWriteResult{ResultBase: base})
	}

	res := reminderWriteResult{ResultBase: okBase()}
	for _, r := range resp.Records {
		switch r.RecordType {
		case "Reminder":
			dto := parseReminderItemRecord(r.rawCKRecord, normalizeScope(scope), zoneName, ownerRecordName)
			if dto.Title == "" {
				dto.Title = in.Title
			}
			if dto.TitleRawBase64 == "" {
				dto.TitleRawBase64 = titleRawB64
			}
			if dto.NotesRawBase64 == "" && notesRawB64 != "" {
				dto.NotesRawBase64 = notesRawB64
			}
			if urgentWrittenJSON != "" {
				dto.UrgentAlarmsJSON = urgentWrittenJSON
				dto.PrefersUrgentAlarm = in.UrgentEnabled && in.HasDueDate && !in.AllDay
			} else if in.ExistingUrgentAlarmsJSON != "" && dto.UrgentAlarmsJSON == "" {
				dto.UrgentAlarmsJSON = in.ExistingUrgentAlarmsJSON
			}
			res.Reminder = &dto
		case "Alarm":
			dto := parseReminderAlarmRecord(r.rawCKRecord)
			res.Alarm = &dto
		case "AlarmTrigger":
			dto := parseReminderAlarmTriggerRecord(r.rawCKRecord)
			res.AlarmTrigger = &dto
		case "RecurrenceRule":
			dto := parseReminderRecurrenceRuleRecord(r.rawCKRecord)
			res.RecurrenceRule = &dto
		case "Attachment":
			dto := parseReminderAttachmentRecord(r.rawCKRecord)
			res.URLAttachment = &dto
		case "Hashtag":
			res.Hashtags = append(res.Hashtags, parseReminderHashtagRecord(r.rawCKRecord))
		case "Assignment":
			dto := parseReminderAssignmentRecord(r.rawCKRecord)
			res.Assignment = &dto
		case "List":
			dto := parseReminderListRecord(r.rawCKRecord, normalizeScope(scope), zoneName, ownerRecordName)
			res.List = &dto
		}
	}

	// For shared reminders, persist personal hashtags in the user's private Reminders zone
	if scope == "shared" && len(sharedPrivateHashtagOps) > 0 {
		privResp, privBase := doRemindersModify(s, "private", remindersDefaultZone, strings.TrimSpace(in.PrivateOwnerRecordName), true, sharedPrivateHashtagOps)
		if privBase.Success {
			for _, r := range privResp.Records {
				if r.RecordType == "Hashtag" {
					res.Hashtags = append(res.Hashtags, parseReminderHashtagRecord(r.rawCKRecord))
				}
			}
		}
	}
	if res.Reminder == nil {
		res.Reminder = &ReminderItemDTO{
			RecordName:             in.RecordName,
			UUID:                   remUUID,
			Scope:                  normalizeScope(scope),
			ZoneName:               zoneName,
			OwnerRecordName:        ownerRecordName,
			ListRecordName:         in.ListRecordName,
			ParentReminderID:       in.ParentReminderID,
			Title:                  in.Title,
			Notes:                  in.Notes,
			TitleRawBase64:         titleRawB64,
			NotesRawBase64:         notesRawB64,
			Completed:              in.Completed,
			AllDay:                 in.AllDay,
			DueDate:                in.DueDate,
			TimeZone:               in.TimeZone,
			Flagged:                in.Flagged,
			Priority:               in.Priority,
			AlarmIDs:               alarmIDs,
			AttachmentIDs:          attachmentIDs,
			RecurrenceRuleIDs:      recurrenceIDs,
			HashtagIDs:             finalHashtagIDs,
			EarlyAlertMinutes:      in.EarlyAlertMinutes,
			LastModifiedDate:       nowMs,
			ResolutionTokenMapJSON: rtm.toJSON(),
		}
	}
	return marshalJSONString(res)
}

// ReorderRemindersInList updates List.ReminderIDs order and bumps reminderIDsMergeableOrdering.
func ReorderRemindersInList(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(reminderListWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		ListRecordName        string   `json:"listRecordName"`
		ListChangeTag         string   `json:"listChangeTag"`
		ReminderIDs           []string `json:"reminderIds"`
		ExistingResolutionMap string   `json:"existingResolutionTokenMapJson"`
		ReplicaUUID           string   `json:"replicaUuid"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(reminderListWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.ListRecordName) == "" || strings.TrimSpace(in.ListChangeTag) == "" {
		return marshalJSONString(reminderListWriteResult{ResultBase: failBase(ErrCodeParse, 0, "listRecordName and listChangeTag are required")})
	}

	zoneName = normalizeRemindersZone(scope, zoneName)
	nowCF := cfAbsoluteTimeFromUnixMs(time.Now().UnixMilli())
	rtm := parseResolutionTokenMap(in.ExistingResolutionMap)
	rtm.bump("reminderIDsMergeableOrdering", nowCF, in.ReplicaUUID)
	idsBytes, _ := json.Marshal(in.ReminderIDs)

	resp, base := doRemindersModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{
		{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordName":      in.ListRecordName,
				"recordType":      "List",
				"recordChangeTag": in.ListChangeTag,
				"fields": map[string]interface{}{
					"ReminderIDs":        map[string]interface{}{"value": string(idsBytes)},
					"SortingStyle":       map[string]interface{}{"value": "manual"},
					"ResolutionTokenMap": map[string]interface{}{"value": rtm.toJSON()},
				},
			},
		},
	})
	if !base.Success {
		return marshalJSONString(reminderListWriteResult{ResultBase: base})
	}
	if len(resp.Records) > 0 {
		dto := parseReminderListRecord(resp.Records[0].rawCKRecord, normalizeScope(scope), zoneName, ownerRecordName)
		return marshalJSONString(reminderListWriteResult{ResultBase: okBase(), List: &dto})
	}
	return marshalJSONString(reminderListWriteResult{ResultBase: okBase()})
}

// ToggleReminderComplete updates Completed / CompletionDate and ResolutionTokenMap atomically.
func ToggleReminderComplete(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		RecordName            string `json:"recordName"`
		ChangeTag             string `json:"changeTag"`
		Completed             bool   `json:"completed"`
		ExistingResolutionMap string `json:"existingResolutionTokenMapJson"`
		ReplicaUUID           string `json:"replicaUuid"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.RecordName) == "" || strings.TrimSpace(in.ChangeTag) == "" {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeParse, 0, "recordName and changeTag are required")})
	}

	zoneName = normalizeRemindersZone(scope, zoneName)
	nowMs := time.Now().UnixMilli()
	nowCF := cfAbsoluteTimeFromUnixMs(nowMs)
	replicaID := strings.ToUpper(strings.TrimSpace(in.ReplicaUUID))
	if replicaID == "" {
		replicaID = strings.ToUpper(newUUIDv4())
	}

	rtm := parseResolutionTokenMap(in.ExistingResolutionMap)
	rtm.bump("completed", nowCF, replicaID)
	rtm.bump("completionDate", nowCF, replicaID)
	rtm.bump("lastModifiedDate", nowCF, replicaID)

	fields := map[string]interface{}{
		"Completed":          map[string]interface{}{"value": int64(0)},
		"LastModifiedDate":   map[string]interface{}{"value": nowMs},
		"ResolutionTokenMap": map[string]interface{}{"value": rtm.toJSON()},
	}
	if in.Completed {
		fields["Completed"] = map[string]interface{}{"value": int64(1)}
		fields["CompletionDate"] = map[string]interface{}{"value": nowMs}
	}

	resp, base := doRemindersModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{
		{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordName":      in.RecordName,
				"recordType":      "Reminder",
				"recordChangeTag": in.ChangeTag,
				"fields":          fields,
			},
		},
	})
	if !base.Success {
		return marshalJSONString(reminderWriteResult{ResultBase: base})
	}

	res := reminderWriteResult{ResultBase: okBase()}
	if len(resp.Records) > 0 {
		dto := parseReminderItemRecord(resp.Records[0].rawCKRecord, normalizeScope(scope), zoneName, ownerRecordName)
		res.Reminder = &dto
	}
	return marshalJSONString(res)
}

// DeleteReminder soft-deletes (Deleted=1) or force-deletes a Reminder.
func DeleteReminder(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		RecordName            string `json:"recordName"`
		ChangeTag             string `json:"changeTag"`
		ForceDelete           bool   `json:"forceDelete"`
		ExistingResolutionMap string `json:"existingResolutionTokenMapJson"`
		ReplicaUUID           string `json:"replicaUuid"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.RecordName) == "" {
		return marshalJSONString(reminderWriteResult{ResultBase: failBase(ErrCodeParse, 0, "recordName is required")})
	}

	zoneName = normalizeRemindersZone(scope, zoneName)
	var op map[string]interface{}
	if in.ForceDelete || strings.TrimSpace(in.ChangeTag) == "" {
		op = map[string]interface{}{
			"operationType": "forceDelete",
			"record": map[string]interface{}{
				"recordName": in.RecordName,
				"recordType": "Reminder",
			},
		}
	} else {
		nowMs := time.Now().UnixMilli()
		nowCF := cfAbsoluteTimeFromUnixMs(nowMs)
		rtm := parseResolutionTokenMap(in.ExistingResolutionMap)
		rtm.bump("lastModifiedDate", nowCF, in.ReplicaUUID)
		op = map[string]interface{}{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordName":      in.RecordName,
				"recordType":      "Reminder",
				"recordChangeTag": in.ChangeTag,
				"fields": map[string]interface{}{
					"Deleted":            map[string]interface{}{"value": int64(1)},
					"LastModifiedDate":   map[string]interface{}{"value": nowMs},
					"ResolutionTokenMap": map[string]interface{}{"value": rtm.toJSON()},
				},
			},
		}
	}

	_, base := doRemindersModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{op})
	if !base.Success {
		return marshalJSONString(reminderWriteResult{ResultBase: base})
	}
	return marshalJSONString(reminderWriteResult{ResultBase: okBase(), Deleted: true})
}

// UpsertReminderList creates, updates (name/color/badgeEmoji), or soft-deletes a Reminder List.
func UpsertReminderList(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(reminderListWriteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		RecordName            string `json:"recordName"`
		ChangeTag             string `json:"changeTag"`
		Operation             string `json:"operation"` // create | update | delete
		Name                  string `json:"name"`
		ColorHex              string `json:"colorHex"`
		SymbolicColor         string `json:"symbolicColor"`
		BadgeEmoji            string `json:"badgeEmoji"`
		SortingStyle          string `json:"sortingStyle"`
		ExistingResolutionMap string `json:"existingResolutionTokenMapJson"`
		ReplicaUUID           string `json:"replicaUuid"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(reminderListWriteResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}

	zoneName = normalizeRemindersZone(scope, zoneName)
	nowMs := time.Now().UnixMilli()
	nowCF := cfAbsoluteTimeFromUnixMs(nowMs)
	replicaID := strings.ToUpper(strings.TrimSpace(in.ReplicaUUID))
	if replicaID == "" {
		replicaID = strings.ToUpper(newUUIDv4())
	}

	op := strings.TrimSpace(in.Operation)
	if op == "" {
		if strings.TrimSpace(in.ChangeTag) == "" {
			op = "create"
		} else {
			op = "update"
		}
	}
	if strings.TrimSpace(in.RecordName) == "" {
		in.RecordName = "List/" + strings.ToUpper(newUUIDv4())
	}

	if op == "delete" || op == "forceDelete" {
		var modOp map[string]interface{}
		if strings.TrimSpace(in.ChangeTag) != "" && op != "forceDelete" {
			modOp = map[string]interface{}{
				"operationType": "update",
				"record": map[string]interface{}{
					"recordName":      in.RecordName,
					"recordType":      "List",
					"recordChangeTag": in.ChangeTag,
					"fields": map[string]interface{}{
						"Deleted": map[string]interface{}{"value": int64(1)},
					},
				},
			}
		} else {
			modOp = map[string]interface{}{
				"operationType": "forceDelete",
				"record": map[string]interface{}{
					"recordName": in.RecordName,
					"recordType": "List",
				},
			}
		}
		_, base := doRemindersModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{modOp})
		if !base.Success {
			return marshalJSONString(reminderListWriteResult{ResultBase: base})
		}
		return marshalJSONString(reminderListWriteResult{ResultBase: okBase(), Deleted: true})
	}

	rtm := parseResolutionTokenMap(in.ExistingResolutionMap)
	rtm.bump("name", nowCF, replicaID)
	rtm.bump("color", nowCF, replicaID)
	rtm.bump("sortingStyle", nowCF, replicaID)
	if strings.TrimSpace(in.BadgeEmoji) != "" {
		rtm.bump("badgeEmblem", nowCF, replicaID)
	}
	if op == "create" {
		rtm.bump("parentAccount", nowCF, replicaID)
		rtm.bump("minimumSupportedVersion", nowCF, replicaID)
		rtm.bump("reminderIDsMergeableOrdering", nowCF, replicaID)
		rtm.bump("shouldAutoCategorizeItems", nowCF, replicaID)
		rtm.bump("shouldCategorizeGroceryItems", nowCF, replicaID)
	}

	sortingStyle := strings.TrimSpace(in.SortingStyle)
	if sortingStyle == "" {
		sortingStyle = "manual"
	}
	colorJSON := buildAppleColorJSON(in.ColorHex, in.SymbolicColor)

	fields := map[string]interface{}{
		"Name":               map[string]interface{}{"value": in.Name},
		"Color":              map[string]interface{}{"value": colorJSON},
		"SortingStyle":       map[string]interface{}{"value": sortingStyle},
		"Deleted":            map[string]interface{}{"value": int64(0)},
		"ResolutionTokenMap": map[string]interface{}{"value": rtm.toJSON()},
	}
	trimmedEmoji := strings.TrimSpace(in.BadgeEmoji)
	if trimmedEmoji != "" {
		emblemBytes, _ := json.Marshal(map[string]string{"Emoji": trimmedEmoji})
		fields["BadgeEmblem"] = map[string]interface{}{"value": string(emblemBytes)}
	}
	if op == "create" {
		fields["IsGroup"] = map[string]interface{}{"value": int64(0)}
		fields["IsLinkedToAccount"] = map[string]interface{}{"value": int64(1)}
		fields["Imported"] = map[string]interface{}{"value": int64(0)}
		fields["ReminderIDs"] = map[string]interface{}{"value": "[]"}
		fields["ShouldAutoCategorizeItems"] = map[string]interface{}{"value": int64(0)}
		fields["ShouldCategorizeGroceryItems"] = map[string]interface{}{"value": int64(0)}
	}

	rec := map[string]interface{}{
		"recordName": in.RecordName,
		"recordType": "List",
		"fields":     fields,
	}
	if op == "update" {
		rec["recordChangeTag"] = in.ChangeTag
	}

	resp, base := doRemindersModify(s, scope, zoneName, ownerRecordName, true, []map[string]interface{}{
		{"operationType": op, "record": rec},
	})
	if !base.Success {
		return marshalJSONString(reminderListWriteResult{ResultBase: base})
	}

	var dto ReminderListDTO
	if len(resp.Records) > 0 {
		dto = parseReminderListRecord(resp.Records[0].rawCKRecord, normalizeScope(scope), zoneName, ownerRecordName)
	} else {
		hex, sym := parseReminderColorJSON(colorJSON)
		dto = ReminderListDTO{
			RecordName:             in.RecordName,
			UUID:                   stripReminderRecordPrefix(in.RecordName, "List/"),
			Scope:                  normalizeScope(scope),
			ZoneName:               zoneName,
			OwnerRecordName:        ownerRecordName,
			Name:                   in.Name,
			ColorHex:               hex,
			SymbolicColor:          sym,
			ColorJSON:              colorJSON,
			BadgeEmoji:             trimmedEmoji,
			SortingStyle:           sortingStyle,
			ResolutionTokenMapJSON: rtm.toJSON(),
		}
	}
	return marshalJSONString(reminderListWriteResult{ResultBase: okBase(), List: &dto})
}

// UploadReminderAttachment uploads a local image/file to com.apple.reminders MMCS and creates an Attachment record.
func UploadReminderAttachment(scope string, zoneName string, ownerRecordName string, inputJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	var in struct {
		ReminderRecordName    string   `json:"reminderRecordName"`
		ReminderChangeTag     string   `json:"reminderChangeTag"`
		ExistingAttachmentIDs []string `json:"existingAttachmentIds"`
		FilePath              string   `json:"filePath"`
		FileName              string   `json:"fileName"`
		UTI                   string   `json:"uti"`
		Width                 int64    `json:"width"`
		Height                int64    `json:"height"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if strings.TrimSpace(in.FilePath) == "" || strings.TrimSpace(in.ReminderRecordName) == "" {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ErrCodeParse, 0, "filePath and reminderRecordName are required")})
	}
	zoneName = normalizeRemindersZone(scope, zoneName)

	stat, err := os.Stat(in.FilePath)
	if err != nil {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ErrCodeUnknown, 0, err.Error())})
	}
	fileSize := stat.Size()

	fHash, err := os.Open(in.FilePath)
	if err != nil {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ErrCodeUnknown, 0, err.Error())})
	}
	h := sha256.New()
	if _, err := io.Copy(h, fHash); err != nil {
		fHash.Close()
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ErrCodeUnknown, 0, err.Error())})
	}
	fHash.Close()
	sigB64 := base64.StdEncoding.EncodeToString(h.Sum(nil))

	attUUID := strings.ToUpper(newUUIDv4())
	attRecordName := "Attachment/" + attUUID

	tokenPayload := map[string]interface{}{
		"zoneID": notesZoneIDPayload{
			ZoneName:        zoneName,
			OwnerRecordName: ownerRecordName,
		},
		"tokens": []map[string]interface{}{
			{
				"recordName": attRecordName,
				"recordType": "Attachment",
				"fieldName":  "FileAsset",
				"signature":  sigB64,
			},
		},
	}
	tokenReqBytes, _ := json.Marshal(tokenPayload)
	tReq, err := s.NewRequest(http.MethodPost, s.remindersBaseURL(scope, "assets/upload"), string(tokenReqBytes))
	if err != nil {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())})
	}
	tResp, err := s.Client.Do(tReq)
	if err != nil {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())})
	}
	defer tResp.Body.Close()
	s.ExtractAndSaveCookies(tResp)
	tBody, _ := io.ReadAll(tResp.Body)
	if tResp.StatusCode != http.StatusOK {
		return marshalJSONString(reminderUploadAttachmentResult{
			ResultBase: failBase(ClassifyHTTPStatus(tResp.StatusCode), tResp.StatusCode, formatHTTPFailure("reminders assets/upload", tResp.StatusCode, tBody)),
		})
	}
	var tokenResp struct {
		Tokens []struct {
			URL string `json:"url"`
		} `json:"tokens"`
	}
	if err := json.Unmarshal(tBody, &tokenResp); err != nil || len(tokenResp.Tokens) == 0 || tokenResp.Tokens[0].URL == "" {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ErrCodeParse, tResp.StatusCode, "Missing upload URL in assets/upload response")})
	}

	uploadFile, err := os.Open(in.FilePath)
	if err != nil {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ErrCodeUnknown, 0, err.Error())})
	}
	defer uploadFile.Close()
	receipt, err := uploadFileToUrl(uploadFile, fileSize, tokenResp.Tokens[0].URL)
	if err != nil {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: failBase(ClassifyNetErr(err), 0, "MMCS upload failed: "+err.Error())})
	}

	uti := strings.TrimSpace(in.UTI)
	if uti == "" {
		uti = "public.jpeg"
	}
	attRec := map[string]interface{}{
		"recordName": attRecordName,
		"recordType": "Attachment",
		"parent":     map[string]string{"recordName": in.ReminderRecordName},
		"fields": map[string]interface{}{
			"Deleted":   map[string]interface{}{"value": int64(0)},
			"Imported":  map[string]interface{}{"value": int64(0)},
			"Type":      map[string]interface{}{"value": "Image"},
			"UTI":       map[string]interface{}{"value": uti},
			"FileName":  map[string]interface{}{"value": in.FileName},
			"FileSize":  map[string]interface{}{"value": fileSize},
			"Width":     map[string]interface{}{"value": in.Width},
			"Height":    map[string]interface{}{"value": in.Height},
			"Reminder":  remindersRefField(in.ReminderRecordName, zoneName, ownerRecordName),
			"FileAsset": map[string]interface{}{"value": receipt},
		},
	}

	ops := []map[string]interface{}{
		{"operationType": "create", "record": attRec},
	}
	if strings.TrimSpace(in.ReminderChangeTag) != "" {
		nextIDs := append([]string{}, in.ExistingAttachmentIDs...)
		nextIDs = append(nextIDs, attUUID)
		ops = append(ops, map[string]interface{}{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordName":      in.ReminderRecordName,
				"recordType":      "Reminder",
				"recordChangeTag": in.ReminderChangeTag,
				"fields": map[string]interface{}{
					"AttachmentIDs":    map[string]interface{}{"value": nextIDs},
					"LastModifiedDate": map[string]interface{}{"value": time.Now().UnixMilli()},
				},
			},
		})
	}

	resp, base := doRemindersModify(s, scope, zoneName, ownerRecordName, true, ops)
	if !base.Success {
		return marshalJSONString(reminderUploadAttachmentResult{ResultBase: base})
	}

	res := reminderUploadAttachmentResult{ResultBase: okBase()}
	for _, r := range resp.Records {
		switch r.RecordType {
		case "Attachment":
			dto := parseReminderAttachmentRecord(r.rawCKRecord)
			res.Attachment = &dto
		case "Reminder":
			dto := parseReminderItemRecord(r.rawCKRecord, normalizeScope(scope), zoneName, ownerRecordName)
			res.Reminder = &dto
		}
	}
	return marshalJSONString(res)
}
