package icloudcore

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"
)

// CalendarCollectionDTO represents a single iCloud calendar collection ("Collection" in calendarws).
type CalendarCollectionDTO struct {
	Guid              string `json:"guid"`
	Title             string `json:"title"`
	Color             string `json:"color,omitempty"`
	SymbolicColor     string `json:"symbolicColor,omitempty"`
	Ctag              string `json:"ctag,omitempty"`
	Etag              string `json:"etag,omitempty"`
	Order             int    `json:"order"`
	IsDefault         bool   `json:"isDefault"`
	IsFamily          bool   `json:"isFamily"`
	IsPrivatelyShared bool   `json:"isPrivatelyShared"`
	IsPublished       bool   `json:"isPublished"`
	ReadOnly          bool   `json:"readOnly"`
	Enabled           bool   `json:"enabled"`
	ObjectType        string `json:"objectType,omitempty"`
	SupportedType     string `json:"supportedType,omitempty"`
}

// CalendarCollectionsResult is the JSON envelope returned by FetchCalendarCollections.
type CalendarCollectionsResult struct {
	ResultBase
	Collections []CalendarCollectionDTO `json:"collections"`
}

// CalendarDateParts holds decoded calendar date/time components from iCloud's 7-element date array.
// Note: in calendarws, startDate[6] is minutesFromMidnight while endDate[6] is (1440 - minutesFromMidnight);
// we ignore element [6] on read and compute the exact inverted value on write.
type CalendarDateParts struct {
	Year   int `json:"year"`
	Month  int `json:"month"`
	Day    int `json:"day"`
	Hour   int `json:"hour"`
	Minute int `json:"minute"`
}

// CalendarAlarmDTO represents a deduplicated event reminder parsed from calendarws Alarm[].
type CalendarAlarmDTO struct {
	Guid            string `json:"guid"`
	IsLocationBased bool   `json:"isLocationBased,omitempty"`
	MessageType     string `json:"messageType,omitempty"`
	OffsetMinutes   int    `json:"offsetMinutes"`
	IsAfterStart    bool   `json:"isAfterStart,omitempty"`
}

// CalendarInviteeDTO represents a participant from top-level Invitee[] in /ca/eventdetail.
type CalendarInviteeDTO struct {
	Guid        string `json:"guid,omitempty"`
	Email       string `json:"email,omitempty"`
	CommonName  string `json:"commonName,omitempty"`
	Role        string `json:"role,omitempty"`
	Status      string `json:"status,omitempty"` // ACCEPTED, DECLINED, TENTATIVE, NEEDS-ACTION
	IsOrganizer bool   `json:"isOrganizer,omitempty"`
	IsMe        bool   `json:"isMe,omitempty"`
}

// CalendarAttachmentDTO represents a file attachment attached to an iCloud calendar event.
type CalendarAttachmentDTO struct {
	ID   string `json:"id,omitempty"`
	Name string `json:"name,omitempty"`
	Size int64  `json:"size,omitempty"`
	Type string `json:"type,omitempty"`
	URL  string `json:"url,omitempty"`
}

// CalendarEventDTO represents a normalized calendar event (master, single, exception, or occurrence).
type CalendarEventDTO struct {
	SyncKey             string                  `json:"syncKey"`
	Guid                string                  `json:"guid"`
	PGuid               string                  `json:"pGuid"`
	Etag                string                  `json:"etag,omitempty"`
	Title               string                  `json:"title"`
	Location            string                  `json:"location,omitempty"`
	Description         string                  `json:"description,omitempty"`
	URL                 string                  `json:"url,omitempty"`
	Organizer           string                  `json:"organizer,omitempty"`
	AllDay              bool                    `json:"allDay"`
	Timezone            string                  `json:"tz,omitempty"`
	StartDateTZOffset   string                  `json:"startDateTZOffset,omitempty"`
	DurationMinutes     int                     `json:"duration"`
	Start               CalendarDateParts       `json:"start"`
	End                 CalendarDateParts       `json:"end"`
	LocalStart          *CalendarDateParts      `json:"localStart,omitempty"`
	LocalEnd            *CalendarDateParts      `json:"localEnd,omitempty"`
	ReadOnly            bool                    `json:"readOnly"`
	Transparent         bool                    `json:"transparent"`
	RecurrenceMaster    bool                    `json:"recurrenceMaster"`
	RecurrenceException bool                    `json:"recurrenceException"`
	RecurrenceGroupID   string                  `json:"recurrenceGroupId,omitempty"`
	RRule               string                  `json:"rrule,omitempty"`
	HasAttachments      bool                    `json:"hasAttachments,omitempty"`
	Alarms              []CalendarAlarmDTO      `json:"alarms,omitempty"`
	Invitees            []CalendarInviteeDTO    `json:"invitees,omitempty"`
	Attachments         []CalendarAttachmentDTO `json:"attachments,omitempty"`
}

// CalendarEventsResult is the JSON envelope returned by FetchCalendarEvents and FetchCalendarEventDetail.
type CalendarEventsResult struct {
	ResultBase
	Events []CalendarEventDTO `json:"events"`
}

func marshalCalendarCollectionsResult(base ResultBase, cols []CalendarCollectionDTO) string {
	if cols == nil {
		cols = []CalendarCollectionDTO{}
	}
	b, _ := json.Marshal(CalendarCollectionsResult{
		ResultBase:  base,
		Collections: cols,
	})
	return string(b)
}

func marshalCalendarEventsResult(base ResultBase, events []CalendarEventDTO) string {
	if events == nil {
		events = []CalendarEventDTO{}
	}
	b, _ := json.Marshal(CalendarEventsResult{
		ResultBase: base,
		Events:     events,
	})
	return string(b)
}

func (s *Session) calendarEndpoint() (string, string) {
	s.mu.RLock()
	calURL := s.CalendarwsURL
	dsid := s.DSID
	accountInfo := s.AccountInfoJSON
	s.mu.RUnlock()

	if calURL == "" && accountInfo != "" {
		calURL = calendarEndpointFromAccountInfo(accountInfo)
		if calURL != "" {
			s.mu.Lock()
			if s.CalendarwsURL == "" {
				s.CalendarwsURL = calURL
			}
			s.mu.Unlock()
		}
	}
	return strings.TrimRight(calURL, "/"), dsid
}

func calendarEndpointFromAccountInfo(accountInfoJSON string) string {
	if accountInfoJSON == "" {
		return ""
	}
	var resp ValidateResponse
	if err := json.Unmarshal([]byte(accountInfoJSON), &resp); err != nil {
		return ""
	}
	if ws, ok := resp.Webservices["calendar"]; ok {
		return normalizeDrivewsURL(ws.URL)
	}
	return ""
}

func buildCalendarQuery(dsid, startDate, endDate, usertz, lang string) string {
	if strings.TrimSpace(usertz) == "" {
		usertz = "UTC"
	}
	if strings.TrimSpace(lang) == "" {
		lang = "en-us"
	}
	q := url.Values{}
	if dsid != "" {
		q.Set("dsid", dsid)
	}
	q.Set("lang", lang)
	q.Set("usertz", usertz)
	if startDate != "" {
		q.Set("startDate", startDate)
	}
	if endDate != "" {
		q.Set("endDate", endDate)
	}
	return q.Encode()
}

// FetchCalendarCollections fetches all iCloud calendar collections via GET /ca/allcollections.
func FetchCalendarCollections(usertz, lang string) string {
	s := GetSession()
	if s == nil {
		return marshalCalendarCollectionsResult(failBase(ErrCodeAuthExpired, 0, "No active session"), nil)
	}
	cols, base := s.fetchCalendarCollectionsInternal(usertz, lang)
	return marshalCalendarCollectionsResult(base, cols)
}

func (s *Session) fetchCalendarCollectionsInternal(usertz, lang string) ([]CalendarCollectionDTO, ResultBase) {
	calURL, dsid := s.calendarEndpoint()
	if calURL == "" {
		return nil, failBase(ErrCodeAuthExpired, 0, "CalendarwsURL is not set")
	}

	now := time.Now().UTC()
	startDate := now.AddDate(0, 0, -15).Format("2006-01-02")
	endDate := now.AddDate(0, 0, 15).Format("2006-01-02")
	endpoint := calURL + "/ca/allcollections?" + buildCalendarQuery(dsid, startDate, endDate, usertz, lang)

	req, err := s.NewRequest(http.MethodGet, endpoint, "")
	if err != nil {
		return nil, failBase(ClassifyNetErr(err), 0, err.Error())
	}

	resp, err := s.Client.Do(req)
	if err != nil {
		return nil, failBase(ClassifyNetErr(err), 0, err.Error())
	}
	defer resp.Body.Close()

	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return nil, failBase(ErrCodeNetwork, resp.StatusCode, "Failed to read response body: "+err.Error())
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		preview := string(bodyBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return nil, failBase(errCode, resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview))
	}

	trimmed := bytes.TrimSpace(bodyBytes)
	if len(trimmed) == 0 || string(trimmed) == "{}" {
		return []CalendarCollectionDTO{}, okBase()
	}

	var wire struct {
		Collection []CalendarCollectionDTO `json:"Collection"`
	}
	if err := json.Unmarshal(trimmed, &wire); err != nil {
		return nil, failBase(ErrCodeParse, resp.StatusCode, "Failed to parse collections JSON: "+err.Error())
	}
	return wire.Collection, okBase()
}

// FetchCalendarEvents fetches calendar events and their alarms/recurrences/attachments in
// [startDate, endDate] (YYYY-MM-DD) via GET /ca/events.
func FetchCalendarEvents(startDate, endDate, usertz, lang string) string {
	s := GetSession()
	if s == nil {
		return marshalCalendarEventsResult(failBase(ErrCodeAuthExpired, 0, "No active session"), nil)
	}
	calURL, dsid := s.calendarEndpoint()
	if calURL == "" {
		return marshalCalendarEventsResult(failBase(ErrCodeAuthExpired, 0, "CalendarwsURL is not set"), nil)
	}

	endpoint := calURL + "/ca/events?" + buildCalendarQuery(dsid, startDate, endDate, usertz, lang)
	return s.fetchCalendarEventsFromURL(endpoint)
}

// FetchCalendarEventDetail fetches extended details (including top-level Invitee[] and Recurrence[])
// for a single event via GET /ca/eventdetail/{pGuid}/{guid}.
func FetchCalendarEventDetail(pGuid, guid, usertz, lang string) string {
	s := GetSession()
	if s == nil {
		return marshalCalendarEventsResult(failBase(ErrCodeAuthExpired, 0, "No active session"), nil)
	}
	calURL, dsid := s.calendarEndpoint()
	if calURL == "" {
		return marshalCalendarEventsResult(failBase(ErrCodeAuthExpired, 0, "CalendarwsURL is not set"), nil)
	}
	if strings.TrimSpace(pGuid) == "" || strings.TrimSpace(guid) == "" {
		return marshalCalendarEventsResult(failBase(ErrCodeUnknown, 0, "pGuid and guid are required"), nil)
	}

	now := time.Now().UTC()
	startDate := now.AddDate(0, 0, -15).Format("2006-01-02")
	endDate := now.AddDate(0, 0, 15).Format("2006-01-02")
	endpoint := fmt.Sprintf("%s/ca/eventdetail/%s/%s?%s",
		calURL,
		url.PathEscape(pGuid),
		url.PathEscape(guid),
		buildCalendarQuery(dsid, startDate, endDate, usertz, lang),
	)
	return s.fetchCalendarEventsFromURL(endpoint)
}

func (s *Session) fetchCalendarEventsFromURL(endpoint string) string {
	bodyBytes, status, base := s.doCalendarGet(endpoint)
	if !base.Success {
		return marshalCalendarEventsResult(base, nil)
	}

	events, err := parseCalendarEventsPayload(bodyBytes)
	if err != nil {
		return marshalCalendarEventsResult(failBase(ErrCodeParse, status, "Failed to parse calendar events JSON: "+err.Error()), nil)
	}
	return marshalCalendarEventsResult(okBase(), events)
}

func (s *Session) doCalendarGet(endpoint string) ([]byte, int, ResultBase) {
	req, err := s.NewRequest(http.MethodGet, endpoint, "")
	if err != nil {
		return nil, 0, failBase(ClassifyNetErr(err), 0, err.Error())
	}

	resp, err := s.Client.Do(req)
	if err != nil {
		return nil, 0, failBase(ClassifyNetErr(err), 0, err.Error())
	}
	defer resp.Body.Close()

	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return nil, resp.StatusCode, failBase(ErrCodeNetwork, resp.StatusCode, "Failed to read response body: "+err.Error())
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		preview := string(bodyBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return nil, resp.StatusCode, failBase(errCode, resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview))
	}
	return bodyBytes, resp.StatusCode, okBase()
}

type wireCalendarAlarm struct {
	Guid            string          `json:"guid"`
	PGuid           string          `json:"pGuid"`
	IsLocationBased bool            `json:"isLocationBased"`
	MessageType     string          `json:"messageType"`
	Measurement     json.RawMessage `json:"measurement"`
}

type wireCalendarInvitee struct {
	Guid        string `json:"guid"`
	PGuid       string `json:"pGuid"`
	Email       string `json:"email"`
	CommonName  string `json:"commonName"`
	Role        string `json:"role"`
	Status      string `json:"inviteeStatus"`
	IsOrganizer bool   `json:"isOrganizer"`
	IsMe        bool   `json:"isMe"`
}

type wireCalendarAttachment struct {
	ID   string          `json:"id"`
	Name string          `json:"name"`
	Size json.RawMessage `json:"size"` // string "386976" or number in Apple payloads
	Type string          `json:"type"`
	URL  string          `json:"url"`
}

type wireCalendarRecurrence struct {
	Guid       string   `json:"guid"`
	PGuid      string   `json:"pGuid"`
	Freq       string   `json:"freq"` // daily, weekly, monthly, yearly
	Interval   int      `json:"interval,omitempty"`
	Count      int      `json:"count,omitempty"`
	Until      []int    `json:"until,omitempty"`
	ByDay      []string `json:"byDay,omitempty"`
	ByMonthDay []int    `json:"byMonthDay,omitempty"`
	ByMonth    []int    `json:"byMonth,omitempty"`
	WeekStart  string   `json:"weekStart,omitempty"`
}

type wireCalendarEvent struct {
	Guid                string                   `json:"guid"`
	PGuid               string                   `json:"pGuid"`
	Etag                string                   `json:"etag"`
	Title               string                   `json:"title"`
	Location            string                   `json:"location"`
	Description         string                   `json:"description"`
	URL                 string                   `json:"url"`
	Organizer           string                   `json:"organizer"`
	AllDay              bool                     `json:"allDay"`
	Timezone            *string                  `json:"tz"`
	StartDateTZOffset   string                   `json:"startDateTZOffset"`
	Duration            int                      `json:"duration"`
	StartDate           []int                    `json:"startDate"`
	EndDate             []int                    `json:"endDate"`
	LocalStartDate      []int                    `json:"localStartDate"`
	LocalEndDate        []int                    `json:"localEndDate"`
	ReadOnly            bool                     `json:"readOnly"`
	Transparent         bool                     `json:"transparent"`
	RecurrenceMaster    bool                     `json:"recurrenceMaster"`
	RecurrenceException bool                     `json:"recurrenceException"`
	RecurrenceGroupID   string                   `json:"recurrenceGroupId"`
	Recurrence          json.RawMessage          `json:"recurrence"` // string ID or null
	HasAttachments      bool                     `json:"hasAttachments"`
	Alarms              []string                 `json:"alarms"`
	Invitees            []string                 `json:"invitees"` // string IDs referencing top-level Invitee[]
	Attachments         []wireCalendarAttachment `json:"attachments"`
}

type wireCalendarPayload struct {
	Event      []wireCalendarEvent      `json:"Event"`
	Alarm      []wireCalendarAlarm      `json:"Alarm"`
	Invitee    []wireCalendarInvitee    `json:"Invitee"`
	Recurrence []wireCalendarRecurrence `json:"Recurrence"`
}

func parseCalendarEventsPayload(bodyBytes []byte) ([]CalendarEventDTO, error) {
	trimmed := bytes.TrimSpace(bodyBytes)
	if len(trimmed) == 0 || string(trimmed) == "{}" {
		return []CalendarEventDTO{}, nil
	}

	var wire wireCalendarPayload
	if err := json.Unmarshal(trimmed, &wire); err != nil {
		return nil, err
	}

	// Deduplicate top-level Alarm[] by guid.
	alarmByGuid := make(map[string]CalendarAlarmDTO, len(wire.Alarm))
	for _, a := range wire.Alarm {
		if a.Guid == "" {
			continue
		}
		if _, exists := alarmByGuid[a.Guid]; exists {
			continue
		}
		offsetMin, isAfter := parseAlarmMeasurement(a.Measurement)
		alarmByGuid[a.Guid] = CalendarAlarmDTO{
			Guid:            a.Guid,
			IsLocationBased: a.IsLocationBased,
			MessageType:     a.MessageType,
			OffsetMinutes:   offsetMin,
			IsAfterStart:    isAfter,
		}
	}

	// Index top-level Invitee[] by guid AND by pGuid (event guid).
	inviteeByGuid := make(map[string]CalendarInviteeDTO, len(wire.Invitee))
	inviteesByEvent := make(map[string][]CalendarInviteeDTO)
	for _, inv := range wire.Invitee {
		dto := CalendarInviteeDTO{
			Guid:        inv.Guid,
			Email:       strings.TrimSpace(inv.Email),
			CommonName:  strings.TrimSpace(inv.CommonName),
			Role:        strings.TrimSpace(inv.Role),
			Status:      strings.TrimSpace(inv.Status),
			IsOrganizer: inv.IsOrganizer,
			IsMe:        inv.IsMe,
		}
		if inv.Guid != "" {
			if _, exists := inviteeByGuid[inv.Guid]; !exists {
				inviteeByGuid[inv.Guid] = dto
			}
		}
		if inv.PGuid != "" {
			inviteesByEvent[inv.PGuid] = append(inviteesByEvent[inv.PGuid], dto)
		}
	}

	// Index top-level Recurrence[] by guid and by pGuid.
	recByGuid := make(map[string]wireCalendarRecurrence, len(wire.Recurrence))
	recByEvent := make(map[string]wireCalendarRecurrence, len(wire.Recurrence))
	for _, r := range wire.Recurrence {
		if r.Guid != "" {
			recByGuid[r.Guid] = r
		}
		if r.PGuid != "" {
			recByEvent[r.PGuid] = r
		}
	}

	// Identify which recurring event guids have a master event with a resolved RRULE.
	// When a master event has an RRULE, Android CalendarContract natively expands occurrences,
	// so we emit the master (with RRule) + any recurrenceException rows, skipping shadow copies.
	masterHasRRule := make(map[string]bool)
	guidCounts := make(map[string]int, len(wire.Event))
	for _, ev := range wire.Event {
		guidCounts[ev.Guid]++
		if ev.RecurrenceMaster {
			if rrule := resolveEventRRule(ev, recByGuid, recByEvent); rrule != "" {
				masterHasRRule[ev.Guid] = true
			}
		}
	}

	out := make([]CalendarEventDTO, 0, len(wire.Event))
	seenSyncKeys := make(map[string]struct{}, len(wire.Event))

	for _, ev := range wire.Event {
		// Skip pure expanded shadow occurrences when the master already carries an RRULE.
		if masterHasRRule[ev.Guid] && !ev.RecurrenceMaster && !ev.RecurrenceException {
			continue
		}

		startParts, okStart := decodeCalendarDateArray(ev.StartDate)
		if !okStart {
			startParts, okStart = decodeCalendarDateArray(ev.LocalStartDate)
			if !okStart {
				continue
			}
		}
		endParts, okEnd := decodeCalendarDateArray(ev.EndDate)
		if !okEnd {
			endParts, okEnd = decodeCalendarDateArray(ev.LocalEndDate)
			if !okEnd {
				endParts = startParts
			}
		}

		rrule := ""
		if ev.RecurrenceMaster {
			rrule = resolveEventRRule(ev, recByGuid, recByEvent)
		}

		syncKey := ev.Guid
		if (guidCounts[ev.Guid] > 1 && !(ev.RecurrenceMaster && masterHasRRule[ev.Guid])) || ev.RecurrenceException {
			syncKey = fmt.Sprintf("%s#%04d%02d%02d_%02d%02d",
				ev.Guid, startParts.Year, startParts.Month, startParts.Day, startParts.Hour, startParts.Minute)
		}
		if _, dup := seenSyncKeys[syncKey]; dup {
			continue
		}
		seenSyncKeys[syncKey] = struct{}{}

		tz := ""
		if ev.Timezone != nil {
			tz = strings.TrimSpace(*ev.Timezone)
		}

		dto := CalendarEventDTO{
			SyncKey:             syncKey,
			Guid:                ev.Guid,
			PGuid:               ev.PGuid,
			Etag:                ev.Etag,
			Title:               ev.Title,
			Location:            ev.Location,
			Description:         ev.Description,
			URL:                 ev.URL,
			Organizer:           strings.TrimSpace(ev.Organizer),
			AllDay:              ev.AllDay,
			Timezone:            tz,
			StartDateTZOffset:   ev.StartDateTZOffset,
			DurationMinutes:     ev.Duration,
			Start:               startParts,
			End:                 endParts,
			ReadOnly:            ev.ReadOnly,
			Transparent:         ev.Transparent,
			RecurrenceMaster:    ev.RecurrenceMaster,
			RecurrenceException: ev.RecurrenceException,
			RecurrenceGroupID:   ev.RecurrenceGroupID,
			RRule:               rrule,
			HasAttachments:      ev.HasAttachments || len(ev.Attachments) > 0,
		}
		if ls, ok := decodeCalendarDateArray(ev.LocalStartDate); ok {
			dto.LocalStart = &ls
		}
		if le, ok := decodeCalendarDateArray(ev.LocalEndDate); ok {
			dto.LocalEnd = &le
		}

		if len(ev.Alarms) > 0 {
			seenEventAlarms := make(map[string]struct{}, len(ev.Alarms))
			for _, ag := range ev.Alarms {
				if _, dup := seenEventAlarms[ag]; dup {
					continue
				}
				seenEventAlarms[ag] = struct{}{}
				if resolved, ok := alarmByGuid[ag]; ok {
					dto.Alarms = append(dto.Alarms, resolved)
				}
			}
		}

		// Attach Invitees (prefer explicit Event.invitees IDs, fallback to Invitee[].pGuid).
		if len(ev.Invitees) > 0 {
			seenInv := make(map[string]struct{}, len(ev.Invitees))
			for _, ig := range ev.Invitees {
				if _, dup := seenInv[ig]; dup {
					continue
				}
				seenInv[ig] = struct{}{}
				if resolved, ok := inviteeByGuid[ig]; ok {
					dto.Invitees = append(dto.Invitees, resolved)
				}
			}
		} else if list := inviteesByEvent[ev.Guid]; len(list) > 0 {
			dto.Invitees = append(dto.Invitees, list...)
		}

		// Attach file attachments.
		if len(ev.Attachments) > 0 {
			dto.Attachments = make([]CalendarAttachmentDTO, 0, len(ev.Attachments))
			for _, att := range ev.Attachments {
				dto.Attachments = append(dto.Attachments, CalendarAttachmentDTO{
					ID:   att.ID,
					Name: strings.TrimSpace(att.Name),
					Size: parseFlexibleInt64(att.Size),
					Type: strings.TrimSpace(att.Type),
					URL:  strings.TrimSpace(att.URL),
				})
			}
		}

		out = append(out, dto)
	}

	return out, nil
}

func resolveEventRRule(
	ev wireCalendarEvent,
	recByGuid map[string]wireCalendarRecurrence,
	recByEvent map[string]wireCalendarRecurrence,
) string {
	trimmed := bytes.TrimSpace(ev.Recurrence)
	if len(trimmed) > 0 && trimmed[0] == '"' {
		var recID string
		if err := json.Unmarshal(trimmed, &recID); err == nil && recID != "" {
			if rec, ok := recByGuid[recID]; ok {
				return recurrenceToRRule(rec)
			}
		}
	}
	if rec, ok := recByEvent[ev.Guid]; ok {
		return recurrenceToRRule(rec)
	}
	return ""
}

// recurrenceToRRule converts an iCloud calendarws Recurrence object into an RFC 5545 RRULE string.
func recurrenceToRRule(rec wireCalendarRecurrence) string {
	freq := strings.ToUpper(strings.TrimSpace(rec.Freq))
	switch freq {
	case "DAILY", "WEEKLY", "MONTHLY", "YEARLY":
	default:
		return ""
	}
	parts := []string{"FREQ=" + freq}
	if rec.Interval > 1 {
		parts = append(parts, fmt.Sprintf("INTERVAL=%d", rec.Interval))
	}
	if rec.Count > 0 {
		parts = append(parts, fmt.Sprintf("COUNT=%d", rec.Count))
	} else if u, ok := decodeCalendarDateArray(rec.Until); ok {
		parts = append(parts, fmt.Sprintf("UNTIL=%04d%02d%02dT%02d%02d00Z", u.Year, u.Month, u.Day, u.Hour, u.Minute))
	}
	if len(rec.ByDay) > 0 {
		upper := make([]string, 0, len(rec.ByDay))
		for _, d := range rec.ByDay {
			if clean := strings.ToUpper(strings.TrimSpace(d)); clean != "" {
				upper = append(upper, clean)
			}
		}
		if len(upper) > 0 {
			parts = append(parts, "BYDAY="+strings.Join(upper, ","))
		}
	}
	if len(rec.ByMonthDay) > 0 {
		nums := make([]string, 0, len(rec.ByMonthDay))
		for _, n := range rec.ByMonthDay {
			nums = append(nums, strconv.Itoa(n))
		}
		parts = append(parts, "BYMONTHDAY="+strings.Join(nums, ","))
	}
	if len(rec.ByMonth) > 0 {
		nums := make([]string, 0, len(rec.ByMonth))
		for _, n := range rec.ByMonth {
			nums = append(nums, strconv.Itoa(n))
		}
		parts = append(parts, "BYMONTH="+strings.Join(nums, ","))
	}
	if wkst := strings.ToUpper(strings.TrimSpace(rec.WeekStart)); wkst != "" {
		parts = append(parts, "WKST="+wkst)
	}
	return strings.Join(parts, ";")
}

// rruleToRecurrence converts an RFC 5545 RRULE (from Android CalendarContract.Events.RRULE)
// into a calendarws top-level Recurrence object.
func rruleToRecurrence(rrule, eventGuid string) *wireCalendarRecurrence {
	clean := strings.TrimSpace(rrule)
	clean = strings.TrimPrefix(clean, "RRULE:")
	if clean == "" {
		return nil
	}
	rec := &wireCalendarRecurrence{
		Guid:     eventGuid + ":RECURRENCE",
		PGuid:    eventGuid,
		Interval: 1,
	}
	for _, token := range strings.Split(clean, ";") {
		kv := strings.SplitN(strings.TrimSpace(token), "=", 2)
		if len(kv) != 2 {
			continue
		}
		k := strings.ToUpper(strings.TrimSpace(kv[0]))
		v := strings.TrimSpace(kv[1])
		switch k {
		case "FREQ":
			lv := strings.ToLower(v)
			switch lv {
			case "daily", "weekly", "monthly", "yearly":
				rec.Freq = lv
			}
		case "INTERVAL":
			if n, err := strconv.Atoi(v); err == nil && n > 0 {
				rec.Interval = n
			}
		case "COUNT":
			if n, err := strconv.Atoi(v); err == nil && n > 0 {
				rec.Count = n
			}
		case "UNTIL":
			if arr := parseRRuleUntilToDateArray(v); arr != nil {
				rec.Until = arr
			}
		case "BYDAY":
			for _, d := range strings.Split(v, ",") {
				if cd := strings.ToUpper(strings.TrimSpace(d)); cd != "" {
					rec.ByDay = append(rec.ByDay, cd)
				}
			}
		case "BYMONTHDAY":
			for _, s := range strings.Split(v, ",") {
				if n, err := strconv.Atoi(strings.TrimSpace(s)); err == nil && n != 0 {
					rec.ByMonthDay = append(rec.ByMonthDay, n)
				}
			}
		case "BYMONTH":
			for _, s := range strings.Split(v, ",") {
				if n, err := strconv.Atoi(strings.TrimSpace(s)); err == nil && n >= 1 && n <= 12 {
					rec.ByMonth = append(rec.ByMonth, n)
				}
			}
		case "WKST":
			rec.WeekStart = strings.ToUpper(v)
		}
	}
	if rec.Freq == "" {
		return nil
	}
	return rec
}

func parseRRuleUntilToDateArray(v string) []int {
	// Supports YYYYMMDD or YYYYMMDDTHHMMSS[Z]
	v = strings.TrimSuffix(strings.ToUpper(strings.TrimSpace(v)), "Z")
	if len(v) < 8 {
		return nil
	}
	y, err1 := strconv.Atoi(v[0:4])
	m, err2 := strconv.Atoi(v[4:6])
	d, err3 := strconv.Atoi(v[6:8])
	if err1 != nil || err2 != nil || err3 != nil {
		return nil
	}
	h, min := 23, 59
	if len(v) >= 13 && v[8] == 'T' {
		if hh, e := strconv.Atoi(v[9:11]); e == nil {
			h = hh
		}
		if mm, e := strconv.Atoi(v[11:13]); e == nil {
			min = mm
		}
	}
	ymd := y*10000 + m*100 + d
	return []int{ymd, y, m, d, h, min, h*60 + min}
}

func parseFlexibleInt64(raw json.RawMessage) int64 {
	trimmed := bytes.TrimSpace(raw)
	if len(trimmed) == 0 || string(trimmed) == "null" {
		return 0
	}
	if trimmed[0] == '"' {
		var s string
		if err := json.Unmarshal(trimmed, &s); err == nil {
			if n, err := strconv.ParseInt(strings.TrimSpace(s), 10, 64); err == nil {
				return n
			}
		}
		return 0
	}
	var n int64
	if err := json.Unmarshal(trimmed, &n); err == nil {
		return n
	}
	return 0
}

func decodeCalendarDateArray(arr []int) (CalendarDateParts, bool) {
	if len(arr) < 6 {
		return CalendarDateParts{}, false
	}
	return CalendarDateParts{
		Year:   arr[1],
		Month:  arr[2],
		Day:    arr[3],
		Hour:   arr[4],
		Minute: arr[5],
	}, true
}

func parseAlarmMeasurement(raw json.RawMessage) (int, bool) {
	trimmed := bytes.TrimSpace(raw)
	if len(trimmed) == 0 || string(trimmed) == "null" {
		return 0, false
	}
	if trimmed[0] == '"' {
		var unquoted string
		if err := json.Unmarshal(trimmed, &unquoted); err != nil {
			return 0, false
		}
		trimmed = bytes.TrimSpace([]byte(unquoted))
		if len(trimmed) == 0 {
			return 0, false
		}
	}
	var m struct {
		Before  bool `json:"before"`
		Weeks   int  `json:"weeks"`
		Days    int  `json:"days"`
		Hours   int  `json:"hours"`
		Minutes int  `json:"minutes"`
		Seconds int  `json:"seconds"`
	}
	if err := json.Unmarshal(trimmed, &m); err != nil {
		return 0, false
	}
	total := m.Weeks*7*24*60 + m.Days*24*60 + m.Hours*60 + m.Minutes
	if m.Seconds >= 30 {
		total++
	}
	if total < 0 {
		total = -total
	}
	isAfter := !m.Before && total > 0
	return total, isAfter
}
