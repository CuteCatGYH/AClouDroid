package icloudcore

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"icloudcore/native"
)

func TestUploadDriveItemGuards(t *testing.T) {
	currentSession = nil
	resStr := UploadDriveItemByPath("/nonexistent/file.txt", "test.txt", "text/plain", "/")
	var res DriveUploadResult
	if err := json.Unmarshal([]byte(resStr), &res); err != nil {
		t.Fatalf("Failed to parse result JSON: %v", err)
	}
	if res.Success {
		t.Errorf("Expected failure when no file exists, got success")
	}

	tmp, err := os.CreateTemp("", "test_upload_*.txt")
	if err != nil {
		t.Fatalf("Failed to create temp file: %v", err)
	}
	defer os.Remove(tmp.Name())
	tmp.WriteString("Hello Go upload test")
	tmp.Close()

	resNoSession := UploadDriveItemByPath(tmp.Name(), "test.txt", "text/plain", "/")
	var res2 DriveUploadResult
	if err := json.Unmarshal([]byte(resNoSession), &res2); err != nil {
		t.Fatalf("Failed to parse result JSON: %v", err)
	}
	if res2.Success {
		t.Errorf("Expected failure when no session exists, got success")
	}
	if res2.ErrorCode != ErrCodeAuthExpired {
		t.Errorf("Expected ErrCodeAuthExpired, got %s", res2.ErrorCode)
	}
}

func TestUploadDriveItemMockFlow(t *testing.T) {
	mux := http.NewServeMux()

	mux.HandleFunc("/ws/com.apple.CloudDocs/upload/web", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.Write([]byte(`[{"document_id":"DOC-UPLOAD-100","url":"` + "http://" + r.Host + `/singleFileUpload?tk=test"}]`))
	})

	mux.HandleFunc("/singleFileUpload", func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusOK)
		w.Write([]byte(`{"singleFile":{"fileChecksum":"CHECKSUM-100"}}`))
	})

	mux.HandleFunc("/ws/com.apple.CloudDocs/update/documents", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.Write([]byte(`{"status":{"status_code":0,"error_message":"OK"},"results":[{"status":{"status_code":0,"error_message":"OK"},"document":{"document_id":"DOC-UPLOAD-100"}}]}`))
	})

	ts := httptest.NewServer(mux)
	defer ts.Close()

	session := &Session{
		DrivewsURL:      ts.URL,
		AccountInfoJSON: fmt.Sprintf(`{"webservices":{"docws":{"url":"%s"},"drivews":{"url":"%s"}}}`, ts.URL, ts.URL),
		CookieMap:       map[string]string{"X-APPLE-WEBAUTH-TOKEN": "token"},
		Client:          ts.Client(),
	}
	currentSession = session

	tmp, err := os.CreateTemp("", "test_upload_file_*.txt")
	if err != nil {
		t.Fatalf("Failed to create temp file: %v", err)
	}
	defer os.Remove(tmp.Name())
	tmp.WriteString("Unit test upload file payload")
	tmp.Close()

	resStr := UploadDriveItemByPath(tmp.Name(), filepath.Base(tmp.Name()), "text/plain", "/Documents")
	var res DriveUploadResult
	if err := json.Unmarshal([]byte(resStr), &res); err != nil {
		t.Fatalf("Failed to parse result JSON: %v", err)
	}

	if !res.Success {
		t.Fatalf("Expected success true, got false: %s", res.ErrorMessage)
	}

	if res.DocumentID != "DOC-UPLOAD-100" {
		t.Errorf("Expected DocumentID DOC-UPLOAD-100, got %s", res.DocumentID)
	}

	if res.DrivewsID != "FILE::com.apple.CloudDocs::DOC-UPLOAD-100" {
		t.Errorf("Expected DrivewsID FILE::com.apple.CloudDocs::DOC-UPLOAD-100, got %s", res.DrivewsID)
	}

	if res.FileChecksum != "CHECKSUM-100" {
		t.Errorf("Expected FileChecksum CHECKSUM-100, got %s", res.FileChecksum)
	}
}

func TestCwsUploadTotalTimeoutScaling(t *testing.T) {
	if got := cwsUploadTotalTimeout(0); got != cwsMinTotalTimeout {
		t.Errorf("size 0 timeout = %v, want %v", got, cwsMinTotalTimeout)
	}
	if got := cwsUploadTotalTimeout(5 * 1024 * 1024); got != cwsMinTotalTimeout {
		t.Errorf("5 MiB timeout = %v, want %v", got, cwsMinTotalTimeout)
	}
	oneGiB := cwsUploadTotalTimeout(1024 * 1024 * 1024)
	if oneGiB <= cwsMinTotalTimeout || oneGiB > cwsMaxTotalTimeout {
		t.Errorf("1 GiB timeout = %v, want between %v and %v", oneGiB, cwsMinTotalTimeout, cwsMaxTotalTimeout)
	}
	twoGiB := cwsUploadTotalTimeout(2 * 1024 * 1024 * 1024)
	if twoGiB <= oneGiB || twoGiB > cwsMaxTotalTimeout {
		t.Errorf("2 GiB timeout = %v, want > %v and <= %v", twoGiB, oneGiB, cwsMaxTotalTimeout)
	}
	if got := cwsUploadTotalTimeout(20 * 1024 * 1024 * 1024); got != cwsMaxTotalTimeout {
		t.Errorf("20 GiB timeout = %v, want cap %v", got, cwsMaxTotalTimeout)
	}
}

func TestUploadDriveItemIdleWatchdogReportsTimeout(t *testing.T) {
	origInterval := cwsWatchdogInterval
	origIdle := cwsIdleTimeout
	cwsWatchdogInterval = 10 * time.Millisecond
	cwsIdleTimeout = 30 * time.Millisecond
	defer func() {
		cwsWatchdogInterval = origInterval
		cwsIdleTimeout = origIdle
	}()

	mux := http.NewServeMux()
	mux.HandleFunc("/ws/com.apple.CloudDocs/upload/web", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.Write([]byte(`[{"document_id":"DOC-STALL","url":"` + "http://" + r.Host + `/singleFileUpload?tk=stall"}]`))
	})

	stallRelease := make(chan struct{})
	mux.HandleFunc("/singleFileUpload", func(w http.ResponseWriter, r *http.Request) {
		select {
		case <-stallRelease:
		case <-r.Context().Done():
		}
	})

	ts := httptest.NewServer(mux)
	defer ts.Close()
	// Unblock any handler goroutine BEFORE ts.Close() waits for active handlers (LIFO defer).
	defer func() {
		close(stallRelease)
		ts.CloseClientConnections()
	}()

	prevSession := currentSession
	currentSession = &Session{
		DrivewsURL:      ts.URL,
		AccountInfoJSON: fmt.Sprintf(`{"webservices":{"docws":{"url":"%s"},"drivews":{"url":"%s"}}}`, ts.URL, ts.URL),
		CookieMap:       map[string]string{"X-APPLE-WEBAUTH-TOKEN": "token"},
		Client:          ts.Client(),
	}
	defer func() { currentSession = prevSession }()

	tmp, err := os.CreateTemp("", "test_upload_stall_*.txt")
	if err != nil {
		t.Fatalf("Failed to create temp file: %v", err)
	}
	defer os.Remove(tmp.Name())
	tmp.WriteString("stall watchdog test")
	tmp.Close()

	resStr := UploadDriveItemByPath(tmp.Name(), filepath.Base(tmp.Name()), "text/plain", "/Documents")
	var res DriveUploadResult
	if err := json.Unmarshal([]byte(resStr), &res); err != nil {
		t.Fatalf("Failed to parse result JSON: %v", err)
	}
	if res.Success {
		t.Fatalf("Expected stalled upload to fail, got success")
	}
	if res.ErrorCode != ErrCodeTimeout {
		t.Errorf("Expected errorCode %s, got %s (msg=%q)", ErrCodeTimeout, res.ErrorCode, res.ErrorMessage)
	}
	if !strings.Contains(res.ErrorMessage, "传输停滞") {
		t.Errorf("Expected stall message mentioning 传输停滞, got %q", res.ErrorMessage)
	}
}

type roundTripFunc func(*http.Request) (*http.Response, error)

func (f roundTripFunc) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }

type stubDriveNativeUploader struct {
	driveUp  *native.DriveUploader
	receipt  *native.Receipt
	onUpload func(ctx context.Context) error
}

func (u *stubDriveNativeUploader) PrepareWithContext(ctx context.Context, r io.ReaderAt, size int64, progress func(read, total int64)) (*native.Prepared, error) {
	return u.driveUp.PrepareWithContext(ctx, r, size, progress)
}

func (u *stubDriveNativeUploader) UploadWithContext(ctx context.Context, p *native.Prepared, r io.ReaderAt, progress func(sent, total int64, currentChunk, totalChunks int)) (*native.Receipt, error) {
	if u.onUpload != nil {
		if err := u.onUpload(ctx); err != nil {
			return nil, err
		}
	}
	if progress != nil {
		progress(100, 100, 1, 1)
	}
	rc := *u.receipt
	rc.FileChecksum = p.FileChecksum()
	return &rc, nil
}

func TestUploadDriveItemNativeChinaMainlandFlow(t *testing.T) {
	origThreshold := driveNativeThresholdBytes
	origFactory := newDriveNativeUploader
	driveNativeThresholdBytes = 10
	defer func() {
		driveNativeThresholdBytes = origThreshold
		newDriveNativeUploader = origFactory
		NativeLogout()
	}()

	creds := `{"appleId":"a@b.c","dsid":"20118","mmeAuthToken":"t","deviceUuid":"D","hardwareId":"H","boundarySecret":"c2VjcmV0c2VjcmV0c2VjcmV0"}`
	NativeConfigure(creds, "http://127.0.0.1:6969/")

	newDriveNativeUploader = func(ani string, c *native.Credentials) (driveNativeUploader, error) {
		return &stubDriveNativeUploader{
			driveUp: &native.DriveUploader{},
			receipt: &native.Receipt{
				ReferenceChecksum: "AREFSIG==",
				WrappingKey:       "WRAP16BYTES=====",
				Receipt:           "NATIVE-RECEIPT",
				Size:              27,
			},
		}, nil
	}

	var sawUploadWeb, sawCWS, sawCommit bool
	var commitBody map[string]interface{}
	rt := roundTripFunc(func(r *http.Request) (*http.Response, error) {
		switch r.URL.Path {
		case "/ws/com.apple.CloudDocs/upload/web":
			sawUploadWeb = true
			return &http.Response{
				StatusCode: 200,
				Header:     make(http.Header),
				Body:       io.NopCloser(strings.NewReader(`[{"document_id":"DOC-NATIVE-1","url":"https://cws.icloud-content.com.cn/unused"}]`)),
			}, nil
		case "/ws/com.apple.CloudDocs/update/documents":
			sawCommit = true
			raw, _ := io.ReadAll(r.Body)
			_ = json.Unmarshal(raw, &commitBody)
			return &http.Response{
				StatusCode: 200,
				Header:     make(http.Header),
				Body:       io.NopCloser(strings.NewReader(`{"status":{"status_code":0,"error_message":"OK"}}`)),
			}, nil
		default:
			sawCWS = true
			return &http.Response{StatusCode: 500, Body: io.NopCloser(strings.NewReader(""))}, nil
		}
	})

	s := newTestSession(t)
	s.DSID = "20118"
	s.DrivewsURL = "https://p203-docws.icloud.com.cn"
	s.AccountInfoJSON = `{"webservices":{"docws":{"url":"https://p203-docws.icloud.com.cn"}}}`
	s.Client = &http.Client{Transport: rt}
	installSessionForTest(t, s)

	path := filepath.Join(t.TempDir(), "large.bin")
	if err := os.WriteFile(path, []byte("hello native drive v1 flow!"), 0o600); err != nil {
		t.Fatal(err)
	}

	var res DriveUploadResult
	json.Unmarshal([]byte(UploadDriveItemByPath(path, "large.bin", "application/octet-stream", "/Folder")), &res)
	if !res.Success {
		t.Fatalf("expected success, got %+v", res)
	}
	if !sawUploadWeb || !sawCommit || sawCWS {
		t.Fatalf("unexpected call flags web=%v commit=%v cws=%v", sawUploadWeb, sawCommit, sawCWS)
	}
	data, _ := commitBody["data"].(map[string]interface{})
	if data["receipt"] != "NATIVE-RECEIPT" || data["reference_signature"] != "AREFSIG==" || data["wrapping_key"] != "WRAP16BYTES=====" {
		t.Fatalf("commit data missing native receipt fields: %+v", data)
	}
}

func TestCancelDriveUploadAbortsNativeBeforeCommit(t *testing.T) {
	origThreshold := driveNativeThresholdBytes
	origFactory := newDriveNativeUploader
	driveNativeThresholdBytes = 10
	defer func() {
		driveNativeThresholdBytes = origThreshold
		newDriveNativeUploader = origFactory
		NativeLogout()
	}()

	creds := `{"appleId":"a@b.c","dsid":"20118","mmeAuthToken":"t","deviceUuid":"D","hardwareId":"H","boundarySecret":"c2VjcmV0c2VjcmV0c2VjcmV0"}`
	NativeConfigure(creds, "http://127.0.0.1:6969/")

	uploadStarted := make(chan struct{})
	newDriveNativeUploader = func(ani string, c *native.Credentials) (driveNativeUploader, error) {
		return &stubDriveNativeUploader{
			driveUp: &native.DriveUploader{},
			receipt: &native.Receipt{Receipt: "SHOULD-NOT-COMMIT"},
			onUpload: func(ctx context.Context) error {
				close(uploadStarted)
				<-ctx.Done()
				return ctx.Err()
			},
		}, nil
	}

	var sawCommit bool
	rt := roundTripFunc(func(r *http.Request) (*http.Response, error) {
		sawCommit = true
		return &http.Response{StatusCode: 500, Body: io.NopCloser(strings.NewReader(""))}, nil
	})
	s := newTestSession(t)
	s.DSID = "20118"
	s.DrivewsURL = "https://p203-docws.icloud.com.cn"
	s.AccountInfoJSON = `{"webservices":{"docws":{"url":"https://p203-docws.icloud.com.cn"}}}`
	s.Client = &http.Client{Transport: rt}
	installSessionForTest(t, s)

	path := filepath.Join(t.TempDir(), "cancel_native.bin")
	if err := os.WriteFile(path, []byte("cancel me mid native upload!"), 0o600); err != nil {
		t.Fatal(err)
	}

	done := make(chan DriveUploadResult, 1)
	go func() {
		var res DriveUploadResult
		_ = json.Unmarshal([]byte(UploadDriveItemByPath(path, "cancel_native.bin", "application/octet-stream", "/")), &res)
		done <- res
	}()

	<-uploadStarted
	CancelDriveUpload(path)

	res := <-done
	if res.Success || res.ErrorCode != ErrCodeCancelled {
		t.Fatalf("want cancelled result, got %+v", res)
	}
	if sawCommit {
		t.Fatal("cancelled upload must never call /upload/web or /update/documents")
	}
}
