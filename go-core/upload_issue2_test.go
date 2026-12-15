package icloudcore

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
)

func createTempUploadFiles(t *testing.T, withVideo bool) (stillFD int, videoPath string) {
	t.Helper()
	dir := t.TempDir()
	stillPath := filepath.Join(dir, "still.jpg")
	if err := os.WriteFile(stillPath, []byte("\xff\xd8\xff\xe0still-image-bytes-123456"), 0600); err != nil {
		t.Fatal(err)
	}
	f, err := os.Open(stillPath)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = f.Close() })

	if withVideo {
		videoPath = filepath.Join(dir, "companion.mov")
		if err := os.WriteFile(videoPath, []byte("ftypqt  companion-video-bytes-123456"), 0600); err != nil {
			t.Fatal(err)
		}
	}
	return int(f.Fd()), videoPath
}

func TestLivePhotoCompanionVideoFailureFailsWholeUpload(t *testing.T) {
	var modifyCalls int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case strings.Contains(r.URL.Path, "assets/upload"):
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{
				"tokens": [
					{"fieldName": "resOriginalRes", "url": "http://` + r.Host + `/mmcs/still"},
					{"fieldName": "resOriginalVidComplRes", "url": "http://` + r.Host + `/mmcs/video"}
				]
			}`))
		case strings.HasSuffix(r.URL.Path, "/mmcs/still"):
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{"singleFile":{"size":28,"fileChecksum":"AbCdEf123456789012345678901=","referenceChecksum":"ref1","wrappingKey":"wk1","receipt":"rcpt1"}}`))
		case strings.HasSuffix(r.URL.Path, "/mmcs/video"):
			w.WriteHeader(http.StatusInternalServerError)
			_, _ = w.Write([]byte("video upload boom"))
		case strings.Contains(r.URL.Path, "records/modify"):
			atomic.AddInt32(&modifyCalls, 1)
			w.WriteHeader(http.StatusOK)
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.CookieMap["X-APPLE-WEBAUTH-PCS-Photos"] = "pcs-photos"
	installSessionForTest(t, s)

	fd, vidPath := createTempUploadFiles(t, true)
	metaJSON, _ := json.Marshal(UploadMetadata{
		AssetDate:          1700000000000,
		ItemType:           "public.jpeg",
		FileType:           "public.jpeg",
		IsLivePhoto:        true,
		LivePhotoVideoPath: vidPath,
		MediaGroupId:       "GRP-1",
	})

	raw := UploadPhotoAsset(fd, "IMG_LIVE.JPG", "image/jpeg", string(metaJSON))
	var res UploadResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatalf("unmarshal result: %v (%s)", err, raw)
	}
	if res.Success {
		t.Fatalf("expected upload failure when companion video fails, got Success=true (%s)", raw)
	}
	if res.ErrorCode != "LIVE_PHOTO_VIDEO_UPLOAD_FAILED" {
		t.Fatalf("expected LIVE_PHOTO_VIDEO_UPLOAD_FAILED, got %q (%s)", res.ErrorCode, res.ErrorMsg)
	}
	if atomic.LoadInt32(&modifyCalls) != 0 {
		t.Fatalf("expected /records/modify NOT to be called when companion video fails, got %d calls", modifyCalls)
	}
}

func TestModifyHTTP200EmptyOrTruncatedRequiresServerConfirmation(t *testing.T) {
	cases := []struct {
		name           string
		modifyBody     string
		confirmRecords bool
		wantSuccess    bool
		wantCode       string
	}{
		{
			name:           "empty_body_unconfirmed",
			modifyBody:     "",
			confirmRecords: false,
			wantSuccess:    false,
			wantCode:       "MODIFY_UNCONFIRMED",
		},
		{
			name:           "truncated_json_unconfirmed",
			modifyBody:     `{"records":[{"recordName":"AbCd"`,
			confirmRecords: false,
			wantSuccess:    false,
			wantCode:       "MODIFY_UNCONFIRMED",
		},
		{
			name:           "empty_body_confirmed_by_lookup",
			modifyBody:     "",
			confirmRecords: true,
			wantSuccess:    true,
		},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				switch {
				case strings.Contains(r.URL.Path, "assets/upload"):
					w.Header().Set("Content-Type", "application/json")
					_, _ = w.Write([]byte(`{
						"tokens": [
							{"fieldName": "resOriginalRes", "url": "http://` + r.Host + `/mmcs/still"}
						]
					}`))
				case strings.HasSuffix(r.URL.Path, "/mmcs/still"):
					w.Header().Set("Content-Type", "application/json")
					_, _ = w.Write([]byte(`{"singleFile":{"size":28,"fileChecksum":"AbCdEf123456789012345678901=","referenceChecksum":"ref1","wrappingKey":"wk1","receipt":"rcpt1"}}`))
				case strings.Contains(r.URL.Path, "records/lookup"):
					w.Header().Set("Content-Type", "application/json")
					var req struct {
						Records []struct {
							RecordName string `json:"recordName"`
						} `json:"records"`
					}
					_ = json.NewDecoder(r.Body).Decode(&req)
					if len(req.Records) == 1 || !tc.confirmRecords {
						// Initial masterRecordExists lookup -> not found, or post-modify unconfirmed.
						_, _ = w.Write([]byte(`{"records":[{"recordName":"missing","serverErrorCode":"NOT_FOUND"}]}`))
						return
					}
					// Post-modify lookup confirming both CPLMaster and CPLAsset.
					_, _ = w.Write([]byte(`{"records":[
						{"recordName":"` + req.Records[0].RecordName + `","recordType":"CPLMaster"},
						{"recordName":"` + req.Records[1].RecordName + `","recordType":"CPLAsset"}
					]}`))
				case strings.Contains(r.URL.Path, "records/modify"):
					w.WriteHeader(http.StatusOK)
					_, _ = w.Write([]byte(tc.modifyBody))
				default:
					w.WriteHeader(http.StatusNotFound)
				}
			}))
			defer srv.Close()

			s := newTestSession(t)
			s.CKDatabaseURL = srv.URL
			s.CookieMap["X-APPLE-WEBAUTH-PCS-Photos"] = "pcs-photos"
			installSessionForTest(t, s)

			fd, _ := createTempUploadFiles(t, false)
			metaJSON, _ := json.Marshal(UploadMetadata{
				AssetDate: 1700000000000,
				ItemType:  "public.jpeg",
				FileType:  "public.jpeg",
			})

			raw := UploadPhotoAsset(fd, "IMG_TEST.JPG", "image/jpeg", string(metaJSON))
			var res UploadResult
			if err := json.Unmarshal([]byte(raw), &res); err != nil {
				t.Fatalf("unmarshal result: %v (%s)", err, raw)
			}
			if res.Success != tc.wantSuccess {
				t.Fatalf("expected Success=%v, got %v (code=%q msg=%q)", tc.wantSuccess, res.Success, res.ErrorCode, res.ErrorMsg)
			}
			if !tc.wantSuccess && res.ErrorCode != tc.wantCode {
				t.Fatalf("expected ErrorCode=%q, got %q", tc.wantCode, res.ErrorCode)
			}
		})
	}
}

func TestLivePhotoRetryPatchesMissingCompanionVideoOnExistingMaster(t *testing.T) {
	var modifyOps []string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case strings.Contains(r.URL.Path, "assets/upload"):
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{
				"tokens": [
					{"fieldName": "resOriginalRes", "url": "http://` + r.Host + `/mmcs/still"},
					{"fieldName": "resOriginalVidComplRes", "url": "http://` + r.Host + `/mmcs/video"}
				]
			}`))
		case strings.HasSuffix(r.URL.Path, "/mmcs/still"):
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{"singleFile":{"size":28,"fileChecksum":"AbCdEf123456789012345678901=","referenceChecksum":"ref1","wrappingKey":"wk1","receipt":"rcpt1"}}`))
		case strings.HasSuffix(r.URL.Path, "/mmcs/video"):
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{"singleFile":{"size":36,"fileChecksum":"VidChk123456789012345678901=","referenceChecksum":"vref","wrappingKey":"vwk","receipt":"vrcpt"}}`))
		case strings.Contains(r.URL.Path, "records/lookup"):
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{"records":[{"recordName":"AbCdEf123456789012345678901=","recordType":"CPLMaster","recordChangeTag":"tag-1","fields":{}}]}`))
		case strings.Contains(r.URL.Path, "records/modify"):
			var body struct {
				Operations []struct {
					OperationType string `json:"operationType"`
				} `json:"operations"`
			}
			_ = json.NewDecoder(r.Body).Decode(&body)
			for _, op := range body.Operations {
				modifyOps = append(modifyOps, op.OperationType)
			}
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{"records":[{"recordName":"AbCdEf123456789012345678901=","recordType":"CPLMaster"}]}`))
		default:
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.CookieMap["X-APPLE-WEBAUTH-PCS-Photos"] = "pcs-photos"
	installSessionForTest(t, s)

	fd, vidPath := createTempUploadFiles(t, true)
	metaJSON, _ := json.Marshal(UploadMetadata{
		AssetDate:          1700000000000,
		ItemType:           "public.jpeg",
		FileType:           "public.jpeg",
		IsLivePhoto:        true,
		LivePhotoVideoPath: vidPath,
		MediaGroupId:       "GRP-1",
	})

	raw := UploadPhotoAsset(fd, "IMG_LIVE.JPG", "image/jpeg", string(metaJSON))
	var res UploadResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatalf("unmarshal result: %v (%s)", err, raw)
	}
	if !res.Success {
		t.Fatalf("expected Success=true after patching companion video, got error %q: %s", res.ErrorCode, res.ErrorMsg)
	}
	if len(modifyOps) != 1 || modifyOps[0] != "update" {
		t.Fatalf("expected 1 'update' modify operation to attach companion video, got %v", modifyOps)
	}
}
