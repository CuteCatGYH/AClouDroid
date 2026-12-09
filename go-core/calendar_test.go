package icloudcore

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestFetchCalendarCollections_Success(t *testing.T) {
	var gotPath, gotQuery string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		gotPath = r.URL.Path
		gotQuery = r.URL.RawQuery
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{
			"Collection": [
				{
					"guid": "F6B042B1-C5F7-4422-8F29-55169B6513C4",
					"title": "个人",
					"color": "#cc73e1",
					"symbolicColor": "purple",
					"ctag": "ctag-001",
					"etag": "kl0yazbm",
					"order": 2,
					"isDefault": true,
					"isFamily": false,
					"isPrivatelyShared": false,
					"readOnly": false,
					"enabled": true,
					"objectType": "personal",
					"supportedType": "Event"
				},
				{
					"guid": "SUB-001",
					"title": "节假日",
					"color": "#34aadc",
					"ctag": "ctag-002",
					"readOnly": true,
					"enabled": true,
					"objectType": "subscription"
				}
			]
		}`))
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.DSID = "20118126497"
	s.CalendarwsURL = srv.URL
	installSessionForTest(t, s)

	raw := FetchCalendarCollections("Asia/Shanghai", "zh-cn")
	var res CalendarCollectionsResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatalf("unmarshal failed: %v", err)
	}
	if !res.Success {
		t.Fatalf("expected success, got errorCode=%s msg=%s", res.ErrorCode, res.ErrorMessage)
	}
	if gotPath != "/ca/allcollections" {
		t.Fatalf("unexpected path: %s", gotPath)
	}
	if !strings.Contains(gotQuery, "dsid=20118126497") || !strings.Contains(gotQuery, "startDate=") || !strings.Contains(gotQuery, "endDate=") {
		t.Fatalf("missing required query params: %s", gotQuery)
	}
	if len(res.Collections) != 2 {
		t.Fatalf("expected 2 collections, got %d", len(res.Collections))
	}
	if !res.Collections[0].IsDefault || res.Collections[0].Color != "#cc73e1" || res.Collections[0].Ctag != "ctag-001" {
		t.Fatalf("unexpected collection[0]: %+v", res.Collections[0])
	}
	if !res.Collections[1].ReadOnly || res.Collections[1].ObjectType != "subscription" {
		t.Fatalf("unexpected collection[1]: %+v", res.Collections[1])
	}
}

func TestFetchCalendarEvents_ParsesTimedAllDayDuplicateAlarmsAndRecurrences(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		// Fixture mirrors real C0 probe payloads (including inverted endDate[6]=1440-endMin and duplicate Alarm[]).
		_, _ = w.Write([]byte(`{
			"Event": [
				{
					"guid": "EV-TIMED-1",
					"pGuid": "CAL-1",
					"etag": "m9vicpwh",
					"title": "Team Sync",
					"location": "Room A",
					"description": "Weekly standup",
					"url": "https://example.com",
					"allDay": false,
					"tz": "Asia/Shanghai",
					"startDateTZOffset": "08:00",
					"duration": 15,
					"startDate": [20250429, 2025, 4, 29, 12, 30, 750],
					"endDate": [20250429, 2025, 4, 29, 12, 45, 675],
					"localStartDate": [20250429, 2025, 4, 29, 12, 30, 750],
					"localEndDate": [20250429, 2025, 4, 29, 12, 45, 675],
					"alarms": ["EV-TIMED-1:A1", "EV-TIMED-1:A2"]
				},
				{
					"guid": "EV-ALLDAY-MULTI",
					"pGuid": "CAL-1",
					"etag": "mxfsxffd",
					"title": "Holiday Trip",
					"allDay": true,
					"tz": null,
					"duration": 2880,
					"startDate": [20261220, 2026, 12, 20, 0, 0, 0],
					"endDate": [20261222, 2026, 12, 22, 0, 0, 0],
					"transparent": true
				},
				{
					"guid": "EV-RECUR-1",
					"pGuid": "CAL-1",
					"etag": "e1",
					"title": "Standup",
					"allDay": false,
					"tz": "Asia/Shanghai",
					"duration": 30,
					"startDate": [20261201, 2026, 12, 1, 9, 0, 540],
					"endDate": [20261201, 2026, 12, 1, 9, 30, 870],
					"recurrenceMaster": true
				},
				{
					"guid": "EV-RECUR-1",
					"pGuid": "CAL-1",
					"etag": "e1",
					"title": "Standup",
					"allDay": false,
					"tz": "Asia/Shanghai",
					"duration": 30,
					"startDate": [20261208, 2026, 12, 8, 9, 0, 540],
					"endDate": [20261208, 2026, 12, 8, 9, 30, 870],
					"recurrenceMaster": false
				}
			],
			"Alarm": [
				{
					"guid": "EV-TIMED-1:A1",
					"pGuid": "EV-TIMED-1",
					"isLocationBased": false,
					"messageType": "message",
					"measurement": {"before":true,"weeks":0,"days":0,"hours":1,"minutes":0,"seconds":0}
				},
				{
					"guid": "EV-TIMED-1:A1",
					"pGuid": "EV-TIMED-1",
					"isLocationBased": false,
					"messageType": "message",
					"measurement": {"before":true,"weeks":0,"days":0,"hours":1,"minutes":0,"seconds":0}
				},
				{
					"guid": "EV-TIMED-1:A2",
					"pGuid": "EV-TIMED-1",
					"isLocationBased": false,
					"messageType": "message",
					"measurement": "{\"before\":false,\"weeks\":0,\"days\":0,\"hours\":0,\"minutes\":0,\"seconds\":0}"
				}
			]
		}`))
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.DSID = "20118126497"
	s.CalendarwsURL = srv.URL
	installSessionForTest(t, s)

	raw := FetchCalendarEvents("2025-01-01", "2027-01-01", "Asia/Shanghai", "zh-cn")
	var res CalendarEventsResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatalf("unmarshal failed: %v", err)
	}
	if !res.Success {
		t.Fatalf("expected success, got %s: %s", res.ErrorCode, res.ErrorMessage)
	}
	if len(res.Events) != 4 {
		t.Fatalf("expected 4 events, got %d", len(res.Events))
	}

	timed := res.Events[0]
	if timed.SyncKey != "EV-TIMED-1" {
		t.Fatalf("single event syncKey should be guid, got %s", timed.SyncKey)
	}
	if timed.End.Hour != 12 || timed.End.Minute != 45 {
		t.Fatalf("end time should be 12:45 (ignoring inverted endDate[6]=675), got %+v", timed.End)
	}
	if len(timed.Alarms) != 2 || timed.Alarms[0].OffsetMinutes != 60 || timed.Alarms[1].OffsetMinutes != 0 {
		t.Fatalf("unexpected alarms: %+v", timed.Alarms)
	}

	allDay := res.Events[1]
	if !allDay.AllDay || allDay.Timezone != "" || allDay.End.Day != 22 || !allDay.Transparent {
		t.Fatalf("unexpected allDay event: %+v", allDay)
	}

	rec1, rec2 := res.Events[2], res.Events[3]
	if rec1.SyncKey != "EV-RECUR-1#20261201_0900" || rec2.SyncKey != "EV-RECUR-1#20261208_0900" {
		t.Fatalf("expected distinct recurring sync keys, got %q and %q", rec1.SyncKey, rec2.SyncKey)
	}
}

func TestFetchCalendarEvents_EmptyResponseAndAuthErrors(t *testing.T) {
	statusToReturn := http.StatusOK
	bodyToReturn := `{}`
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(statusToReturn)
		_, _ = w.Write([]byte(bodyToReturn))
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.DSID = "20118126497"
	s.CalendarwsURL = srv.URL
	installSessionForTest(t, s)

	// Empty `{}` returns success with empty list
	var res CalendarEventsResult
	_ = json.Unmarshal([]byte(FetchCalendarEvents("2026-12-01", "2026-12-31", "Asia/Shanghai", "zh-cn")), &res)
	if !res.Success || len(res.Events) != 0 {
		t.Fatalf("expected empty success, got %+v", res)
	}

	// HTTP 401 -> AUTH_EXPIRED
	statusToReturn = http.StatusUnauthorized
	bodyToReturn = `unauthorized`
	res = CalendarEventsResult{}
	_ = json.Unmarshal([]byte(FetchCalendarEvents("2026-12-01", "2026-12-31", "Asia/Shanghai", "zh-cn")), &res)
	if res.Success || res.ErrorCode != ErrCodeAuthExpired || res.HttpStatus != 401 {
		t.Fatalf("expected AUTH_EXPIRED/401, got %+v", res)
	}

	// Missing calendarwsURL -> AUTH_EXPIRED
	s.CalendarwsURL = ""
	res = CalendarEventsResult{}
	_ = json.Unmarshal([]byte(FetchCalendarEvents("2026-12-01", "2026-12-31", "Asia/Shanghai", "zh-cn")), &res)
	if res.Success || res.ErrorCode != ErrCodeAuthExpired {
		t.Fatalf("expected AUTH_EXPIRED when CalendarwsURL empty, got %+v", res)
	}
}

func TestHandleValidateResponse_ExtractsCalendarwsURL(t *testing.T) {
	s := newTestSession(t)
	body := []byte(`{
		"dsInfo": {"dsid": "20118126497", "hsaVersion": 2},
		"webservices": {
			"ckdatabasews": {"url": "https://p203-ckdatabasews.icloud.com.cn:443", "status": "active"},
			"drivews": {"url": "https://p203-drivews.icloud.com.cn:443", "status": "active"},
			"calendar": {"url": "https://p203-calendarws.icloud.com.cn:443", "status": "active"}
		}
	}`)
	res, err := s.handleValidateResponse(body, true)
	if err != nil {
		t.Fatalf("handleValidateResponse error: %v", err)
	}
	if res.CalendarwsURL != "https://p203-calendarws.icloud.com.cn" || s.CalendarwsURL != "https://p203-calendarws.icloud.com.cn" {
		t.Fatalf("expected normalized CalendarwsURL, got res=%q session=%q", res.CalendarwsURL, s.CalendarwsURL)
	}
}

func TestParseCalendarEvents_InviteesAttachmentsAndRecurrenceMaster(t *testing.T) {
	payload := []byte(`{
		"Event": [
			{
				"guid": "EV-DETAIL-1",
				"pGuid": "CAL-1",
				"etag": "mxftp0dv",
				"title": "测试",
				"organizer": "siyuhong0078@icloud.com",
				"allDay": false,
				"tz": "Asia/Shanghai",
				"startDate": [20261210, 2026, 12, 10, 18, 9, 1089],
				"endDate": [20261210, 2026, 12, 10, 18, 9, 351],
				"hasAttachments": true,
				"invitees": ["EV-DETAIL-1:siyuhong0078@icloud.com", "EV-DETAIL-1:meowhuan0721@icloud.com"],
				"attachments": [{"id": "att1", "name": "shot.heic", "size": "386976", "type": "image/heic", "url": "https://example.com/a"}]
			},
			{
				"guid": "EV-REC-M",
				"pGuid": "CAL-1",
				"etag": "e1",
				"title": "Weekly",
				"allDay": false,
				"tz": "Asia/Shanghai",
				"duration": 60,
				"startDate": [20261215, 2026, 12, 15, 10, 0, 600],
				"endDate": [20261215, 2026, 12, 15, 11, 0, 780],
				"recurrence": "EV-REC-M:RECURRENCE",
				"recurrenceMaster": true,
				"recurrenceException": false
			},
			{
				"guid": "EV-REC-M",
				"pGuid": "CAL-1",
				"etag": "e1",
				"title": "Weekly",
				"allDay": false,
				"tz": "Asia/Shanghai",
				"duration": 60,
				"startDate": [20261222, 2026, 12, 22, 10, 0, 600],
				"endDate": [20261222, 2026, 12, 22, 11, 0, 780],
				"recurrenceMaster": false,
				"recurrenceException": false
			}
		],
		"Invitee": [
			{"guid": "EV-DETAIL-1:siyuhong0078@icloud.com", "pGuid": "EV-DETAIL-1", "commonName": "雨雨", "email": "siyuhong0078@icloud.com", "inviteeStatus": "ACCEPTED", "isOrganizer": true, "isMe": true},
			{"guid": "EV-DETAIL-1:meowhuan0721@icloud.com", "pGuid": "EV-DETAIL-1", "commonName": "莫华泽", "email": "meowhuan0721@icloud.com", "inviteeStatus": "NEEDS-ACTION", "isOrganizer": false, "isMe": false}
		],
		"Recurrence": [
			{"guid": "EV-REC-M:RECURRENCE", "pGuid": "EV-REC-M", "freq": "weekly", "interval": 2, "count": 5, "byDay": ["TU", "TH"], "weekStart": "MO"}
		]
	}`)

	events, err := parseCalendarEventsPayload(payload)
	if err != nil {
		t.Fatalf("parse failed: %v", err)
	}
	// Shadow occurrence for EV-REC-M should be skipped when master carries RRULE.
	if len(events) != 2 {
		t.Fatalf("expected 2 events (detail + master), got %d", len(events))
	}
	ev0 := events[0]
	if ev0.Organizer != "siyuhong0078@icloud.com" || len(ev0.Invitees) != 2 || ev0.Invitees[1].CommonName != "莫华泽" || ev0.Invitees[1].Status != "NEEDS-ACTION" {
		t.Fatalf("unexpected invitees: %+v", ev0.Invitees)
	}
	if len(ev0.Attachments) != 1 || ev0.Attachments[0].Name != "shot.heic" || ev0.Attachments[0].Size != 386976 {
		t.Fatalf("unexpected attachments: %+v", ev0.Attachments)
	}
	ev1 := events[1]
	if ev1.RRule != "FREQ=WEEKLY;INTERVAL=2;COUNT=5;BYDAY=TU,TH;WKST=MO" {
		t.Fatalf("unexpected RRule: %q", ev1.RRule)
	}
}

func TestRRuleRoundTripAndUpsertPayload(t *testing.T) {
	rec := rruleToRecurrence("FREQ=WEEKLY;INTERVAL=1;COUNT=3;BYDAY=MO,WE;WKST=MO", "G1")
	if rec == nil || rec.Freq != "weekly" || rec.Count != 3 || len(rec.ByDay) != 2 {
		t.Fatalf("unexpected parsed recurrence: %+v", rec)
	}
	if back := recurrenceToRRule(*rec); back != "FREQ=WEEKLY;COUNT=3;BYDAY=MO,WE;WKST=MO" {
		t.Fatalf("unexpected round-trip rrule: %q", back)
	}

	req := CalendarEventUpsertRequest{
		PGuid:           "CAL-1",
		Title:           "Standup",
		Location:        "Room B",
		Description:     "Notes\n\nGoogle.com",
		AllDay:          false,
		Timezone:        "Asia/Shanghai",
		Start:           CalendarDateParts{Year: 2026, Month: 12, Day: 16, Hour: 14, Minute: 0},
		End:             CalendarDateParts{Year: 2026, Month: 12, Day: 16, Hour: 15, Minute: 0},
		DurationMinutes: 60,
		ReminderMinutes: []int{15},
		RRule:           "FREQ=WEEKLY;COUNT=3",
	}
	existing := map[string]interface{}{
		"url":         "Google.com",
		"attachments": []interface{}{map[string]interface{}{"id": "a1", "name": "keep.pdf"}},
	}
	bytes, err := buildCalendarUpsertPayload(req, "EV-NEW", []map[string]string{{"guid": "CAL-1", "ctag": "c1"}}, existing, nil)
	if err != nil {
		t.Fatalf("build payload error: %v", err)
	}
	var decoded map[string]interface{}
	if err := json.Unmarshal(bytes, &decoded); err != nil {
		t.Fatalf("invalid json: %v", err)
	}
	ev := decoded["Event"].(map[string]interface{})
	if ev["description"] != "Notes" {
		t.Fatalf("expected trailing legacy url stripped from description, got %q", ev["description"])
	}
	endDate := ev["endDate"].([]interface{})
	// 15:00 -> 900 min; inverted endDate[6] MUST be 1440 - 900 = 540.
	if int(endDate[6].(float64)) != 540 {
		t.Fatalf("expected inverted endDate[6]=540, got %v", endDate[6])
	}
	if atts, ok := ev["attachments"].([]interface{}); !ok || len(atts) != 1 {
		t.Fatalf("expected preserved attachments on update, got %v", ev["attachments"])
	}
	alarms := decoded["Alarm"].([]interface{})
	alarm0 := alarms[0].(map[string]interface{})
	if _, ok := alarm0["measurement"].(map[string]interface{}); !ok {
		t.Fatalf("expected measurement to be JSON object, got %T", alarm0["measurement"])
	}
	recs := decoded["Recurrence"].([]interface{})
	if len(recs) != 1 {
		t.Fatalf("expected 1 top-level Recurrence, got %d", len(recs))
	}
}

func TestUpsertAndDeleteCalendarEvent_HTTPFlow(t *testing.T) {
	var sawPut, sawDelete bool
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		switch {
		case r.URL.Path == "/ca/allcollections":
			_, _ = w.Write([]byte(`{"Collection":[{"guid":"CAL-1","title":"Work","ctag":"c1","enabled":true}]}`))
		case strings.HasPrefix(r.URL.Path, "/ca/events/") && r.URL.Query().Get("methodOverride") == "PUT":
			sawPut = true
			_, _ = w.Write([]byte(`{"guid":"EV-1","pGuid":"CAL-1","ChangeSet":{"fullState":false}}`))
		case strings.HasPrefix(r.URL.Path, "/ca/eventdetail/"):
			_, _ = w.Write([]byte(`{"Event":[{"guid":"EV-1","pGuid":"CAL-1","etag":"etag-new","title":"Hello","startDate":[20261216,2026,12,16,10,0,600],"endDate":[20261216,2026,12,16,11,0,780]}]}`))
		case strings.HasPrefix(r.URL.Path, "/ca/events/") && r.URL.Query().Get("methodOverride") == "DELETE":
			sawDelete = true
			_, _ = w.Write([]byte(`{"ChangeSet":{"fullState":false}}`))
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.DSID = "20118126497"
	s.CalendarwsURL = srv.URL
	installSessionForTest(t, s)

	upsertRaw := UpsertCalendarEvent(`{"pGuid":"CAL-1","guid":"EV-1","title":"Hello","tz":"Asia/Shanghai","start":{"year":2026,"month":12,"day":16,"hour":10,"minute":0},"end":{"year":2026,"month":12,"day":16,"hour":11,"minute":0},"duration":60}`)
	var upRes CalendarEventMutationResult
	_ = json.Unmarshal([]byte(upsertRaw), &upRes)
	if !upRes.Success || !sawPut || upRes.Etag != "etag-new" {
		t.Fatalf("unexpected upsert result: %+v sawPut=%v", upRes, sawPut)
	}

	delRaw := DeleteCalendarEvent("CAL-1", "EV-1", "etag-new", "Asia/Shanghai", "zh-cn")
	var delRes CalendarEventMutationResult
	_ = json.Unmarshal([]byte(delRaw), &delRes)
	if !delRes.Success || !sawDelete {
		t.Fatalf("unexpected delete result: %+v sawDelete=%v", delRes, sawDelete)
	}
}
