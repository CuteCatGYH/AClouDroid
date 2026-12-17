package icloudcore

import (
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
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
	out := uploadPhotoViaPhotosUpload(s, "k", f, 5, "IMG_0001.JPG", "sha", &UploadMetadata{AssetDate: 1700000000000})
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
