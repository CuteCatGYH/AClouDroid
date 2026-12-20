package icloudcore

import (
	"bytes"
	"crypto/tls"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"syscall"
	"testing"
	"time"
)

func TestClassifyHTTPStatusAndFormatError504(t *testing.T) {
	if got := ClassifyHTTPStatus(http.StatusGatewayTimeout); got != ErrCodeTimeout {
		t.Fatalf("expected 504 -> %q, got %q", ErrCodeTimeout, got)
	}
	html504 := []byte("<html>\n<head><title>504 Gateway Time-out</title></head>\n<body><center><h1>504 Gateway Time-out</h1></center></body></html>")
	formatted := formatHTTPStatusError(http.StatusGatewayTimeout, html504)
	if strings.Contains(formatted, "<html") || formatted != "HTTP 504 Gateway Timeout" {
		t.Fatalf("unexpected formatted 504 message: %q", formatted)
	}
	jsonErr := formatHTTPStatusError(http.StatusBadRequest, []byte(`{"error":"bad request"}`))
	if jsonErr != `HTTP 400: {"error":"bad request"}` {
		t.Fatalf("unexpected formatted 400 message: %q", jsonErr)
	}
}

func TestUnlockProtectedNoteRejectsExtremePBKDF2Iterations(t *testing.T) {
	cases := []struct {
		name     string
		iter     int64
		wantCode string
	}{
		{"zero_mode2", 0, errCodeMode2DeviceE2EE},
		{"negative_mode2", -10, errCodeMode2DeviceE2EE},
		{"above_cap", 5_000_001, ErrCodeParse},
		{"huge", 100_000_000, ErrCodeParse},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			payload, _ := json.Marshal(map[string]any{
				"password":            "secret",
				"lockedNotesMode":     1,
				"cryptoSaltB64":       "AQIDBAUGBwgJCgsMDQ4PEA==",
				"cryptoIvB64":         "AQIDBAUGBwgJCgsM",
				"cryptoTagB64":        "AQIDBAUGBwgJCgsMDQ4PEA==",
				"cryptoWrappedKeyB64": "AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcY",
				"lockedTextDataB64":   "AQIDBA==",
				"cryptoIterations":    tc.iter,
			})
			start := time.Now()
			raw := UnlockProtectedNoteWithPassword(string(payload))
			if elapsed := time.Since(start); elapsed > 500*time.Millisecond {
				t.Fatalf("expected instant rejection for iter=%d, took %v", tc.iter, elapsed)
			}
			var res noteUnlockResult
			if err := json.Unmarshal([]byte(raw), &res); err != nil {
				t.Fatalf("invalid json: %v", err)
			}
			if res.Success || res.ErrorCode != tc.wantCode {
				t.Fatalf("expected code=%q for iter=%d, got success=%v code=%q msg=%q", tc.wantCode, tc.iter, res.Success, res.ErrorCode, res.ErrorMessage)
			}
		})
	}
}

func TestNewDefaultHTTPTransportPreservesDefaultsAndMinTLS12(t *testing.T) {
	tr := newDefaultHTTPTransport()
	if tr.Proxy == nil {
		t.Fatalf("expected non-nil Proxy function (ProxyFromEnvironment)")
	}
	if tr.IdleConnTimeout == 0 {
		t.Fatalf("expected non-zero IdleConnTimeout")
	}
	if tr.TLSHandshakeTimeout == 0 {
		t.Fatalf("expected non-zero TLSHandshakeTimeout")
	}
	if tr.TLSClientConfig == nil || tr.TLSClientConfig.MinVersion != tls.VersionTLS12 {
		t.Fatalf("expected TLS MinVersion 1.2")
	}
	if tr.TLSClientConfig.InsecureSkipVerify {
		t.Fatalf("expected InsecureSkipVerify=false")
	}
	// Ensure Session uses resilient transport wrapping hardened defaults
	s, err := NewSession("X-APPLE-WEBAUTH-TOKEN=abc", false)
	if err != nil {
		t.Fatalf("NewSession: %v", err)
	}
	var sTr *http.Transport
	switch v := s.Client.Transport.(type) {
	case *http.Transport:
		sTr = v
	case *resilientHTTPTransport:
		sTr = v.currentTransport()
	}
	if sTr == nil || sTr.Proxy == nil || sTr.TLSClientConfig.MinVersion != tls.VersionTLS12 ||
		sTr.HTTP2 == nil || sTr.HTTP2.SendPingTimeout <= 0 || sTr.ResponseHeaderTimeout <= 0 {
		t.Fatalf("Session transport missing hardened defaults")
	}
}

func TestFetchDriveIconRejectsSpoofedAndCleartextURLs(t *testing.T) {
	var hits atomic.Int32
	attacker := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		hits.Add(1)
		w.WriteHeader(http.StatusOK)
	}))
	defer attacker.Close()

	s := newTestSession(t)
	s.DrivewsURL = "https://p68-drivews.icloud.com"
	installSessionForTest(t, s)

	target := filepath.Join(t.TempDir(), "icon.png")
	attacks := []string{
		attacker.URL + "/getIcons?id=1",
		"https://evil-icloud.com/getIcons?id=1",
		"https://icloud.com.attacker.test/getIcons?id=1",
		"http://p68-drivews.icloud.com/getIcons?id=1",
		"https://user@p68-drivews.icloud.com/getIcons?id=1",
	}
	for _, u := range attacks {
		raw := FetchDriveIconToPath(u, target)
		var res DriveOpResult
		if err := json.Unmarshal([]byte(raw), &res); err != nil {
			t.Fatalf("invalid json: %v", err)
		}
		if res.Success {
			t.Fatalf("expected failure for untrusted icon URL %q", u)
		}
		if _, err := os.Stat(target); !os.IsNotExist(err) {
			t.Fatalf("expected target file not to exist for %q", u)
		}
	}
	if hits.Load() != 0 {
		t.Fatalf("attacker server received %d hits, expected 0", hits.Load())
	}
}

func TestSessionRedirectStripsCookiesOnCDNAndBlocksUntrustedTargets(t *testing.T) {
	s := newTestSession(t)
	s.DrivewsURL = "https://p68-drivews.icloud.com"

	var cdnReq *http.Request
	s.Client.Transport = roundTripFunc(func(req *http.Request) (*http.Response, error) {
		if req.URL.Host == "p68-drivews.icloud.com" {
			return &http.Response{
				StatusCode: http.StatusFound,
				Header:     http.Header{"Location": []string{"https://cvws.icloud-content.com/icon.png"}},
				Body:       io.NopCloser(strings.NewReader("")),
				Request:    req,
			}, nil
		}
		cdnReq = req.Clone(req.Context())
		return &http.Response{
			StatusCode: http.StatusOK,
			Header:     http.Header{"Content-Type": []string{"image/png"}},
			Body:       io.NopCloser(strings.NewReader("PNG")),
			Request:    req,
		}, nil
	})
	installSessionForTest(t, s)

	raw := FetchDriveIcon("https://p68-drivews.icloud.com/getIcons?id=com.apple.Pages")
	var res ResultBase
	if err := json.Unmarshal([]byte(raw), &res); err != nil || !res.Success {
		t.Fatalf("expected trusted redirect to succeed, got: %s", raw)
	}
	if cdnReq == nil {
		t.Fatalf("expected CDN request to execute")
	}
	if cdnReq.Header.Get("Cookie") != "" || cdnReq.Header.Get("Origin") != "" || cdnReq.Header.Get("Referer") != "" {
		t.Fatalf("expected Cookie/Origin/Referer stripped on CDN redirect, got: %v", cdnReq.Header)
	}

	// Now simulate malicious redirect to untrusted domain or HTTPS downgrade
	for _, badTarget := range []string{
		"https://evil-icloud.com/steal",
		"http://p68-drivews.icloud.com/downgrade",
	} {
		s.Client.Transport = roundTripFunc(func(req *http.Request) (*http.Response, error) {
			return &http.Response{
				StatusCode: http.StatusFound,
				Header:     http.Header{"Location": []string{badTarget}},
				Body:       io.NopCloser(strings.NewReader("")),
				Request:    req,
			}, nil
		})
		badRaw := FetchDriveIcon("https://p68-drivews.icloud.com/getIcons?id=com.apple.Pages")
		var badRes ResultBase
		_ = json.Unmarshal([]byte(badRaw), &badRes)
		if badRes.Success {
			t.Fatalf("expected redirect to %q to fail", badTarget)
		}
	}
}

func TestUploadReminderAttachmentClosesFileDescriptor(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = io.Copy(io.Discard, r.Body)
		if strings.HasSuffix(r.URL.Path, "assets/upload") {
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte(`{"tokens":[{"url":"http://` + r.Host + `/mmcs/put"}]}`))
			return
		}
		// Force uploadFileToUrl error path after UploadReminderAttachment opened uploadFile
		w.WriteHeader(http.StatusInternalServerError)
		_, _ = w.Write([]byte("mmcs error"))
	}))
	defer srv.Close()

	s := newTestSession(t)
	s.CKDatabaseURL = srv.URL
	installSessionForTest(t, s)

	attFile := filepath.Join(t.TempDir(), "att.jpg")
	if err := os.WriteFile(attFile, []byte("fake-jpeg-data"), 0o600); err != nil {
		t.Fatal(err)
	}
	payload, _ := json.Marshal(map[string]any{
		"reminderRecordName": "Reminder/R-FD",
		"filePath":           attFile,
		"fileName":           "att.jpg",
	})

	fdBaseline, err := syscall.Dup(0)
	if err != nil {
		t.Fatalf("dup baseline: %v", err)
	}
	_ = syscall.Close(fdBaseline)

	const iterations = 20
	for i := 0; i < iterations; i++ {
		_ = UploadReminderAttachment("private", "", "", string(payload))
	}

	fdAfter, err := syscall.Dup(0)
	if err != nil {
		t.Fatalf("dup after: %v", err)
	}
	_ = syscall.Close(fdAfter)

	// Allow minor background socket jitter (<5), never >= iterations leaked file descriptors.
	if fdAfter >= fdBaseline+10 {
		t.Fatalf("suspected FD leak in UploadReminderAttachment: before=%d after=%d after %d calls", fdBaseline, fdAfter, iterations)
	}
}

func TestUploadFileToUrlBoundsOversizedErrorBody(t *testing.T) {
	oversized := bytes.Repeat([]byte("E"), int(maxErrorResponseBody)+128*1024)
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = io.Copy(io.Discard, r.Body)
		w.WriteHeader(http.StatusBadGateway)
		_, _ = w.Write(oversized)
	}))
	defer srv.Close()

	f, err := os.CreateTemp(t.TempDir(), "up_*.bin")
	if err != nil {
		t.Fatal(err)
	}
	defer f.Close()
	_, _ = f.WriteString("hello")

	_, upErr := uploadFileToUrl(f, 5, srv.URL)
	if upErr == nil {
		t.Fatalf("expected HTTP 502 error")
	}
	if int64(len(upErr.Error())) > maxErrorResponseBody+1024 {
		t.Fatalf("error message exceeded bounded limit: len=%d", len(upErr.Error()))
	}
}
