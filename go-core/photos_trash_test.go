package icloudcore

import (
	"encoding/base64"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestFetchRecentlyDeletedPhotos_ParsesDateExpungedAndFiltersExpunged(t *testing.T) {
	fnB64 := base64.StdEncoding.EncodeToString([]byte("IMG_8888.HEIC"))
	var seenRecordType string
	var seenPath string

	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		seenPath = r.URL.Path
		var req map[string]interface{}
		_ = json.NewDecoder(r.Body).Decode(&req)
		if q, ok := req["query"].(map[string]interface{}); ok {
			seenRecordType, _ = q["recordType"].(string)
		}
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{
			"records": [
				{
					"recordName": "MASTER-1",
					"recordType": "CPLMaster",
					"fields": {
						"itemType": {"value": "public.heic"},
						"filenameEnc": {"value": "` + fnB64 + `"},
						"resOriginalWidth": {"value": 4032},
						"resOriginalHeight": {"value": 3024},
						"resJPEGThumbRes": {"value": {"downloadURL": "https://cvws.icloud-content.com/thumb1"}}
					}
				},
				{
					"recordName": "ASSET-1",
					"recordType": "CPLAsset",
					"recordChangeTag": "tag-a1",
					"fields": {
						"masterRef": {"value": {"recordName": "MASTER-1"}},
						"assetDate": {"value": 1700000000000},
						"isDeleted": {"value": 1},
						"dateExpunged": {"value": 1702592000000}
					}
				},
				{
					"recordName": "ASSET-EXPUNGED",
					"recordType": "CPLAsset",
					"recordChangeTag": "tag-e1",
					"fields": {
						"masterRef": {"value": {"recordName": "MASTER-2"}},
						"isDeleted": {"value": 1},
						"isExpunged": {"value": 1}
					}
				}
			],
			"continuationMarker": "next-page-1"
		}`))
	}))
	defer server.Close()

	// Verify works with Global iCloud session (icloud.com / non-China)
	s := newTestSession(t)
	s.CKDatabaseURL = server.URL
	s.IsChinaMainland = false
	installSessionForTest(t, s)

	raw := FetchRecentlyDeletedPhotos("", 50)
	var res PhotoPageResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatalf("unmarshal failed: %v", err)
	}
	if !res.Success {
		t.Fatalf("expected success, got: %s", raw)
	}
	if seenRecordType != "CPLAssetAndMasterDeletedByExpungedDate" {
		t.Fatalf("unexpected recordType: %s", seenRecordType)
	}
	if !strings.HasSuffix(seenPath, "/records/query") {
		t.Fatalf("unexpected path: %s", seenPath)
	}
	if len(res.Photos) != 1 {
		t.Fatalf("expected 1 trashed photo (expunged filtered), got %d", len(res.Photos))
	}
	p := res.Photos[0]
	if p.ID != "ASSET-1" || p.Filename != "IMG_8888.HEIC" || !p.IsDeleted || p.DateExpunged != 1702592000000 {
		t.Fatalf("unexpected parsed photo: %+v", p)
	}
	if !res.HasMore || res.ContinuationMarker != "next-page-1" {
		t.Fatalf("expected pagination marker, got hasMore=%v marker=%q", res.HasMore, res.ContinuationMarker)
	}
}

func TestTrashRecoverExpungePhotos_ConflictRetry(t *testing.T) {
	lookupCount := 0
	modifyCount := 0
	var lastField string
	var lastVal float64

	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		if strings.HasSuffix(r.URL.Path, "/records/lookup") {
			lookupCount++
			tag := "v1"
			if lookupCount > 1 {
				tag = "v2"
			}
			_, _ = w.Write([]byte(`{"records":[{"recordName":"A1","recordChangeTag":"` + tag + `"}]}`))
			return
		}
		if strings.HasSuffix(r.URL.Path, "/records/modify") {
			modifyCount++
			var body struct {
				Operations []struct {
					OperationType string `json:"operationType"`
					Record        struct {
						RecordName      string                            `json:"recordName"`
						RecordChangeTag string                            `json:"recordChangeTag"`
						Fields          map[string]map[string]interface{} `json:"fields"`
					} `json:"record"`
				} `json:"operations"`
			}
			_ = json.NewDecoder(r.Body).Decode(&body)
			for k, v := range body.Operations[0].Record.Fields {
				lastField = k
				lastVal, _ = v["value"].(float64)
			}
			// Simulate single CONFLICT on first trash attempt
			if modifyCount == 1 {
				_, _ = w.Write([]byte(`{"records":[{"recordName":"A1","serverErrorCode":"CONFLICT","reason":"stale tag"}]}`))
				return
			}
			_, _ = w.Write([]byte(`{"records":[{"recordName":"A1","recordChangeTag":"v3"}]}`))
			return
		}
		http.NotFound(w, r)
	}))
	defer server.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = server.URL
	s.IsChinaMainland = true
	installSessionForTest(t, s)

	// 1. TrashPhotos with CONFLICT retry
	var res PhotosTrashMutationResult
	_ = json.Unmarshal([]byte(TrashPhotos(`["A1"]`)), &res)
	if !res.Success || len(res.SucceededIDs) != 1 || res.SucceededIDs[0] != "A1" {
		t.Fatalf("TrashPhotos failed: %+v", res)
	}
	if lastField != "isDeleted" || lastVal != 1 {
		t.Fatalf("expected isDeleted=1, got %s=%v", lastField, lastVal)
	}
	if lookupCount != 2 || modifyCount != 2 {
		t.Fatalf("expected 1 conflict retry (lookup=2, modify=2), got lookup=%d modify=%d", lookupCount, modifyCount)
	}

	// 2. RecoverPhotos
	res = PhotosTrashMutationResult{}
	_ = json.Unmarshal([]byte(RecoverPhotos(`["A1"]`)), &res)
	if !res.Success || lastField != "isDeleted" || lastVal != 0 {
		t.Fatalf("RecoverPhotos unexpected: res=%+v field=%s val=%v", res, lastField, lastVal)
	}

	// 3. ExpungePhotos
	res = PhotosTrashMutationResult{}
	_ = json.Unmarshal([]byte(ExpungePhotos(`["A1"]`)), &res)
	if !res.Success || lastField != "isExpunged" || lastVal != 1 {
		t.Fatalf("ExpungePhotos unexpected: res=%+v field=%s val=%v", res, lastField, lastVal)
	}
}
