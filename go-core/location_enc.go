package icloudcore

import (
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"strings"
	"time"

	"howett.net/plist"
)

// Building `CPLAsset.locationEnc` for uploads (ISS-043).
//
// ## What it is
//
// A serialized `CLLocation`, base64-wrapped and encoded as a **binary plist**. Measured on a
// genuine Apple upload (`IMG_2123.HEIC`, 187 bytes decoded) it holds exactly eight keys:
//
//	{
//	  course:    15.10289193302892   // CLLocation.course, degrees
//	  speed:     0.0                 // CLLocation.speed, m/s
//	  alt:       27.253329884908833  // CLLocation.altitude, metres
//	  lon:       120.17141666666667
//	  vertAcc:   0.0                 // CLLocation.verticalAccuracy
//	  lat:       35.955330000000004
//	  timestamp: <date> 2026-10-22T08:54:58Z   // CLLocation.timestamp, a plist DATE
//	  horzAcc:   3.9040194535831785  // CLLocation.horizontalAccuracy
//	}
//
// ## Why it matters
//
// `CPLMaster.mediaMetaDataEnc` carries a `{GPS}` dictionary too, and ours was already valid and
// complete enough for our own reader to display the coordinates. The web info panel still showed
// no map. The difference between a native Apple record and ours was this field: Apple writes
// `locationEnc` on **every** `CPLAsset` that has a fix, and we wrote none.
//
// So `{GPS}` is the EXIF view of the position; `locationEnc` is the photo library's own index of
// it, and that index is what the map is built from.
//
// Note the timestamp is a real plist `<date>`, not a string. Writing it as a string decodes as the
// wrong object class.

// BuildLocationEnc renders the `CPLAsset.locationEnc` payload for a capture.
//
// Returns "" when there is no usable coordinate, so callers omit the field rather than posting a
// location at the origin.
//
// `course`, `speed`, `hAcc` and `vAcc` default to 0 when unknown. Apple's own stationary captures
// report 0.0 for speed and vertical accuracy. A wrong accuracy figure only widens the displayed
// uncertainty circle, whereas a wrong coordinate would move the pin.
func BuildLocationEnc(
	lat, lon float64,
	altitude float64,
	course, speed float64,
	hAcc, vAcc float64,
	timestampMillis int64,
) string {
	// A 0,0 pair is what a redacted read looks like, and it is also a real place in the Gulf of
	// Guinea. Treating it as absent has been the rule throughout this codebase (ISS-041).
	if lat == 0 && lon == 0 {
		return ""
	}

	ts := timestampMillis
	if ts <= 0 {
		ts = time.Now().UnixMilli()
	}

	location := map[string]interface{}{
		"lat":       lat,
		"lon":       lon,
		"alt":       altitude,
		"course":    course,
		"speed":     speed,
		"horzAcc":   hAcc,
		"vertAcc":   vAcc,
		"timestamp": time.UnixMilli(ts).UTC(),
	}

	b, err := plist.Marshal(location, plist.BinaryFormat)
	if err != nil {
		return ""
	}

	// Self-check, same policy as mediaMetaDataEnc: never ship bytes a real parser cannot read.
	var verify map[string]interface{}
	if _, err := plist.Unmarshal(b, &verify); err != nil {
		return ""
	}
	if _, ok := verify["lat"]; !ok {
		return ""
	}
	// The date must come back as a date, not a string or an integer. A wrong class here is
	// exactly the kind of defect that only shows up on the receiving client.
	if _, ok := verify["timestamp"].(time.Time); !ok {
		return ""
	}

	return base64.StdEncoding.EncodeToString(b)
}

// parseLocationEnc decodes a base64-encoded binary plist from `CPLAsset.locationEnc`
// and extracts valid WGS-84 (latitude, longitude).
func parseLocationEnc(b64 string) (float64, float64, bool) {
	trimmed := strings.TrimSpace(b64)
	if trimmed == "" {
		return 0, 0, false
	}
	raw, err := base64.StdEncoding.DecodeString(trimmed)
	if err != nil {
		raw, err = base64.RawStdEncoding.DecodeString(trimmed)
		if err != nil {
			return 0, 0, false
		}
	}
	var m map[string]interface{}
	if _, err := plist.Unmarshal(raw, &m); err != nil {
		return 0, 0, false
	}
	lat, okLat := plistFloat(m, "lat")
	if !okLat {
		lat, okLat = plistFloat(m, "latitude")
	}
	lon, okLon := plistFloat(m, "lon")
	if !okLon {
		lon, okLon = plistFloat(m, "longitude")
	}
	if !okLat || !okLon {
		return 0, 0, false
	}
	if !isValidLatLon(lat, lon) {
		return 0, 0, false
	}
	return lat, lon, true
}

func plistFloat(m map[string]interface{}, key string) (float64, bool) {
	v, ok := m[key]
	if !ok || v == nil {
		return 0, false
	}
	switch n := v.(type) {
	case float64:
		return n, true
	case float32:
		return float64(n), true
	case int64:
		return float64(n), true
	case uint64:
		return float64(n), true
	case int:
		return float64(n), true
	default:
		return 0, false
	}
}

func isValidLatLon(lat, lon float64) bool {
	if math.IsNaN(lat) || math.IsInf(lat, 0) || math.IsNaN(lon) || math.IsInf(lon, 0) {
		return false
	}
	if lat == 0 && lon == 0 {
		return false
	}
	if lat < -90 || lat > 90 || lon < -180 || lon > 180 {
		return false
	}
	return true
}

// photoLatLon holds a decoded latitude/longitude pair for batch location lookup.
type photoLatLon struct {
	Latitude  float64 `json:"latitude"`
	Longitude float64 `json:"longitude"`
}

// locationBatchResult is returned by FetchPhotoLocations.
// Only records that actually carry a valid `locationEnc` appear in Items;
// callers mark all requested IDs as checked once Success is true.
type locationBatchResult struct {
	ResultBase
	Items map[string]photoLatLon `json:"items"`
}

const maxLocationBatch = 200

func marshalLocationBatchResult(base ResultBase) string {
	res, _ := json.Marshal(locationBatchResult{
		ResultBase: base,
		Items:      map[string]photoLatLon{},
	})
	return string(res)
}

func extractLocationsFromRecords(records []CKRecord) map[string]photoLatLon {
	items := make(map[string]photoLatLon, len(records)/2)
	for _, rec := range records {
		if rec.RecordName == "" || rec.Deleted || rec.Fields == nil {
			continue
		}
		if lat, lon, ok := parseLocationEnc(rec.Fields["locationEnc"].AsString()); ok {
			items[rec.RecordName] = photoLatLon{
				Latitude:  lat,
				Longitude: lon,
			}
		}
	}
	return items
}

// FetchPhotoLocations batch-fetches `CPLAsset.locationEnc` for up to 200 asset record names.
// Used for lightweight one-time backfill of existing cached photos upgraded from older versions.
func FetchPhotoLocations(assetRecordNamesJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalLocationBatchResult(failBase(ErrCodeAuthExpired, 0, "No active session"))
	}

	var assetNames []string
	if err := json.Unmarshal([]byte(assetRecordNamesJSON), &assetNames); err != nil {
		return marshalLocationBatchResult(failBase(ErrCodeParse, 0, "Invalid asset record names JSON: "+err.Error()))
	}
	if len(assetNames) == 0 {
		res, _ := json.Marshal(locationBatchResult{
			ResultBase: okBase(),
			Items:      map[string]photoLatLon{},
		})
		return string(res)
	}
	if len(assetNames) > maxLocationBatch {
		assetNames = assetNames[:maxLocationBatch]
	}

	recQueries := make([]map[string]string, 0, len(assetNames))
	for _, name := range assetNames {
		if strings.TrimSpace(name) != "" {
			recQueries = append(recQueries, map[string]string{"recordName": name})
		}
	}
	if len(recQueries) == 0 {
		res, _ := json.Marshal(locationBatchResult{
			ResultBase: okBase(),
			Items:      map[string]photoLatLon{},
		})
		return string(res)
	}

	lookupPayload := map[string]interface{}{
		"records":     recQueries,
		"zoneID":      map[string]interface{}{"zoneName": "PrimarySync"},
		"desiredKeys": []string{"locationEnc"},
	}

	reqBody, _ := json.Marshal(lookupPayload)
	reqURL := s.photosBaseURL("records/lookup")

	req, err := s.NewRequest(http.MethodPost, reqURL, string(reqBody))
	if err != nil {
		return marshalLocationBatchResult(failBase(ClassifyNetErr(err), 0, err.Error()))
	}

	resp, err := s.Client.Do(req)
	if err != nil {
		return marshalLocationBatchResult(failBase(ClassifyNetErr(err), 0, err.Error()))
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return marshalLocationBatchResult(failBase(ErrCodeNetwork, 0, err.Error()))
	}

	if resp.StatusCode != http.StatusOK {
		return marshalLocationBatchResult(failBase(
			ClassifyHTTPStatus(resp.StatusCode),
			resp.StatusCode,
			fmt.Sprintf("records/lookup locationEnc HTTP %d: %s", resp.StatusCode, truncateForLog(string(bodyBytes))),
		))
	}

	var queryResp CKQueryResponse
	if err := json.Unmarshal(bodyBytes, &queryResp); err != nil {
		return marshalLocationBatchResult(failBase(ErrCodeParse, resp.StatusCode, "Failed to parse location lookup JSON: "+err.Error()))
	}

	res, _ := json.Marshal(locationBatchResult{
		ResultBase: okBase(),
		Items:      extractLocationsFromRecords(queryResp.Records),
	})
	return string(res)
}
