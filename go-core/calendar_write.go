package icloudcore

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
)

// CalendarEventUpsertRequest is the JSON input passed from Kotlin to UpsertCalendarEvent.
type CalendarEventUpsertRequest struct {
	PGuid           string            `json:"pGuid"`
	Guid            string            `json:"guid,omitempty"`
	Etag            string            `json:"etag,omitempty"`
	Title           string            `json:"title"`
	Location        string            `json:"location,omitempty"`
	Description     string            `json:"description,omitempty"`
	URL             string            `json:"url,omitempty"`
	AllDay          bool              `json:"allDay"`
	Timezone        string            `json:"tz,omitempty"`
	Start           CalendarDateParts `json:"start"`
	End             CalendarDateParts `json:"end"`
	DurationMinutes int               `json:"duration"`
	Transparent     bool              `json:"transparent"`
	ReminderMinutes []int             `json:"reminderMinutes,omitempty"`
	RRule           string            `json:"rrule,omitempty"`
	UserTZ          string            `json:"usertz,omitempty"`
	Lang            string            `json:"lang,omitempty"`
}

// CalendarEventMutationResult is the JSON output returned by UpsertCalendarEvent and DeleteCalendarEvent.
type CalendarEventMutationResult struct {
	ResultBase
	Guid  string `json:"guid,omitempty"`
	PGuid string `json:"pGuid,omitempty"`
	Etag  string `json:"etag,omitempty"`
}

func marshalCalendarMutationResult(base ResultBase, pGuid, guid, etag string) string {
	b, _ := json.Marshal(CalendarEventMutationResult{
		ResultBase: base,
		Guid:       guid,
		PGuid:      pGuid,
		Etag:       etag,
	})
	return string(b)
}

// UpsertCalendarEvent creates or updates an iCloud Calendar event via
// POST /ca/events/{pGuid}/{guid}?methodOverride=PUT.
//
// Probed in C0/C2:
// - Timed events MUST encode endDate[6] = 1440 - (endHour*60 + endMinute).
// - All-day events MUST encode inclusive [startDay..endDay], tz = null, duration = daysDiff*1440.
// - Alarm[].measurement MUST be a JSON object `{"before":true,...}`, NOT a string.
// - Recurring events attach Event.recurrence = "<guid>:RECURRENCE", Event.recurrenceMaster = true,
//   and top-level Recurrence: [{...}].
// - After PUT succeeds (HTTP 200), we read back /ca/eventdetail to return the canonical new etag
//   so Android CalendarProvider can clear DIRTY=0 with the exact server etag.
func UpsertCalendarEvent(requestJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalCalendarMutationResult(failBase(ErrCodeAuthExpired, 0, "No active session"), "", "", "")
	}
	calURL, dsid := s.calendarEndpoint()
	if calURL == "" {
		return marshalCalendarMutationResult(failBase(ErrCodeAuthExpired, 0, "CalendarwsURL is not set"), "", "", "")
	}

	var req CalendarEventUpsertRequest
	if err := json.Unmarshal([]byte(requestJSON), &req); err != nil {
		return marshalCalendarMutationResult(failBase(ErrCodeParse, 0, "Invalid upsert JSON: "+err.Error()), "", "", "")
	}
	if strings.TrimSpace(req.PGuid) == "" {
		return marshalCalendarMutationResult(failBase(ErrCodeUnknown, 0, "pGuid is required"), "", "", "")
	}

	guid := strings.TrimSpace(req.Guid)
	isUpdate := guid != "" && strings.TrimSpace(req.Etag) != ""
	if guid == "" {
		guid = strings.ToUpper(generateClientID())
	}

	usertz := strings.TrimSpace(req.UserTZ)
	if usertz == "" {
		usertz = strings.TrimSpace(req.Timezone)
	}
	if usertz == "" {
		usertz = "UTC"
	}
	lang := strings.TrimSpace(req.Lang)
	if lang == "" {
		lang = "zh-cn"
	}

	// Build ClientState from current collections so calendarws accepts the mutation.
	cols, colBase := s.fetchCalendarCollectionsInternal(usertz, lang)
	if !colBase.Success {
		return marshalCalendarMutationResult(colBase, req.PGuid, guid, "")
	}
	clientStateCols := make([]map[string]string, 0, len(cols))
	for _, c := range cols {
		clientStateCols = append(clientStateCols, map[string]string{
			"guid": c.Guid,
			"ctag": c.Ctag,
		})
	}

	// Compute a short date window surrounding the event start date for calendarws query params.
	winStart, winEnd := calendarWindowAround(req.Start)

	// When updating an existing event, preserve fields Android CalendarContract cannot edit
	// (such as attachments, invitees, organizer, appleMapsLocationLink) by reading current detail.
	var existingEventMap map[string]interface{}
	var existingInvitees []interface{}
	if isUpdate {
		detailURL := fmt.Sprintf("%s/ca/eventdetail/%s/%s?%s",
			calURL, url.PathEscape(req.PGuid), url.PathEscape(guid),
			buildCalendarQuery(dsid, winStart, winEnd, usertz, lang))
		if detailBytes, _, dBase := s.doCalendarGet(detailURL); dBase.Success {
			var raw map[string]interface{}
			if json.Unmarshal(detailBytes, &raw) == nil {
				if evArr, ok := raw["Event"].([]interface{}); ok && len(evArr) > 0 {
					if m, ok := evArr[0].(map[string]interface{}); ok {
						existingEventMap = m
					}
				}
				if invArr, ok := raw["Invitee"].([]interface{}); ok {
					existingInvitees = invArr
				}
			}
		}
	}

	payloadBytes, err := buildCalendarUpsertPayload(req, guid, clientStateCols, existingEventMap, existingInvitees)
	if err != nil {
		return marshalCalendarMutationResult(failBase(ErrCodeParse, 0, "Failed to encode upsert payload: "+err.Error()), req.PGuid, guid, "")
	}

	endpoint := fmt.Sprintf("%s/ca/events/%s/%s?%s&methodOverride=PUT",
		calURL, url.PathEscape(req.PGuid), url.PathEscape(guid),
		buildCalendarQuery(dsid, winStart, winEnd, usertz, lang))

	httpReq, err := s.NewRequest(http.MethodPost, endpoint, string(payloadBytes))
	if err != nil {
		return marshalCalendarMutationResult(failBase(ClassifyNetErr(err), 0, err.Error()), req.PGuid, guid, "")
	}

	resp, err := s.Client.Do(httpReq)
	if err != nil {
		return marshalCalendarMutationResult(failBase(ClassifyNetErr(err), 0, err.Error()), req.PGuid, guid, "")
	}
	defer resp.Body.Close()

	s.ExtractAndSaveCookies(resp)
	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return marshalCalendarMutationResult(failBase(ErrCodeNetwork, resp.StatusCode, err.Error()), req.PGuid, guid, "")
	}

	if resp.StatusCode == http.StatusConflict || resp.StatusCode == http.StatusPreconditionFailed {
		return marshalCalendarMutationResult(failBase(ErrCodeConflict, resp.StatusCode, "Calendar event etag conflict"), req.PGuid, guid, "")
	}
	if resp.StatusCode != http.StatusOK {
		preview := string(bodyBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return marshalCalendarMutationResult(failBase(ClassifyHTTPStatus(resp.StatusCode), resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview)), req.PGuid, guid, "")
	}

	// Read back canonical etag from /ca/eventdetail.
	newEtag := req.Etag
	detailURL := fmt.Sprintf("%s/ca/eventdetail/%s/%s?%s",
		calURL, url.PathEscape(req.PGuid), url.PathEscape(guid),
		buildCalendarQuery(dsid, winStart, winEnd, usertz, lang))
	if detailBytes, _, dBase := s.doCalendarGet(detailURL); dBase.Success {
		if parsed, err := parseCalendarEventsPayload(detailBytes); err == nil && len(parsed) > 0 && parsed[0].Etag != "" {
			newEtag = parsed[0].Etag
		}
	}

	return marshalCalendarMutationResult(okBase(), req.PGuid, guid, newEtag)
}

// DeleteCalendarEvent deletes an iCloud Calendar event via
// POST /ca/events/{pGuid}/{guid}?methodOverride=DELETE.
func DeleteCalendarEvent(pGuid, guid, etag, usertz, lang string) string {
	s := GetSession()
	if s == nil {
		return marshalCalendarMutationResult(failBase(ErrCodeAuthExpired, 0, "No active session"), pGuid, guid, "")
	}
	calURL, dsid := s.calendarEndpoint()
	if calURL == "" {
		return marshalCalendarMutationResult(failBase(ErrCodeAuthExpired, 0, "CalendarwsURL is not set"), pGuid, guid, "")
	}
	if strings.TrimSpace(pGuid) == "" || strings.TrimSpace(guid) == "" {
		return marshalCalendarMutationResult(failBase(ErrCodeUnknown, 0, "pGuid and guid are required"), pGuid, guid, "")
	}

	if strings.TrimSpace(usertz) == "" {
		usertz = "UTC"
	}
	if strings.TrimSpace(lang) == "" {
		lang = "zh-cn"
	}

	cols, colBase := s.fetchCalendarCollectionsInternal(usertz, lang)
	if !colBase.Success {
		return marshalCalendarMutationResult(colBase, pGuid, guid, "")
	}
	clientStateCols := make([]map[string]string, 0, len(cols))
	for _, c := range cols {
		clientStateCols = append(clientStateCols, map[string]string{
			"guid": c.Guid,
			"ctag": c.Ctag,
		})
	}

	now := time.Now().UTC()
	winStart := now.AddDate(0, 0, -15).Format("2006-01-02")
	winEnd := now.AddDate(0, 0, 15).Format("2006-01-02")

	evObj := map[string]interface{}{
		"pGuid": pGuid,
		"guid":  guid,
	}
	if strings.TrimSpace(etag) != "" {
		evObj["etag"] = strings.TrimSpace(etag)
	}
	payload := map[string]interface{}{
		"Event": evObj,
		"ClientState": map[string]interface{}{
			"Collection": clientStateCols,
		},
	}
	payloadBytes, _ := json.Marshal(payload)

	endpoint := fmt.Sprintf("%s/ca/events/%s/%s?%s&methodOverride=DELETE",
		calURL, url.PathEscape(pGuid), url.PathEscape(guid),
		buildCalendarQuery(dsid, winStart, winEnd, usertz, lang))

	httpReq, err := s.NewRequest(http.MethodPost, endpoint, string(payloadBytes))
	if err != nil {
		return marshalCalendarMutationResult(failBase(ClassifyNetErr(err), 0, err.Error()), pGuid, guid, "")
	}
	resp, err := s.Client.Do(httpReq)
	if err != nil {
		return marshalCalendarMutationResult(failBase(ClassifyNetErr(err), 0, err.Error()), pGuid, guid, "")
	}
	defer resp.Body.Close()

	s.ExtractAndSaveCookies(resp)
	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return marshalCalendarMutationResult(failBase(ErrCodeNetwork, resp.StatusCode, err.Error()), pGuid, guid, "")
	}
	// Treat 404 on DELETE as idempotent success (event already deleted on another Apple device).
	if resp.StatusCode == http.StatusOK || resp.StatusCode == http.StatusNotFound {
		return marshalCalendarMutationResult(okBase(), pGuid, guid, "")
	}
	preview := string(bodyBytes)
	if len(preview) > 256 {
		preview = preview[:256] + "..."
	}
	return marshalCalendarMutationResult(failBase(ClassifyHTTPStatus(resp.StatusCode), resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview)), pGuid, guid, "")
}

func buildCalendarUpsertPayload(
	req CalendarEventUpsertRequest,
	guid string,
	clientStateCols []map[string]string,
	existingEvent map[string]interface{},
	existingInvitees []interface{},
) ([]byte, error) {
	evMap := make(map[string]interface{})
	for k, v := range existingEvent {
		evMap[k] = v
	}

	evMap["pGuid"] = req.PGuid
	evMap["guid"] = guid
	evMap["title"] = req.Title
	evMap["location"] = req.Location
	cleanDesc := strings.TrimSpace(req.Description)
	// Defensive: if updating an existing event that already has a dedicated `url` field, strip
	// a trailing legacy copy of that exact URL from `description` so edits never duplicate it.
	if existingURL, ok := evMap["url"].(string); ok {
		if eu := strings.TrimSpace(existingURL); eu != "" && cleanDesc != "" {
			if cleanDesc == eu {
				cleanDesc = ""
			} else if strings.HasSuffix(cleanDesc, "\n\n"+eu) {
				cleanDesc = strings.TrimSpace(strings.TrimSuffix(cleanDesc, "\n\n"+eu))
			} else if strings.HasSuffix(cleanDesc, "\n"+eu) {
				cleanDesc = strings.TrimSpace(strings.TrimSuffix(cleanDesc, "\n"+eu))
			}
		}
	}
	evMap["description"] = cleanDesc
	if req.URL != "" {
		evMap["url"] = req.URL
	} else if _, had := evMap["url"]; !had {
		evMap["url"] = ""
	}
	evMap["allDay"] = req.AllDay
	evMap["transparent"] = req.Transparent
	evMap["extendedDetailsAreIncluded"] = true
	if _, had := evMap["icon"]; !had {
		evMap["icon"] = 0
	}
	if strings.TrimSpace(req.Etag) != "" {
		evMap["etag"] = strings.TrimSpace(req.Etag)
	}

	if req.AllDay {
		startArr := encodeStartDateArray(CalendarDateParts{Year: req.Start.Year, Month: req.Start.Month, Day: req.Start.Day})
		endArr := encodeStartDateArray(CalendarDateParts{Year: req.End.Year, Month: req.End.Month, Day: req.End.Day})
		evMap["tz"] = nil
		evMap["startDate"] = startArr
		evMap["localStartDate"] = startArr
		evMap["endDate"] = endArr
		evMap["localEndDate"] = endArr
		evMap["duration"] = allDayDurationMinutes(req.Start, req.End)
	} else {
		tz := strings.TrimSpace(req.Timezone)
		if tz == "" {
			tz = "UTC"
		}
		startArr := encodeStartDateArray(req.Start)
		endArr := encodeEndDateArray(req.End)
		evMap["tz"] = tz
		evMap["startDate"] = startArr
		evMap["localStartDate"] = startArr
		evMap["endDate"] = endArr
		evMap["localEndDate"] = endArr
		dur := req.DurationMinutes
		if dur < 0 {
			dur = 0
		}
		evMap["duration"] = dur
	}

	// Build Alarm[] with JSON object measurement (probed in C2).
	alarmIDs := make([]string, 0, len(req.ReminderMinutes))
	alarmObjs := make([]map[string]interface{}, 0, len(req.ReminderMinutes))
	seenMins := make(map[int]struct{}, len(req.ReminderMinutes))
	for _, mins := range req.ReminderMinutes {
		if mins < 0 {
			continue
		}
		if _, dup := seenMins[mins]; dup {
			continue
		}
		seenMins[mins] = struct{}{}
		alarmGuid := fmt.Sprintf("%s:%s", guid, strings.ToUpper(generateClientID()))
		alarmIDs = append(alarmIDs, alarmGuid)
		alarmObjs = append(alarmObjs, map[string]interface{}{
			"guid":            alarmGuid,
			"pGuid":           guid,
			"isLocationBased": false,
			"messageType":     "message",
			"measurement":     buildAlarmMeasurementObject(mins),
		})
	}
	evMap["alarms"] = alarmIDs

	root := map[string]interface{}{
		"Event": evMap,
		"ClientState": map[string]interface{}{
			"Collection": clientStateCols,
		},
	}
	if len(alarmObjs) > 0 {
		root["Alarm"] = alarmObjs
	}
	if len(existingInvitees) > 0 {
		root["Invitee"] = existingInvitees
	}

	// Optional RRULE -> top-level Recurrence[] (probed in C2 Variant 3b).
	if rec := rruleToRecurrence(req.RRule, guid); rec != nil {
		evMap["recurrence"] = rec.Guid
		evMap["recurrenceMaster"] = true
		evMap["recurrenceException"] = false
		root["Recurrence"] = []wireCalendarRecurrence{*rec}
	} else {
		delete(evMap, "recurrence")
		evMap["recurrenceMaster"] = false
		evMap["recurrenceException"] = false
	}

	return json.Marshal(root)
}

func encodeStartDateArray(p CalendarDateParts) []int {
	ymd := p.Year*10000 + p.Month*100 + p.Day
	return []int{ymd, p.Year, p.Month, p.Day, p.Hour, p.Minute, p.Hour*60 + p.Minute}
}

func encodeEndDateArray(p CalendarDateParts) []int {
	ymd := p.Year*10000 + p.Month*100 + p.Day
	mins := p.Hour*60 + p.Minute
	// Probed in C0: calendarws encodes endDate[6] as (1440 - minutesFromMidnight).
	return []int{ymd, p.Year, p.Month, p.Day, p.Hour, p.Minute, 1440 - mins}
}

func allDayDurationMinutes(start, end CalendarDateParts) int {
	s := time.Date(start.Year, time.Month(start.Month), start.Day, 0, 0, 0, 0, time.UTC)
	e := time.Date(end.Year, time.Month(end.Month), end.Day, 0, 0, 0, 0, time.UTC)
	diffDays := int(e.Sub(s).Hours() / 24)
	if diffDays <= 0 {
		return 0
	}
	return diffDays * 1440
}

func buildAlarmMeasurementObject(offsetMinutes int) map[string]interface{} {
	if offsetMinutes <= 0 {
		return map[string]interface{}{
			"before":  false,
			"weeks":   0,
			"days":    0,
			"hours":   0,
			"minutes": 0,
			"seconds": 0,
		}
	}
	rem := offsetMinutes
	weeks := rem / (7 * 24 * 60)
	rem %= 7 * 24 * 60
	days := rem / (24 * 60)
	rem %= 24 * 60
	hours := rem / 60
	mins := rem % 60
	return map[string]interface{}{
		"before":  true,
		"weeks":   weeks,
		"days":    days,
		"hours":   hours,
		"minutes": mins,
		"seconds": 0,
	}
}

func calendarWindowAround(p CalendarDateParts) (string, string) {
	if p.Year < 1970 || p.Month < 1 || p.Month > 12 || p.Day < 1 || p.Day > 31 {
		now := time.Now().UTC()
		return now.AddDate(0, 0, -15).Format("2006-01-02"), now.AddDate(0, 0, 15).Format("2006-01-02")
	}
	base := time.Date(p.Year, time.Month(p.Month), p.Day, 0, 0, 0, 0, time.UTC)
	return base.AddDate(0, 0, -7).Format("2006-01-02"), base.AddDate(0, 0, 7).Format("2006-01-02")
}
