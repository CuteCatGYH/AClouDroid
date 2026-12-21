package icloudcore

import (
	"encoding/json"
	"net/http"
)

// PhotosTrashMutationResult summarizes a batch CPLAsset trash/recover/expunge mutation.
type PhotosTrashMutationResult struct {
	ResultBase
	SucceededIDs []string `json:"succeededIds"`
	FailedIDs    []string `json:"failedIds,omitempty"`
}

func marshalTrashPageError(base ResultBase) string {
	return marshalJSONString(PhotoPageResult{
		ResultBase: base,
		Photos:     []PhotoItem{},
		DeletedIDs: []string{},
	})
}

// FetchRecentlyDeletedPhotos fetches one page of full PhotoItem records currently in the
// iCloud Photos "Recently Deleted" album (including thumbnails, original URLs, and dateExpunged).
// Works identically on both Global (icloud.com) and China Mainland (icloud.com.cn) via s.photosBaseURL.
func FetchRecentlyDeletedPhotos(continuationMarker string, limit int) string {
	s := GetSession()
	if s == nil {
		return marshalTrashPageError(failBase(ErrCodeAuthExpired, 0, "No active session"))
	}
	if limit <= 0 || limit > 200 {
		limit = 100
	}

	desiredKeys := make([]string, 0, len(defaultDesiredKeys)+2)
	desiredKeys = append(desiredKeys, defaultDesiredKeys...)
	desiredKeys = append(desiredKeys, "dateExpunged", "isExpunged")

	payload := map[string]interface{}{
		"query": map[string]interface{}{
			"recordType": "CPLAssetAndMasterDeletedByExpungedDate",
		},
		"zoneID": map[string]string{
			"zoneName": "PrimarySync",
		},
		"desiredKeys":  desiredKeys,
		"resultsLimit": limit,
	}
	if continuationMarker != "" {
		payload["continuationMarker"] = continuationMarker
	}

	status, body, base := ckPostRaw(s, "records/query", payload)
	if !base.Success {
		return marshalTrashPageError(base)
	}

	var qResp CKQueryResponse
	if err := json.Unmarshal(body, &qResp); err != nil {
		return marshalTrashPageError(failBase(ErrCodeParse, status, "Failed to parse recently deleted JSON: "+err.Error()))
	}

	photos, expungedIDs := parseRecordsWithOptions(qResp.Records, true)
	if photos == nil {
		photos = []PhotoItem{}
	}
	if expungedIDs == nil {
		expungedIDs = []string{}
	}

	return marshalJSONString(PhotoPageResult{
		ResultBase:         okBase(),
		Photos:             photos,
		ContinuationMarker: qResp.ContinuationMarker,
		HasMore:            qResp.ContinuationMarker != "",
		DeletedIDs:         expungedIDs,
	})
}

// TrashPhotos moves the specified CPLAsset record names into Recently Deleted (`isDeleted = 1`).
// CloudKit automatically populates `dateExpunged` (30 days out) on the server.
func TrashPhotos(assetRecordNamesJSON string) string {
	return batchUpdatePhotoAssetFlag(assetRecordNamesJSON, "isDeleted", 1)
}

// RecoverPhotos restores the specified CPLAsset record names from Recently Deleted (`isDeleted = 0`).
func RecoverPhotos(assetRecordNamesJSON string) string {
	return batchUpdatePhotoAssetFlag(assetRecordNamesJSON, "isDeleted", 0)
}

// ExpungePhotos permanently deletes the specified CPLAsset record names (`isExpunged = 1`).
// Apple CloudKit rejects hard `delete` on CPLAsset; marking `isExpunged = 1` matches iCloud Web.
func ExpungePhotos(assetRecordNamesJSON string) string {
	return batchUpdatePhotoAssetFlag(assetRecordNamesJSON, "isExpunged", 1)
}

// batchUpdatePhotoAssetFlag performs batched optimistic-concurrency updates on CPLAsset records
// with automatic single-pass CONFLICT tag refresh retry.
func batchUpdatePhotoAssetFlag(assetRecordNamesJSON string, fieldName string, fieldVal int64) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(PhotosTrashMutationResult{
			ResultBase:   failBase(ErrCodeAuthExpired, 0, "No active session"),
			SucceededIDs: []string{},
		})
	}
	ids, err := parseStringArrayJSON(assetRecordNamesJSON)
	if err != nil || len(ids) == 0 {
		return marshalJSONString(PhotosTrashMutationResult{
			ResultBase:   failBase(ErrCodeUnknown, 0, "assetRecordNamesJSON must be a non-empty JSON array"),
			SucceededIDs: []string{},
		})
	}

	tagMap, lookupBase := lookupAssetChangeTags(s, ids)
	if !lookupBase.Success {
		return marshalJSONString(PhotosTrashMutationResult{
			ResultBase:   lookupBase,
			SucceededIDs: []string{},
			FailedIDs:    ids,
		})
	}

	succeeded := make([]string, 0, len(ids))
	failed := make([]string, 0)
	var firstFailure *ResultBase

	for i := 0; i < len(ids); i += maxModifyBatchSize {
		end := i + maxModifyBatchSize
		if end > len(ids) {
			end = len(ids)
		}
		batch := ids[i:end]
		batchOk, batchFail, batchErr := applyPhotoFlagBatch(s, batch, tagMap, fieldName, fieldVal, true)
		succeeded = append(succeeded, batchOk...)
		failed = append(failed, batchFail...)
		if batchErr != nil && firstFailure == nil {
			bCopy := *batchErr
			firstFailure = &bCopy
		}
	}

	if len(succeeded) == 0 && firstFailure != nil {
		return marshalJSONString(PhotosTrashMutationResult{
			ResultBase:   *firstFailure,
			SucceededIDs: succeeded,
			FailedIDs:    failed,
		})
	}
	return marshalJSONString(PhotosTrashMutationResult{
		ResultBase:   okBase(),
		SucceededIDs: succeeded,
		FailedIDs:    failed,
	})
}

func lookupAssetChangeTags(s *Session, ids []string) (map[string]string, ResultBase) {
	recs, base := ckLookupRecords(s, ids, []string{"recordName", "recordChangeTag"})
	if !base.Success {
		return nil, base
	}
	tags := make(map[string]string, len(recs))
	for _, r := range recs {
		if r.RecordName != "" && r.RecordChangeTag != "" {
			tags[r.RecordName] = r.RecordChangeTag
		}
	}
	return tags, okBase()
}

func applyPhotoFlagBatch(
	s *Session,
	batch []string,
	tagMap map[string]string,
	fieldName string,
	fieldVal int64,
	allowConflictRetry bool,
) ([]string, []string, *ResultBase) {
	ops := make([]map[string]interface{}, 0, len(batch))
	pending := make([]string, 0, len(batch))
	missing := make([]string, 0)

	for _, id := range batch {
		tag := tagMap[id]
		if tag == "" {
			missing = append(missing, id)
			continue
		}
		ops = append(ops, map[string]interface{}{
			"operationType": "update",
			"record": map[string]interface{}{
				"recordType":      "CPLAsset",
				"recordName":      id,
				"recordChangeTag": tag,
				"fields": map[string]interface{}{
					fieldName: map[string]interface{}{"value": fieldVal},
				},
			},
		})
		pending = append(pending, id)
	}

	if len(ops) == 0 {
		errBase := failBase(ErrCodeNotFound, http.StatusNotFound, "No matching CPLAsset records found")
		return nil, missing, &errBase
	}

	recs, base := ckModifyOperations(s, ops)
	if !base.Success && len(recs) == 0 {
		allFailed := append(pending, missing...)
		return nil, allFailed, &base
	}

	respByID := make(map[string]ckModifyRecordResp, len(recs))
	for _, r := range recs {
		respByID[r.RecordName] = r
	}

	succeeded := make([]string, 0, len(pending))
	conflicts := make([]string, 0)
	failed := make([]string, 0, len(missing))
	failed = append(failed, missing...)

	for _, id := range pending {
		r, ok := respByID[id]
		if !ok || r.ServerErrorCode == "" {
			succeeded = append(succeeded, id)
		} else if r.ServerErrorCode == "CONFLICT" && allowConflictRetry {
			conflicts = append(conflicts, id)
		} else {
			failed = append(failed, id)
		}
	}

	var retErr *ResultBase
	if !base.Success && len(conflicts) == 0 {
		bCopy := base
		retErr = &bCopy
	}

	if len(conflicts) > 0 && allowConflictRetry {
		freshTags, lBase := lookupAssetChangeTags(s, conflicts)
		if !lBase.Success {
			failed = append(failed, conflicts...)
			if retErr == nil {
				bCopy := lBase
				retErr = &bCopy
			}
		} else {
			retryOk, retryFail, retryErr := applyPhotoFlagBatch(s, conflicts, freshTags, fieldName, fieldVal, false)
			succeeded = append(succeeded, retryOk...)
			failed = append(failed, retryFail...)
			if retryErr != nil && retErr == nil {
				retErr = retryErr
			}
		}
	}

	return succeeded, failed, retErr
}
