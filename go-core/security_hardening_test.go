package icloudcore

import (
	"crypto/tls"
	"encoding/json"
	"net/http"
	"strings"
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
	// Ensure Session uses it too
	s, err := NewSession("X-APPLE-WEBAUTH-TOKEN=abc", false)
	if err != nil {
		t.Fatalf("NewSession: %v", err)
	}
	sTr, ok := s.Client.Transport.(*http.Transport)
	if !ok || sTr.Proxy == nil || sTr.TLSClientConfig.MinVersion != tls.VersionTLS12 {
		t.Fatalf("Session transport missing hardened defaults")
	}
}
