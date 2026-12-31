package icloudcore

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"strings"
	"sync"
	"time"

	"icloudcore/native"
)

// UploadMetadata contains EXIF and file attributes extracted from Android side
type UploadMetadata struct {
	AssetDate            int64    `json:"assetDate"`            // Epoch millis from EXIF DateTimeOriginal
	OriginalCreationDate int64    `json:"originalCreationDate"` // Epoch millis
	Width                int      `json:"width"`
	Height               int      `json:"height"`
	Orientation          int      `json:"orientation"`
	ItemType             string   `json:"itemType"` // e.g. "public.jpeg", "public.heic", "public.mpeg-4"
	FileType             string   `json:"fileType"` // e.g. "image/jpeg", "image/heic", "video/mp4"
	Lat                  *float64 `json:"lat,omitempty"`
	Lon                  *float64 `json:"lon,omitempty"`

	// Detailed Camera EXIF
	Make             string   `json:"make,omitempty"`
	Model            string   `json:"model,omitempty"`
	Software         string   `json:"software,omitempty"`
	LensModel        string   `json:"lensModel,omitempty"`
	FNumber          *float64 `json:"fNumber,omitempty"`
	ExposureTime     *float64 `json:"exposureTime,omitempty"`
	Iso              *int     `json:"iso,omitempty"`
	FocalLength      *float64 `json:"focalLength,omitempty"`
	FocalLength35    *int     `json:"focalLength35,omitempty"`
	Altitude         *float64 `json:"altitude,omitempty"`
	DateTimeOriginal string   `json:"dateTimeOriginal,omitempty"`
	// OffsetTimeOriginal is EXIF tag 0x9011 (e.g. "+08:00") when present on the photo.
	OffsetTimeOriginal string `json:"offsetTimeOriginal,omitempty"`
	// TimeZoneOffsetSeconds is the capture UTC offset in seconds (e.g. 28800 for +08:00).
	// Required on Android because gomobile's Go runtime has no `/etc/localtime` and therefore
	// defaults `time.Local` to UTC (offset 0), which otherwise shifts Apple Photos display times
	// by the device's UTC offset. Pointer distinguishes explicit 0 (UTC) from omitted.
	TimeZoneOffsetSeconds *int64 `json:"timeZoneOffsetSeconds,omitempty"`
	// LocalTimeZoneId is the device's IANA time zone ID (e.g. "Asia/Shanghai", "America/New_York").
	LocalTimeZoneId string `json:"localTimeZoneId,omitempty"`

	// Video attributes. Apple stores these on `CPLMaster` for every video record; without
	// `videoFrameRate` / `codec` the client has nothing to describe the stream with.
	Codec          string   `json:"codec,omitempty"`
	VideoFrameRate *float64 `json:"videoFrameRate,omitempty"`
	DurationMs     int64    `json:"durationMs,omitempty"`

	// QuickTime metadata injected into the movie header we ship as `moop`.
	//
	// This is what the Apple clients render in the video info panel. Without it the asset plays
	// and shows a duration but reports "no camera information". See quicktime_meta.go.
	VideoMake        string `json:"videoMake,omitempty"`
	VideoModel       string `json:"videoModel,omitempty"`
	VideoSoftware    string `json:"videoSoftware,omitempty"`
	LocationAccuracy string `json:"locationAccuracy,omitempty"`

	// Derivatives & EXIF
	ThumbPath        string `json:"thumbPath,omitempty"` // Local temp file path for resJPEGThumbRes (320px JPEG)
	ThumbWidth       int    `json:"thumbWidth,omitempty"`
	ThumbHeight      int    `json:"thumbHeight,omitempty"`
	MedPath          string `json:"medPath,omitempty"` // Local temp file path for resJPEGMedRes (2048px JPEG)
	MedWidth         int    `json:"medWidth,omitempty"`
	MedHeight        int    `json:"medHeight,omitempty"`
	MediaMetaDataEnc string `json:"mediaMetaDataEnc,omitempty"` // Base64 encoded binary/xml plist
	LocationEnc      string `json:"locationEnc,omitempty"`      // Base64 encoded location

	// Smart-album subtype hints verified against Apple CloudKit records (ISS-100):
	// Panorama (1/1), Screenshot (0/3), Slo-mo (100/100), Time-lapse (101/101), Screen Recording (0/102).
	AssetSubtype   int64 `json:"assetSubtype,omitempty"`
	AssetSubtypeV2 int64 `json:"assetSubtypeV2,omitempty"`
	IsScreenshot   bool  `json:"isScreenshot,omitempty"`

	// Live Photo (Motion Photo) companion attributes
	IsLivePhoto        bool   `json:"isLivePhoto,omitempty"`
	LivePhotoVideoPath string `json:"livePhotoVideoPath,omitempty"` // Local temp file path for companion QuickTime video
	MediaGroupId       string `json:"mediaGroupId,omitempty"`       // UUID pairing the still image and video companion
	VidComplDurValue   int64  `json:"vidComplDurValue,omitempty"`   // Duration in ns (e.g. 2631666667)
	VidComplDurScale   int64  `json:"vidComplDurScale,omitempty"`   // Duration scale (1000000000)
	VidComplDispValue  int64  `json:"vidComplDispValue,omitempty"`  // Display timestamp in ns (e.g. 1349973637)
	VidComplDispScale  int64  `json:"vidComplDispScale,omitempty"`  // Display timestamp scale (1000000000)
	VidComplWidth      int    `json:"vidComplWidth,omitempty"`      // Companion video width
	VidComplHeight     int    `json:"vidComplHeight,omitempty"`     // Companion video height
}

type UploadResult struct {
	Success      bool   `json:"success"`
	MasterID     string `json:"masterId,omitempty"`
	AssetID      string `json:"assetId,omitempty"`
	FileChecksum string `json:"fileChecksum,omitempty"`
	// LocalSha256 is the SHA-256 we computed to sign `/assets/upload`. Returned so the caller can
	// persist it into `upload_queue.localSha256`; without it the local dedupe layer never had
	// anything to match against and always fell through to the network path.
	LocalSha256 string `json:"localSha256,omitempty"`
	// Duplicate is true when the file was already present as a `CPLMaster` and no record was
	// created. Callers must treat it as a success, not a failure.
	Duplicate bool `json:"duplicate,omitempty"`
	// Warnings lists optional fields that were skipped, and why.
	//
	// Optional fields are the ones whose absence degrades the asset without failing the upload
	// (`mediaMetaDataEnc`, `codec`, ...). Swallowing their errors silently is what made ISS-040
	// take two rounds to diagnose: the record looked created, but half its metadata was missing
	// and nothing anywhere said so.
	Warnings  []string `json:"warnings,omitempty"`
	ErrorCode string   `json:"errorCode,omitempty"`
	ErrorMsg  string   `json:"errorMsg,omitempty"`
	// RetryAfter is the server's suggested wait (seconds) before retrying, parsed from CloudKit's
	// `retryAfter` field. Kotlin turns this into `upload_queue.nextAttemptAt` so a 301-second
	// quota/rate-limit response is not hammered four times in five seconds.
	RetryAfter int `json:"retryAfter,omitempty"`
}

func makeUploadError(code string, msg string) string {
	res := UploadResult{
		Success:   false,
		ErrorCode: code,
		ErrorMsg:  msg,
	}
	b, _ := json.Marshal(res)
	return string(b)
}

func makeUploadErrorRetry(code string, msg string, retryAfter int) string {
	res := UploadResult{
		Success:    false,
		ErrorCode:  code,
		ErrorMsg:   msg,
		RetryAfter: retryAfter,
	}
	b, _ := json.Marshal(res)
	return string(b)
}

// parseCloudKitErrorFields extracts `serverErrorCode`, `reason` and `retryAfter` from a CloudKit
// error body. CloudKit wraps business errors in HTTP 4xx/5xx (e.g. 413 QUOTA_EXCEEDED), so the
// HTTP status alone is misleading.
func parseCloudKitErrorFields(body []byte) (serverErrorCode, reason string, retryAfter int) {
	var parsed struct {
		ServerErrorCode string `json:"serverErrorCode"`
		ErrorClass      string `json:"errorClass"`
		Error           string `json:"error"`
		Reason          string `json:"reason"`
		RetryAfter      int    `json:"retryAfter"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return "", "", 0
	}
	code := parsed.ServerErrorCode
	if code == "" {
		code = parsed.ErrorClass
	}
	if code == "" {
		code = parsed.Error
	}
	return code, parsed.Reason, parsed.RetryAfter
}

func extractCloudKitSummary(body []byte) (string, string) {
	var parsed struct {
		ServerErrorCode string `json:"serverErrorCode"`
		ErrorClass      string `json:"errorClass"`
		Reason          string `json:"reason"`
		ErrorMessage    string `json:"errorMessage"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return "", ""
	}
	code := parsed.ServerErrorCode
	if code == "" {
		code = parsed.ErrorClass
	}
	reason := parsed.Reason
	if reason == "" {
		reason = parsed.ErrorMessage
	}
	return code, reason
}

func isQuotaExceededBody(serverCode string, body []byte) bool {
	if strings.EqualFold(serverCode, "QUOTA_EXCEEDED") || strings.EqualFold(serverCode, "OVER_QUOTA") {
		return true
	}
	upper := strings.ToUpper(string(body))
	return strings.Contains(upper, "QUOTA_EXCEEDED") || strings.Contains(upper, "OVER_QUOTA")
}

func formatCloudKitFailure(status int, serverCode, reason string, body []byte) string {
	if serverCode != "" {
		if reason != "" {
			return fmt.Sprintf("Status %d: %s: %s", status, serverCode, reason)
		}
		return fmt.Sprintf("Status %d: %s", status, serverCode)
	}
	return formatHTTPStatusError(status, body)
}

// masterRecordExists reports whether a `CPLMaster` with this record name is already stored.
//
// `CPLMaster.recordName` is the MMCS `fileChecksum`, i.e. a content fingerprint, so this is an
// exact "have we uploaded these bytes before" test - no local hashing or mapping table needed.
//
// Failures return false on purpose: the only consequence of a false negative is that we try to
// create the record, and CloudKit then rejects the duplicate by name (which
// [extractRecordErrors] now surfaces). Treating an inconclusive lookup as "exists" would
// silently drop genuinely new uploads.
func masterRecordExists(s *Session, masterID string) bool {
	exists, _, _ := lookupMasterUploadState(s, masterID)
	return exists
}

// lookupMasterUploadState queries CloudKit for an existing CPLMaster and reports whether it
// exists, whether its companion Live Photo video resource (`resOriginalVidComplRes`) is present,
// and its current `recordChangeTag` for safe conditional updates.
func lookupMasterUploadState(s *Session, masterID string) (exists bool, hasVidCompl bool, changeTag string) {
	if s == nil || masterID == "" {
		return false, false, ""
	}

	payload := map[string]interface{}{
		"records":     []map[string]string{{"recordName": masterID}},
		"zoneID":      map[string]interface{}{"zoneName": "PrimarySync"},
		"desiredKeys": []string{"recordName", "resOriginalVidComplRes"},
	}

	reqBody, _ := json.Marshal(payload)
	req, err := s.NewRequest("POST", s.photosBaseURL("records/lookup"), string(reqBody))
	if err != nil {
		return false, false, ""
	}

	resp, err := s.Client.Do(req)
	if err != nil {
		return false, false, ""
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	if resp.StatusCode != http.StatusOK {
		return false, false, ""
	}

	body, err := io.ReadAll(resp.Body)
	if err != nil {
		return false, false, ""
	}

	var parsed struct {
		Records []struct {
			RecordName      string                     `json:"recordName"`
			RecordType      string                     `json:"recordType"`
			RecordChangeTag string                     `json:"recordChangeTag"`
			ServerErrorCode string                     `json:"serverErrorCode"`
			Deleted         bool                       `json:"deleted"`
			Fields          map[string]json.RawMessage `json:"fields"`
		} `json:"records"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return false, false, ""
	}

	for _, rec := range parsed.Records {
		if rec.Deleted || rec.ServerErrorCode != "" {
			continue
		}
		if rec.RecordType == "CPLMaster" {
			rawVid := bytes.TrimSpace(rec.Fields["resOriginalVidComplRes"])
			vidPresent := len(rawVid) > 0 && string(rawVid) != "null"
			return true, vidPresent, rec.RecordChangeTag
		}
	}
	return false, false, ""
}

// confirmUploadOnServer verifies via `/records/lookup` that both CPLMaster and CPLAsset
// were persisted by CloudKit when `/records/modify` returned HTTP 200 with an unreadable or
// truncated response body.
func confirmUploadOnServer(s *Session, masterID, assetID string, requireVidCompl bool) bool {
	if s == nil || masterID == "" || assetID == "" {
		return false
	}
	payload := map[string]interface{}{
		"records": []map[string]string{
			{"recordName": masterID},
			{"recordName": assetID},
		},
		"zoneID":      map[string]interface{}{"zoneName": "PrimarySync"},
		"desiredKeys": []string{"recordName", "resOriginalVidComplRes"},
	}
	reqBody, _ := json.Marshal(payload)
	req, err := s.NewRequest("POST", s.photosBaseURL("records/lookup"), string(reqBody))
	if err != nil {
		return false
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)
	if resp.StatusCode != http.StatusOK {
		return false
	}
	body, err := io.ReadAll(resp.Body)
	if err != nil {
		return false
	}
	var parsed struct {
		Records []struct {
			RecordName      string                     `json:"recordName"`
			RecordType      string                     `json:"recordType"`
			ServerErrorCode string                     `json:"serverErrorCode"`
			Deleted         bool                       `json:"deleted"`
			Fields          map[string]json.RawMessage `json:"fields"`
		} `json:"records"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return false
	}
	masterOK := false
	assetOK := false
	for _, rec := range parsed.Records {
		if rec.Deleted || rec.ServerErrorCode != "" {
			continue
		}
		if rec.RecordName == masterID && rec.RecordType == "CPLMaster" {
			if requireVidCompl {
				rawVid := bytes.TrimSpace(rec.Fields["resOriginalVidComplRes"])
				if len(rawVid) == 0 || string(rawVid) == "null" {
					continue
				}
			}
			masterOK = true
		} else if rec.RecordName == assetID && rec.RecordType == "CPLAsset" {
			assetOK = true
		}
	}
	return masterOK && assetOK
}

func buildCompanionMasterFields(vidReceipt *mmcsReceipt, meta *UploadMetadata) map[string]interface{} {
	fields := map[string]interface{}{
		"resOriginalVidComplRes": map[string]interface{}{
			"value": map[string]interface{}{
				"size":              vidReceipt.Size,
				"fileChecksum":      vidReceipt.FileChecksum,
				"referenceChecksum": vidReceipt.ReferenceChecksum,
				"wrappingKey":       vidReceipt.WrappingKey,
				"receipt":           vidReceipt.Receipt,
			},
		},
		"resOriginalVidComplFingerprint": map[string]interface{}{"value": vidReceipt.FileChecksum},
		"resOriginalVidComplFileSize":    map[string]interface{}{"value": vidReceipt.Size},
		"resOriginalVidComplFileType":    map[string]interface{}{"value": "com.apple.quicktime-movie"},
	}
	if meta != nil {
		if meta.VidComplWidth > 0 {
			fields["resOriginalVidComplWidth"] = map[string]interface{}{"value": meta.VidComplWidth}
		}
		if meta.VidComplHeight > 0 {
			fields["resOriginalVidComplHeight"] = map[string]interface{}{"value": meta.VidComplHeight}
		}
	}
	return fields
}

func buildLivePhotoAssetFields(meta *UploadMetadata) map[string]interface{} {
	assetFields := map[string]interface{}{
		"assetSubtypeV2":          map[string]interface{}{"value": 2},
		"vidComplVisibilityState": map[string]interface{}{"value": 0},
	}
	if meta == nil {
		return assetFields
	}
	if meta.MediaGroupId != "" {
		assetFields["mediaGroupId"] = map[string]interface{}{"value": meta.MediaGroupId}
	}
	if meta.VidComplDurValue > 0 {
		assetFields["vidComplDurValue"] = map[string]interface{}{"value": meta.VidComplDurValue}
		durScale := meta.VidComplDurScale
		if durScale <= 0 {
			durScale = 1000000000
		}
		assetFields["vidComplDurScale"] = map[string]interface{}{"value": durScale}
	}
	if meta.VidComplDispValue > 0 {
		assetFields["vidComplDispValue"] = map[string]interface{}{"value": meta.VidComplDispValue}
		dispScale := meta.VidComplDispScale
		if dispScale <= 0 {
			dispScale = 1000000000
		}
		assetFields["vidComplDispScale"] = map[string]interface{}{"value": dispScale}
	}
	return assetFields
}

func lookupAssetChangeTag(s *Session, assetID string) string {
	if s == nil || assetID == "" {
		return ""
	}
	payload := map[string]interface{}{
		"records":     []map[string]string{{"recordName": assetID}},
		"zoneID":      map[string]interface{}{"zoneName": "PrimarySync"},
		"desiredKeys": []string{"recordName"},
	}
	reqBody, _ := json.Marshal(payload)
	req, err := s.NewRequest("POST", s.photosBaseURL("records/lookup"), string(reqBody))
	if err != nil {
		return ""
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return ""
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)
	if resp.StatusCode != http.StatusOK {
		return ""
	}
	body, err := readBoundedBody(resp.Body, maxErrorResponseBody)
	if err != nil {
		return ""
	}
	var parsed struct {
		Records []struct {
			RecordName      string `json:"recordName"`
			RecordType      string `json:"recordType"`
			RecordChangeTag string `json:"recordChangeTag"`
			ServerErrorCode string `json:"serverErrorCode"`
			Deleted         bool   `json:"deleted"`
		} `json:"records"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return ""
	}
	for _, rec := range parsed.Records {
		if !rec.Deleted && rec.ServerErrorCode == "" && rec.RecordName == assetID {
			return rec.RecordChangeTag
		}
	}
	return ""
}

type subtypeLookupRecord struct {
	RecordName       string
	RecordType       string
	RecordChangeTag  string
	ServerErrorCode  string
	Deleted          bool
	AssetSubtype     int64
	AssetSubtypeV2   int64
	MediaMetaDataEnc string
	LocationEnc      string
	HasVidCompl      bool
}

// AssetSubtypePatchItem describes one CPLAsset (and optional CPLMaster) record to backfill with
// Apple Photos smart-album subtype tags (e.g. Screenshot assetSubtypeV2=3).
type AssetSubtypePatchItem struct {
	AssetID        string `json:"assetId"`
	MasterID       string `json:"masterId,omitempty"`
	AssetSubtype   int64  `json:"assetSubtype,omitempty"`
	AssetSubtypeV2 int64  `json:"assetSubtypeV2,omitempty"`
	IsScreenshot   bool   `json:"isScreenshot,omitempty"`
	Width          int    `json:"width,omitempty"`
	Height         int    `json:"height,omitempty"`
	ItemType       string `json:"itemType,omitempty"`
}

// BatchSubtypePatchResult summarizes a batch CloudKit subtype repair run.
type BatchSubtypePatchResult struct {
	Success          bool     `json:"success"`
	Total            int      `json:"total"`
	Patched          int      `json:"patched"`
	AlreadyTagged    int      `json:"alreadyTagged"`
	Skipped          int      `json:"skipped"`
	Failed           int      `json:"failed"`
	PatchedIDs       []string `json:"patchedIds,omitempty"`
	AlreadyTaggedIDs []string `json:"alreadyTaggedIds,omitempty"`
	ErrorCode        string   `json:"errorCode,omitempty"`
	ErrorMsg         string   `json:"errorMsg,omitempty"`
}

func parseCloudKitInt64Field(raw json.RawMessage) (int64, bool) {
	if len(raw) == 0 || string(raw) == "null" {
		return 0, false
	}
	var box struct {
		Value interface{} `json:"value"`
	}
	if err := json.Unmarshal(raw, &box); err != nil || box.Value == nil {
		return 0, false
	}
	switch v := box.Value.(type) {
	case float64:
		return int64(v), true
	case int64:
		return v, true
	case json.Number:
		n, err := v.Int64()
		return n, err == nil
	}
	return 0, false
}

func parseCloudKitStringField(raw json.RawMessage) string {
	if len(raw) == 0 || string(raw) == "null" {
		return ""
	}
	var box struct {
		Value string `json:"value"`
	}
	if err := json.Unmarshal(raw, &box); err != nil {
		return ""
	}
	return box.Value
}

func lookupRecordsForSubtypePatch(s *Session, recordIDs []string) (map[string]subtypeLookupRecord, error) {
	out := make(map[string]subtypeLookupRecord, len(recordIDs))
	if s == nil || len(recordIDs) == 0 {
		return out, nil
	}
	seen := make(map[string]struct{}, len(recordIDs))
	records := make([]map[string]string, 0, len(recordIDs))
	for _, id := range recordIDs {
		id = strings.TrimSpace(id)
		if id == "" {
			continue
		}
		if _, dup := seen[id]; dup {
			continue
		}
		seen[id] = struct{}{}
		records = append(records, map[string]string{"recordName": id})
	}
	if len(records) == 0 {
		return out, nil
	}
	payload := map[string]interface{}{
		"records":     records,
		"zoneID":      map[string]interface{}{"zoneName": "PrimarySync"},
		"desiredKeys": []string{"recordName", "assetSubtype", "assetSubtypeV2", "mediaMetaDataEnc", "locationEnc", "resOriginalVidComplRes"},
	}
	reqBody, _ := json.Marshal(payload)
	req, err := s.NewRequest("POST", s.photosBaseURL("records/lookup"), string(reqBody))
	if err != nil {
		return nil, err
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)
	body, err := readBoundedBody(resp.Body, 4*maxErrorResponseBody)
	if err != nil {
		return nil, err
	}
	if resp.StatusCode != http.StatusOK {
		serverCode, reason, _ := parseCloudKitErrorFields(body)
		return nil, fmt.Errorf("%s", formatCloudKitFailure(resp.StatusCode, serverCode, reason, body))
	}
	var parsed struct {
		Records []struct {
			RecordName      string                     `json:"recordName"`
			RecordType      string                     `json:"recordType"`
			RecordChangeTag string                     `json:"recordChangeTag"`
			ServerErrorCode string                     `json:"serverErrorCode"`
			Deleted         bool                       `json:"deleted"`
			Fields          map[string]json.RawMessage `json:"fields"`
		} `json:"records"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return nil, err
	}
	for _, rec := range parsed.Records {
		item := subtypeLookupRecord{
			RecordName:      rec.RecordName,
			RecordType:      rec.RecordType,
			RecordChangeTag: rec.RecordChangeTag,
			ServerErrorCode: rec.ServerErrorCode,
			Deleted:         rec.Deleted,
		}
		if rec.Fields != nil {
			if v, ok := parseCloudKitInt64Field(rec.Fields["assetSubtype"]); ok {
				item.AssetSubtype = v
			}
			if v, ok := parseCloudKitInt64Field(rec.Fields["assetSubtypeV2"]); ok {
				item.AssetSubtypeV2 = v
			}
			item.MediaMetaDataEnc = parseCloudKitStringField(rec.Fields["mediaMetaDataEnc"])
			item.LocationEnc = parseCloudKitStringField(rec.Fields["locationEnc"])
			if rawVid, ok := rec.Fields["resOriginalVidComplRes"]; ok && len(rawVid) > 0 && string(rawVid) != "null" {
				item.HasVidCompl = true
			}
		}
		out[rec.RecordName] = item
	}
	return out, nil
}

func resolveLocationEncForUpload(meta *UploadMetadata) string {
	if meta == nil {
		return ""
	}
	if meta.LocationEnc != "" {
		return meta.LocationEnc
	}
	lat := optionalFloat(meta.Lat)
	lon := optionalFloat(meta.Lon)
	if lat == 0 && lon == 0 {
		return ""
	}
	return BuildLocationEnc(
		lat, lon,
		optionalFloat(meta.Altitude),
		0, 0,
		0, 0,
		meta.AssetDate,
	)
}

// postPutAssetRetryDelays bounds polling after `photosupload/putAsset` returns HTTP 200.
// Measured on real CloudKit (`v0.3.3` on Samsung SM-F9760): `putAsset` can return 300ms-1.5s+
// before CloudKit commits `CPLMaster`/`CPLAsset`, so a single 250ms retry caused `NOT_FOUND`
// and silently dropped screenshot/video/subtype patches (ISS-105).
var postPutAssetRetryDelays = []time.Duration{
	0,
	500 * time.Millisecond,
	1000 * time.Millisecond,
	1500 * time.Millisecond,
	2000 * time.Millisecond,
	3000 * time.Millisecond,
}

func isRetryablePostPatchError(recordErr string) bool {
	upper := strings.ToUpper(recordErr)
	return strings.Contains(upper, "CONFLICT") || strings.Contains(upper, "NOT_FOUND")
}

// patchPostPutAssetMetadata backfills CloudKit fields that `photosupload/putAsset` cannot infer
// from Android media bytes:
//   - smart-album `assetSubtype` / `assetSubtypeV2` (Screenshot, Screen Recording, Panorama, Slo-mo, Time-lapse)
//   - Screenshot EXIF/TIFF/PNG markers merged into `CPLMaster.mediaMetaDataEnc`
//   - Android video QuickTime camera metadata merged into `CPLMaster.mediaMetaDataEnc` (`AVAssetProxy`)
//   - missing `CPLAsset.locationEnc` when coordinates were only supplied via MediaStore/metadata
func patchPostPutAssetMetadata(
	s *Session,
	masterID, assetID, filename string,
	meta *UploadMetadata,
	isVideo bool,
	preExtractedVideoProxy []byte,
) (bool, error) {
	if s == nil || assetID == "" || meta == nil {
		return false, nil
	}
	needSubtype := meta.AssetSubtype > 0 || meta.AssetSubtypeV2 > 0
	desiredLocationEnc := resolveLocationEncForUpload(meta)
	needLocation := desiredLocationEnc != ""
	needScreenshotMaster := meta.IsScreenshot && masterID != ""
	needVideoMaster := isVideo && masterID != "" && (meta.VideoMake != "" || meta.VideoModel != "" || meta.VideoSoftware != "")

	if !needSubtype && !needLocation && !needScreenshotMaster && !needVideoMaster {
		return false, nil
	}

	needMaster := needScreenshotMaster || needVideoMaster
	lookupIDs := []string{assetID}
	if needMaster {
		lookupIDs = append(lookupIDs, masterID)
	}

	var lastErr error
	for attempt, wait := range postPutAssetRetryDelays {
		if wait > 0 {
			time.Sleep(wait)
		}
		looked, err := lookupRecordsForSubtypePatch(s, lookupIDs)
		if err != nil {
			lastErr = err
			continue
		}
		assetRec, assetFound := looked[assetID]
		if !assetFound || assetRec.Deleted || assetRec.ServerErrorCode != "" {
			if assetRec.Deleted {
				return false, fmt.Errorf("asset record deleted before metadata patch")
			}
			code := assetRec.ServerErrorCode
			if code == "" {
				code = "MISSING"
			}
			lastErr = fmt.Errorf("asset lookup missing or errored (%s, attempt=%d)", code, attempt+1)
			continue
		}
		var masterRec subtypeLookupRecord
		var masterFound bool
		if needMaster {
			masterRec, masterFound = looked[masterID]
			if !masterFound || masterRec.Deleted || masterRec.ServerErrorCode != "" {
				if masterRec.Deleted {
					return false, fmt.Errorf("master record deleted before metadata patch")
				}
				code := masterRec.ServerErrorCode
				if code == "" {
					code = "MISSING"
				}
				lastErr = fmt.Errorf("master lookup missing or errored (%s, attempt=%d)", code, attempt+1)
				continue
			}
		}

		ops := make([]map[string]interface{}, 0, 2)
		assetFields := map[string]interface{}{}
		if meta.AssetSubtype > 0 && assetRec.AssetSubtype != meta.AssetSubtype {
			assetFields["assetSubtype"] = map[string]interface{}{"value": meta.AssetSubtype}
		}
		if meta.AssetSubtypeV2 > 0 && assetRec.AssetSubtypeV2 != meta.AssetSubtypeV2 {
			assetFields["assetSubtypeV2"] = map[string]interface{}{"value": meta.AssetSubtypeV2}
		}
		if needLocation && assetRec.LocationEnc == "" {
			assetFields["locationEnc"] = map[string]interface{}{"value": desiredLocationEnc}
		}
		if len(assetFields) > 0 {
			rec := map[string]interface{}{
				"recordName": assetID,
				"recordType": "CPLAsset",
				"fields":     assetFields,
			}
			if assetRec.RecordChangeTag != "" {
				rec["recordChangeTag"] = assetRec.RecordChangeTag
			}
			ops = append(ops, map[string]interface{}{
				"operationType": "update",
				"record":        rec,
			})
		}

		if needScreenshotMaster && masterFound {
			if enc, changed := mergeScreenshotMediaMetaDataEnc(masterRec.MediaMetaDataEnc, *meta); changed && enc != "" {
				mRec := map[string]interface{}{
					"recordName": masterID,
					"recordType": "CPLMaster",
					"fields": map[string]interface{}{
						"mediaMetaDataEnc":  map[string]interface{}{"value": enc},
						"mediaMetaDataType": map[string]interface{}{"value": "CGImageProperties"},
					},
				}
				if masterRec.RecordChangeTag != "" {
					mRec["recordChangeTag"] = masterRec.RecordChangeTag
				}
				ops = append(ops, map[string]interface{}{
					"operationType": "update",
					"record":        mRec,
				})
			}
		} else if needVideoMaster && masterFound {
			qt := QuickTimeMeta{
				Make:             meta.VideoMake,
				Model:            meta.VideoModel,
				Software:         meta.VideoSoftware,
				CreationDate:     formatQuickTimeDateWithOffset(meta.OriginalCreationDate, meta.TimeZoneOffsetSeconds),
				LocationISO6709:  formatISO6709(optionalFloat(meta.Lat), optionalFloat(meta.Lon)),
				LocationAccuracy: meta.LocationAccuracy,
			}
			if enc, changed := mergeVideoQuickTimeMetaDataEnc(masterRec.MediaMetaDataEnc, preExtractedVideoProxy, assetID, filename, qt); changed && enc != "" {
				mRec := map[string]interface{}{
					"recordName": masterID,
					"recordType": "CPLMaster",
					"fields": map[string]interface{}{
						"mediaMetaDataEnc":  map[string]interface{}{"value": enc},
						"mediaMetaDataType": map[string]interface{}{"value": "AVAssetProxy"},
					},
				}
				if masterRec.RecordChangeTag != "" {
					mRec["recordChangeTag"] = masterRec.RecordChangeTag
				}
				ops = append(ops, map[string]interface{}{
					"operationType": "update",
					"record":        mRec,
				})
			}
		}

		if len(ops) == 0 {
			return false, nil
		}

		payload := map[string]interface{}{
			"operations": ops,
			"zoneID":     map[string]interface{}{"zoneName": "PrimarySync"},
			"atomic":     false,
		}
		bodyBytes, _ := json.Marshal(payload)
		req, err := s.NewRequest("POST", s.photosBaseURL("records/modify"), string(bodyBytes))
		if err != nil {
			return false, err
		}
		resp, err := s.Client.Do(req)
		if err != nil {
			lastErr = err
			continue
		}
		respBytes, readErr := readBoundedBody(resp.Body, 4*maxErrorResponseBody)
		resp.Body.Close()
		s.ExtractAndSaveCookies(resp)
		respStr := string(respBytes)
		if resp.StatusCode != http.StatusOK {
			serverCode, reason, _ := parseCloudKitErrorFields(respBytes)
			if resp.StatusCode == http.StatusInsufficientStorage || isQuotaExceededBody(serverCode, respBytes) {
				return true, fmt.Errorf("iCloud 储存空间已满，请清理空间或升级 iCloud+")
			}
			if _, _, hasQuota := inspectModifyResponseDetailed(respStr); hasQuota {
				return true, fmt.Errorf("iCloud 储存空间已满，请清理空间或升级 iCloud+")
			}
			lastErr = fmt.Errorf("%s", formatCloudKitFailure(resp.StatusCode, serverCode, reason, respBytes))
			continue
		}
		recordErr, parsedOK, hasQuota := inspectModifyResponseDetailed(respStr)
		if hasQuota {
			return true, fmt.Errorf("iCloud 储存空间已满，请清理空间或升级 iCloud+")
		}
		if recordErr != "" {
			lastErr = fmt.Errorf("%s", recordErr)
			if isRetryablePostPatchError(recordErr) && attempt+1 < len(postPutAssetRetryDelays) {
				continue
			}
			return false, lastErr
		}
		if readErr != nil || !parsedOK {
			lastErr = fmt.Errorf("post-putAsset metadata patch returned unreadable HTTP 200 response")
			continue
		}
		return false, nil
	}
	return false, lastErr
}

// BatchPatchAssetSubtype backfills `CPLAsset.assetSubtype` / `assetSubtypeV2` (and for screenshots,
// `CPLMaster.mediaMetaDataEnc`) in chunks of 40 records via CloudKit `records/lookup` + `records/modify`.
//
// Used to repair historical screenshots uploaded before ISS-100 or via v0.3.2 `photosupload`
// before `patchAssetSubtypeAfterPutAsset` existed.
func BatchPatchAssetSubtype(itemsJson string) string {
	s := GetSession()
	if s == nil {
		b, _ := json.Marshal(BatchSubtypePatchResult{
			Success:   false,
			ErrorCode: "NO_SESSION",
			ErrorMsg:  "No active session in Go core",
		})
		return string(b)
	}
	return batchPatchAssetSubtypeWithSession(s, itemsJson)
}

func batchPatchAssetSubtypeWithSession(s *Session, itemsJson string) string {
	var items []AssetSubtypePatchItem
	if err := json.Unmarshal([]byte(itemsJson), &items); err != nil {
		b, _ := json.Marshal(BatchSubtypePatchResult{
			Success:   false,
			ErrorCode: "INVALID_ARGS",
			ErrorMsg:  fmt.Sprintf("invalid itemsJson: %v", err),
		})
		return string(b)
	}
	res := BatchSubtypePatchResult{
		Success: true,
		Total:   len(items),
	}
	if len(items) == 0 {
		b, _ := json.Marshal(res)
		return string(b)
	}

	const chunkSize = 40
	for start := 0; start < len(items); start += chunkSize {
		end := start + chunkSize
		if end > len(items) {
			end = len(items)
		}
		chunk := items[start:end]
		if err := patchSubtypeChunk(s, chunk, &res, true); err != nil {
			res.Success = res.Patched > 0 || res.AlreadyTagged > 0
			if res.ErrorMsg == "" {
				res.ErrorCode = "PATCH_FAILED"
				res.ErrorMsg = err.Error()
			}
		}
	}
	b, _ := json.Marshal(res)
	return string(b)
}

func patchSubtypeChunk(s *Session, chunk []AssetSubtypePatchItem, res *BatchSubtypePatchResult, allowRetry bool) error {
	lookupIDs := make([]string, 0, len(chunk)*2)
	for _, it := range chunk {
		if it.AssetID != "" {
			lookupIDs = append(lookupIDs, it.AssetID)
		}
		if it.IsScreenshot && it.MasterID != "" {
			lookupIDs = append(lookupIDs, it.MasterID)
		}
	}
	looked, err := lookupRecordsForSubtypePatch(s, lookupIDs)
	if err != nil {
		res.Failed += len(chunk)
		return err
	}

	ops := make([]map[string]interface{}, 0, len(chunk)*2)
	itemByAssetID := make(map[string]AssetSubtypePatchItem, len(chunk))
	assetNeedsUpdate := make(map[string]bool, len(chunk))
	masterToAsset := make(map[string]string, len(chunk))

	for _, it := range chunk {
		if it.AssetID == "" || (it.AssetSubtype <= 0 && it.AssetSubtypeV2 <= 0 && !it.IsScreenshot) {
			res.Skipped++
			continue
		}
		assetRec, found := looked[it.AssetID]
		if !found || assetRec.Deleted || assetRec.ServerErrorCode != "" {
			res.Skipped++
			continue
		}
		itemByAssetID[it.AssetID] = it

		assetFields := map[string]interface{}{}
		if it.AssetSubtype > 0 && assetRec.AssetSubtype != it.AssetSubtype {
			assetFields["assetSubtype"] = map[string]interface{}{"value": it.AssetSubtype}
		}
		if it.AssetSubtypeV2 > 0 && assetRec.AssetSubtypeV2 != it.AssetSubtypeV2 {
			assetFields["assetSubtypeV2"] = map[string]interface{}{"value": it.AssetSubtypeV2}
		}
		if len(assetFields) > 0 {
			rec := map[string]interface{}{
				"recordName": it.AssetID,
				"recordType": "CPLAsset",
				"fields":     assetFields,
			}
			if assetRec.RecordChangeTag != "" {
				rec["recordChangeTag"] = assetRec.RecordChangeTag
			}
			ops = append(ops, map[string]interface{}{
				"operationType": "update",
				"record":        rec,
			})
			assetNeedsUpdate[it.AssetID] = true
		}

		masterQueued := false
		if it.IsScreenshot && it.MasterID != "" {
			if masterRec, ok := looked[it.MasterID]; ok && !masterRec.Deleted && masterRec.ServerErrorCode == "" {
				meta := UploadMetadata{
					Width:        it.Width,
					Height:       it.Height,
					ItemType:     it.ItemType,
					IsScreenshot: true,
				}
				if enc, changed := mergeScreenshotMediaMetaDataEnc(masterRec.MediaMetaDataEnc, meta); changed && enc != "" {
					mRec := map[string]interface{}{
						"recordName": it.MasterID,
						"recordType": "CPLMaster",
						"fields": map[string]interface{}{
							"mediaMetaDataEnc":  map[string]interface{}{"value": enc},
							"mediaMetaDataType": map[string]interface{}{"value": "CGImageProperties"},
						},
					}
					if masterRec.RecordChangeTag != "" {
						mRec["recordChangeTag"] = masterRec.RecordChangeTag
					}
					ops = append(ops, map[string]interface{}{
						"operationType": "update",
						"record":        mRec,
					})
					masterToAsset[it.MasterID] = it.AssetID
					masterQueued = true
				}
			}
		}

		if !assetNeedsUpdate[it.AssetID] && !masterQueued {
			res.AlreadyTagged++
			res.AlreadyTaggedIDs = append(res.AlreadyTaggedIDs, it.AssetID)
		}
	}

	if len(ops) == 0 {
		return nil
	}

	payload := map[string]interface{}{
		"operations": ops,
		"zoneID":     map[string]interface{}{"zoneName": "PrimarySync"},
		"atomic":     false,
	}
	bodyBytes, _ := json.Marshal(payload)
	req, err := s.NewRequest("POST", s.photosBaseURL("records/modify"), string(bodyBytes))
	if err != nil {
		res.Failed += len(assetNeedsUpdate)
		return err
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		res.Failed += len(assetNeedsUpdate)
		return err
	}
	respBytes, readErr := readBoundedBody(resp.Body, 8*maxErrorResponseBody)
	resp.Body.Close()
	s.ExtractAndSaveCookies(resp)
	if resp.StatusCode != http.StatusOK {
		serverCode, reason, _ := parseCloudKitErrorFields(respBytes)
		res.Failed += len(assetNeedsUpdate)
		return fmt.Errorf("%s", formatCloudKitFailure(resp.StatusCode, serverCode, reason, respBytes))
	}
	if readErr != nil {
		res.Failed += len(assetNeedsUpdate)
		return readErr
	}

	var parsed struct {
		Records []struct {
			RecordName      string `json:"recordName"`
			RecordType      string `json:"recordType"`
			ServerErrorCode string `json:"serverErrorCode"`
			Reason          string `json:"reason"`
		} `json:"records"`
	}
	if err := json.Unmarshal(respBytes, &parsed); err != nil {
		res.Failed += len(assetNeedsUpdate)
		return err
	}

	assetStatus := make(map[string]string, len(assetNeedsUpdate))
	masterOnlyStatus := make(map[string]string, len(masterToAsset))
	for _, rec := range parsed.Records {
		if assetNeedsUpdate[rec.RecordName] {
			assetStatus[rec.RecordName] = rec.ServerErrorCode
		} else if aid, ok := masterToAsset[rec.RecordName]; ok && !assetNeedsUpdate[aid] {
			masterOnlyStatus[aid] = rec.ServerErrorCode
		}
	}

	var conflictRetry []AssetSubtypePatchItem
	for aid := range assetNeedsUpdate {
		code, saw := assetStatus[aid]
		if saw && code == "" {
			res.Patched++
			res.PatchedIDs = append(res.PatchedIDs, aid)
		} else if allowRetry && strings.EqualFold(code, "CONFLICT") {
			conflictRetry = append(conflictRetry, itemByAssetID[aid])
		} else {
			res.Failed++
		}
	}
	// Items whose CPLAsset already had the subtype but needed CPLMaster screenshot EXIF backfill:
	for aid, code := range masterOnlyStatus {
		if code == "" {
			res.Patched++
			res.PatchedIDs = append(res.PatchedIDs, aid)
		} else {
			res.AlreadyTagged++
			res.AlreadyTaggedIDs = append(res.AlreadyTaggedIDs, aid)
		}
	}

	if len(conflictRetry) > 0 && allowRetry {
		time.Sleep(250 * time.Millisecond)
		return patchSubtypeChunk(s, conflictRetry, res, false)
	}
	return nil
}

// patchLivePhotoAfterPutAsset attaches the companion video and Live Photo metadata onto the
// CPLMaster / CPLAsset records created by photosupload/putAsset, retrying once on CloudKit
// recordChangeTag CONFLICT and also repairing missing `assetSubtypeV2 = 2` / `locationEnc`.
func patchLivePhotoAfterPutAsset(s *Session, masterID, assetID string, vidReceipt *mmcsReceipt, meta *UploadMetadata) (bool, error) {
	if s == nil || masterID == "" || assetID == "" || vidReceipt == nil {
		return false, fmt.Errorf("missing parameters to patch live photo companion")
	}

	desiredLocationEnc := resolveLocationEncForUpload(meta)
	var lastErr error
	for attempt, wait := range postPutAssetRetryDelays {
		if wait > 0 {
			time.Sleep(wait)
		}
		looked, err := lookupRecordsForSubtypePatch(s, []string{masterID, assetID})
		if err != nil {
			lastErr = err
			continue
		}
		masterRec, masterFound := looked[masterID]
		assetRec, assetFound := looked[assetID]
		if !masterFound || masterRec.Deleted || masterRec.ServerErrorCode != "" ||
			!assetFound || assetRec.Deleted || assetRec.ServerErrorCode != "" {
			if masterRec.Deleted || assetRec.Deleted {
				return false, fmt.Errorf("live photo record deleted before companion patch")
			}
			lastErr = fmt.Errorf(
				"live photo lookup not ready (master=%s asset=%s attempt=%d)",
				masterRec.ServerErrorCode, assetRec.ServerErrorCode, attempt+1,
			)
			continue
		}

		needMaster := !masterRec.HasVidCompl
		needAssetSubtype := needMaster || assetRec.AssetSubtypeV2 != 2
		needLocation := desiredLocationEnc != "" && assetRec.LocationEnc == ""
		if !needMaster && !needAssetSubtype && !needLocation {
			return false, nil
		}

		ops := make([]map[string]interface{}, 0, 2)
		if needMaster {
			mRec := map[string]interface{}{
				"recordName": masterID,
				"recordType": "CPLMaster",
				"fields":     buildCompanionMasterFields(vidReceipt, meta),
			}
			if masterRec.RecordChangeTag != "" {
				mRec["recordChangeTag"] = masterRec.RecordChangeTag
			}
			ops = append(ops, map[string]interface{}{"operationType": "update", "record": mRec})
		}
		if needAssetSubtype || needLocation {
			var aFields map[string]interface{}
			if needAssetSubtype {
				aFields = buildLivePhotoAssetFields(meta)
			} else {
				aFields = map[string]interface{}{}
			}
			if needLocation {
				aFields["locationEnc"] = map[string]interface{}{"value": desiredLocationEnc}
			}
			aRec := map[string]interface{}{
				"recordName": assetID,
				"recordType": "CPLAsset",
				"fields":     aFields,
			}
			if assetRec.RecordChangeTag != "" {
				aRec["recordChangeTag"] = assetRec.RecordChangeTag
			}
			ops = append(ops, map[string]interface{}{"operationType": "update", "record": aRec})
		}

		payload := map[string]interface{}{
			"operations": ops,
			"zoneID":     map[string]interface{}{"zoneName": "PrimarySync"},
			"atomic":     true,
		}
		bodyBytes, _ := json.Marshal(payload)
		req, err := s.NewRequest("POST", s.photosBaseURL("records/modify"), string(bodyBytes))
		if err != nil {
			return false, err
		}
		resp, err := s.Client.Do(req)
		if err != nil {
			lastErr = err
			continue
		}
		respBytes, readErr := readBoundedBody(resp.Body, 4*maxErrorResponseBody)
		resp.Body.Close()
		s.ExtractAndSaveCookies(resp)
		respStr := string(respBytes)
		if resp.StatusCode != http.StatusOK {
			serverCode, reason, _ := parseCloudKitErrorFields(respBytes)
			if resp.StatusCode == http.StatusInsufficientStorage || isQuotaExceededBody(serverCode, respBytes) {
				return true, fmt.Errorf("iCloud 储存空间已满，请清理空间或升级 iCloud+")
			}
			if msg, _, hasQuota := inspectModifyResponseDetailed(respStr); hasQuota {
				return true, fmt.Errorf("iCloud 储存空间已满，请清理空间或升级 iCloud+")
			} else if msg != "" {
				lastErr = fmt.Errorf("%s", msg)
			} else {
				lastErr = fmt.Errorf("%s", formatCloudKitFailure(resp.StatusCode, serverCode, reason, respBytes))
			}
			continue
		}
		recordErr, parsedOK, hasQuota := inspectModifyResponseDetailed(respStr)
		if hasQuota {
			return true, fmt.Errorf("iCloud 储存空间已满，请清理空间或升级 iCloud+")
		}
		if recordErr != "" {
			lastErr = fmt.Errorf("%s", recordErr)
			if isRetryablePostPatchError(recordErr) && attempt+1 < len(postPutAssetRetryDelays) {
				continue
			}
			return false, lastErr
		}
		if readErr != nil || !parsedOK {
			_, confirmedVid, _ := lookupMasterUploadState(s, masterID)
			if !confirmedVid {
				lastErr = fmt.Errorf("live photo companion patch unconfirmed after empty/invalid HTTP 200 response")
				continue
			}
		}
		return false, nil
	}
	return false, lastErr
}

// patchMasterVideoCompanion attaches a missing `resOriginalVidComplRes` companion video to an
// existing CPLMaster whose still image already reached CloudKit on an earlier partial attempt.
func patchMasterVideoCompanion(s *Session, masterID, changeTag string, vidReceipt *mmcsReceipt, meta *UploadMetadata) error {
	if s == nil || masterID == "" || vidReceipt == nil {
		return fmt.Errorf("missing parameters to patch companion video")
	}
	fields := buildCompanionMasterFields(vidReceipt, meta)
	rec := map[string]interface{}{
		"recordName": masterID,
		"recordType": "CPLMaster",
		"fields":     fields,
	}
	if changeTag != "" {
		rec["recordChangeTag"] = changeTag
	}
	payload := map[string]interface{}{
		"operations": []map[string]interface{}{
			{
				"operationType": "update",
				"record":        rec,
			},
		},
		"zoneID": map[string]interface{}{"zoneName": "PrimarySync"},
		"atomic": true,
	}
	bodyBytes, _ := json.Marshal(payload)
	req, err := s.NewRequest("POST", s.photosBaseURL("records/modify"), string(bodyBytes))
	if err != nil {
		return err
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)
	respBytes, readErr := readBoundedBody(resp.Body, 4*maxErrorResponseBody)
	respStr := string(respBytes)
	if resp.StatusCode != http.StatusOK {
		serverCode, reason, _ := parseCloudKitErrorFields(respBytes)
		if resp.StatusCode == http.StatusInsufficientStorage || isQuotaExceededBody(serverCode, respBytes) {
			return fmt.Errorf("%s: iCloud 储存空间已满，请清理空间或升级 iCloud+", ErrCodeQuotaExceeded)
		}
		if msg, _, hasQuota := inspectModifyResponseDetailed(respStr); hasQuota {
			return fmt.Errorf("%s: iCloud 储存空间已满，请清理空间或升级 iCloud+", ErrCodeQuotaExceeded)
		} else if msg != "" {
			return fmt.Errorf("%s", msg)
		}
		return fmt.Errorf("%s", formatCloudKitFailure(resp.StatusCode, serverCode, reason, respBytes))
	}
	recordErr, parsedOK, hasQuota := inspectModifyResponseDetailed(respStr)
	if hasQuota {
		return fmt.Errorf("%s: iCloud 储存空间已满，请清理空间或升级 iCloud+", ErrCodeQuotaExceeded)
	}
	if recordErr != "" {
		return fmt.Errorf("%s", recordErr)
	}
	if readErr != nil || !parsedOK {
		_, hasVidCompl, _ := lookupMasterUploadState(s, masterID)
		if !hasVidCompl {
			return fmt.Errorf("companion video patch unconfirmed after empty/invalid HTTP 200 response")
		}
	}
	return nil
}

// inspectModifyResponse parses a `/records/modify` response body.
//
// Returns `(recordErr, true)` when the JSON payload parsed cleanly and carried at least one record,
// or `("", false)` when the body is empty, truncated, or invalid JSON so callers never mistake an
// unreadable HTTP 200 response for a confirmed commit.
func inspectModifyResponse(body string) (string, bool) {
	errMsg, parsedOK, _ := inspectModifyResponseDetailed(body)
	return errMsg, parsedOK
}

func inspectModifyResponseDetailed(body string) (string, bool, bool) {
	if strings.TrimSpace(body) == "" {
		return "", false, false
	}

	var resp struct {
		Records []struct {
			RecordName      string `json:"recordName"`
			RecordType      string `json:"recordType"`
			ServerErrorCode string `json:"serverErrorCode"`
			Reason          string `json:"reason"`
		} `json:"records"`
	}
	if err := json.Unmarshal([]byte(body), &resp); err != nil {
		return "", false, false
	}
	if len(resp.Records) == 0 {
		return "", false, false
	}

	var parts []string
	hasQuota := false
	for _, rec := range resp.Records {
		if rec.ServerErrorCode == "" {
			continue
		}
		if strings.EqualFold(rec.ServerErrorCode, "QUOTA_EXCEEDED") || strings.EqualFold(rec.ServerErrorCode, "OVER_QUOTA") {
			hasQuota = true
		}
		desc := fmt.Sprintf("%s(%s): %s", rec.RecordType, rec.RecordName, rec.ServerErrorCode)
		if rec.Reason != "" {
			desc += " - " + rec.Reason
		}
		parts = append(parts, desc)
	}

	return strings.Join(parts, "; "), true, hasQuota
}

// extractRecordErrors pulls per-record failures out of a `/records/modify` response body.
func extractRecordErrors(body string) string {
	errMsg, _ := inspectModifyResponse(body)
	return errMsg
}

// UploadPhotoAsset performs zero-memory streaming upload using an open file descriptor (fd).
func UploadPhotoAsset(fd int, filename string, mimeType string, metadataJson string) string {
	return UploadPhotoAssetTracked(filename, fd, filename, mimeType, metadataJson)
}

// UploadPhotoAssetTracked performs zero-memory streaming upload while reporting phase/byte progress under progressKey.
func UploadPhotoAssetTracked(progressKey string, fd int, filename string, mimeType string, metadataJson string) string {
	f := os.NewFile(uintptr(fd), filename)
	if f == nil {
		return makeUploadError("INVALID_FD", "Failed to create os.File from file descriptor")
	}
	defer f.Close()

	return uploadPhotoAssetFromFileWithProgress(progressKey, f, filename, mimeType, metadataJson)
}

// UploadPhotoAssetByPath performs zero-memory streaming upload using a file path.
func UploadPhotoAssetByPath(filePath string, filename string, mimeType string, metadataJson string) string {
	f, err := os.Open(filePath)
	if err != nil {
		return makeUploadError("FILE_OPEN_ERROR", err.Error())
	}
	defer f.Close()

	return uploadPhotoAssetFromFile(f, filename, mimeType, metadataJson)
}

type mmcsReceipt struct {
	ReferenceChecksum string `json:"referenceChecksum"`
	Size              int64  `json:"size"`
	FileChecksum      string `json:"fileChecksum"`
	WrappingKey       string `json:"wrappingKey"`
	Receipt           string `json:"receipt"`
}

func computeFileSha256Base64(f *os.File) (string, error) {
	return computePhotoSha256Base64WithProgress(f, 0, nil)
}

func computePhotoSha256Base64WithProgress(f *os.File, fileSize int64, progress func(read, total int64)) (string, error) {
	if _, err := f.Seek(0, io.SeekStart); err != nil {
		return "", err
	}
	h256 := sha256.New()
	var r io.Reader = f
	if progress != nil {
		r = &photoCallbackReader{
			reader:  f,
			total:   fileSize,
			onBytes: progress,
		}
	}
	if _, err := io.Copy(h256, r); err != nil {
		return "", err
	}
	return base64.StdEncoding.EncodeToString(h256.Sum(nil)), nil
}

// Shared upload HTTP client.
//
// Every photo and drive upload used to build its own Transport and call CloseIdleConnections()
// when it finished, so a batch backup paid a fresh TCP + TLS handshake for every single file
// (hundreds of photos = hundreds of handshakes). One lazily initialised transport keeps idle
// connections alive across uploads; the transport itself reaps them after IdleConnTimeout (90s).
// hardenedCDNCheckRedirect still guards every redirect so session cookies never leak to CDNs.
var (
	sharedUploadOnce sync.Once
	sharedUploadCl   *http.Client
)

func sharedUploadHTTPClient() *http.Client {
	sharedUploadOnce.Do(func() {
		t := newDefaultHTTPTransport()
		t.WriteBufferSize = 256 * 1024
		t.ReadBufferSize = 256 * 1024
		sharedUploadCl = &http.Client{
			Transport:     t,
			Timeout:       0, // bounded per-request by context deadline
			CheckRedirect: hardenedCDNCheckRedirect,
		}
	})
	return sharedUploadCl
}

func uploadFileToUrl(f *os.File, fileSize int64, uploadUrl string) (*mmcsReceipt, error) {
	return uploadReaderToUrlWithProgress(f, fileSize, uploadUrl, nil)
}

func uploadFileToUrlWithProgress(f *os.File, fileSize int64, uploadUrl string, progress func(sent, total int64)) (*mmcsReceipt, error) {
	return uploadReaderToUrlWithProgress(f, fileSize, uploadUrl, progress)
}

func uploadBytesToUrl(data []byte, uploadUrl string) (*mmcsReceipt, error) {
	return uploadReaderToUrlWithProgress(bytes.NewReader(data), int64(len(data)), uploadUrl, nil)
}

func uploadReaderToUrlWithProgress(r io.ReadSeeker, fileSize int64, uploadUrl string, progress func(sent, total int64)) (*mmcsReceipt, error) {
	if _, err := r.Seek(0, io.SeekStart); err != nil {
		return nil, err
	}

	var bodyReader io.Reader = r
	if progress != nil {
		bodyReader = &photoCallbackReader{
			reader:  r,
			total:   fileSize,
			onBytes: progress,
		}
	}
	totalTimeout := cwsUploadTotalTimeout(fileSize)
	ctx, cancel := context.WithTimeout(context.Background(), totalTimeout)
	defer cancel()

	streamReq, err := http.NewRequestWithContext(ctx, "POST", uploadUrl, bodyReader)
	if err != nil {
		return nil, err
	}
	streamReq.ContentLength = fileSize
	streamReq.Header.Set("Content-Type", "application/octet-stream")

	streamClient := sharedUploadHTTPClient()
	streamResp, err := streamClient.Do(streamReq)
	if err != nil {
		return nil, err
	}
	defer streamResp.Body.Close()

	if streamResp.StatusCode != 200 {
		errBody, readErr := readBoundedBody(streamResp.Body, maxErrorResponseBody)
		if readErr != nil {
			return nil, fmt.Errorf("status %d (error body unreadable: %v)", streamResp.StatusCode, readErr)
		}
		serverCode, reason, _ := parseCloudKitErrorFields(errBody)
		if streamResp.StatusCode == http.StatusInsufficientStorage || isQuotaExceededBody(serverCode, errBody) {
			return nil, fmt.Errorf("%s: iCloud 储存空间已满，请清理空间或升级 iCloud+", ErrCodeQuotaExceeded)
		}
		return nil, fmt.Errorf("%s", formatCloudKitFailure(streamResp.StatusCode, serverCode, reason, errBody))
	}

	receiptBytes, err := io.ReadAll(streamResp.Body)
	if err != nil {
		return nil, err
	}

	var receiptObj struct {
		SingleFile mmcsReceipt `json:"singleFile"`
	}
	if err := json.Unmarshal(receiptBytes, &receiptObj); err != nil {
		return nil, err
	}
	if receiptObj.SingleFile.FileChecksum == "" {
		return nil, fmt.Errorf("empty fileChecksum in receipt")
	}

	return &receiptObj.SingleFile, nil
}

// photosUploadEndpoint builds a URL on the `photosupload` host reported by /validate.
//
// Apple withdrew the legacy Photos upload paths during 2026: `uploadimagews` answers HTTP 410
// and asking ckdatabasews `/assets/upload` for com.apple.photos.cloud tokens now comes back as
// HTTP 413 `QUOTA_EXCEEDED` even when the account has plenty of storage. The current web client
// uses /photosupload/createUploadUrl + /photosupload/putAsset on this host instead.
func photosUploadEndpoint(s *Session, path string) string {
	s.mu.RLock()
	base := s.PhotosUploadURL
	dsid := s.DSID
	clientID := s.ClientID
	s.mu.RUnlock()
	if base == "" {
		return ""
	}
	q := url.Values{}
	q.Set("clientBuildNumber", "2422Hotfix23")
	q.Set("clientMasteringNumber", "2422Hotfix23")
	q.Set("clientId", clientID)
	q.Set("dsid", dsid)
	return strings.TrimRight(base, "/") + path + "?" + q.Encode()
}

func callCreateUploadURL(s *Session, assets map[string]int64) (map[string]string, string) {
	createURL := photosUploadEndpoint(s, "/photosupload/createUploadUrl")
	if createURL == "" {
		return nil, ""
	}
	if _, err := validateAppleURL(createURL, s.PhotosUploadURL); err != nil {
		return nil, makeUploadError("CREATE_UPLOAD_URL_REQ_ERROR", err.Error())
	}
	createBody, _ := json.Marshal(map[string]interface{}{
		"zoneName": "PrimarySync",
		"assets":   assets,
	})
	req, err := s.NewRequest("POST", createURL, string(createBody))
	if err != nil {
		return nil, makeUploadError("CREATE_UPLOAD_URL_REQ_ERROR", err.Error())
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return nil, makeUploadError("CREATE_UPLOAD_URL_HTTP_ERROR", err.Error())
	}
	respBytes, readErr := readBoundedBody(resp.Body, maxErrorResponseBody)
	resp.Body.Close()
	s.ExtractAndSaveCookies(resp)
	if readErr != nil {
		return nil, makeUploadError("CREATE_UPLOAD_URL_READ_ERROR", readErr.Error())
	}
	if resp.StatusCode != 200 {
		serverCode, reason, retryAfter := parseCloudKitErrorFields(respBytes)
		if resp.StatusCode == http.StatusInsufficientStorage || isQuotaExceededBody(serverCode, respBytes) {
			return nil, makeUploadErrorRetry("QUOTA_EXCEEDED", "iCloud 储存空间已满，请清理空间或升级 iCloud+", retryAfter)
		}
		return nil, makeUploadErrorRetry("CREATE_UPLOAD_URL_FAILED", formatCloudKitFailure(resp.StatusCode, serverCode, reason, respBytes), retryAfter)
	}
	var createResp struct {
		UploadUrls map[string]string `json:"uploadUrls"`
	}
	if err := json.Unmarshal(respBytes, &createResp); err != nil {
		return nil, makeUploadError("CREATE_UPLOAD_URL_DECODE_ERROR", err.Error())
	}
	return createResp.UploadUrls, ""
}

func mapToMMCSReceipt(single map[string]interface{}) *mmcsReceipt {
	if len(single) == 0 {
		return nil
	}
	raw, err := json.Marshal(single)
	if err != nil {
		return nil
	}
	var rec mmcsReceipt
	if err := json.Unmarshal(raw, &rec); err != nil || rec.FileChecksum == "" {
		return nil
	}
	return &rec
}

func resolvePhotosUploadTimeZone(s *Session, epochMillis int64, meta *UploadMetadata) (int, string) {
	var offsetSec int64
	if meta != nil && meta.TimeZoneOffsetSeconds != nil {
		offsetSec = *meta.TimeZoneOffsetSeconds
	} else if s != nil && s.IsChinaMainland {
		// On Android, Go's time.Local defaults to UTC; preserve +08:00 default for mainland accounts when omitted.
		offsetSec = 8 * 3600
	} else {
		offsetSec = resolveTimeZoneOffsetSeconds(epochMillis, nil)
	}
	tzOffsetMinutes := -int(offsetSec / 60)

	localTZ := ""
	if meta != nil {
		localTZ = strings.TrimSpace(meta.LocalTimeZoneId)
	}
	if localTZ == "" {
		switch {
		case offsetSec == 8*3600 && s != nil && s.IsChinaMainland:
			localTZ = "Asia/Shanghai"
		case offsetSec == 0:
			localTZ = "UTC"
		case offsetSec%3600 == 0:
			localTZ = fmt.Sprintf("Etc/GMT%+d", -int(offsetSec/3600))
		default:
			localTZ = "UTC"
		}
	}
	return tzOffsetMinutes, localTZ
}

type uploadBytesError struct {
	msg           string
	quotaExceeded bool
	retryAfter    int
}

func (e *uploadBytesError) Error() string { return e.msg }

// uploadBytesToPhotosUpload POSTs the raw file to a reserved upload URL and returns the
// `singleFile` receipt object verbatim (putAsset echoes it back unchanged).
func uploadBytesToPhotosUpload(s *Session, f *os.File, fileSize int64, uploadUrl string, progress func(sent, total int64)) (map[string]interface{}, error) {
	var extraAllowed string
	if s != nil {
		extraAllowed = s.PhotosUploadURL
	}
	if _, err := validateAppleURL(uploadUrl, extraAllowed); err != nil {
		return nil, err
	}
	if _, err := f.Seek(0, io.SeekStart); err != nil {
		return nil, err
	}
	var bodyReader io.Reader = f
	if progress != nil {
		bodyReader = &photoCallbackReader{reader: f, total: fileSize, onBytes: progress}
	}
	ctx, cancel := context.WithTimeout(context.Background(), cwsUploadTotalTimeout(fileSize))
	defer cancel()

	req, err := http.NewRequestWithContext(ctx, "POST", uploadUrl, bodyReader)
	if err != nil {
		return nil, err
	}
	req.ContentLength = fileSize
	req.Header.Set("Content-Type", "application/octet-stream")
	req.Header.Set("Accept", "*/*")

	resp, err := sharedUploadHTTPClient().Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	respBytes, err := readBoundedBody(resp.Body, 4*maxErrorResponseBody)
	if err != nil {
		return nil, err
	}
	if resp.StatusCode != 200 {
		serverCode, reason, retryAfter := parseCloudKitErrorFields(respBytes)
		if resp.StatusCode == http.StatusInsufficientStorage || isQuotaExceededBody(serverCode, respBytes) {
			return nil, &uploadBytesError{
				msg:           "QUOTA_EXCEEDED: iCloud 储存空间已满，请清理空间或升级 iCloud+",
				quotaExceeded: true,
				retryAfter:    retryAfter,
			}
		}
		return nil, &uploadBytesError{
			msg:        formatCloudKitFailure(resp.StatusCode, serverCode, reason, respBytes),
			retryAfter: retryAfter,
		}
	}
	var parsed map[string]interface{}
	if err := json.Unmarshal(respBytes, &parsed); err != nil {
		return nil, err
	}
	single, ok := parsed["singleFile"].(map[string]interface{})
	if !ok || len(single) == 0 {
		return nil, fmt.Errorf("upload response missing singleFile: %s", formatHTTPStatusError(resp.StatusCode, respBytes))
	}
	return single, nil
}

// NeedsLocalUploadDerivatives reports whether the Android caller should generate local 320px and
// 2048px JPEG derivatives before calling `UploadPhotoAsset*`.
//
// Apple's `photosupload/putAsset` generates derivatives server-side, so local decoding/re-encoding
// is wasted work except for native MMCS (>1 GiB on Mainland China) or legacy fallback sessions.
func NeedsLocalUploadDerivatives(fileSize int64) bool {
	return needsLocalUploadDerivativesWithSession(GetSession(), fileSize)
}

func needsLocalUploadDerivativesWithSession(s *Session, fileSize int64) bool {
	if s == nil {
		return true
	}
	s.mu.RLock()
	hasPhotosUpload := s.PhotosUploadURL != ""
	s.mu.RUnlock()
	if !hasPhotosUpload {
		return true
	}
	if fileSize > MainlandChinaSingleFileLimitBytes && photosRegionLimited(s) {
		return true
	}
	return false
}

// uploadPhotoViaPhotosUpload uploads one file through Apple's current photosupload protocol:
//
//	POST {photosupload}/photosupload/createUploadUrl  {"zoneName":"PrimarySync","assets":{uuid:size}}
//	POST <reserved url>                               raw bytes -> {"singleFile":{...}}
//	POST {photosupload}/photosupload/putAsset         {"zoneName","files":[...],"localTimeZoneId","importGroup"}
//
// Returns "" when the account did not advertise a photosupload host (caller falls back to the
// legacy flow), otherwise a ready-made result/error JSON string.
func uploadPhotoViaPhotosUpload(s *Session, progressKey string, f *os.File, fileSize int64, fVid *os.File, vidSize int64, filename string, sha256Base64 string, meta *UploadMetadata, isVideo bool, preExtractedVideoProxy []byte) string {
	if s == nil || s.PhotosUploadURL == "" {
		return ""
	}
	clientUUID := newUUIDv4()
	assets := map[string]int64{clientUUID: fileSize}
	var vidUUID string
	if fVid != nil && vidSize > 0 {
		vidUUID = newUUIDv4()
		assets[vidUUID] = vidSize
	}
	uploadURLs, errJSON := callCreateUploadURL(s, assets)
	if errJSON != "" {
		return errJSON
	}
	targetURL := uploadURLs[clientUUID]
	if targetURL == "" {
		return makeUploadError("NO_UPLOAD_URL", "createUploadUrl returned no URL for asset")
	}
	var vidTargetURL string
	if vidUUID != "" {
		vidTargetURL = uploadURLs[vidUUID]
		if vidTargetURL == "" {
			return makeUploadError("LIVE_PHOTO_VIDEO_UPLOAD_FAILED", "createUploadUrl returned no URL for companion video")
		}
	}

	updatePhotoUploadProgress(progressKey, 0, fileSize, PhaseUpload)
	receipt, err := uploadBytesToPhotosUpload(s, f, fileSize, targetURL, func(sent, total int64) {
		updatePhotoUploadProgress(progressKey, sent, total, PhaseUpload)
	})
	if err != nil {
		var uErr *uploadBytesError
		retryAfter := 0
		isQuota := strings.Contains(strings.ToUpper(err.Error()), "QUOTA_EXCEEDED")
		if errors.As(err, &uErr) {
			retryAfter = uErr.retryAfter
			isQuota = isQuota || uErr.quotaExceeded
		}
		if isQuota {
			return makeUploadErrorRetry("QUOTA_EXCEEDED", "iCloud 储存空间已满，请清理空间或升级 iCloud+", retryAfter)
		}
		return makeUploadErrorRetry("UPLOAD_BYTES_FAILED", err.Error(), retryAfter)
	}

	var vidReceipt *mmcsReceipt
	if fVid != nil && vidTargetURL != "" {
		vidSingle, vidErr := uploadBytesToPhotosUpload(s, fVid, vidSize, vidTargetURL, nil)
		if vidErr != nil {
			var uErr *uploadBytesError
			retryAfter := 0
			isQuota := strings.Contains(strings.ToUpper(vidErr.Error()), "QUOTA_EXCEEDED")
			if errors.As(vidErr, &uErr) {
				retryAfter = uErr.retryAfter
				isQuota = isQuota || uErr.quotaExceeded
			}
			if isQuota {
				return makeUploadErrorRetry("QUOTA_EXCEEDED", "iCloud 储存空间已满，请清理空间或升级 iCloud+", retryAfter)
			}
			return makeUploadErrorRetry("LIVE_PHOTO_VIDEO_UPLOAD_FAILED", fmt.Sprintf("companion video upload failed: %v", vidErr), retryAfter)
		}
		vidReceipt = mapToMMCSReceipt(vidSingle)
		if vidReceipt == nil {
			return makeUploadError("LIVE_PHOTO_VIDEO_UPLOAD_FAILED", "companion video upload returned invalid singleFile receipt")
		}
	}

	lastModDate := meta.AssetDate
	if lastModDate <= 0 {
		if info, statErr := f.Stat(); statErr == nil {
			lastModDate = info.ModTime().UnixMilli()
		}
	}
	if lastModDate <= 0 {
		lastModDate = time.Now().UnixMilli()
	}
	tzOffsetMinutes, localTZ := resolvePhotosUploadTimeZone(s, lastModDate, meta)
	putURL := photosUploadEndpoint(s, "/photosupload/putAsset")
	if _, err := validateAppleURL(putURL, s.PhotosUploadURL); err != nil {
		return makeUploadError("PUT_ASSET_REQ_ERROR", err.Error())
	}
	updatePhotoUploadProgress(progressKey, fileSize, fileSize, PhaseCommit)
	putBody, _ := json.Marshal(map[string]interface{}{
		"zoneName": "PrimarySync",
		"files": []map[string]interface{}{{
			"fileName":                filename,
			"lastModDate":             lastModDate,
			"timeZoneOffset":          tzOffsetMinutes,
			"singleFileUploadRequest": receipt,
		}},
		"localTimeZoneId": localTZ,
		"importGroup":     clientUUID,
	})
	putReq, err := s.NewRequest("POST", putURL, string(putBody))
	if err != nil {
		return makeUploadError("PUT_ASSET_REQ_ERROR", err.Error())
	}
	putResp, err := s.Client.Do(putReq)
	if err != nil {
		return makeUploadError("PUT_ASSET_HTTP_ERROR", err.Error())
	}
	putBytes, putReadErr := readBoundedBody(putResp.Body, maxErrorResponseBody)
	putResp.Body.Close()
	s.ExtractAndSaveCookies(putResp)
	if putReadErr != nil {
		return makeUploadError("PUT_ASSET_READ_ERROR", putReadErr.Error())
	}
	var results []struct {
		UploadJobID string `json:"uploadJobId"`
		CplMaster   string `json:"cplMaster"`
		CplAsset    string `json:"cplAsset"`
		Response    *struct {
			Status       int    `json:"status"`
			IsRetryable  bool   `json:"isRetryable"`
			ErrorMessage string `json:"errorMessage"`
		} `json:"response"`
	}
	// A duplicate comes back as HTTP 409 but still carries the existing record names.
	decodeErr := json.Unmarshal(putBytes, &results)
	if decodeErr != nil || len(results) == 0 {
		serverCode, reason, retryAfter := parseCloudKitErrorFields(putBytes)
		if putResp.StatusCode == http.StatusInsufficientStorage || isQuotaExceededBody(serverCode, putBytes) {
			return makeUploadErrorRetry("QUOTA_EXCEEDED", "iCloud 储存空间已满，请清理空间或升级 iCloud+", retryAfter)
		}
		return makeUploadErrorRetry("PUT_ASSET_FAILED", formatCloudKitFailure(putResp.StatusCode, serverCode, reason, putBytes), retryAfter)
	}
	r := results[0]
	status := 0
	errMsg := ""
	if r.Response != nil {
		status = r.Response.Status
		errMsg = r.Response.ErrorMessage
	}
	transportOK := putResp.StatusCode == 200 || putResp.StatusCode == 409
	itemStatusOK := r.Response == nil || status == 0 || status == 200 || status == 409
	if r.CplMaster != "" && r.CplAsset != "" && transportOK && itemStatusOK {
		var warnings []string
		if vidReceipt != nil {
			if quotaHit, patchErr := patchLivePhotoAfterPutAsset(s, r.CplMaster, r.CplAsset, vidReceipt, meta); patchErr != nil {
				if quotaHit {
					return makeUploadError("QUOTA_EXCEEDED", patchErr.Error())
				}
				return makeUploadError("LIVE_PHOTO_VIDEO_PATCH_FAILED", fmt.Sprintf("failed to attach companion video: %v", patchErr))
			}
		} else if meta != nil {
			if quotaHit, patchErr := patchPostPutAssetMetadata(s, r.CplMaster, r.CplAsset, filename, meta, isVideo, preExtractedVideoProxy); patchErr != nil {
				if quotaHit {
					return makeUploadError("QUOTA_EXCEEDED", patchErr.Error())
				}
				warnings = append(warnings, fmt.Sprintf("post-putAsset metadata patch skipped: %v", patchErr))
			}
		}
		out, _ := json.Marshal(UploadResult{
			Success:     true,
			MasterID:    r.CplMaster,
			AssetID:     r.CplAsset,
			LocalSha256: sha256Base64,
			Duplicate:   putResp.StatusCode == 409 || status == 409,
			Warnings:    warnings,
		})
		return string(out)
	}
	_, _, retryAfter := parseCloudKitErrorFields(putBytes)
	if putResp.StatusCode == http.StatusInsufficientStorage || strings.Contains(strings.ToUpper(errMsg), "QUOTA_EXCEEDED") || isQuotaExceededBody("", putBytes) {
		return makeUploadErrorRetry("QUOTA_EXCEEDED", "iCloud 储存空间已满，请清理空间或升级 iCloud+", retryAfter)
	}
	if r.Response != nil && !r.Response.IsRetryable && status >= 400 && status != 401 && status != 409 && status != 421 && status != 429 {
		if errMsg == "" {
			errMsg = formatHTTPStatusError(status, putBytes)
		}
		return makeUploadError("PUT_ASSET_REJECTED", fmt.Sprintf("Status %d: %s", status, errMsg))
	}
	if errMsg == "" {
		return makeUploadErrorRetry("PUT_ASSET_FAILED", formatHTTPStatusError(putResp.StatusCode, putBytes), retryAfter)
	}
	return makeUploadErrorRetry("PUT_ASSET_FAILED", fmt.Sprintf("Status %d: %s", putResp.StatusCode, errMsg), retryAfter)
}

func uploadPhotoAssetFromFile(f *os.File, filename string, mimeType string, metadataJson string) string {
	return uploadPhotoAssetFromFileWithProgress(filename, f, filename, mimeType, metadataJson)
}

func uploadPhotoAssetFromFileWithProgress(progressKey string, f *os.File, filename string, mimeType string, metadataJson string) string {
	defer ClearPhotoUploadProgress(progressKey)
	s := GetSession()
	if s == nil {
		return makeUploadError("NO_SESSION", "No active session in Go core")
	}

	// P0 Guard: Verify PCS-Photos cookie
	if !s.HasCookieIgnoreCase("X-APPLE-WEBAUTH-PCS-Photos") {
		return makeUploadError("MISSING_PCS_PHOTOS", "X-APPLE-WEBAUTH-PCS-Photos cookie is missing. Re-authentication required.")
	}

	// 1. Stat file size
	info, err := f.Stat()
	if err != nil {
		return makeUploadError("FILE_STAT_ERROR", err.Error())
	}
	fileSize := info.Size()
	updatePhotoUploadProgress(progressKey, 0, fileSize, PhaseHash)

	// Region gate (ISS-057): on 云上贵州 the web gateway rejects bodies over 1 GiB with 413, so
	// such files go through native MMCS instead. Decided before any traffic: without a native
	// login the upload fails here, immediately and with a reason, instead of streaming ~1 GiB
	// first and collecting a 413 on every retry.
	useNative := fileSize > MainlandChinaSingleFileLimitBytes && photosRegionLimited(s)
	var nativeUp *native.PhotosUploader
	var nativePrep *native.Prepared
	if useNative {
		creds, ani := nativeSnapshot()
		if creds == nil {
			return makeUploadError(ErrCodeRegionUploadLimit,
				"文件超过 1 GiB，云上贵州账号需在设置里登录“大文件上传”后才能上传")
		}
		s.mu.RLock()
		webDSID := s.DSID
		s.mu.RUnlock()
		if webDSID != "" && creds.DSID != webDSID {
			return makeUploadError(ErrCodeNativeAccountMismatch,
				"“大文件上传”登录的 Apple ID 与当前账号不同，请在设置里重新登录")
		}
		up, err := native.NewPhotosUploader(ani, creds)
		if err != nil {
			return makeUploadError(classifyNativeErr(err), err.Error())
		}
		prep, err := up.PrepareWithProgress(f, fileSize, func(read, total int64) {
			updatePhotoUploadProgress(progressKey, read/2, total, PhaseHash)
		})
		if err != nil {
			return makeUploadError("FILE_HASH_ERROR", err.Error())
		}
		nativeUp, nativePrep = up, prep
		// The native fileChecksum is known before upload, so duplicates cost no traffic
		// (AGENTS Phase 3 / ISS-068: idempotency must come before the bytes).
		if masterRecordExists(s, prep.FileChecksum()) {
			b, _ := json.Marshal(UploadResult{Success: true, MasterID: prep.FileChecksum(), FileChecksum: prep.FileChecksum(), Duplicate: true})
			return string(b)
		}
	}

	// Parse metadata
	var meta UploadMetadata
	if metadataJson != "" {
		_ = json.Unmarshal([]byte(metadataJson), &meta)
	}

	// Default fallback values if metadata fields are missing
	nowMs := time.Now().UnixMilli()
	if meta.AssetDate <= 0 {
		meta.AssetDate = nowMs
	}
	if meta.OriginalCreationDate <= 0 {
		meta.OriginalCreationDate = meta.AssetDate
	}
	if meta.ItemType == "" {
		if strings.HasPrefix(mimeType, "video/") {
			meta.ItemType = "public.mpeg-4"
		} else if mimeType == "image/png" {
			meta.ItemType = "public.png"
		} else if mimeType == "image/gif" {
			meta.ItemType = "com.compuserve.gif"
		} else if mimeType == "image/heic" || mimeType == "image/heif" {
			meta.ItemType = "public.heic"
		} else {
			meta.ItemType = "public.jpeg"
		}
	}
	// `FileType` is deliberately NOT taken from the caller. Apple stores a **UTI** here
	// (`public.heic`, `public.jpeg`, `public.mpeg-4`), never a MIME type. Writing `image/heic`
	// made every asset undisplayable in iCloud web / macOS / iOS while our own client was fine,
	// because our reader never looks at this field at all (ISS-040).
	//
	// `ItemType` is already the UTI, so it is the single source of truth for both fields.
	meta.FileType = meta.ItemType
	if meta.Orientation <= 0 {
		meta.Orientation = 1
	}

	isVideo := strings.HasPrefix(meta.ItemType, "public.mpeg") ||
		strings.HasPrefix(meta.ItemType, "public.movie") ||
		strings.HasPrefix(meta.ItemType, "public.quicktime") ||
		strings.HasPrefix(meta.ItemType, "com.apple.quicktime")

	// A real UUID, not `ASSET-<nanos>`. Apple's own records use lowercase UUIDs, and the asset
	// record name shows up in the web URL (`/photos/.../l,pz,<assetId>,<n>/`), so an
	// obviously non-conforming id is both a tell and a risk.
	assetUuid := newUUIDv4()

	// 2. Compute SHA-256 for original file and derivative files (if present)
	sha256Base64, err := computePhotoSha256Base64WithProgress(f, fileSize, func(read, total int64) {
		if useNative {
			updatePhotoUploadProgress(progressKey, total/2+read/2, total, PhaseHash)
		} else {
			updatePhotoUploadProgress(progressKey, read, total, PhaseHash)
		}
	})
	if err != nil {
		return makeUploadError("FILE_HASH_ERROR", err.Error())
	}

	var fVid *os.File
	var vidSize int64
	var vidSha256 string
	if meta.IsLivePhoto {
		if strings.TrimSpace(meta.LivePhotoVideoPath) == "" {
			return makeUploadError("LIVE_PHOTO_VIDEO_UPLOAD_FAILED", "live photo companion video path is empty")
		}
		fv, openErr := os.Open(meta.LivePhotoVideoPath)
		if openErr != nil {
			return makeUploadError("LIVE_PHOTO_VIDEO_UPLOAD_FAILED", fmt.Sprintf("failed to open companion video: %v", openErr))
		}
		infoV, statErr := fv.Stat()
		if statErr != nil || infoV.Size() <= 0 {
			_ = fv.Close()
			return makeUploadError("LIVE_PHOTO_VIDEO_UPLOAD_FAILED", "companion video file is missing or empty")
		}
		shaV, hashErr := computeFileSha256Base64(fv)
		if hashErr != nil {
			_ = fv.Close()
			return makeUploadError("LIVE_PHOTO_VIDEO_UPLOAD_FAILED", fmt.Sprintf("failed to hash companion video: %v", hashErr))
		}
		fVid = fv
		vidSize = infoV.Size()
		vidSha256 = shaV
		defer fVid.Close()
	}

	// Extract raw movie proxy (`ftyp`+`moov`) BEFORE any streaming upload consumes or closes `f`.
	var rawVideoProxy []byte
	var detectedCodec string
	if isVideo {
		rawVideoProxy, detectedCodec, _ = extractRawMovieProxyAndCodec(f, fileSize)
	}

	// Apple's current web upload flow (photosupload host). The legacy ckdatabasews
	// /assets/upload path now answers 413 QUOTA_EXCEEDED even with plenty of storage.
	if !useNative {
		if out := uploadPhotoViaPhotosUpload(s, progressKey, f, fileSize, fVid, vidSize, filename, sha256Base64, &meta, isVideo, rawVideoProxy); out != "" {
			return out
		}
	}

	var videoMetaEnc string
	var videoMetaOK bool
	if isVideo && len(rawVideoProxy) > 0 {
		qt := QuickTimeMeta{
			Make:             meta.VideoMake,
			Model:            meta.VideoModel,
			Software:         meta.VideoSoftware,
			CreationDate:     formatQuickTimeDateWithOffset(meta.OriginalCreationDate, meta.TimeZoneOffsetSeconds),
			LocationISO6709:  formatISO6709(optionalFloat(meta.Lat), optionalFloat(meta.Lon)),
			LocationAccuracy: meta.LocationAccuracy,
		}
		videoMetaEnc, videoMetaOK = encodeVideoMetaDataEncFromProxy(rawVideoProxy, assetUuid, filename, qt)
	}

	var fThumb *os.File
	var thumbSize int64
	var thumbSha256 string
	if meta.ThumbPath != "" {
		if ft, err := os.Open(meta.ThumbPath); err == nil {
			if infoT, err := ft.Stat(); err == nil && infoT.Size() > 0 {
				if shaT, err := computeFileSha256Base64(ft); err == nil {
					fThumb = ft
					thumbSize = infoT.Size()
					thumbSha256 = shaT
					defer fThumb.Close()
				}
			}
		}
	}

	var fMed *os.File
	var medSize int64
	var medSha256 string
	if meta.MedPath != "" {
		if fm, err := os.Open(meta.MedPath); err == nil {
			if infoM, err := fm.Stat(); err == nil && infoM.Size() > 0 {
				if shaM, err := computeFileSha256Base64(fm); err == nil {
					fMed = fm
					medSize = infoM.Size()
					medSha256 = shaM
					defer fMed.Close()
				}
			}
		}
	}

	// 3. Request /assets/upload token for original + derivatives. A native upload sends the
	// original itself; the small derivatives still go through the web path.
	tokensReq := []map[string]interface{}{}
	if !useNative {
		tokensReq = append(tokensReq, map[string]interface{}{
			"recordType": "CPLMaster",
			"fieldName":  "resOriginalRes",
			"signature":  sha256Base64,
		})
	}
	if vidSha256 != "" {
		tokensReq = append(tokensReq, map[string]interface{}{
			"recordType": "CPLMaster",
			"fieldName":  "resOriginalVidComplRes",
			"signature":  vidSha256,
		})
	}
	if thumbSha256 != "" {
		tokensReq = append(tokensReq, map[string]interface{}{
			"recordType": "CPLMaster",
			"fieldName":  "resJPEGThumbRes",
			"signature":  thumbSha256,
		})
	}
	if medSha256 != "" {
		tokensReq = append(tokensReq, map[string]interface{}{
			"recordType": "CPLMaster",
			"fieldName":  "resJPEGMedRes",
			"signature":  medSha256,
		})
	}

	// 4a. Native original first: a multi-GiB transfer can outlast the web upload URLs, so those
	// are only requested once the big bytes are in.
	var origReceipt *mmcsReceipt
	if useNative {
		updatePhotoUploadProgress(progressKey, 0, fileSize, PhaseUpload)
		rc, err := nativeUp.Upload(nativePrep, f, func(sent, total int64) {
			updatePhotoUploadProgress(progressKey, sent, total, PhaseUpload)
		})
		if err != nil {
			code := ErrCodeNativeUploadFailed
			if c := classifyNativeErr(err); c == ErrCodeNativeAuthExpired || c == ErrCodeTimeout || c == ErrCodeQuotaExceeded {
				code = c
			}
			if code == ErrCodeQuotaExceeded {
				return makeUploadError(ErrCodeQuotaExceeded, "iCloud 储存空间已满，请清理空间或升级 iCloud+")
			}
			return makeUploadError(code, fmt.Sprintf("resOriginalRes native upload failed: %v", err))
		}
		origReceipt = &mmcsReceipt{
			FileChecksum:      rc.FileChecksum,
			ReferenceChecksum: rc.ReferenceChecksum,
			WrappingKey:       rc.WrappingKey,
			Receipt:           rc.Receipt,
			Size:              rc.Size,
		}
	}

	uploadUrlMap := map[string]string{}
	usedPhotosUploadForDerivatives := false
	if len(tokensReq) > 0 {
		if useNative && s.PhotosUploadURL != "" {
			assetSizes := map[string]int64{}
			uuidToField := map[string]string{}
			if vidSha256 != "" && vidSize > 0 {
				id := newUUIDv4()
				assetSizes[id] = vidSize
				uuidToField[id] = "resOriginalVidComplRes"
			}
			if thumbSha256 != "" && thumbSize > 0 {
				id := newUUIDv4()
				assetSizes[id] = thumbSize
				uuidToField[id] = "resJPEGThumbRes"
			}
			if medSha256 != "" && medSize > 0 {
				id := newUUIDv4()
				assetSizes[id] = medSize
				uuidToField[id] = "resJPEGMedRes"
			}
			if len(assetSizes) > 0 {
				m, errJSON := callCreateUploadURL(s, assetSizes)
				if errJSON != "" {
					return errJSON
				}
				for id, fieldName := range uuidToField {
					if u := m[id]; u != "" {
						uploadUrlMap[fieldName] = u
					}
				}
				usedPhotosUploadForDerivatives = true
			}
		} else {
			m, errJSON := requestAssetUploadURLs(s, tokensReq)
			if errJSON != "" {
				return errJSON
			}
			uploadUrlMap = m
		}
	}

	uploadDerivativeFile := func(file *os.File, size int64, url string) (*mmcsReceipt, error) {
		if usedPhotosUploadForDerivatives {
			single, err := uploadBytesToPhotosUpload(s, file, size, url, nil)
			if err != nil {
				return nil, err
			}
			rec := mapToMMCSReceipt(single)
			if rec == nil {
				return nil, fmt.Errorf("derivative upload returned invalid singleFile receipt")
			}
			return rec, nil
		}
		return uploadFileToUrl(file, size, url)
	}

	if !useNative {
		origUploadUrl := uploadUrlMap["resOriginalRes"]
		if origUploadUrl == "" {
			return makeUploadError("UNSUPPORTED_UPLOAD_TOKEN", "No singleFileUpload url in token for resOriginalRes")
		}

		// 4. Stream upload files to respective MMCS upload URLs
		updatePhotoUploadProgress(progressKey, 0, fileSize, PhaseUpload)
		rec, err := uploadFileToUrlWithProgress(f, fileSize, origUploadUrl, func(sent, total int64) {
			updatePhotoUploadProgress(progressKey, sent, total, PhaseUpload)
		})
		if err != nil {
			if strings.Contains(strings.ToUpper(err.Error()), ErrCodeQuotaExceeded) {
				return makeUploadError(ErrCodeQuotaExceeded, "iCloud 储存空间已满，请清理空间或升级 iCloud+")
			}
			return makeUploadError("STREAM_UPLOAD_FAILED", fmt.Sprintf("resOriginalRes upload failed: %v", err))
		}
		origReceipt = rec
	}

	updatePhotoUploadProgress(progressKey, fileSize, fileSize, PhaseCommit)
	var thumbReceipt *mmcsReceipt
	if fThumb != nil {
		if thumbUrl := uploadUrlMap["resJPEGThumbRes"]; thumbUrl != "" {
			if rec, err := uploadDerivativeFile(fThumb, thumbSize, thumbUrl); err == nil {
				thumbReceipt = rec
			}
		}
	}

	var medReceipt *mmcsReceipt
	if fMed != nil {
		if medUrl := uploadUrlMap["resJPEGMedRes"]; medUrl != "" {
			if rec, err := uploadDerivativeFile(fMed, medSize, medUrl); err == nil {
				medReceipt = rec
			}
		}
	}

	var uploadWarnings []string

	var vidReceipt *mmcsReceipt
	if fVid != nil {
		vidUrl := uploadUrlMap["resOriginalVidComplRes"]
		if vidUrl == "" {
			return makeUploadError("LIVE_PHOTO_VIDEO_UPLOAD_FAILED", "resOriginalVidComplRes token/url was missing from /assets/upload response")
		}
		rec, err := uploadDerivativeFile(fVid, vidSize, vidUrl)
		if err != nil {
			if strings.Contains(strings.ToUpper(err.Error()), ErrCodeQuotaExceeded) {
				return makeUploadError(ErrCodeQuotaExceeded, "iCloud 储存空间已满，请清理空间或升级 iCloud+")
			}
			return makeUploadError("LIVE_PHOTO_VIDEO_UPLOAD_FAILED", fmt.Sprintf("resOriginalVidComplRes upload failed: %v", err))
		}
		vidReceipt = rec
	}

	mmcsChecksum := origReceipt.FileChecksum
	if mmcsChecksum == "" {
		return makeUploadError("EMPTY_FILE_CHECKSUM", "fileChecksum in receipt is empty")
	}

	// 5. Idempotency guard: has this exact file already become a `CPLMaster`?
	//
	// `CPLMaster.recordName` **is** the MMCS `fileChecksum`, so a single lookup answers it.
	// For Live Photos, also check whether `resOriginalVidComplRes` is already attached; if a
	// still-only master exists from an older partial build, patch the companion video onto it
	// instead of returning Duplicate=true.
	if exists, hasVidCompl, changeTag := lookupMasterUploadState(s, mmcsChecksum); exists {
		if fVid != nil && !hasVidCompl && vidReceipt != nil {
			if err := patchMasterVideoCompanion(s, mmcsChecksum, changeTag, vidReceipt, &meta); err != nil {
				if strings.Contains(strings.ToUpper(err.Error()), ErrCodeQuotaExceeded) {
					return makeUploadError(ErrCodeQuotaExceeded, "iCloud 储存空间已满，请清理空间或升级 iCloud+")
				}
				return makeUploadError("LIVE_PHOTO_VIDEO_PATCH_FAILED", fmt.Sprintf("failed to attach companion video to existing master: %v", err))
			}
		}
		res := UploadResult{
			Success:      true,
			MasterID:     mmcsChecksum,
			FileChecksum: mmcsChecksum,
			LocalSha256:  sha256Base64,
			Duplicate:    true,
		}
		b, _ := json.Marshal(res)
		return string(b)
	}

	// 6. Construct Atomic /records/modify Request Body
	filenameEnc := base64.StdEncoding.EncodeToString([]byte(filename))

	// Accumulates the result while the record is being built, so optional-field skips can be
	// recorded as they happen instead of being swallowed.
	res := UploadResult{Success: true, FileChecksum: mmcsChecksum, Warnings: uploadWarnings}

	fileResourceObj := map[string]interface{}{
		"size":              origReceipt.Size,
		"fileChecksum":      origReceipt.FileChecksum,
		"referenceChecksum": origReceipt.ReferenceChecksum,
		"wrappingKey":       origReceipt.WrappingKey,
		"receipt":           origReceipt.Receipt,
	}

	masterFields := map[string]interface{}{
		"itemType": map[string]interface{}{
			"value": meta.ItemType,
		},
		"resOriginalRes": map[string]interface{}{
			"value": fileResourceObj,
		},
		"resOriginalFingerprint": map[string]interface{}{
			"value": mmcsChecksum,
		},
		"filenameEnc": map[string]interface{}{
			"value": filenameEnc,
		},
		"resOriginalFileType": map[string]interface{}{
			"value": meta.FileType,
		},
		"resOriginalFileSize": map[string]interface{}{
			"value": fileSize,
		},
		"originalOrientation": map[string]interface{}{
			"value": meta.Orientation,
		},
		"originalCreationDate": map[string]interface{}{
			"value": meta.OriginalCreationDate,
		},
		"importDate": map[string]interface{}{
			"value": nowMs,
		},

		// Fields present on **every** record Apple creates and absent from ours (ISS-040).
		// `importedBy` / `fullSizeJPEGSource` disagree between Apple's web uploader (10 / 1)
		// and on-device captures (0 / 0). We follow the **web uploader** convention, because
		// that is what we are: an importer, not a camera.
		"importedBy": map[string]interface{}{
			"value": 10,
		},
		"fullSizeJPEGSource": map[string]interface{}{
			"value": boolToInt(!isVideo),
		},
		"importGroupId": map[string]interface{}{
			"value": newUUIDv4(),
		},
	}

	if isVideo {
		// The container wins over the caller's hint. `MediaMetadataRetriever` reports a MIME type
		// (`video/mp4`), which names the container rather than the codec, so a hint derived from
		// it is usually useless; `stsd` is authoritative. The caller's value is only used when
		// the file itself could not be parsed.
		codec := detectedCodec
		if codec == "" {
			codec = meta.Codec
		}
		if codec != "" {
			masterFields["codec"] = map[string]interface{}{"value": codec}
		} else {
			res.warning("codec omitted: no stsd sample entry recognised and the caller supplied no hint")
		}
		if meta.VideoFrameRate != nil {
			masterFields["videoFrameRate"] = map[string]interface{}{
				"value": int64(*meta.VideoFrameRate + 0.5),
			}
		}
	}

	if meta.Width > 0 {
		masterFields["resOriginalWidth"] = map[string]interface{}{"value": meta.Width}
	}
	if meta.Height > 0 {
		masterFields["resOriginalHeight"] = map[string]interface{}{"value": meta.Height}
	}

	// Attach Medium Derivative
	if medReceipt != nil {
		masterFields["resJPEGMedRes"] = map[string]interface{}{
			"value": map[string]interface{}{
				"size":              medReceipt.Size,
				"fileChecksum":      medReceipt.FileChecksum,
				"referenceChecksum": medReceipt.ReferenceChecksum,
				"wrappingKey":       medReceipt.WrappingKey,
				"receipt":           medReceipt.Receipt,
			},
		}
		masterFields["resJPEGMedFingerprint"] = map[string]interface{}{"value": medReceipt.FileChecksum}
		masterFields["resJPEGMedFileSize"] = map[string]interface{}{"value": medReceipt.Size}
		masterFields["resJPEGMedFileType"] = map[string]interface{}{"value": utiForJPEG}
		if meta.MedWidth > 0 {
			masterFields["resJPEGMedWidth"] = map[string]interface{}{"value": meta.MedWidth}
		}
		if meta.MedHeight > 0 {
			masterFields["resJPEGMedHeight"] = map[string]interface{}{"value": meta.MedHeight}
		}
	}

	// Attach Thumbnail Derivative
	if thumbReceipt != nil {
		masterFields["resJPEGThumbRes"] = map[string]interface{}{
			"value": map[string]interface{}{
				"size":              thumbReceipt.Size,
				"fileChecksum":      thumbReceipt.FileChecksum,
				"referenceChecksum": thumbReceipt.ReferenceChecksum,
				"wrappingKey":       thumbReceipt.WrappingKey,
				"receipt":           thumbReceipt.Receipt,
			},
		}
		masterFields["resJPEGThumbFingerprint"] = map[string]interface{}{"value": thumbReceipt.FileChecksum}
		masterFields["resJPEGThumbFileSize"] = map[string]interface{}{"value": thumbReceipt.Size}
		masterFields["resJPEGThumbFileType"] = map[string]interface{}{"value": utiForJPEG}
		if meta.ThumbWidth > 0 {
			masterFields["resJPEGThumbWidth"] = map[string]interface{}{"value": meta.ThumbWidth}
		}
		if meta.ThumbHeight > 0 {
			masterFields["resJPEGThumbHeight"] = map[string]interface{}{"value": meta.ThumbHeight}
		}
	}

	// Attach Live Photo Companion Video
	if vidReceipt != nil {
		masterFields["resOriginalVidComplRes"] = map[string]interface{}{
			"value": map[string]interface{}{
				"size":              vidReceipt.Size,
				"fileChecksum":      vidReceipt.FileChecksum,
				"referenceChecksum": vidReceipt.ReferenceChecksum,
				"wrappingKey":       vidReceipt.WrappingKey,
				"receipt":           vidReceipt.Receipt,
			},
		}
		masterFields["resOriginalVidComplFingerprint"] = map[string]interface{}{"value": vidReceipt.FileChecksum}
		masterFields["resOriginalVidComplFileSize"] = map[string]interface{}{"value": vidReceipt.Size}
		masterFields["resOriginalVidComplFileType"] = map[string]interface{}{"value": "com.apple.quicktime-movie"}
		if meta.VidComplWidth > 0 {
			masterFields["resOriginalVidComplWidth"] = map[string]interface{}{"value": meta.VidComplWidth}
		}
		if meta.VidComplHeight > 0 {
			masterFields["resOriginalVidComplHeight"] = map[string]interface{}{"value": meta.VidComplHeight}
		}
	}

	// Attach the metadata block.
	//
	// Two different payloads, two different `mediaMetaDataType` values:
	//   * photos  -> a `CGImageProperties` binary plist (EXIF/GPS)
	//   * videos  -> an `AVAssetProxy` plist wrapping the `ftyp`+`moov` boxes, which is where the
	//                client reads duration and track layout from
	//
	// Both builders return ok=false when there is nothing to write **or when encoding failed**.
	// Omitting is always the right fallback: a missing block only hides metadata, whereas a
	// malformed one is what made every asset undisplayable in ISS-040.
	if isVideo {
		if videoMetaOK {
			masterFields["mediaMetaDataEnc"] = map[string]interface{}{"value": videoMetaEnc}
			masterFields["mediaMetaDataType"] = map[string]interface{}{"value": "AVAssetProxy"}
		} else {
			// Surface it instead of shipping a record whose duration and track layout are
			// invisible. This is how the missing `AVAssetProxy` stayed undiagnosed for a round.
			res.warning("mediaMetaDataEnc omitted: movie header (ftyp+moov) could not be extracted")
		}
	} else if enc, ok := buildMediaMetaDataEnc(meta); ok {
		masterFields["mediaMetaDataEnc"] = map[string]interface{}{"value": enc}
		masterFields["mediaMetaDataType"] = map[string]interface{}{"value": "CGImageProperties"}
	} else {
		res.warning("mediaMetaDataEnc omitted: no usable EXIF, or the plist encoder rejected the payload")
	}

	assetFields := map[string]interface{}{
		"masterRef": map[string]interface{}{
			"value": map[string]interface{}{
				"recordName": mmcsChecksum,
				"action":     "DELETE_SELF",
			},
			"type": "REFERENCE",
		},
		"assetDate": map[string]interface{}{
			"value": meta.AssetDate,
		},
		"addedDate": map[string]interface{}{
			"value": nowMs,
		},
		"isFavorite": map[string]interface{}{
			"value": 0,
		},
		"isHidden": map[string]interface{}{
			"value": 0,
		},
		"isDeleted": map[string]interface{}{
			"value": 0,
		},
		"orientation": map[string]interface{}{
			"value": meta.Orientation,
		},

		// Present on every Apple-created `CPLAsset`, missing from ours (ISS-040).
		// `assetSubtypeV2` distinguishes plain photos from Live Photos / portraits /
		// panoramas; `0` is the plain-photo value measured on a web-uploaded HEIC.
		"assetSubtypeV2": map[string]interface{}{
			"value": 0,
		},
		"customRenderedValue": map[string]interface{}{
			"value": 0,
		},
		// Bracketed by `addedDate`/`assetDate`, this is what lets the client render
		// “19:00” instead of an hour-shifted time. Encoded as base64 "GMT+0800".
		"timeZoneNameEnc": map[string]interface{}{
			"value": timeZoneNameEncWithOffset(meta.AssetDate, meta.TimeZoneOffsetSeconds),
		},
		"timeZoneOffset": map[string]interface{}{
			"value": resolveTimeZoneOffsetSeconds(meta.AssetDate, meta.TimeZoneOffsetSeconds),
		},
	}
	if meta.IsLivePhoto && vidReceipt != nil {
		// Live Photo assetSubtypeV2 = 2
		assetFields["assetSubtypeV2"] = map[string]interface{}{"value": 2}
		if meta.MediaGroupId != "" {
			assetFields["mediaGroupId"] = map[string]interface{}{"value": meta.MediaGroupId}
		}
		if meta.VidComplDurValue > 0 {
			assetFields["vidComplDurValue"] = map[string]interface{}{"value": meta.VidComplDurValue}
			durScale := meta.VidComplDurScale
			if durScale <= 0 {
				durScale = 1000000000
			}
			assetFields["vidComplDurScale"] = map[string]interface{}{"value": durScale}
		}
		if meta.VidComplDispValue > 0 {
			assetFields["vidComplDispValue"] = map[string]interface{}{"value": meta.VidComplDispValue}
			dispScale := meta.VidComplDispScale
			if dispScale <= 0 {
				dispScale = 1000000000
			}
			assetFields["vidComplDispScale"] = map[string]interface{}{"value": dispScale}
		}
		assetFields["vidComplVisibilityState"] = map[string]interface{}{"value": 0}
	} else {
		if meta.AssetSubtype > 0 {
			assetFields["assetSubtype"] = map[string]interface{}{"value": meta.AssetSubtype}
		}
		if meta.AssetSubtypeV2 > 0 {
			assetFields["assetSubtypeV2"] = map[string]interface{}{"value": meta.AssetSubtypeV2}
		}
		if isVideo {
			// Apple stores the duration on the **CPLAsset**, not on the master, and it is what the
			// client renders as `0:07`. Without it the library shows `0:00` even though the moov box
			// (and therefore the real duration) is present in `mediaMetaDataEnc`.
			if meta.DurationMs > 0 {
				assetFields["duration"] = map[string]interface{}{"value": meta.DurationMs}
			}
		}
	}
	// `locationEnc` is the photo library's own position index and is what the web info panel's map
	// is built from. `mediaMetaDataEnc`'s `{GPS}` dictionary is not enough on its own: ours was
	// valid and readable by our own client while the web still showed no map, and the one field a
	// native Apple record had that ours did not was this one (ISS-043).
	//
	// Applies to photos and videos alike - Apple writes it on every CPLAsset with a fix.
	locationEnc := meta.LocationEnc
	if locationEnc == "" {
		lat := optionalFloat(meta.Lat)
		lon := optionalFloat(meta.Lon)
		if lat != 0 || lon != 0 {
			locationEnc = BuildLocationEnc(
				lat, lon,
				optionalFloat(meta.Altitude),
				0, 0, // course, speed: not available from EXIF
				0, 0, // horizontal / vertical accuracy: not available either
				meta.AssetDate,
			)
		}
	}
	if locationEnc != "" {
		assetFields["locationEnc"] = map[string]interface{}{"value": locationEnc}
	} else if meta.Lat != nil || meta.Lon != nil {
		res.warning("locationEnc omitted: coordinates present but the plist encoder rejected them")
	}

	modifyPayload := map[string]interface{}{
		"operations": []map[string]interface{}{
			{
				"operationType": "create",
				"record": map[string]interface{}{
					"recordName": mmcsChecksum,
					"recordType": "CPLMaster",
					"fields":     masterFields,
				},
			},
			{
				"operationType": "create",
				"record": map[string]interface{}{
					"recordName": assetUuid,
					"recordType": "CPLAsset",
					"fields":     assetFields,
				},
			},
		},
		"zoneID": map[string]interface{}{
			"zoneName": "PrimarySync",
		},
		"atomic": true,
	}

	modifyBodyBytes, _ := json.Marshal(modifyPayload)
	modifyReq, err := s.NewRequest("POST", s.photosBaseURL("records/modify"), string(modifyBodyBytes))
	if err != nil {
		return makeUploadError("MODIFY_REQ_BUILD_ERROR", err.Error())
	}

	modifyResp, err := s.Client.Do(modifyReq)
	if err != nil {
		return makeUploadError("MODIFY_HTTP_ERROR", err.Error())
	}
	defer modifyResp.Body.Close()

	modifyRespBytes, modifyReadErr := readBoundedBody(modifyResp.Body, 4*maxErrorResponseBody)
	modifyRespStr := string(modifyRespBytes)

	if modifyResp.StatusCode != 200 {
		serverCode, reason, retryAfter := parseCloudKitErrorFields(modifyRespBytes)
		if modifyResp.StatusCode == http.StatusInsufficientStorage || isQuotaExceededBody(serverCode, modifyRespBytes) {
			return makeUploadErrorRetry("QUOTA_EXCEEDED", "iCloud 储存空间已满，请清理空间或升级 iCloud+", retryAfter)
		}
		if msg, _, hasQuota := inspectModifyResponseDetailed(modifyRespStr); hasQuota {
			return makeUploadErrorRetry("QUOTA_EXCEEDED", "iCloud 储存空间已满，请清理空间或升级 iCloud+", retryAfter)
		} else if msg != "" {
			return makeUploadError("MODIFY_RECORD_FAILED", msg)
		}
		return makeUploadError("MODIFY_FAILED", formatCloudKitFailure(modifyResp.StatusCode, serverCode, reason, modifyRespBytes))
	}

	// **CloudKit returns HTTP 200 even when individual records failed, or a gateway/connection
	// drop can leave an HTTP 200 body empty or truncated.**
	recordErr, parsedOK, hasQuota := inspectModifyResponseDetailed(modifyRespStr)
	if hasQuota {
		return makeUploadError("QUOTA_EXCEEDED", "iCloud 储存空间已满，请清理空间或升级 iCloud+")
	}
	if recordErr != "" {
		return makeUploadError("MODIFY_RECORD_FAILED", recordErr)
	}
	if modifyReadErr != nil || !parsedOK {
		if !confirmUploadOnServer(s, mmcsChecksum, assetUuid, fVid != nil) {
			reason := "records/modify returned HTTP 200 with empty or unreadable receipt and server lookup could not confirm commit"
			if modifyReadErr != nil {
				reason = fmt.Sprintf("records/modify body read failed (%v) and server lookup could not confirm commit", modifyReadErr)
			}
			return makeUploadError("MODIFY_UNCONFIRMED", reason)
		}
		res.warning("records/modify receipt was unreadable; verified commit via records/lookup")
	}

	res.MasterID = mmcsChecksum
	res.AssetID = assetUuid
	res.LocalSha256 = sha256Base64
	resBytes, _ := json.Marshal(res)
	return string(resBytes)
}

// warning records an optional field that was skipped, so the caller can log it.
func (r *UploadResult) warning(msg string) {
	r.Warnings = append(r.Warnings, msg)
}

// requestAssetUploadURLs asks `/assets/upload` for one single-file upload URL per field.
// Returns field name -> URL, or a ready-made error JSON.
func requestAssetUploadURLs(s *Session, tokensReq []map[string]interface{}) (map[string]string, string) {
	bodyBytes, _ := json.Marshal(map[string]interface{}{
		"tokens": tokensReq,
		"zoneID": map[string]interface{}{"zoneName": "PrimarySync"},
	})
	req, err := s.NewRequest("POST", s.photosBaseURL("assets/upload"), string(bodyBytes))
	if err != nil {
		return nil, makeUploadError("REQUEST_BUILD_ERROR", err.Error())
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return nil, makeUploadError("ASSETS_UPLOAD_HTTP_ERROR", err.Error())
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		errBody, readErr := readBoundedBody(resp.Body, maxErrorResponseBody)
		if readErr != nil {
			return nil, makeUploadError("ASSETS_UPLOAD_FAILED", fmt.Sprintf("Status %d (body read error: %v)", resp.StatusCode, readErr))
		}
		// CloudKit wraps business errors in non-200 transport statuses: a full iCloud account comes
		// back as HTTP 413 with `"serverErrorCode":"QUOTA_EXCEEDED"` and `"retryAfter":301`. Treating
		// that as a generic "413 Payload Too Large" hid the real cause and made the client retry
		// immediately (three more times within seconds), ignoring retryAfter entirely.
		serverCode, reason, retryAfter := parseCloudKitErrorFields(errBody)
		if resp.StatusCode == http.StatusInsufficientStorage || isQuotaExceededBody(serverCode, errBody) {
			return nil, makeUploadErrorRetry("QUOTA_EXCEEDED", "iCloud 储存空间已满，请清理空间或升级 iCloud+", retryAfter)
		}
		return nil, makeUploadErrorRetry("ASSETS_UPLOAD_FAILED", formatCloudKitFailure(resp.StatusCode, serverCode, reason, errBody), retryAfter)
	}
	var result map[string]interface{}
	if err := json.NewDecoder(resp.Body).Decode(&result); err != nil {
		return nil, makeUploadError("JSON_DECODE_ERROR", err.Error())
	}
	tokens, ok := result["tokens"].([]interface{})
	if !ok || len(tokens) == 0 {
		return nil, makeUploadError("NO_TOKENS_RETURNED", "No upload tokens returned in /assets/upload response")
	}
	urls := make(map[string]string)
	for _, tok := range tokens {
		tokMap, ok := tok.(map[string]interface{})
		if !ok {
			continue
		}
		fn, _ := tokMap["fieldName"].(string)
		u, _ := tokMap["url"].(string)
		if fn != "" && u != "" {
			urls[fn] = u
		}
	}
	return urls, ""
}

// photosRegionLimited reports whether this session's Photos backend is 云上贵州, where the web
// upload gateway caps a single body at 1 GiB (ISS-057). Host suffix only, never a substring
// (AGENTS §6.7.9); an unknown host fails open (false) so the normal path is tried.
func photosRegionLimited(s *Session) bool {
	if s == nil {
		return false
	}
	s.mu.RLock()
	ck := s.CKDatabaseURL
	pu := s.PhotosUploadURL
	docs := docsEndpointFromAccountInfo(s.AccountInfoJSON)
	s.mu.RUnlock()
	for _, u := range []string{ck, pu, docs} {
		if u == "" {
			continue
		}
		host := u
		if i := strings.Index(host, "://"); i >= 0 {
			host = host[i+3:]
		}
		if i := strings.IndexAny(host, "/?"); i >= 0 {
			host = host[:i]
		}
		if i := strings.LastIndexByte(host, ':'); i >= 0 {
			host = host[:i]
		}
		if strings.HasSuffix(strings.ToLower(host), ".icloud.com.cn") {
			return true
		}
	}
	return false
}
