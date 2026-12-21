package icloudcore

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestCreateDriveFolderSuccess(t *testing.T) {
	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasSuffix(r.URL.Path, "/createFolders") {
			w.WriteHeader(http.StatusOK)
			w.Write([]byte(`{
				"folders": [
					{
						"drivewsid": "FOLDER::com.apple.CloudDocs::NEW-FOLDER-123",
						"docwsid": "NEW-FOLDER-123",
						"name": "Test Folder",
						"type": "FOLDER",
						"parentId": "FOLDER::com.apple.CloudDocs::root",
						"etag": "e1"
					}
				]
			}`))
			return
		}
		w.WriteHeader(http.StatusNotFound)
	}))
	defer ts.Close()

	s := &Session{
		DrivewsURL: ts.URL,
		Client:     ts.Client(),
	}
	sessionMu.Lock()
	currentSession = s
	sessionMu.Unlock()

	respStr := CreateDriveFolder("FOLDER::com.apple.CloudDocs::root", "Test Folder")
	var res DriveOpResult
	if err := json.Unmarshal([]byte(respStr), &res); err != nil {
		t.Fatalf("Failed to unmarshal response: %v", err)
	}

	if !res.Success {
		t.Errorf("Expected success = true, got error: %s", res.ErrorMessage)
	}
	if len(res.Items) != 1 {
		t.Fatalf("Expected 1 item, got %d", len(res.Items))
	}
	if res.Items[0].Name != "Test Folder" {
		t.Errorf("Expected name 'Test Folder', got '%s'", res.Items[0].Name)
	}
}

func TestRenameDriveItemSuccess(t *testing.T) {
	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasSuffix(r.URL.Path, "/renameItems") {
			w.WriteHeader(http.StatusOK)
			w.Write([]byte(`{
				"items": [
					{
						"drivewsid": "FILE::123",
						"name": "Renamed.txt",
						"etag": "e2"
					}
				]
			}`))
			return
		}
		w.WriteHeader(http.StatusNotFound)
	}))
	defer ts.Close()

	s := &Session{
		DrivewsURL: ts.URL,
		Client:     ts.Client(),
	}
	sessionMu.Lock()
	currentSession = s
	sessionMu.Unlock()

	respStr := RenameDriveItem("FILE::123", "e1", "Renamed.txt")
	var res DriveOpResult
	if err := json.Unmarshal([]byte(respStr), &res); err != nil {
		t.Fatalf("Failed to unmarshal response: %v", err)
	}

	if !res.Success {
		t.Errorf("Expected success = true, got error: %s", res.ErrorMessage)
	}
	if len(res.Items) != 1 || res.Items[0].Name != "Renamed.txt" {
		t.Errorf("Unexpected items: %+v", res.Items)
	}
}

func TestMoveDriveItemsSuccess(t *testing.T) {
	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasSuffix(r.URL.Path, "/moveItems") {
			w.WriteHeader(http.StatusOK)
			w.Write([]byte(`{
				"items": [
					{
						"drivewsid": "FILE::123",
						"parentId": "FOLDER::target",
						"etag": "e3"
					}
				]
			}`))
			return
		}
		w.WriteHeader(http.StatusNotFound)
	}))
	defer ts.Close()

	s := &Session{
		DrivewsURL: ts.URL,
		Client:     ts.Client(),
	}
	sessionMu.Lock()
	currentSession = s
	sessionMu.Unlock()

	itemsJson := `[{"drivewsid": "FILE::123", "etag": "e1"}]`
	respStr := MoveDriveItems("FOLDER::target", itemsJson)
	var res DriveOpResult
	if err := json.Unmarshal([]byte(respStr), &res); err != nil {
		t.Fatalf("Failed to unmarshal response: %v", err)
	}

	if !res.Success {
		t.Errorf("Expected success = true, got error: %s", res.ErrorMessage)
	}
	if len(res.Items) != 1 {
		t.Fatalf("Expected 1 item, got %d", len(res.Items))
	}
}

func TestMoveDriveItemsToTrashSuccess(t *testing.T) {
	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasSuffix(r.URL.Path, "/moveItemsToTrash") {
			w.WriteHeader(http.StatusOK)
			w.Write([]byte(`{
				"items": [
					{
						"drivewsid": "FILE::123",
						"etag": "e4"
					}
				]
			}`))
			return
		}
		w.WriteHeader(http.StatusNotFound)
	}))
	defer ts.Close()

	s := &Session{
		DrivewsURL: ts.URL,
		Client:     ts.Client(),
	}
	sessionMu.Lock()
	currentSession = s
	sessionMu.Unlock()

	itemsJson := `[{"drivewsid": "FILE::123", "etag": "e1"}]`
	respStr := MoveDriveItemsToTrash(itemsJson)
	var res DriveOpResult
	if err := json.Unmarshal([]byte(respStr), &res); err != nil {
		t.Fatalf("Failed to unmarshal response: %v", err)
	}

	if !res.Success {
		t.Errorf("Expected success = true, got error: %s", res.ErrorMessage)
	}
}

func TestPutBackDriveItemsFromTrashSuccessAndEtagRetry(t *testing.T) {
	calls := 0
	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !strings.HasSuffix(r.URL.Path, "/putBackItemsFromTrash") {
			w.WriteHeader(http.StatusNotFound)
			return
		}
		calls++
		var body struct {
			Items []map[string]interface{} `json:"items"`
		}
		if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
			t.Fatalf("decode req: %v", err)
		}
		if len(body.Items) != 1 {
			t.Fatalf("expected 1 item, got %d", len(body.Items))
		}
		if _, hasClientID := body.Items[0]["clientId"]; hasClientID {
			t.Errorf("putBackItemsFromTrash should omit clientId, got %+v", body.Items[0])
		}
		w.WriteHeader(http.StatusOK)
		if calls == 1 {
			// First call triggers ETAG_CONFLICT with fresh etag
			w.Write([]byte(`{"items":[{"drivewsid":"FILE::com.apple.CloudDocs::A1","etag":"e2","status":"ETAG_CONFLICT"}]}`))
			return
		}
		if body.Items[0]["etag"] != "e2" {
			t.Errorf("expected retry with fresh etag e2, got %v", body.Items[0]["etag"])
		}
		w.Write([]byte(`{"items":[{"drivewsid":"FILE::com.apple.CloudDocs::A1","parentId":"FOLDER::com.apple.CloudDocs::root","etag":"e3","status":"OK"}]}`))
	}))
	defer ts.Close()

	sessionMu.Lock()
	currentSession = &Session{DrivewsURL: ts.URL, Client: ts.Client()}
	sessionMu.Unlock()

	respStr := PutBackDriveItemsFromTrash(`[{"drivewsid":"FILE::com.apple.CloudDocs::A1","etag":"e1"}]`)
	var res DriveOpResult
	if err := json.Unmarshal([]byte(respStr), &res); err != nil {
		t.Fatalf("unmarshal: %v", err)
	}
	if !res.Success {
		t.Fatalf("expected success after etag retry, got error: %s", res.ErrorMessage)
	}
	if calls != 2 {
		t.Errorf("expected 2 calls (initial + retry), got %d", calls)
	}
	if len(res.Items) != 1 || res.Items[0].Etag != "e3" {
		t.Errorf("unexpected items: %+v", res.Items)
	}
}

func TestDeleteDriveItemsSuccessAndPerItemError(t *testing.T) {
	var seenClientID string
	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !strings.HasSuffix(r.URL.Path, "/deleteItems") {
			w.WriteHeader(http.StatusNotFound)
			return
		}
		var body struct {
			Items []map[string]interface{} `json:"items"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		if len(body.Items) > 0 {
			seenClientID, _ = body.Items[0]["clientId"].(string)
		}
		w.WriteHeader(http.StatusOK)
		if body.Items[0]["drivewsid"] == "FILE::bad" {
			w.Write([]byte(`{"items":[{"drivewsid":"FILE::bad","status":"NOT_FOUND"}]}`))
			return
		}
		w.Write([]byte(`{"items":[{"drivewsid":"FILE::ok","status":"OK"}]}`))
	}))
	defer ts.Close()

	sessionMu.Lock()
	currentSession = &Session{DrivewsURL: ts.URL, Client: ts.Client()}
	sessionMu.Unlock()

	okStr := DeleteDriveItems(`[{"drivewsid":"FILE::ok","etag":"e9"}]`)
	var okRes DriveOpResult
	_ = json.Unmarshal([]byte(okStr), &okRes)
	if !okRes.Success {
		t.Fatalf("expected success, got %s", okRes.ErrorMessage)
	}
	if seenClientID != "FILE::ok" {
		t.Errorf("expected clientId defaulted to drivewsid, got %q", seenClientID)
	}

	badStr := DeleteDriveItems(`[{"drivewsid":"FILE::bad","etag":"e9"}]`)
	var badRes DriveOpResult
	_ = json.Unmarshal([]byte(badStr), &badRes)
	if badRes.Success {
		t.Fatalf("expected failure for NOT_FOUND item, got success")
	}
}
