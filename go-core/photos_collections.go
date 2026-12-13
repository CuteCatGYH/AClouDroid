package icloudcore

import (
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"sort"
	"strings"
	"time"
)

const (
	rootFolderRecordName        = "----Root-Folder----"
	projectRootFolderRecordName = "----Project-Root-Folder----"
	maxAlbumQueryPages          = 25
	maxModifyBatchSize          = 100
)

var validSmartAlbums = map[string]bool{
	"FAVORITE":   true,
	"VIDEO":      true,
	"LIVE":       true,
	"DEPTH":      true,
	"SCREENSHOT": true,
	"PANORAMA":   true,
	"SELFIE":     true,
	"SLOMO":      true,
	"TIMELAPSE":  true,
	"ANIMATED":   true,
	"HIDDEN":     true,
}

type PhotoAlbumItem struct {
	ID               string `json:"id"`
	Name             string `json:"name"`
	AlbumType        int64  `json:"albumType"` // 0 = normal album, 3 = folder
	ParentID         string `json:"parentId"`
	Position         int64  `json:"position"`
	SortType         int64  `json:"sortType"`
	SortAscending    bool   `json:"sortAscending"`
	ImportedByBundle string `json:"importedByBundle,omitempty"`
	RecordChangeTag  string `json:"recordChangeTag,omitempty"`
}

type PhotoAlbumRelationItem struct {
	RecordName      string `json:"recordName"`
	AlbumID         string `json:"albumId"`
	AssetID         string `json:"assetId"`
	Position        int64  `json:"position"`
	IsKeyAsset      bool   `json:"isKeyAsset"`
	RecordChangeTag string `json:"recordChangeTag,omitempty"`
}

type PhotoAlbumsResult struct {
	ResultBase
	Albums []PhotoAlbumItem `json:"albums"`
}

type PhotoAlbumPageResult struct {
	ResultBase
	Photos             []PhotoItem              `json:"photos"`
	Relations          []PhotoAlbumRelationItem `json:"relations"`
	DeletedIDs         []string                 `json:"deletedIds"`
	ContinuationMarker string                   `json:"continuationMarker,omitempty"`
	HasMore            bool                     `json:"hasMore"`
}

type ModifyRecordResult struct {
	ResultBase
	RecordName      string `json:"recordName,omitempty"`
	RecordChangeTag string `json:"recordChangeTag,omitempty"`
}

type AlbumMutationResult struct {
	ResultBase
	Album *PhotoAlbumItem `json:"album,omitempty"`
}

type AlbumAssetsMutationResult struct {
	ResultBase
	AddedRelations []PhotoAlbumRelationItem `json:"addedRelations,omitempty"`
	RemovedIDs     []string                 `json:"removedIds,omitempty"`
	FailedIDs      []string                 `json:"failedIds,omitempty"`
}

func ckPostRaw(s *Session, path string, payload interface{}) (int, []byte, ResultBase) {
	s.mu.RLock()
	ckURL := s.CKDatabaseURL
	s.mu.RUnlock()
	if ckURL == "" {
		return 0, nil, failBase(ErrCodeAuthExpired, 0, "CloudKit database URL is not set")
	}

	reqBodyBytes, err := json.Marshal(payload)
	if err != nil {
		return 0, nil, failBase(ErrCodeParse, 0, err.Error())
	}

	req, err := s.NewRequest(http.MethodPost, s.photosBaseURL(path), string(reqBodyBytes))
	if err != nil {
		return 0, nil, failBase(ClassifyNetErr(err), 0, err.Error())
	}

	resp, err := s.Client.Do(req)
	if err != nil {
		return 0, nil, failBase(ClassifyNetErr(err), 0, err.Error())
	}
	defer resp.Body.Close()

	body, err := io.ReadAll(resp.Body)
	if err != nil {
		return resp.StatusCode, nil, failBase(ClassifyNetErr(err), resp.StatusCode, err.Error())
	}

	if resp.StatusCode != http.StatusOK {
		return resp.StatusCode, body, classifyCKHTTPError(resp.StatusCode, body)
	}
	return resp.StatusCode, body, okBase()
}

func classifyCKHTTPError(status int, body []byte) ResultBase {
	var ckErr struct {
		ServerErrorCode string `json:"serverErrorCode"`
		Reason          string `json:"reason"`
	}
	_ = json.Unmarshal(body, &ckErr)

	msg := strings.TrimSpace(string(body))
	if ckErr.Reason != "" {
		msg = ckErr.Reason
		if ckErr.ServerErrorCode != "" {
			msg = ckErr.ServerErrorCode + ": " + ckErr.Reason
		}
	}

	code := ClassifyHTTPStatus(status)
	switch ckErr.ServerErrorCode {
	case "CONFLICT":
		code = ErrCodeConflict
	case "QUOTA_EXCEEDED":
		code = ErrCodeQuotaExceeded
	}
	return failBase(code, status, msg)
}

type ckModifyRecordResp struct {
	RecordName      string `json:"recordName"`
	RecordType      string `json:"recordType"`
	RecordChangeTag string `json:"recordChangeTag"`
	Deleted         bool   `json:"deleted"`
	ServerErrorCode string `json:"serverErrorCode"`
	Reason          string `json:"reason"`
}

func ckModifyOperations(s *Session, operations []map[string]interface{}) ([]ckModifyRecordResp, ResultBase) {
	payload := map[string]interface{}{
		"operations": operations,
		"zoneID":     map[string]string{"zoneName": "PrimarySync"},
	}
	status, body, base := ckPostRaw(s, "records/modify", payload)
	if !base.Success {
		return nil, base
	}

	var parsed struct {
		Records []ckModifyRecordResp `json:"records"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return nil, failBase(ErrCodeParse, status, err.Error())
	}

	// CloudKit returns HTTP 200 even when individual operations fail; inspect per-record errors.
	if recErrs := extractRecordErrors(string(body)); recErrs != "" {
		code := ErrCodeUnknown
		for _, rec := range parsed.Records {
			switch rec.ServerErrorCode {
			case "CONFLICT":
				code = ErrCodeConflict
			case "QUOTA_EXCEEDED":
				if code != ErrCodeConflict {
					code = ErrCodeQuotaExceeded
				}
			}
		}
		return parsed.Records, failBase(code, status, recErrs)
	}
	return parsed.Records, okBase()
}

func ckLookupRecords(s *Session, recordNames []string, desiredKeys []string) ([]CKRecord, ResultBase) {
	if len(recordNames) == 0 {
		return nil, okBase()
	}
	all := make([]CKRecord, 0, len(recordNames))
	for i := 0; i < len(recordNames); i += maxModifyBatchSize {
		end := i + maxModifyBatchSize
		if end > len(recordNames) {
			end = len(recordNames)
		}
		recs := make([]map[string]string, 0, end-i)
		for _, id := range recordNames[i:end] {
			recs = append(recs, map[string]string{"recordName": id})
		}
		payload := map[string]interface{}{
			"records": recs,
			"zoneID":  map[string]string{"zoneName": "PrimarySync"},
		}
		if len(desiredKeys) > 0 {
			payload["desiredKeys"] = desiredKeys
		}
		status, body, base := ckPostRaw(s, "records/lookup", payload)
		if !base.Success {
			return nil, base
		}
		var parsed struct {
			Records []CKRecord `json:"records"`
		}
		if err := json.Unmarshal(body, &parsed); err != nil {
			return nil, failBase(ErrCodeParse, status, err.Error())
		}
		all = append(all, parsed.Records...)
	}
	return all, okBase()
}

func ckLookupSingleTag(s *Session, recordName string) (string, ResultBase) {
	recs, base := ckLookupRecords(s, []string{recordName}, []string{"recordName", "recordChangeTag"})
	if !base.Success {
		return "", base
	}
	if len(recs) == 0 || recs[0].RecordChangeTag == "" {
		return "", failBase(ErrCodeNotFound, http.StatusNotFound, "Record not found: "+recordName)
	}
	return recs[0].RecordChangeTag, okBase()
}

func parseAlbumRecord(rec CKRecord) (PhotoAlbumItem, bool) {
	if rec.Deleted || rec.Fields["isDeleted"].AsInt64() == 1 {
		return PhotoAlbumItem{}, false
	}
	if rec.RecordName == "" || rec.RecordName == rootFolderRecordName || rec.RecordName == projectRootFolderRecordName {
		return PhotoAlbumItem{}, false
	}
	parentID := rec.Fields["parentId"].AsString()
	if parentID == rootFolderRecordName || parentID == projectRootFolderRecordName {
		parentID = ""
	}
	name := decodeFilename(rec.Fields["albumNameEnc"].AsString(), "")
	sortAsc := rec.Fields["sortAscending"].AsInt64() != 0
	return PhotoAlbumItem{
		ID:               rec.RecordName,
		Name:             name,
		AlbumType:        rec.Fields["albumType"].AsInt64(),
		ParentID:         parentID,
		Position:         rec.Fields["position"].AsInt64(),
		SortType:         rec.Fields["sortType"].AsInt64(),
		SortAscending:    sortAsc,
		ImportedByBundle: decodeFilename(rec.Fields["importedByBundleIdentifierEnc"].AsString(), ""),
		RecordChangeTag:  rec.RecordChangeTag,
	}, true
}

func parseRelationRecord(rec CKRecord) (PhotoAlbumRelationItem, bool) {
	if rec.RecordName == "" {
		return PhotoAlbumRelationItem{}, false
	}
	albumID := rec.Fields["containerId"].AsString()
	if albumID == "" {
		albumID = rec.Fields["parentId"].AsString()
	}
	assetID := rec.Fields["itemId"].AsString()
	if albumID == "" || assetID == "" {
		return PhotoAlbumRelationItem{}, false
	}
	return PhotoAlbumRelationItem{
		RecordName:      rec.RecordName,
		AlbumID:         albumID,
		AssetID:         assetID,
		Position:        rec.Fields["position"].AsInt64(),
		IsKeyAsset:      rec.Fields["isKeyAsset"].AsInt64() != 0,
		RecordChangeTag: rec.RecordChangeTag,
	}, true
}

// FetchPhotoAlbums lists all live user albums and folders via CPLAlbumByPositionLive.
func FetchPhotoAlbums() string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(PhotoAlbumsResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session"), Albums: []PhotoAlbumItem{}})
	}

	albums := make([]PhotoAlbumItem, 0, 32)
	seen := make(map[string]bool)
	marker := ""

	for page := 0; page < maxAlbumQueryPages; page++ {
		payload := map[string]interface{}{
			"query":        map[string]interface{}{"recordType": "CPLAlbumByPositionLive"},
			"zoneID":       map[string]string{"zoneName": "PrimarySync"},
			"resultsLimit": 200,
			"desiredKeys": []string{
				"recordName", "recordType", "recordChangeTag",
				"albumNameEnc", "albumType", "parentId", "position",
				"sortType", "sortAscending", "importedByBundleIdentifierEnc", "isDeleted",
			},
		}
		if marker != "" {
			payload["continuationMarker"] = marker
		}

		status, body, base := ckPostRaw(s, "records/query", payload)
		if !base.Success {
			return marshalJSONString(PhotoAlbumsResult{ResultBase: base, Albums: []PhotoAlbumItem{}})
		}

		var parsed struct {
			Records            []CKRecord `json:"records"`
			ContinuationMarker string     `json:"continuationMarker"`
		}
		if err := json.Unmarshal(body, &parsed); err != nil {
			return marshalJSONString(PhotoAlbumsResult{ResultBase: failBase(ErrCodeParse, status, err.Error()), Albums: []PhotoAlbumItem{}})
		}

		for _, rec := range parsed.Records {
			if rec.Deleted || rec.RecordType != "CPLAlbum" || seen[rec.RecordName] {
				continue
			}
			if item, ok := parseAlbumRecord(rec); ok {
				seen[rec.RecordName] = true
				albums = append(albums, item)
			}
		}

		if parsed.ContinuationMarker == "" || parsed.ContinuationMarker == marker {
			break
		}
		marker = parsed.ContinuationMarker
	}

	sort.Slice(albums, func(i, j int) bool {
		if albums[i].Position != albums[j].Position {
			return albums[i].Position < albums[j].Position
		}
		return albums[i].Name < albums[j].Name
	})

	return marshalJSONString(PhotoAlbumsResult{ResultBase: okBase(), Albums: albums})
}

// FetchAlbumAssets queries paginated triplets (CPLContainerRelation + CPLAsset + CPLMaster) for one album.
func FetchAlbumAssets(albumID string, continuationMarker string, limit int) string {
	s := GetSession()
	if s == nil {
		return marshalAlbumPageError(failBase(ErrCodeAuthExpired, 0, "No active session"))
	}
	albumID = strings.TrimSpace(albumID)
	if albumID == "" {
		return marshalAlbumPageError(failBase(ErrCodeUnknown, 0, "albumId is required"))
	}
	if limit <= 0 {
		limit = 100
	}
	if limit > 200 {
		limit = 200
	}

	desiredKeys := make([]string, 0, len(defaultDesiredKeys)+5)
	desiredKeys = append(desiredKeys, defaultDesiredKeys...)
	desiredKeys = append(desiredKeys, "containerId", "parentId", "itemId", "position", "isKeyAsset")

	payload := map[string]interface{}{
		"query": map[string]interface{}{
			"recordType": "CPLContainerRelationLiveByAssetDate",
			"filterBy": []map[string]interface{}{
				{
					"fieldName":  "parentId",
					"comparator": "EQUALS",
					"fieldValue": map[string]interface{}{"type": "STRING", "value": albumID},
				},
			},
		},
		"zoneID":       map[string]string{"zoneName": "PrimarySync"},
		"resultsLimit": limit,
		"desiredKeys":  desiredKeys,
	}
	if continuationMarker != "" {
		payload["continuationMarker"] = continuationMarker
	}

	status, body, base := ckPostRaw(s, "records/query", payload)
	if !base.Success {
		return marshalAlbumPageError(base)
	}

	var parsed struct {
		Records            []CKRecord `json:"records"`
		ContinuationMarker string     `json:"continuationMarker"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return marshalAlbumPageError(failBase(ErrCodeParse, status, err.Error()))
	}

	photos, deletedIDs := parseRecords(parsed.Records)
	relations := make([]PhotoAlbumRelationItem, 0, len(photos))
	for _, rec := range parsed.Records {
		if rec.Deleted || rec.RecordType != "CPLContainerRelation" {
			continue
		}
		if rel, ok := parseRelationRecord(rec); ok {
			relations = append(relations, rel)
		}
	}

	return marshalJSONString(PhotoAlbumPageResult{
		ResultBase:         okBase(),
		Photos:             photos,
		Relations:          relations,
		DeletedIDs:         deletedIDs,
		ContinuationMarker: parsed.ContinuationMarker,
		HasMore:            parsed.ContinuationMarker != "",
	})
}

// FetchSmartAlbumPage queries a verified iCloud smart album view (or HIDDEN).
func FetchSmartAlbumPage(smartAlbum string, continuationMarker string, limit int) string {
	s := GetSession()
	if s == nil {
		return marshalPageResult(failBase(ErrCodeAuthExpired, 0, "No active session"))
	}
	smartAlbum = strings.ToUpper(strings.TrimSpace(smartAlbum))
	if !validSmartAlbums[smartAlbum] {
		return marshalPageResult(failBase(ErrCodeUnknown, 0, "Unsupported smart album: "+smartAlbum))
	}
	if limit <= 0 {
		limit = 100
	}
	if limit > 200 {
		limit = 200
	}

	var query map[string]interface{}
	if smartAlbum == "HIDDEN" {
		query = map[string]interface{}{"recordType": "CPLAssetAndMasterHiddenByAssetDate"}
	} else {
		query = map[string]interface{}{
			"recordType": "CPLAssetAndMasterInSmartAlbumByAssetDate",
			"filterBy": []map[string]interface{}{
				{
					"fieldName":  "smartAlbum",
					"comparator": "EQUALS",
					"fieldValue": map[string]interface{}{"type": "STRING", "value": smartAlbum},
				},
			},
		}
	}

	payload := map[string]interface{}{
		"query":        query,
		"zoneID":       map[string]string{"zoneName": "PrimarySync"},
		"resultsLimit": limit,
		"desiredKeys":  defaultDesiredKeys,
	}
	if continuationMarker != "" {
		payload["continuationMarker"] = continuationMarker
	}

	status, body, base := ckPostRaw(s, "records/query", payload)
	if !base.Success {
		return marshalPageResult(base)
	}

	var parsed struct {
		Records            []CKRecord `json:"records"`
		ContinuationMarker string     `json:"continuationMarker"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return marshalPageResult(failBase(ErrCodeParse, status, err.Error()))
	}

	photos, deletedIDs := parseRecords(parsed.Records)
	return marshalJSONString(PhotoPageResult{
		ResultBase:         okBase(),
		Photos:             photos,
		DeletedIDs:         deletedIDs,
		ContinuationMarker: parsed.ContinuationMarker,
		HasMore:            parsed.ContinuationMarker != "",
	})
}

// SetPhotoFavorite toggles CPLAsset.isFavorite in CloudKit via optimistic concurrency (recordChangeTag).
func SetPhotoFavorite(assetRecordName string, recordChangeTag string, isFavorite bool) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(ModifyRecordResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	assetRecordName = strings.TrimSpace(assetRecordName)
	if assetRecordName == "" {
		return marshalJSONString(ModifyRecordResult{ResultBase: failBase(ErrCodeUnknown, 0, "assetRecordName is required")})
	}
	tag := strings.TrimSpace(recordChangeTag)
	if tag == "" {
		lookedUpTag, base := ckLookupSingleTag(s, assetRecordName)
		if !base.Success {
			return marshalJSONString(ModifyRecordResult{ResultBase: base})
		}
		tag = lookedUpTag
	}

	favVal := 0
	if isFavorite {
		favVal = 1
	}

	ops := []map[string]interface{}{
		{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordType":      "CPLAsset",
				"recordName":      assetRecordName,
				"recordChangeTag": tag,
				"fields": map[string]interface{}{
					"isFavorite": map[string]interface{}{"value": favVal},
				},
			},
		},
	}

	recs, base := ckModifyOperations(s, ops)
	if !base.Success {
		return marshalJSONString(ModifyRecordResult{ResultBase: base, RecordName: assetRecordName})
	}
	newTag := tag
	if len(recs) > 0 && recs[0].RecordChangeTag != "" {
		newTag = recs[0].RecordChangeTag
	}
	return marshalJSONString(ModifyRecordResult{
		ResultBase:      okBase(),
		RecordName:      assetRecordName,
		RecordChangeTag: newTag,
	})
}

// CreatePhotoAlbum creates a CPLAlbum (albumType=0) or folder (albumType=3).
func CreatePhotoAlbum(name string, parentFolderID string, isFolder bool) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(AlbumMutationResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	trimmedName := strings.TrimSpace(name)
	if trimmedName == "" {
		return marshalJSONString(AlbumMutationResult{ResultBase: failBase(ErrCodeUnknown, 0, "Album name cannot be empty")})
	}
	parentFolderID = strings.TrimSpace(parentFolderID)
	if parentFolderID == rootFolderRecordName || parentFolderID == projectRootFolderRecordName {
		parentFolderID = ""
	}

	albumID := strings.ToUpper(newUUIDv4())
	var albumType int64
	if isFolder {
		albumType = 3
	}
	nowMs := time.Now().UnixMilli()
	nameEnc := base64.StdEncoding.EncodeToString([]byte(trimmedName))

	fields := map[string]interface{}{
		"albumNameEnc":         map[string]interface{}{"value": nameEnc},
		"albumType":            map[string]interface{}{"value": albumType},
		"position":             map[string]interface{}{"value": nowMs},
		"sortType":             map[string]interface{}{"value": 0},
		"sortTypeExt":          map[string]interface{}{"value": 0},
		"sortAscending":        map[string]interface{}{"value": 1},
		"userModificationDate": map[string]interface{}{"value": nowMs},
	}
	if parentFolderID != "" {
		fields["parentId"] = map[string]interface{}{"value": parentFolderID}
	}

	ops := []map[string]interface{}{
		{
			"operationType": "create",
			"record": map[string]interface{}{
				"recordType": "CPLAlbum",
				"recordName": albumID,
				"fields":     fields,
			},
		},
	}

	recs, base := ckModifyOperations(s, ops)
	if !base.Success {
		return marshalJSONString(AlbumMutationResult{ResultBase: base})
	}
	tag := ""
	if len(recs) > 0 {
		tag = recs[0].RecordChangeTag
	}
	return marshalJSONString(AlbumMutationResult{
		ResultBase: okBase(),
		Album: &PhotoAlbumItem{
			ID:              albumID,
			Name:            trimmedName,
			AlbumType:       albumType,
			ParentID:        parentFolderID,
			Position:        nowMs,
			SortType:        0,
			SortAscending:   true,
			RecordChangeTag: tag,
		},
	})
}

// RenamePhotoAlbum updates CPLAlbum.albumNameEnc in CloudKit.
func RenamePhotoAlbum(albumID string, recordChangeTag string, newName string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(ModifyRecordResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	albumID = strings.TrimSpace(albumID)
	trimmedName := strings.TrimSpace(newName)
	if albumID == "" || trimmedName == "" {
		return marshalJSONString(ModifyRecordResult{ResultBase: failBase(ErrCodeUnknown, 0, "albumId and newName are required")})
	}
	if albumID == rootFolderRecordName || albumID == projectRootFolderRecordName {
		return marshalJSONString(ModifyRecordResult{ResultBase: failBase(ErrCodeUnknown, 0, "Cannot rename system root folder")})
	}

	tag := strings.TrimSpace(recordChangeTag)
	if tag == "" {
		lookedUpTag, base := ckLookupSingleTag(s, albumID)
		if !base.Success {
			return marshalJSONString(ModifyRecordResult{ResultBase: base})
		}
		tag = lookedUpTag
	}

	nowMs := time.Now().UnixMilli()
	nameEnc := base64.StdEncoding.EncodeToString([]byte(trimmedName))
	ops := []map[string]interface{}{
		{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordType":      "CPLAlbum",
				"recordName":      albumID,
				"recordChangeTag": tag,
				"fields": map[string]interface{}{
					"albumNameEnc":         map[string]interface{}{"value": nameEnc},
					"userModificationDate": map[string]interface{}{"value": nowMs},
				},
			},
		},
	}

	recs, base := ckModifyOperations(s, ops)
	if !base.Success {
		return marshalJSONString(ModifyRecordResult{ResultBase: base, RecordName: albumID})
	}
	newTag := tag
	if len(recs) > 0 && recs[0].RecordChangeTag != "" {
		newTag = recs[0].RecordChangeTag
	}
	return marshalJSONString(ModifyRecordResult{ResultBase: okBase(), RecordName: albumID, RecordChangeTag: newTag})
}

// DeletePhotoAlbum deletes a user CPLAlbum or folder in CloudKit.
func DeletePhotoAlbum(albumID string, recordChangeTag string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(ModifyRecordResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	albumID = strings.TrimSpace(albumID)
	if albumID == "" || albumID == rootFolderRecordName || albumID == projectRootFolderRecordName {
		return marshalJSONString(ModifyRecordResult{ResultBase: failBase(ErrCodeUnknown, 0, "Invalid albumId for deletion")})
	}

	tag := strings.TrimSpace(recordChangeTag)
	if tag == "" {
		lookedUpTag, base := ckLookupSingleTag(s, albumID)
		if !base.Success {
			return marshalJSONString(ModifyRecordResult{ResultBase: base})
		}
		tag = lookedUpTag
	}

	nowMs := time.Now().UnixMilli()
	// CloudKit rejects hard "delete" on CPLAlbum ("BAD_REQUEST - delete not allowed"); soft-delete via isDeleted=1.
	ops := []map[string]interface{}{
		{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordType":      "CPLAlbum",
				"recordName":      albumID,
				"recordChangeTag": tag,
				"fields": map[string]interface{}{
					"isDeleted":            map[string]interface{}{"value": int64(1)},
					"userModificationDate": map[string]interface{}{"value": nowMs},
				},
			},
		},
	}

	_, base := ckModifyOperations(s, ops)
	if !base.Success {
		return marshalJSONString(ModifyRecordResult{ResultBase: base, RecordName: albumID})
	}
	return marshalJSONString(ModifyRecordResult{ResultBase: okBase(), RecordName: albumID})
}

// AddAssetsToAlbum creates CPLContainerRelation records (<assetId>-IN-<albumId>) in PrimarySync.
func AddAssetsToAlbum(albumID string, assetRecordNamesJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(AlbumAssetsMutationResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	albumID = strings.TrimSpace(albumID)
	assetIDs, err := parseStringArrayJSON(assetRecordNamesJSON)
	if albumID == "" || err != nil || len(assetIDs) == 0 {
		return marshalJSONString(AlbumAssetsMutationResult{ResultBase: failBase(ErrCodeUnknown, 0, "albumId and non-empty assetIds JSON array are required")})
	}

	basePos := (time.Now().Unix() % 1000000) * 1024
	added := make([]PhotoAlbumRelationItem, 0, len(assetIDs))
	failed := make([]string, 0)
	var firstFailure *ResultBase

	for i := 0; i < len(assetIDs); i += maxModifyBatchSize {
		end := i + maxModifyBatchSize
		if end > len(assetIDs) {
			end = len(assetIDs)
		}
		batch := assetIDs[i:end]
		ops := make([]map[string]interface{}, 0, len(batch))
		pending := make([]PhotoAlbumRelationItem, 0, len(batch))

		for idx, assetID := range batch {
			relName := fmt.Sprintf("%s-IN-%s", assetID, albumID)
			pos := basePos + int64(i+idx)*1024
			ops = append(ops, map[string]interface{}{
				"operationType": "create",
				"record": map[string]interface{}{
					"recordType": "CPLContainerRelation",
					"recordName": relName,
					"fields": map[string]interface{}{
						"containerId": map[string]interface{}{"value": albumID},
						"itemId":      map[string]interface{}{"value": assetID},
						"position":    map[string]interface{}{"value": pos},
						"isKeyAsset":  map[string]interface{}{"value": 0},
					},
				},
			})
			pending = append(pending, PhotoAlbumRelationItem{
				RecordName: relName,
				AlbumID:    albumID,
				AssetID:    assetID,
				Position:   pos,
				IsKeyAsset: false,
			})
		}

		recs, base := ckModifyOperations(s, ops)
		if !base.Success && len(recs) == 0 {
			return marshalJSONString(AlbumAssetsMutationResult{ResultBase: base})
		}
		if !base.Success && firstFailure == nil {
			bCopy := base
			firstFailure = &bCopy
		}

		tagByRel := make(map[string]ckModifyRecordResp, len(recs))
		for _, r := range recs {
			tagByRel[r.RecordName] = r
		}
		for _, item := range pending {
			r, ok := tagByRel[item.RecordName]
			if ok && r.ServerErrorCode != "" {
				failed = append(failed, item.AssetID)
				continue
			}
			if ok && r.RecordChangeTag != "" {
				item.RecordChangeTag = r.RecordChangeTag
			}
			added = append(added, item)
		}
	}

	if len(added) == 0 && firstFailure != nil {
		return marshalJSONString(AlbumAssetsMutationResult{ResultBase: *firstFailure, FailedIDs: failed})
	}
	resBase := okBase()
	if firstFailure != nil {
		resBase.ErrorMessage = firstFailure.ErrorMessage
	}
	return marshalJSONString(AlbumAssetsMutationResult{
		ResultBase:     resBase,
		AddedRelations: added,
		FailedIDs:      failed,
	})
}

// RemoveAssetsFromAlbum deletes CPLContainerRelation records (<assetId>-IN-<albumId>) from PrimarySync.
func RemoveAssetsFromAlbum(albumID string, assetRecordNamesJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(AlbumAssetsMutationResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session")})
	}
	albumID = strings.TrimSpace(albumID)
	assetIDs, err := parseStringArrayJSON(assetRecordNamesJSON)
	if albumID == "" || err != nil || len(assetIDs) == 0 {
		return marshalJSONString(AlbumAssetsMutationResult{ResultBase: failBase(ErrCodeUnknown, 0, "albumId and non-empty assetIds JSON array are required")})
	}

	relNames := make([]string, 0, len(assetIDs))
	assetByRel := make(map[string]string, len(assetIDs))
	for _, assetID := range assetIDs {
		rn := fmt.Sprintf("%s-IN-%s", assetID, albumID)
		relNames = append(relNames, rn)
		assetByRel[rn] = assetID
	}

	lookedUp, base := ckLookupRecords(s, relNames, []string{"recordName", "recordChangeTag"})
	if !base.Success {
		return marshalJSONString(AlbumAssetsMutationResult{ResultBase: base})
	}

	tagByRel := make(map[string]string, len(lookedUp))
	for _, rec := range lookedUp {
		if !rec.Deleted && rec.RecordChangeTag != "" {
			tagByRel[rec.RecordName] = rec.RecordChangeTag
		}
	}

	removed := make([]string, 0, len(assetIDs))
	failed := make([]string, 0)
	ops := make([]map[string]interface{}, 0, len(relNames))
	pendingRels := make([]string, 0, len(relNames))

	for _, rn := range relNames {
		tag := tagByRel[rn]
		if tag == "" {
			// Already absent from the album on server.
			removed = append(removed, assetByRel[rn])
			continue
		}
		ops = append(ops, map[string]interface{}{
			"operationType": "delete",
			"record": map[string]interface{}{
				"recordType":      "CPLContainerRelation",
				"recordName":      rn,
				"recordChangeTag": tag,
			},
		})
		pendingRels = append(pendingRels, rn)
	}

	var firstFailure *ResultBase
	for i := 0; i < len(ops); i += maxModifyBatchSize {
		end := i + maxModifyBatchSize
		if end > len(ops) {
			end = len(ops)
		}
		recs, mBase := ckModifyOperations(s, ops[i:end])
		if !mBase.Success && len(recs) == 0 {
			return marshalJSONString(AlbumAssetsMutationResult{ResultBase: mBase, RemovedIDs: removed})
		}
		if !mBase.Success && firstFailure == nil {
			bCopy := mBase
			firstFailure = &bCopy
		}
		respByRel := make(map[string]ckModifyRecordResp, len(recs))
		for _, r := range recs {
			respByRel[r.RecordName] = r
		}
		for _, rn := range pendingRels[i:end] {
			r, ok := respByRel[rn]
			if ok && r.ServerErrorCode != "" && r.ServerErrorCode != "NOT_FOUND" {
				failed = append(failed, assetByRel[rn])
			} else {
				removed = append(removed, assetByRel[rn])
			}
		}
	}

	if len(removed) == 0 && firstFailure != nil {
		return marshalJSONString(AlbumAssetsMutationResult{ResultBase: *firstFailure, FailedIDs: failed})
	}
	return marshalJSONString(AlbumAssetsMutationResult{
		ResultBase: okBase(),
		RemovedIDs: removed,
		FailedIDs:  failed,
	})
}

func parseStringArrayJSON(raw string) ([]string, error) {
	var arr []string
	if err := json.Unmarshal([]byte(raw), &arr); err != nil {
		return nil, err
	}
	seen := make(map[string]bool, len(arr))
	out := make([]string, 0, len(arr))
	for _, s := range arr {
		trimmed := strings.TrimSpace(s)
		if trimmed != "" && !seen[trimmed] {
			seen[trimmed] = true
			out = append(out, trimmed)
		}
	}
	return out, nil
}

func marshalAlbumPageError(base ResultBase) string {
	return marshalJSONString(PhotoAlbumPageResult{
		ResultBase: base,
		Photos:     []PhotoItem{},
		Relations:  []PhotoAlbumRelationItem{},
		DeletedIDs: []string{},
	})
}
