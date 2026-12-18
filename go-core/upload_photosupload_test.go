package icloudcore

import (
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"

	"icloudcore/native"
)

func TestUploadPhotoViaPhotosUpload(t *testing.T) {
	var sawCreate, sawPut bool
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/photosupload/createUploadUrl":
			sawCreate = true
			if r.URL.Query().Get("dsid") != "123" || r.URL.Query().Get("clientId") != "cid" {
				t.Errorf("bad query: %s", r.URL.RawQuery)
			}
			body, _ := io.ReadAll(r.Body)
			var req struct {
				ZoneName string           `json:"zoneName"`
				Assets   map[string]int64 `json:"assets"`
			}
			if err := json.Unmarshal(body, &req); err != nil || req.ZoneName != "PrimarySync" || len(req.Assets) != 1 {
				t.Errorf("bad create body: %s", string(body))
			}
			var id string
			var size int64
			for k, v := range req.Assets {
				id, size = k, v
			}
			if size != 5 {
				t.Errorf("size=%d want 5", size)
			}
			json.NewEncoder(w).Encode(map[string]interface{}{
				"uploadUrls": map[string]string{id: "http://" + r.Host + "/reserved"},
			})
		case "/reserved":
			b, _ := io.ReadAll(r.Body)
			if string(b) != "hello" {
				t.Errorf("bytes=%q", string(b))
			}
			json.NewEncoder(w).Encode(map[string]interface{}{
				"singleFile": map[string]interface{}{"referenceChecksum": "abc", "size": 5},
			})
		case "/photosupload/putAsset":
			sawPut = true
			body, _ := io.ReadAll(r.Body)
			var req struct {
				ZoneName string                   `json:"zoneName"`
				Files    []map[string]interface{} `json:"files"`
			}
			if err := json.Unmarshal(body, &req); err != nil || req.ZoneName != "PrimarySync" || len(req.Files) != 1 {
				t.Errorf("bad put body: %s", string(body))
				return
			}
			f := req.Files[0]
			if f["fileName"] != "IMG_0001.JPG" {
				t.Errorf("fileName=%v", f["fileName"])
			}
			if _, ok := f["singleFileUploadRequest"].(map[string]interface{}); !ok {
				t.Errorf("missing receipt: %v", f)
			}
			if strings.Contains(string(body), "importGroup") == false || strings.Contains(string(body), "localTimeZoneId") == false {
				t.Errorf("missing put fields: %s", string(body))
			}
			json.NewEncoder(w).Encode([]map[string]interface{}{{
				"uploadJobId": "job1", "cplMaster": "MASTER1", "cplAsset": "ASSET1",
				"response": map[string]interface{}{"status": 200, "isRetryable": false},
			}})
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	f, err := os.CreateTemp("", "photosupload")
	if err != nil {
		t.Fatal(err)
	}
	defer os.Remove(f.Name())
	f.WriteString("hello")
	f.Seek(0, 0)

	s := &Session{
		PhotosUploadURL: srv.URL,
		DSID:            "123",
		ClientID:        "cid",
		IsChinaMainland: true,
		Client:          srv.Client(),
		CookieMap:       map[string]string{},
	}
	out := uploadPhotoViaPhotosUpload(s, "k", f, 5, nil, 0, "IMG_0001.JPG", "sha", &UploadMetadata{AssetDate: 1700000000000})
	if !sawCreate || !sawPut {
		t.Fatalf("missing calls create=%v put=%v out=%s", sawCreate, sawPut, out)
	}
	var res UploadResult
	if err := json.Unmarshal([]byte(out), &res); err != nil {
		t.Fatalf("bad result %q: %v", out, err)
	}
	if !res.Success || res.MasterID != "MASTER1" || res.AssetID != "ASSET1" || res.Duplicate {
		t.Fatalf("unexpected result: %+v (%s)", res, out)
	}
}

func TestPhotosUploadRejectsUntrustedTargetURL(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/photosupload/createUploadUrl" {
			t.Fatalf("unexpected path %s", r.URL.Path)
		}
		var req struct {
			Assets map[string]int64 `json:"assets"`
		}
		_ = json.NewDecoder(r.Body).Decode(&req)
		for id := range req.Assets {
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"uploadUrls": map[string]string{id: "https://evil.example.com/steal"},
			})
			return
		}
	}))
	defer srv.Close()

	f, err := os.CreateTemp("", "photosupload-ssrf")
	if err != nil {
		t.Fatal(err)
	}
	defer os.Remove(f.Name())
	_, _ = f.WriteString("hello")
	_, _ = f.Seek(0, 0)

	s := &Session{
		PhotosUploadURL: srv.URL,
		DSID:            "123",
		ClientID:        "cid",
		Client:          srv.Client(),
		CookieMap:       map[string]string{},
	}
	out := uploadPhotoViaPhotosUpload(s, "k", f, 5, nil, 0, "IMG.JPG", "sha", &UploadMetadata{})
	var res UploadResult
	if err := json.Unmarshal([]byte(out), &res); err != nil {
		t.Fatalf("unmarshal: %v (%s)", err, out)
	}
	if res.Success || res.ErrorCode != "UPLOAD_BYTES_FAILED" {
		t.Fatalf("expected UPLOAD_BYTES_FAILED on untrusted host, got %+v (%s)", res, out)
	}
}

func TestPutAssetInnerErrorStatusMustFailEvenOnHTTP200(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/photosupload/createUploadUrl":
			var req struct {
				Assets map[string]int64 `json:"assets"`
			}
			_ = json.NewDecoder(r.Body).Decode(&req)
			for id := range req.Assets {
				_ = json.NewEncoder(w).Encode(map[string]interface{}{
					"uploadUrls": map[string]string{id: "http://" + r.Host + "/reserved"},
				})
				return
			}
		case "/reserved":
			_, _ = io.Copy(io.Discard, r.Body)
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"singleFile": map[string]interface{}{"fileChecksum": "cs1", "referenceChecksum": "abc", "size": 5},
			})
		case "/photosupload/putAsset":
			_ = json.NewEncoder(w).Encode([]map[string]interface{}{{
				"uploadJobId": "job1", "cplMaster": "MASTER1", "cplAsset": "ASSET1",
				"response": map[string]interface{}{"status": 500, "isRetryable": true, "errorMessage": "INTERNAL_ERROR"},
			}})
		}
	}))
	defer srv.Close()

	f, err := os.CreateTemp("", "photosupload-inner-err")
	if err != nil {
		t.Fatal(err)
	}
	defer os.Remove(f.Name())
	_, _ = f.WriteString("hello")
	_, _ = f.Seek(0, 0)

	s := &Session{
		PhotosUploadURL: srv.URL,
		DSID:            "123",
		ClientID:        "cid",
		Client:          srv.Client(),
		CookieMap:       map[string]string{},
	}
	out := uploadPhotoViaPhotosUpload(s, "k", f, 5, nil, 0, "IMG.JPG", "sha", &UploadMetadata{})
	var res UploadResult
	if err := json.Unmarshal([]byte(out), &res); err != nil {
		t.Fatalf("unmarshal: %v (%s)", err, out)
	}
	if res.Success || res.ErrorCode != "PUT_ASSET_FAILED" {
		t.Fatalf("expected PUT_ASSET_FAILED when inner status=500, got %+v (%s)", res, out)
	}
}

func TestPhotosUploadLivePhotoAndOverseasTimezone(t *testing.T) {
	var putFiles int
	var modifyCalls int
	var sawLocalTZ string
	var sawTZOffset float64

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case r.URL.Path == "/photosupload/createUploadUrl":
			var req struct {
				Assets map[string]int64 `json:"assets"`
			}
			_ = json.NewDecoder(r.Body).Decode(&req)
			urls := map[string]string{}
			for id := range req.Assets {
				urls[id] = "http://" + r.Host + "/upload/" + id
			}
			_ = json.NewEncoder(w).Encode(map[string]interface{}{"uploadUrls": urls})
		case strings.HasPrefix(r.URL.Path, "/upload/"):
			b, _ := io.ReadAll(r.Body)
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"singleFile": map[string]interface{}{
					"size":              len(b),
					"fileChecksum":      "CS_" + strings.TrimPrefix(r.URL.Path, "/upload/"),
					"referenceChecksum": "ref",
					"wrappingKey":       "wk",
					"receipt":           "rcpt",
				},
			})
		case r.URL.Path == "/photosupload/putAsset":
			var req struct {
				LocalTimeZoneId string                   `json:"localTimeZoneId"`
				Files           []map[string]interface{} `json:"files"`
			}
			_ = json.NewDecoder(r.Body).Decode(&req)
			sawLocalTZ = req.LocalTimeZoneId
			putFiles = len(req.Files)
			if putFiles > 0 {
				sawTZOffset, _ = req.Files[0]["timeZoneOffset"].(float64)
			}
			_ = json.NewEncoder(w).Encode([]map[string]interface{}{{
				"uploadJobId": "job1", "cplMaster": "M1", "cplAsset": "A1",
				"response": map[string]interface{}{"status": 200},
			}})
		case strings.HasSuffix(r.URL.Path, "records/lookup"):
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"records": []map[string]interface{}{
					{"recordName": "M1", "recordType": "CPLMaster", "recordChangeTag": "tM"},
					{"recordName": "A1", "recordType": "CPLAsset", "recordChangeTag": "tA"},
				},
			})
		case strings.HasSuffix(r.URL.Path, "records/modify"):
			modifyCalls++
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"records": []map[string]interface{}{
					{"recordName": "M1", "recordType": "CPLMaster"},
					{"recordName": "A1", "recordType": "CPLAsset"},
				},
			})
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.PhotosUploadURL = srv.URL
	s.IsChinaMainland = false
	s.Client = srv.Client()
	s.CookieMap["X-APPLE-WEBAUTH-PCS-Photos"] = "pcs"
	installSessionForTest(t, s)

	fd, vidPath := createTempUploadFiles(t, true)
	nyOffset := int64(-18000) // UTC-5 -> JS getTimezoneOffset = +300
	metaJSON, _ := json.Marshal(UploadMetadata{
		AssetDate:             1700000000000,
		ItemType:              "public.jpeg",
		IsLivePhoto:           true,
		LivePhotoVideoPath:    vidPath,
		MediaGroupId:          "GRP-NY",
		VidComplDurValue:      2000000000,
		VidComplDispValue:     1000000000,
		TimeZoneOffsetSeconds: &nyOffset,
		LocalTimeZoneId:       "America/New_York",
	})
	raw := UploadPhotoAsset(fd, "IMG_NY.JPG", "image/jpeg", string(metaJSON))
	var res UploadResult
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatalf("unmarshal: %v (%s)", err, raw)
	}
	if !res.Success || res.MasterID != "M1" || res.AssetID != "A1" {
		t.Fatalf("expected live photo upload success, got %+v (%s)", res, raw)
	}
	if sawLocalTZ != "America/New_York" || sawTZOffset != 300 {
		t.Fatalf("unexpected timezone sent: tz=%q offset=%v", sawLocalTZ, sawTZOffset)
	}
	if modifyCalls != 1 {
		t.Fatalf("expected 1 records/modify patch for live photo companion, got %d", modifyCalls)
	}
}

func TestQuotaExceededExtractedAcrossEndpoints(t *testing.T) {
	quotaBody := `{"uuid":"u1","retryAfter":301,"serverErrorCode":"QUOTA_EXCEEDED","reason":"Quota exceeded"}`
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case r.URL.Path == "/photosupload/createUploadUrl":
			w.WriteHeader(413)
			_, _ = w.Write([]byte(quotaBody))
		case strings.HasSuffix(r.URL.Path, "assets/upload"):
			w.WriteHeader(413)
			_, _ = w.Write([]byte(quotaBody))
		case strings.HasSuffix(r.URL.Path, "records/modify"):
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{"records":[{"recordName":"M1","recordType":"CPLMaster","serverErrorCode":"QUOTA_EXCEEDED","reason":"Quota exceeded"}]}`))
		}
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	s.PhotosUploadURL = srv.URL
	s.Client = srv.Client()

	f, _ := os.CreateTemp("", "quota")
	defer os.Remove(f.Name())
	_, _ = f.WriteString("hello")
	_, _ = f.Seek(0, 0)

	out := uploadPhotoViaPhotosUpload(s, "k", f, 5, nil, 0, "Q.JPG", "sha", &UploadMetadata{})
	var res UploadResult
	_ = json.Unmarshal([]byte(out), &res)
	if res.ErrorCode != "QUOTA_EXCEEDED" || res.RetryAfter != 301 {
		t.Fatalf("createUploadUrl expected QUOTA_EXCEEDED retryAfter=301, got %+v", res)
	}

	_, errJSON := requestAssetUploadURLs(s, []map[string]interface{}{{"fieldName": "resOriginalRes"}})
	var assetRes UploadResult
	_ = json.Unmarshal([]byte(errJSON), &assetRes)
	if assetRes.ErrorCode != "QUOTA_EXCEEDED" || assetRes.RetryAfter != 301 {
		t.Fatalf("assets/upload expected QUOTA_EXCEEDED retryAfter=301, got %+v", assetRes)
	}
}

func TestFormatHTTPStatusErrorExtractsCloudKitFieldsAndCollapsesNewlines(t *testing.T) {
	multiline := []byte("{\n  \"uuid\" : \"5854d533\",\n  \"retryAfter\" : 301,\n  \"serverErrorCode\" : \"QUOTA_EXCEEDED\",\n  \"reason\" : \"Quota exceeded\"\n}")
	got := formatHTTPStatusError(413, multiline)
	if got != "HTTP 413: QUOTA_EXCEEDED: Quota exceeded" {
		t.Fatalf("unexpected formatted message: %q", got)
	}

	rawMultiline := []byte("{\n  \"foo\": \"bar\",\n  \"baz\": 123\n}")
	collapsed := formatHTTPStatusError(500, rawMultiline)
	if strings.Contains(collapsed, "\n") {
		t.Fatalf("expected single line without newlines, got %q", collapsed)
	}
}

func TestClassifyNativeErrMapsQuotaExceeded(t *testing.T) {
	wrapped := native.ErrQuotaExceeded
	if got := classifyNativeErr(wrapped); got != ErrCodeQuotaExceeded {
		t.Fatalf("expected %q, got %q", ErrCodeQuotaExceeded, got)
	}
}

func TestUploadFileToUrlWithProgressExtractsQuotaExceeded(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(507)
		_, _ = w.Write([]byte("{\n  \"serverErrorCode\": \"QUOTA_EXCEEDED\",\n  \"reason\": \"Quota exceeded\"\n}"))
	}))
	defer srv.Close()

	f, _ := os.CreateTemp("", "stream-quota")
	defer os.Remove(f.Name())
	_, _ = f.WriteString("hello")
	_, _ = f.Seek(0, 0)

	_, err := uploadFileToUrlWithProgress(f, 5, srv.URL, nil)
	if err == nil || !strings.Contains(err.Error(), ErrCodeQuotaExceeded) {
		t.Fatalf("expected QUOTA_EXCEEDED error, got %v", err)
	}
}
