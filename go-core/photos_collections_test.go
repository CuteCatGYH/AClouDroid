package icloudcore

import (
	"bytes"
	"encoding/base64"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"howett.net/plist"
)

func b64UTF8(s string) string {
	return base64.StdEncoding.EncodeToString([]byte(s))
}

func setupPhotoCollectionTestServer(t *testing.T, handler http.HandlerFunc) {
	t.Helper()
	ts := httptest.NewServer(handler)
	t.Cleanup(ts.Close)

	s := newTestSession(t)
	s.CKDatabaseURL = ts.URL
	s.DSID = "123456789"
	installSessionForTest(t, s)
}

func TestFetchPhotoAlbums_FiltersSystemRootsAndDecodesFolders(t *testing.T) {
	pages := 0
	setupPhotoCollectionTestServer(t, func(w http.ResponseWriter, r *http.Request) {
		if !strings.Contains(r.URL.Path, "records/query") {
			w.WriteHeader(http.StatusNotFound)
			return
		}
		pages++
		w.WriteHeader(http.StatusOK)
		if pages == 1 {
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"continuationMarker": "page-2",
				"records": []map[string]interface{}{
					{
						"recordName": "----Root-Folder----",
						"recordType": "CPLAlbum",
						"fields": map[string]interface{}{
							"albumType": map[string]interface{}{"value": 3},
							"position":  map[string]interface{}{"value": 0},
						},
					},
					{
						"recordName": "----Project-Root-Folder----",
						"recordType": "CPLAlbum",
						"fields": map[string]interface{}{
							"albumType": map[string]interface{}{"value": 3},
							"position":  map[string]interface{}{"value": 0},
						},
					},
					{
						"recordName":      "FOLDER-1",
						"recordType":      "CPLAlbum",
						"recordChangeTag": "tag-f1",
						"fields": map[string]interface{}{
							"albumType":     map[string]interface{}{"value": 3},
							"albumNameEnc":  map[string]interface{}{"value": b64UTF8("旅行合集")},
							"position":      map[string]interface{}{"value": 200},
							"sortAscending": map[string]interface{}{"value": 1},
						},
					},
				},
			})
			return
		}
		_ = json.NewEncoder(w).Encode(map[string]interface{}{
			"records": []map[string]interface{}{
				{
					"recordName":      "ALBUM-CHILD",
					"recordType":      "CPLAlbum",
					"recordChangeTag": "tag-a1",
					"fields": map[string]interface{}{
						"albumType":     map[string]interface{}{"value": 0},
						"albumNameEnc":  map[string]interface{}{"value": b64UTF8("新疆自驾")},
						"parentId":      map[string]interface{}{"value": "FOLDER-1"},
						"position":      map[string]interface{}{"value": 100},
						"sortType":      map[string]interface{}{"value": 1},
						"sortAscending": map[string]interface{}{"value": 0},
					},
				},
			},
		})
	})

	var res PhotoAlbumsResult
	if err := json.Unmarshal([]byte(FetchPhotoAlbums()), &res); err != nil {
		t.Fatalf("unmarshal failed: %v", err)
	}
	if !res.Success {
		t.Fatalf("FetchPhotoAlbums failed: %s %s", res.ErrorCode, res.ErrorMessage)
	}
	if len(res.Albums) != 2 {
		t.Fatalf("expected 2 non-system albums, got %d", len(res.Albums))
	}
	// Sorted by position (100 < 200)
	if res.Albums[0].ID != "ALBUM-CHILD" || res.Albums[0].Name != "新疆自驾" || res.Albums[0].ParentID != "FOLDER-1" || res.Albums[0].SortAscending {
		t.Fatalf("unexpected child album: %+v", res.Albums[0])
	}
	if res.Albums[1].ID != "FOLDER-1" || res.Albums[1].AlbumType != 3 || res.Albums[1].Name != "旅行合集" {
		t.Fatalf("unexpected folder: %+v", res.Albums[1])
	}
}

func TestFetchAlbumAssets_ParsesTripletsAndRelations(t *testing.T) {
	setupPhotoCollectionTestServer(t, func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Query struct {
				RecordType string `json:"recordType"`
				FilterBy   []struct {
					FieldName  string `json:"fieldName"`
					FieldValue struct {
						Value string `json:"value"`
					} `json:"fieldValue"`
				} `json:"filterBy"`
			} `json:"query"`
		}
		if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
			t.Fatalf("decode req: %v", err)
		}
		if body.Query.RecordType != "CPLContainerRelationLiveByAssetDate" {
			t.Fatalf("unexpected recordType %s", body.Query.RecordType)
		}
		if len(body.Query.FilterBy) != 1 || body.Query.FilterBy[0].FieldName != "parentId" || body.Query.FilterBy[0].FieldValue.Value != "ALBUM-1" {
			t.Fatalf("unexpected filterBy: %+v", body.Query.FilterBy)
		}

		w.WriteHeader(http.StatusOK)
		_ = json.NewEncoder(w).Encode(map[string]interface{}{
			"continuationMarker": "next-1",
			"records": []map[string]interface{}{
				{
					"recordName":      "ASSET-1-IN-ALBUM-1",
					"recordType":      "CPLContainerRelation",
					"recordChangeTag": "rel-tag-1",
					"fields": map[string]interface{}{
						"containerId": map[string]interface{}{"value": "ALBUM-1"},
						"itemId":      map[string]interface{}{"value": "ASSET-1"},
						"position":    map[string]interface{}{"value": 1024},
						"isKeyAsset":  map[string]interface{}{"value": 1},
					},
				},
				{
					"recordName":      "ASSET-1",
					"recordType":      "CPLAsset",
					"recordChangeTag": "asset-tag-1",
					"fields": map[string]interface{}{
						"masterRef":  map[string]interface{}{"value": map[string]string{"recordName": "MASTER-1"}},
						"assetDate":  map[string]interface{}{"value": 1700000000000},
						"isFavorite": map[string]interface{}{"value": 1},
					},
				},
				{
					"recordName": "MASTER-1",
					"recordType": "CPLMaster",
					"fields": map[string]interface{}{
						"filenameEnc":     map[string]interface{}{"value": b64UTF8("IMG_0001.JPG")},
						"resJPEGThumbRes": map[string]interface{}{"value": map[string]string{"downloadURL": "https://cdn.example/t.jpg"}},
					},
				},
			},
		})
	})

	var res PhotoAlbumPageResult
	if err := json.Unmarshal([]byte(FetchAlbumAssets("ALBUM-1", "", 50)), &res); err != nil {
		t.Fatalf("unmarshal: %v", err)
	}
	if !res.Success || !res.HasMore || res.ContinuationMarker != "next-1" {
		t.Fatalf("unexpected result metadata: %+v", res)
	}
	if len(res.Photos) != 1 || res.Photos[0].Filename != "IMG_0001.JPG" || res.Photos[0].RecordChangeTag != "asset-tag-1" {
		t.Fatalf("unexpected photos: %+v", res.Photos)
	}
	if len(res.Relations) != 1 || !res.Relations[0].IsKeyAsset || res.Relations[0].AssetID != "ASSET-1" || res.Relations[0].Position != 1024 {
		t.Fatalf("unexpected relations: %+v", res.Relations)
	}

	var badRes PhotoAlbumPageResult
	_ = json.Unmarshal([]byte(FetchAlbumAssets("", "", 50)), &badRes)
	if badRes.Success || badRes.ErrorCode != ErrCodeUnknown {
		t.Fatalf("expected UNKNOWN error for empty albumID, got %+v", badRes)
	}
}

func TestFetchSmartAlbumPage_ValidationAndRouting(t *testing.T) {
	var seenRecordType string
	var seenSmartAlbum string
	setupPhotoCollectionTestServer(t, func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Query struct {
				RecordType string `json:"recordType"`
				FilterBy   []struct {
					FieldValue struct {
						Value string `json:"value"`
					} `json:"fieldValue"`
				} `json:"filterBy"`
			} `json:"query"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		seenRecordType = body.Query.RecordType
		if len(body.Query.FilterBy) > 0 {
			seenSmartAlbum = body.Query.FilterBy[0].FieldValue.Value
		} else {
			seenSmartAlbum = ""
		}
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte(`{"records":[]}`))
	})

	var res PhotoPageResult
	_ = json.Unmarshal([]byte(FetchSmartAlbumPage("favorite", "", 20)), &res)
	if !res.Success || seenRecordType != "CPLAssetAndMasterInSmartAlbumByAssetDate" || seenSmartAlbum != "FAVORITE" {
		t.Fatalf("unexpected smart album route: success=%v rt=%s sa=%s", res.Success, seenRecordType, seenSmartAlbum)
	}

	_ = json.Unmarshal([]byte(FetchSmartAlbumPage("depth", "", 20)), &res)
	if !res.Success || seenRecordType != "CPLAssetAndMasterInSmartAlbumByAssetDate" || seenSmartAlbum != "DEPTH" {
		t.Fatalf("unexpected depth album route: success=%v rt=%s smart=%s", res.Success, seenRecordType, seenSmartAlbum)
	}

	_ = json.Unmarshal([]byte(FetchSmartAlbumPage("hidden", "", 20)), &res)
	if !res.Success || seenRecordType != "CPLAssetAndMasterHiddenByAssetDate" || seenSmartAlbum != "" {
		t.Fatalf("unexpected hidden album route: success=%v rt=%s", res.Success, seenRecordType)
	}

	var invalid PhotoPageResult
	_ = json.Unmarshal([]byte(FetchSmartAlbumPage("BURST", "", 20)), &invalid)
	if invalid.Success || invalid.ErrorCode != ErrCodeUnknown {
		t.Fatalf("expected UNKNOWN error for BURST, got %+v", invalid)
	}
}

func TestSetPhotoFavorite_TagLookupAndConflictHandling(t *testing.T) {
	mode := "lookup_ok"
	setupPhotoCollectionTestServer(t, func(w http.ResponseWriter, r *http.Request) {
		if strings.Contains(r.URL.Path, "records/lookup") {
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"records": []map[string]interface{}{
					{"recordName": "ASSET-1", "recordChangeTag": "tag-fetched"},
				},
			})
			return
		}
		if strings.Contains(r.URL.Path, "records/modify") {
			if mode == "conflict" {
				_ = json.NewEncoder(w).Encode(map[string]interface{}{
					"records": []map[string]interface{}{
						{
							"recordName":      "ASSET-1",
							"recordType":      "CPLAsset",
							"serverErrorCode": "CONFLICT",
							"reason":          "tag mismatch",
						},
					},
				})
				return
			}
			var req struct {
				Operations []struct {
					Record struct {
						RecordChangeTag string `json:"recordChangeTag"`
					} `json:"record"`
				} `json:"operations"`
			}
			_ = json.NewDecoder(r.Body).Decode(&req)
			if req.Operations[0].Record.RecordChangeTag != "tag-fetched" {
				t.Fatalf("expected looked-up tag, got %s", req.Operations[0].Record.RecordChangeTag)
			}
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"records": []map[string]interface{}{
					{"recordName": "ASSET-1", "recordChangeTag": "tag-after"},
				},
			})
			return
		}
		w.WriteHeader(http.StatusNotFound)
	})

	var okRes ModifyRecordResult
	_ = json.Unmarshal([]byte(SetPhotoFavorite("ASSET-1", "", true)), &okRes)
	if !okRes.Success || okRes.RecordChangeTag != "tag-after" {
		t.Fatalf("expected success with refreshed tag, got %+v", okRes)
	}

	mode = "conflict"
	var conflictRes ModifyRecordResult
	_ = json.Unmarshal([]byte(SetPhotoFavorite("ASSET-1", "stale-tag", false)), &conflictRes)
	if conflictRes.Success || conflictRes.ErrorCode != ErrCodeConflict {
		t.Fatalf("expected CONFLICT error code, got %+v", conflictRes)
	}
}

func TestAlbumCRUDAndAssetsMutation(t *testing.T) {
	setupPhotoCollectionTestServer(t, func(w http.ResponseWriter, r *http.Request) {
		if strings.Contains(r.URL.Path, "records/lookup") {
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"records": []map[string]interface{}{
					{"recordName": "A1-IN-ALBUM-X", "recordChangeTag": "rel-tag-1"},
				},
			})
			return
		}
		if strings.Contains(r.URL.Path, "records/modify") {
			var req struct {
				Operations []struct {
					OperationType string                 `json:"operationType"`
					Record        map[string]interface{} `json:"record"`
				} `json:"operations"`
			}
			_ = json.NewDecoder(r.Body).Decode(&req)
			out := make([]map[string]interface{}, 0, len(req.Operations))
			for _, op := range req.Operations {
				if op.Record["recordType"] == "CPLAlbum" && op.OperationType == "delete" {
					out = append(out, map[string]interface{}{
						"recordName":      op.Record["recordName"],
						"serverErrorCode": "BAD_REQUEST",
						"reason":          "delete not allowed",
					})
					continue
				}
				out = append(out, map[string]interface{}{
					"recordName":      op.Record["recordName"],
					"recordChangeTag": "new-tag",
				})
			}
			_ = json.NewEncoder(w).Encode(map[string]interface{}{"records": out})
			return
		}
		w.WriteHeader(http.StatusNotFound)
	})

	var created AlbumMutationResult
	_ = json.Unmarshal([]byte(CreatePhotoAlbum("周末出游", "FOLDER-1", false)), &created)
	if !created.Success || created.Album == nil || created.Album.Name != "周末出游" || created.Album.ParentID != "FOLDER-1" {
		t.Fatalf("create album failed: %+v", created)
	}

	var renamed ModifyRecordResult
	_ = json.Unmarshal([]byte(RenamePhotoAlbum("ALBUM-X", "tag-1", "新名称")), &renamed)
	if !renamed.Success || renamed.RecordChangeTag != "new-tag" {
		t.Fatalf("rename album failed: %+v", renamed)
	}

	var delRoot ModifyRecordResult
	_ = json.Unmarshal([]byte(DeletePhotoAlbum("----Root-Folder----", "t")), &delRoot)
	if delRoot.Success || delRoot.ErrorCode != ErrCodeUnknown {
		t.Fatalf("expected root folder delete rejection, got %+v", delRoot)
	}

	var delOk ModifyRecordResult
	_ = json.Unmarshal([]byte(DeletePhotoAlbum("ALBUM-X", "tag-1")), &delOk)
	if !delOk.Success {
		t.Fatalf("delete album failed: %+v", delOk)
	}

	var addRes AlbumAssetsMutationResult
	_ = json.Unmarshal([]byte(AddAssetsToAlbum("ALBUM-X", `["A1","A2"]`)), &addRes)
	if !addRes.Success || len(addRes.AddedRelations) != 2 || addRes.AddedRelations[0].RecordName != "A1-IN-ALBUM-X" {
		t.Fatalf("add assets failed: %+v", addRes)
	}

	var rmRes AlbumAssetsMutationResult
	_ = json.Unmarshal([]byte(RemoveAssetsFromAlbum("ALBUM-X", `["A1","A2"]`)), &rmRes)
	if !rmRes.Success || len(rmRes.RemovedIDs) != 2 {
		t.Fatalf("remove assets failed: %+v", rmRes)
	}
}

func TestFetchCollectionsChangesPage_DecodesPeopleFacesAndMemories(t *testing.T) {
	// Real CPLAsset.faces sample from P0 Round 3 containing UUID B9B609FE-9B48-4747-867B-43F83DDA877E.
	sampleFacesB64 := "EmsKJEI5QjYwOUZFLTlCNDgtNDc0Ny04NjdCLTQzRjgzRERBODc3RRHGlwOwp7DaPxnPqZ8NGwrgPyE2IAzCNRTOPygAOAVAAUlB9XvSmM7eP1EdRlo+yuvXP1kulNfkRHbvP2EDp36+ayjoPw=="
	// Real CPLMemory.assetList sample prefix from P0 Round 2 (1 item: 8BED5679-5239-4A52-A2DF-F04CE974E72E + master AUX44YPHbSyv0lbvKG57Ndmnuwk3).
	rawAssetListItem := append([]byte{0x0a, 36}, []byte("8BED5679-5239-4A52-A2DF-F04CE974E72E")...)
	rawAssetListItem = append(rawAssetListItem, 0x12, 6, 0x08, 1, 0x10, 1, 0x18, 1) // isRep=1, isCurated=1, isKey=1
	rawAssetListItem = append(rawAssetListItem, 0x22, 28)
	rawAssetListItem = append(rawAssetListItem, []byte("AUX44YPHbSyv0lbvKG57Ndmnuwk3")...)
	rawAssetList := append([]byte{0x0a, byte(len(rawAssetListItem))}, rawAssetListItem...)

	// Build bplist00 detectionTypeEnc (int64 2 = pet) and NSKeyedArchiver graphData.
	var detBuf bytes.Buffer
	if err := plist.NewBinaryEncoder(&detBuf).Encode(int64(2)); err != nil {
		t.Fatalf("encode detectionType plist: %v", err)
	}
	archiveMap := map[string]interface{}{
		"$version":  uint64(100000),
		"$archiver": "NSKeyedArchiver",
		"$top":      map[string]interface{}{"root": plist.UID(1)},
		"$objects": []interface{}{
			"$null",
			map[string]interface{}{
				"NS.keys":    []interface{}{plist.UID(2), plist.UID(3), plist.UID(4)},
				"NS.objects": []interface{}{plist.UID(5), plist.UID(6), plist.UID(7)},
			},
			"storyTitleCategory",
			"storyColorGradeCategory",
			"info",
			"delightful",
			"motivational",
			map[string]interface{}{
				"NS.keys":    []interface{}{plist.UID(8)},
				"NS.objects": []interface{}{plist.UID(9)},
			},
			"keyAssetUUID",
			"KEY-ASSET-UUID-1",
		},
	}
	var graphBuf bytes.Buffer
	if err := plist.NewBinaryEncoder(&graphBuf).Encode(archiveMap); err != nil {
		t.Fatalf("encode graphData plist: %v", err)
	}

	setupPhotoCollectionTestServer(t, func(w http.ResponseWriter, r *http.Request) {
		_ = json.NewEncoder(w).Encode(map[string]interface{}{
			"syncToken":  "tok-next",
			"moreComing": false,
			"records": []map[string]interface{}{
				{
					"recordName":      "PERSON-PET",
					"recordType":      "CPLPerson",
					"recordChangeTag": "p1",
					"fields": map[string]interface{}{
						"displayName":      map[string]interface{}{"value": b64UTF8("土豆")},
						"verifiedType":     map[string]interface{}{"value": 1},
						"detectionTypeEnc": map[string]interface{}{"value": base64.StdEncoding.EncodeToString(detBuf.Bytes())},
						"manualSortOrder":  map[string]interface{}{"value": 1024},
					},
				},
				{
					"recordName": "PERSON-ALIAS",
					"recordType": "CPLPerson",
					"fields": map[string]interface{}{
						"verifiedType":   map[string]interface{}{"value": -2},
						"mergeTargetRef": map[string]interface{}{"value": map[string]string{"recordName": "PERSON-PET"}},
					},
				},
				{
					"recordName": "CROP-1",
					"recordType": "CPLFaceCrop",
					"fields": map[string]interface{}{
						"personRef":           map[string]interface{}{"value": map[string]string{"recordName": "PERSON-PET"}},
						"type":                map[string]interface{}{"value": 12},
						"resFaceCropFileSize": map[string]interface{}{"value": 12345},
						"resFaceCropRes":      map[string]interface{}{"value": map[string]string{"downloadURL": "https://cdn.example/face.jpg"}},
					},
				},
				{
					"recordName": "MEM-1",
					"recordType": "CPLMemory",
					"fields": map[string]interface{}{
						"title":         map[string]interface{}{"value": b64UTF8("春天")},
						"subtitle":      map[string]interface{}{"value": b64UTF8("2024年")},
						"createDate":    map[string]interface{}{"value": 1741543203000},
						"isFavorite":    map[string]interface{}{"value": 1},
						"assetList":     map[string]interface{}{"value": base64.StdEncoding.EncodeToString(rawAssetList)},
						"graphData":     map[string]interface{}{"value": base64.StdEncoding.EncodeToString(graphBuf.Bytes())},
						"subtype":       map[string]interface{}{"value": 10},
						"score":         map[string]interface{}{"value": 0.92},
					},
				},
				{
					"recordName": "ASSET-WITH-FACE",
					"recordType": "CPLAsset",
					"fields": map[string]interface{}{
						"faces": map[string]interface{}{"value": sampleFacesB64},
					},
				},
				{
					"recordName": "MEM-DEL",
					"recordType": "CPLMemory",
					"deleted":    true,
				},
			},
		})
	})

	var res CollectionsChangesResult
	if err := json.Unmarshal([]byte(FetchCollectionsChangesPage("", 200)), &res); err != nil {
		t.Fatalf("unmarshal failed: %v", err)
	}
	if !res.Success || res.SyncToken != "tok-next" || res.MoreComing {
		t.Fatalf("unexpected response meta: %+v", res)
	}
	if len(res.Persons) != 2 || res.Persons[0].DisplayName != "土豆" || res.Persons[0].DetectionType != 2 || res.Persons[1].MergeTargetID != "PERSON-PET" {
		t.Fatalf("unexpected persons: %+v", res.Persons)
	}
	if len(res.FaceCrops) != 1 || res.FaceCrops[0].ThumbURL != "https://cdn.example/face.jpg" || res.FaceCrops[0].PersonID != "PERSON-PET" {
		t.Fatalf("unexpected faceCrops: %+v", res.FaceCrops)
	}
	if len(res.Memories) != 1 || res.Memories[0].KeyAssetID != "KEY-ASSET-UUID-1" || res.Memories[0].StoryTitleCategory != "delightful" || len(res.Memories[0].Assets) != 1 || res.Memories[0].Assets[0].MasterID != "AUX44YPHbSyv0lbvKG57Ndmnuwk3" {
		t.Fatalf("unexpected memories: %+v", res.Memories)
	}
	if len(res.AssetFaceLinks) != 1 || len(res.AssetFaceLinks[0].PersonIDs) != 1 || res.AssetFaceLinks[0].PersonIDs[0] != "B9B609FE-9B48-4747-867B-43F83DDA877E" {
		t.Fatalf("unexpected asset face links: %+v", res.AssetFaceLinks)
	}
	if len(res.DeletedMemoryIDs) != 1 || res.DeletedMemoryIDs[0] != "MEM-DEL" {
		t.Fatalf("expected MEM-DEL tombstone, got %+v", res.DeletedMemoryIDs)
	}
}

func TestRefreshFaceCropUrls_Success(t *testing.T) {
	setupPhotoCollectionTestServer(t, func(w http.ResponseWriter, r *http.Request) {
		if !strings.Contains(r.URL.Path, "records/lookup") {
			w.WriteHeader(http.StatusNotFound)
			return
		}
		_ = json.NewEncoder(w).Encode(map[string]interface{}{
			"records": []map[string]interface{}{
				{
					"recordName": "CROP-1",
					"recordType": "CPLFaceCrop",
					"fields": map[string]interface{}{
						"personRef":      map[string]interface{}{"value": map[string]string{"recordName": "PERSON-1"}},
						"type":           map[string]interface{}{"value": 12},
						"resFaceCropRes": map[string]interface{}{"value": map[string]string{"downloadURL": "https://cdn.example/fresh-crop.jpg"}},
					},
				},
			},
		})
	})

	var res FaceCropRefreshResult
	_ = json.Unmarshal([]byte(RefreshFaceCropUrls(`["CROP-1"]`)), &res)
	if !res.Success || len(res.FaceCrops) != 1 || res.FaceCrops[0].ThumbURL != "https://cdn.example/fresh-crop.jpg" {
		t.Fatalf("unexpected RefreshFaceCropUrls result: %+v", res)
	}
}
