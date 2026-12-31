package icloudcore

import (
	"bytes"
	"compress/zlib"
	"encoding/base64"
	"encoding/json"
	"io"
	"math"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestRemindersTopotextDualCompression(t *testing.T) {
	// 1. Encode a reminder title with our topotext encoder (produces gzip)
	gzB64, rawB64, err := encodePlainTextAsTopotext("买牛奶\n顺便取快递", "", "11111111-2222-3333-4444-555555555555")
	if err != nil {
		t.Fatalf("encodePlainTextAsTopotext failed: %v", err)
	}
	gotGz, gotRaw1 := decodeReminderTopotextField(gzB64)
	if gotGz != "买牛奶\n顺便取快递" {
		t.Fatalf("gzip decode mismatch: got %q", gotGz)
	}
	if gotRaw1 != rawB64 {
		t.Fatalf("gzip raw mismatch")
	}

	// 2. Re-compress raw protobuf with zlib (78 9c, matching iCloud Reminders web client)
	rawBytes, err := base64.StdEncoding.DecodeString(rawB64)
	if err != nil {
		t.Fatalf("decode rawB64: %v", err)
	}
	var zb bytes.Buffer
	zw := zlib.NewWriter(&zb)
	_, _ = zw.Write(rawBytes)
	_ = zw.Close()
	zlibBytes := zb.Bytes()
	if len(zlibBytes) < 2 || zlibBytes[0] != 0x78 {
		t.Fatalf("expected zlib header 0x78, got %x", zlibBytes[:2])
	}
	zlibB64 := base64.StdEncoding.EncodeToString(zlibBytes)

	gotZlib, gotRaw2 := decodeReminderTopotextField(zlibB64)
	if gotZlib != "买牛奶\n顺便取快递" {
		t.Fatalf("zlib decode mismatch: got %q", gotZlib)
	}
	if gotRaw2 != rawB64 {
		t.Fatalf("zlib raw mismatch")
	}
}

func TestResolutionTokenMapAndDueDateNonce(t *testing.T) {
	// Exact match against live probe record Alarm/C48DC92A (counter=1, mod=759304427.59735799)
	nonce := computeDueDateNonce(1, 759304427.59735799)
	expected := 1.0075930442759735e11
	if math.Abs(nonce-expected) > 1e-3 {
		t.Fatalf("dueDateNonce mismatch: got %.6f want %.6f", nonce, expected)
	}

	// Bump preserves existing keys and increments counter monotonically
	existing := `{"map":{"dueDate":{"replicaID":"AAA","counter":2,"modificationTime":750000000.0},"untouched":{"replicaID":"BBB","counter":5,"modificationTime":700000000.0}}}`
	rtm := parseResolutionTokenMap(existing)
	entry := rtm.bump("dueDate", 760000000.5, "CCC")
	if entry.Counter != 3 || entry.ReplicaID != "CCC" {
		t.Fatalf("unexpected bumped entry: %+v", entry)
	}
	if rtm.Map["untouched"].Counter != 5 {
		t.Fatalf("untouched entry lost: %+v", rtm.Map)
	}
	if math.Abs(rtm.dueDateNonce()-(3e11+760000000.5)) > 1e-3 {
		t.Fatalf("unexpected dueDateNonce: %v", rtm.dueDateNonce())
	}
}

func TestFetchRemindersChangesAndParseAllTypes(t *testing.T) {
	titleB64, _, err := encodePlainTextAsTopotext("提交周报", "", "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE")
	if err != nil {
		t.Fatal(err)
	}
	notesB64, _, err := encodePlainTextAsTopotext("附上进度截图", "", "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE")
	if err != nil {
		t.Fatal(err)
	}
	dcB64 := base64.StdEncoding.EncodeToString([]byte(`{"year":2026,"month":12,"day":9,"hour":10,"minute":30,"second":0,"era":1,"timeZone":{"identifier":"Asia/Shanghai"}}`))

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case strings.Contains(r.URL.Path, "zones/list"):
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{"zones":[{"zoneID":{"zoneName":"Reminders","ownerRecordName":"_owner1"},"syncToken":"tok-zone"}]}`))
		case strings.Contains(r.URL.Path, "records/changes"):
			w.Header().Set("Content-Type", "application/json")
			resp := map[string]interface{}{
				"syncToken":  "tok-next",
				"moreComing": false,
				"records": []map[string]interface{}{
					{
						"recordName":      "Account/_owner1",
						"recordType":      "Account",
						"recordChangeTag": "a1",
						"fields": map[string]interface{}{
							"DidChooseToMigrate": map[string]interface{}{"value": 1},
							"DidFinishMigration": map[string]interface{}{"value": 1},
						},
					},
					{
						"recordName":      "List/L1",
						"recordType":      "List",
						"recordChangeTag": "l1",
						"fields": map[string]interface{}{
							"Name":        map[string]interface{}{"value": "工作"},
							"Color":       map[string]interface{}{"value": `{"daHexString":"#FF9500","ckSymbolicColorName":"orange"}`},
							"ReminderIDs": map[string]interface{}{"value": `["R1"]`},
							"Deleted":     map[string]interface{}{"value": 0},
						},
					},
					{
						"recordName":      "Reminder/R1",
						"recordType":      "Reminder",
						"recordChangeTag": "r1",
						"fields": map[string]interface{}{
							"TitleDocument": map[string]interface{}{"value": titleB64},
							"NotesDocument": map[string]interface{}{"value": notesB64},
							"List":          map[string]interface{}{"value": map[string]string{"recordName": "List/L1"}},
							"Completed":     map[string]interface{}{"value": 0},
							"AllDay":        map[string]interface{}{"value": 0},
							"DueDate":       map[string]interface{}{"value": int64(1796783400000)},
							"TimeZone":      map[string]interface{}{"value": "Asia/Shanghai"},
							"Flagged":       map[string]interface{}{"value": 1},
							"Priority":      map[string]interface{}{"value": 1},
							"AlarmIDs":      map[string]interface{}{"value": []string{"AL1"}},
							"Deleted":       map[string]interface{}{"value": 0},
						},
					},
					{
						"recordName":      "Alarm/AL1",
						"recordType":      "Alarm",
						"recordChangeTag": "al1",
						"fields": map[string]interface{}{
							"AlarmUID":                      map[string]interface{}{"value": "AL1"},
							"TriggerID":                     map[string]interface{}{"value": "TR1"},
							"Reminder":                      map[string]interface{}{"value": map[string]string{"recordName": "Reminder/R1"}},
							"DueDateResolutionTokenAsNonce": map[string]interface{}{"value": 1.0075930442759735e11},
							"Deleted":                       map[string]interface{}{"value": 0},
						},
					},
					{
						"recordName":      "AlarmTrigger/TR1",
						"recordType":      "AlarmTrigger",
						"recordChangeTag": "tr1",
						"fields": map[string]interface{}{
							"Alarm":              map[string]interface{}{"value": map[string]string{"recordName": "Alarm/AL1"}},
							"Type":               map[string]interface{}{"value": "Date"},
							"DateComponentsData": map[string]interface{}{"value": dcB64},
							"Deleted":            map[string]interface{}{"value": 0},
						},
					},
					{
						"recordName": "Reminder/OLD",
						"deleted":    true,
					},
				},
			}
			_ = json.NewEncoder(w).Encode(resp)
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.DSID = "12345"
	installSessionForTest(t, s)

	zRaw := CheckRemindersZone()
	var zRes remindersZonesListResult
	if err := json.Unmarshal([]byte(zRaw), &zRes); err != nil {
		t.Fatal(err)
	}
	if !zRes.Success || !zRes.Ready || len(zRes.Zones) != 1 {
		t.Fatalf("CheckRemindersZone unexpected: %+v", zRes)
	}

	cRaw := FetchRemindersChanges("private", "Reminders", "_owner1", "", 100)
	var cRes remindersChangesResult
	if err := json.Unmarshal([]byte(cRaw), &cRes); err != nil {
		t.Fatal(err)
	}
	if !cRes.Success || cRes.SyncToken != "tok-next" {
		t.Fatalf("FetchRemindersChanges unexpected: %+v", cRes)
	}
	if cRes.Account == nil || !cRes.Account.DidFinishMigration {
		t.Fatalf("Account missing: %+v", cRes.Account)
	}
	if len(cRes.Lists) != 1 || cRes.Lists[0].Name != "工作" || cRes.Lists[0].ColorHex != "#FF9500" || len(cRes.Lists[0].ReminderIDs) != 1 {
		t.Fatalf("Lists mismatch: %+v", cRes.Lists)
	}
	if len(cRes.Reminders) != 1 || cRes.Reminders[0].Title != "提交周报" || cRes.Reminders[0].Notes != "附上进度截图" || !cRes.Reminders[0].Flagged || cRes.Reminders[0].Priority != 1 {
		t.Fatalf("Reminders mismatch: %+v", cRes.Reminders)
	}
	if len(cRes.Alarms) != 1 || cRes.Alarms[0].TriggerID != "TR1" {
		t.Fatalf("Alarms mismatch: %+v", cRes.Alarms)
	}
	if len(cRes.AlarmTriggers) != 1 || cRes.AlarmTriggers[0].Year != 2026 || cRes.AlarmTriggers[0].Hour != 10 || cRes.AlarmTriggers[0].Minute != 30 || cRes.AlarmTriggers[0].TimeZone != "Asia/Shanghai" {
		t.Fatalf("AlarmTriggers mismatch: %+v", cRes.AlarmTriggers)
	}
	if len(cRes.DeletedRecords) != 1 || cRes.DeletedRecords[0] != "Reminder/OLD" {
		t.Fatalf("DeletedRecords mismatch: %+v", cRes.DeletedRecords)
	}
}

func TestSaveReminderAndConflictHandling(t *testing.T) {
	var capturedOps []map[string]interface{}
	callCount := 0

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		callCount++
		body, _ := io.ReadAll(r.Body)
		var req map[string]interface{}
		_ = json.Unmarshal(body, &req)
		if ops, ok := req["operations"].([]interface{}); ok {
			capturedOps = nil
			for _, o := range ops {
				if m, ok := o.(map[string]interface{}); ok {
					capturedOps = append(capturedOps, m)
				}
			}
		}

		w.Header().Set("Content-Type", "application/json")
		if callCount == 2 {
			// Simulate HTTP 200 with record-level CONFLICT
			_, _ = w.Write([]byte(`{"records":[{"recordName":"Reminder/R1","serverErrorCode":"CONFLICT","reason":"changeTag mismatch"}]}`))
			return
		}
		// Echo back modified records
		var outRecs []map[string]interface{}
		for _, op := range capturedOps {
			rec := op["record"].(map[string]interface{})
			outRecs = append(outRecs, map[string]interface{}{
				"recordName":      rec["recordName"],
				"recordType":      rec["recordType"],
				"recordChangeTag": "tag-new",
				"fields":          rec["fields"],
			})
		}
		_ = json.NewEncoder(w).Encode(map[string]interface{}{"records": outRecs})
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.DSID = "12345"
	installSessionForTest(t, s)

	input := `{
		"listRecordName":"List/L1",
		"listChangeTag":"ltag1",
		"listReminderIds":[],
		"title":"吃药",
		"notes":"饭后半小时",
		"hasDueDate":true,
		"allDay":false,
		"dueDate":1796783400000,
		"dueYear":2026,
		"dueMonth":12,
		"dueDay":9,
		"dueHour":20,
		"dueMinute":0,
		"timeZone":"Asia/Shanghai",
		"flagged":true,
		"priority":1
	}`
	raw := SaveReminder("private", "Reminders", "_owner1", input)
	var res reminderWriteResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatal(err)
	}
	if !res.Success || res.Reminder == nil || res.Alarm == nil || res.AlarmTrigger == nil || res.List == nil {
		t.Fatalf("SaveReminder incomplete: %+v", res)
	}
	if len(capturedOps) != 4 {
		t.Fatalf("expected 4 atomic ops (Reminder+Alarm+AlarmTrigger+List), got %d", len(capturedOps))
	}
	if res.Alarm.DueDateResolutionTokenAsNonce <= 1e11 {
		t.Fatalf("expected valid DueDateResolutionTokenAsNonce > 1e11, got %v", res.Alarm.DueDateResolutionTokenAsNonce)
	}
	if res.AlarmTrigger.Hour != 20 || res.AlarmTrigger.Minute != 0 {
		t.Fatalf("AlarmTrigger time mismatch: %+v", res.AlarmTrigger)
	}

	// Second call hits CONFLICT
	toggleRaw := ToggleReminderComplete("private", "Reminders", "_owner1", `{"recordName":"Reminder/R1","changeTag":"stale","completed":true}`)
	var tRes reminderWriteResult
	if err := json.Unmarshal([]byte(toggleRaw), &tRes); err != nil {
		t.Fatal(err)
	}
	if tRes.Success || tRes.ErrorCode != ErrCodeConflict {
		t.Fatalf("expected CONFLICT error, got %+v", tRes)
	}
}

func TestRemindersR3HashtagEarlyAlertURLBadgeAndReorder(t *testing.T) {
	// 1. Early alert parsing & building
	mins, unit, count := parseEarlyAlertDelta(`{"dueDateDeltaAlerts":[{"dueDateDeltaUnit":0,"dueDateDeltaCount":-30}]}`)
	if mins != 30 || unit != 0 || count != -30 {
		t.Fatalf("parseEarlyAlertDelta mismatch: %d %d %d", mins, unit, count)
	}
	builtDelta := buildDueDateDeltaAlertsJSON("REM-1", 120, 818423856.0)
	mins2, unit2, count2 := parseEarlyAlertDelta(builtDelta)
	if mins2 != 120 || unit2 != 1 || count2 != -2 {
		t.Fatalf("buildDueDateDeltaAlertsJSON round-trip mismatch: %d %d %d (%s)", mins2, unit2, count2, builtDelta)
	}

	// 2. BadgeEmblem Emoji parsing
	if emoji := parseBadgeEmoji(`{"Emoji" : "🤪"}`); emoji != "🤪" {
		t.Fatalf("expected 🤪, got %q", emoji)
	}
	if emoji := parseBadgeEmoji("lifestyle2"); emoji != "" {
		t.Fatalf("expected empty emoji for built-in icon, got %q", emoji)
	}

	// 3. SaveReminder with URL attachment + Hashtags + EarlyAlert + Recurrence EndDate + ReorderRemindersInList
	var lastOps []map[string]interface{}
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		var req map[string]interface{}
		_ = json.Unmarshal(body, &req)
		lastOps = nil
		if ops, ok := req["operations"].([]interface{}); ok {
			for _, o := range ops {
				if m, ok := o.(map[string]interface{}); ok {
					lastOps = append(lastOps, m)
				}
			}
		}
		var outRecs []map[string]interface{}
		for _, op := range lastOps {
			rec := op["record"].(map[string]interface{})
			outRecs = append(outRecs, map[string]interface{}{
				"recordName":      rec["recordName"],
				"recordType":      rec["recordType"],
				"recordChangeTag": "tag-r3",
				"fields":          rec["fields"],
			})
		}
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(map[string]interface{}{"records": outRecs})
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.DSID = "12345"
	installSessionForTest(t, s)

	raw := SaveReminder("private", "Reminders", "_owner1", `{
		"listRecordName":"List/L1",
		"title":"买机票",
		"hasDueDate":true,
		"allDay":false,
		"dueDate":1796817600000,
		"dueYear":2026,"dueMonth":12,"dueDay":9,"dueHour":20,"dueMinute":0,
		"timeZone":"Asia/Shanghai",
		"earlyAlertMinutes":30,
		"urlString":"https://bing.com",
		"manageHashtags":true,
		"hashtagNames":["#旅行","工作"],
		"hasRecurrence":true,
		"recurrenceFrequency":0,
		"recurrenceInterval":2,
		"recurrenceEndDate":1798718400000
	}`)
	var res reminderWriteResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatal(err)
	}
	if !res.Success || res.Reminder == nil || res.URLAttachment == nil || res.RecurrenceRule == nil {
		t.Fatalf("SaveReminder R3 failed: %+v", res)
	}
	if res.URLAttachment.URLString != "https://bing.com" || res.URLAttachment.AttachmentType != "URL" {
		t.Fatalf("URLAttachment mismatch: %+v", res.URLAttachment)
	}
	if len(res.Hashtags) != 2 {
		t.Fatalf("expected 2 hashtags, got %d", len(res.Hashtags))
	}
	if res.Reminder.EarlyAlertMinutes != 30 {
		t.Fatalf("expected EarlyAlertMinutes=30, got %d", res.Reminder.EarlyAlertMinutes)
	}
	if res.RecurrenceRule.Interval != 2 || res.RecurrenceRule.EndDate != 1798718400000 {
		t.Fatalf("RecurrenceRule mismatch: %+v", res.RecurrenceRule)
	}

	reRaw := ReorderRemindersInList("private", "Reminders", "_owner1", `{
		"listRecordName":"List/L1",
		"listChangeTag":"ltag1",
		"reminderIds":["B","A"]
	}`)
	var reRes reminderListWriteResult
	if err := json.Unmarshal([]byte(reRaw), &reRes); err != nil {
		t.Fatal(err)
	}
	if !reRes.Success || reRes.List == nil || len(reRes.List.ReminderIDs) != 2 || reRes.List.ReminderIDs[0] != "B" {
		t.Fatalf("ReorderRemindersInList mismatch: %+v", reRes)
	}
}

func TestFirstServerRecordErrorSkipsAtomicErrorAndParentReminderPrefix(t *testing.T) {
	// 1. ATOMIC_ERROR on record 0 must not hide the real root-cause CONFLICT on record 1
	var resp rawModifyResponse
	_ = json.Unmarshal([]byte(`{"records":[{"recordName":"Reminder/R1","serverErrorCode":"ATOMIC_ERROR","reason":"atomic batch failed"},{"recordName":"List/L1","serverErrorCode":"CONFLICT","reason":"client oplock error updating record"}]}`), &resp)
	code, reason := firstServerRecordError(resp)
	if code != "CONFLICT" || !strings.Contains(reason, "List/L1") {
		t.Fatalf("expected root-cause CONFLICT for List/L1, got %q / %q", code, reason)
	}

	// 2. Bare parentReminderId UUID must be normalized to Reminder/<UUID>
	var capturedParentRef string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		var req map[string]interface{}
		_ = json.Unmarshal(body, &req)
		if ops, ok := req["operations"].([]interface{}); ok && len(ops) > 0 {
			rec := ops[0].(map[string]interface{})["record"].(map[string]interface{})
			fields := rec["fields"].(map[string]interface{})
			if pr, ok := fields["ParentReminder"].(map[string]interface{}); ok {
				if val, ok := pr["value"].(map[string]interface{}); ok {
					capturedParentRef, _ = val["recordName"].(string)
				}
			}
		}
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"records":[{"recordName":"Reminder/SUB1","recordType":"Reminder","recordChangeTag":"t1","fields":{}}]}`))
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.DSID = "12345"
	installSessionForTest(t, s)

	_ = SaveReminder("private", "Reminders", "_owner1", `{
		"listRecordName":"List/L1",
		"parentReminderId":"44B15CC1-2F1D-4464-A2FC-E1F296AA1956",
		"title":"子任务"
	}`)
	if capturedParentRef != "Reminder/44B15CC1-2F1D-4464-A2FC-E1F296AA1956" {
		t.Fatalf("expected normalized Reminder/ prefix on ParentReminder, got %q", capturedParentRef)
	}
}

func TestSharedRemindersUrgentAndAssignments(t *testing.T) {
	// 1. Parse shared zone response: cloudkit.share + List + Urgent Reminder + Assignment + private SharedToMe Hashtag
	sharedPayload := `{
		"syncToken": "tok-shared-1",
		"moreComing": false,
		"records": [
			{
				"recordName": "Share-S1",
				"recordType": "cloudkit.share",
				"recordChangeTag": "w",
				"shortGUID": "0f6_OCisfRbadDIRz-Ghr14cQ",
				"displayedHostname": "www.icloud.com.cn",
				"publicPermission": "NONE",
				"owner": {
					"participantId": "P-OWNER",
					"type": "OWNER",
					"permission": "READ_WRITE",
					"userIdentity": {"userRecordName": "_ownerA", "nameComponents": {"familyName": "喵", "givenName": "浣"}}
				},
				"participants": [
					{
						"participantId": "P-OWNER",
						"type": "OWNER",
						"permission": "READ_WRITE",
						"acceptanceStatus": "ACCEPTED",
						"userIdentity": {"userRecordName": "_ownerA", "nameComponents": {"familyName": "喵", "givenName": "浣"}}
					},
					{
						"participantId": "P-ME",
						"type": "USER",
						"permission": "READ_WRITE",
						"acceptanceStatus": "ACCEPTED",
						"userIdentity": {"userRecordName": "_me", "nameComponents": {"familyName": "雨", "givenName": "雨"}}
					}
				],
				"fields": {
					"RootRecord": {"value": {"recordName": "List/L-SHARED"}},
					"RootRecordType": {"value": "List"},
					"cloudkit.title": {"value": "雨"}
				}
			},
			{
				"recordName": "List/L-SHARED",
				"recordType": "List",
				"recordChangeTag": "x",
				"share": {"recordName": "Share-S1"},
				"shortGUID": "0f6_OCisfRbadDIRz-Ghr14cQ",
				"displayedHostname": "www.icloud.com.cn",
				"fields": {
					"Name": {"value": "雨"},
					"Deleted": {"value": 0}
				}
			},
			{
				"recordName": "Reminder/R-URGENT",
				"recordType": "Reminder",
				"recordChangeTag": "10",
				"fields": {
					"List": {"value": {"recordName": "List/L-SHARED"}},
					"UrgentPresentationAlarmsChecksum": {"value": "ef0ed368c8569231"},
					"AssignmentIDs": {"value": ["AS1"]},
					"Deleted": {"value": 0}
				}
			},
			{
				"recordName": "Assignment/AS1",
				"recordType": "Assignment",
				"recordChangeTag": "15",
				"fields": {
					"EncryptedAssigneeIdentifier": {"value": "P-ME"},
					"EncryptedOriginatorIdentifier": {"value": "P-ME"},
					"OwningReminderIdentifier": {"value": "R-URGENT"},
					"Status": {"value": 1},
					"Deleted": {"value": 0}
				}
			},
			{
				"recordName": "Hashtag/H-SHARED",
				"recordType": "Hashtag",
				"recordChangeTag": "5o",
				"fields": {
					"Name": {"value": "阿巴巴"},
					"SharedToMeReminderCKIdentifier": {"value": "R-URGENT"},
					"Deleted": {"value": 0}
				}
			}
		]
	}`

	var parsed rawCKChangesResponse
	if err := json.Unmarshal([]byte(sharedPayload), &parsed); err != nil {
		t.Fatal(err)
	}
	var out remindersChangesResult
	populateRemindersResult(&out, parsed.Records, "shared", "Reminders", "_ownerA")

	if len(out.Shares) != 1 || out.Shares[0].ShareURL != "https://www.icloud.com.cn/reminders/0f6_OCisfRbadDIRz-Ghr14cQ" {
		t.Fatalf("unexpected share parse: %+v", out.Shares)
	}
	if !strings.Contains(out.Shares[0].ParticipantsJSON, "P-ME") {
		t.Fatalf("expected P-ME in ParticipantsJSON, got %s", out.Shares[0].ParticipantsJSON)
	}
	if len(out.Lists) != 1 || out.Lists[0].ShareRecordName != "Share-S1" {
		t.Fatalf("unexpected list share link: %+v", out.Lists)
	}
	if len(out.Reminders) != 1 || !out.Reminders[0].PrefersUrgentAlarm {
		t.Fatalf("expected UrgentPresentationAlarmsChecksum -> PrefersUrgentAlarm=true: %+v", out.Reminders)
	}
	if len(out.Assignments) != 1 || out.Assignments[0].AssigneeParticipantID != "P-ME" || out.Assignments[0].ReminderRecordName != "Reminder/R-URGENT" {
		t.Fatalf("unexpected assignment parse: %+v", out.Assignments)
	}
	if len(out.Hashtags) != 1 || !out.Hashtags[0].IsSharedToMe || out.Hashtags[0].ReminderRecordName != "Reminder/R-URGENT" {
		t.Fatalf("unexpected shared-to-me hashtag parse: %+v", out.Hashtags)
	}

	// 2. Verify shared SaveReminder uses atomic=false on /shared/ and writes personal hashtag to /private/
	var sharedAtomic interface{}
	var sawPrivateSharedHashtag bool
	var sawAssignmentOp bool

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		var req map[string]interface{}
		_ = json.Unmarshal(body, &req)
		if strings.Contains(r.URL.Path, "/shared/") {
			sharedAtomic = req["atomic"]
			if ops, ok := req["operations"].([]interface{}); ok {
				for _, o := range ops {
					rec := o.(map[string]interface{})["record"].(map[string]interface{})
					if rec["recordType"] == "Assignment" {
						sawAssignmentOp = true
					}
				}
			}
		} else if strings.Contains(r.URL.Path, "/private/") {
			if ops, ok := req["operations"].([]interface{}); ok {
				for _, o := range ops {
					rec := o.(map[string]interface{})["record"].(map[string]interface{})
					if rec["recordType"] == "Hashtag" {
						fields := rec["fields"].(map[string]interface{})
						if _, ok := fields["SharedToMeReminderCKIdentifier"]; ok {
							sawPrivateSharedHashtag = true
						}
					}
				}
			}
		}
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"records":[{"recordName":"Reminder/R-NEW","recordType":"Reminder","recordChangeTag":"t2","fields":{}}]}`))
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.DSID = "12345"
	installSessionForTest(t, s)

	raw := SaveReminder("shared", "Reminders", "_ownerA", `{
		"listRecordName":"List/L-SHARED",
		"title":"协作任务",
		"manageHashtags":true,
		"hashtagNames":["阿巴巴"],
		"privateOwnerRecordName":"_me",
		"manageAssignment":true,
		"assigneeParticipantId":"P-ME",
		"originatorParticipantId":"P-ME"
	}`)
	var wRes reminderWriteResult
	if err := json.Unmarshal([]byte(raw), &wRes); err != nil || !wRes.Success {
		t.Fatalf("shared SaveReminder failed: %s", raw)
	}
	if sharedAtomic != false {
		t.Fatalf("expected atomic=false for shared scope, got %v", sharedAtomic)
	}
	if !sawAssignmentOp {
		t.Fatalf("expected Assignment op in shared SaveReminder")
	}
	if !sawPrivateSharedHashtag {
		t.Fatalf("expected SharedToMeReminderCKIdentifier Hashtag op in private DB")
	}
}

func TestUrgentPersonIDAndTwoWayUrgentAssetWrite(t *testing.T) {
	// 1. Verify HMAC-SHA256 personID against live-captured Apple Reminders values
	gotPID := ComputeReminderPersonID("5Ww/31J7qcYldTGpsGtxKQ==", "_91656a06d7cb26d31970b419c2046928")
	const wantPID = "c+UQgZCGKna2Dca9w3I6Xr/Bxaknh/3IIZHZkHjdJd0="
	if gotPID != wantPID {
		t.Fatalf("ComputeReminderPersonID = %q, want %q", gotPID, wantPID)
	}

	// 2. Merging urgent toggle preserves other collaborator's entry while updating mine
	existing := `{"account":[{"modifiedOn":100,"personID":"OTHER_PID","isEnabled":false},{"modifiedOn":200,"personID":"` + wantPID + `","isEnabled":true}],"minimumSupportedVersion":20251103}`
	mergedOff := buildUrgentPresentationAlarmsJSON(existing, wantPID, false, 300.5)
	if enabled, ok := resolveUrgentEnabledFromJSON(mergedOff, wantPID); !ok || enabled {
		t.Fatalf("expected my urgent=false after toggle off, got enabled=%v ok=%v json=%s", enabled, ok, mergedOff)
	}
	if !strings.Contains(mergedOff, "OTHER_PID") {
		t.Fatalf("expected OTHER_PID preserved, got %s", mergedOff)
	}

	// 3. Verify SaveReminder with manageUrgent=true uploads UrgentPresentationAlarmsAsData & writes checksum
	var sawAssetUpload, sawMMCSUpload, sawUrgentFields bool
	var srvURL string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		w.Header().Set("Content-Type", "application/json")
		switch {
		case strings.Contains(r.URL.Path, "assets/upload"):
			sawAssetUpload = true
			_, _ = w.Write([]byte(`{"tokens":[{"url":"` + srvURL + `/mmcs/upload"}]}`))
		case strings.Contains(r.URL.Path, "/mmcs/upload"):
			sawMMCSUpload = true
			if !strings.Contains(string(body), wantPID) || !strings.Contains(string(body), `"isEnabled":true`) {
				t.Errorf("unexpected urgent asset body: %s", string(body))
			}
			_, _ = w.Write([]byte(`{"singleFile":{"fileChecksum":"chk1","receipt":"rcpt1","size":159,"wrappingKey":"wk1","referenceChecksum":"ref1"}}`))
		case strings.Contains(r.URL.Path, "records/modify"):
			var req map[string]interface{}
			_ = json.Unmarshal(body, &req)
			ops := req["operations"].([]interface{})
			fields := ops[0].(map[string]interface{})["record"].(map[string]interface{})["fields"].(map[string]interface{})
			_, hasAsset := fields["UrgentPresentationAlarmsAsData"]
			_, hasChk := fields["UrgentPresentationAlarmsChecksum"]
			if hasAsset && hasChk {
				sawUrgentFields = true
			}
			_, _ = w.Write([]byte(`{"records":[{"recordName":"Reminder/R-U1","recordType":"Reminder","recordChangeTag":"t9","fields":{}}]}`))
		}
	}))
	defer srv.Close()
	srvURL = srv.URL

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.DSID = "12345"
	installSessionForTest(t, s)

	// Guard against Android /data/local/tmp permission denied: urgent asset upload must stream
	// strictly from memory without touching os.TempDir().
	t.Setenv("TMPDIR", "/nonexistent_unwritable_android_tmpdir")

	raw := SaveReminder("private", "Reminders", "_91656a06d7cb26d31970b419c2046928", `{
		"recordName":"Reminder/R-U1",
		"listRecordName":"List/L1",
		"title":"个人紧急提醒",
		"hasDueDate":true,
		"allDay":false,
		"dueDate":1796979600000,
		"dueYear":2026,"dueMonth":12,"dueDay":11,"dueHour":17,"dueMinute":0,
		"timeZone":"Asia/Shanghai",
		"manageUrgent":true,
		"urgentEnabled":true,
		"myPersonId":"`+wantPID+`"
	}`)
	var res reminderWriteResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil || !res.Success {
		t.Fatalf("SaveReminder manageUrgent failed: %s", raw)
	}
	if !sawAssetUpload || !sawMMCSUpload || !sawUrgentFields || !res.Reminder.PrefersUrgentAlarm {
		t.Fatalf("urgent upload checks failed: asset=%v mmcs=%v fields=%v prefers=%v", sawAssetUpload, sawMMCSUpload, sawUrgentFields, res.Reminder.PrefersUrgentAlarm)
	}
}
