package icloudcore

import (
	"bytes"
	"encoding/base64"
	"encoding/json"
	"math/big"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func setupWebAuthEndpoints(t *testing.T, idmsaURL, cnSetupURL, globalSetupURL string) {
	t.Helper()
	origIDMSA := webAuthIDMSABase
	origCN := webAuthCNSetup
	origGlob := webAuthGlobSetup

	webAuthIDMSABase = idmsaURL
	webAuthCNSetup = cnSetupURL
	webAuthGlobSetup = globalSetupURL

	t.Cleanup(func() {
		webAuthIDMSABase = origIDMSA
		webAuthCNSetup = origCN
		webAuthGlobSetup = origGlob
		WebAuthCancel()
		resetSessionForTest()
	})
}

func TestWebSRPRoundTrip(t *testing.T) {
	for _, proto := range []string{"s2k", "s2k_fo"} {
		t.Run(proto, func(t *testing.T) {
			salt := []byte("0123456789abcdef")
			username := "alice@icloud.com"
			password := "correct-horse-battery"
			iter := 1000

			pwKey := deriveWebSRPPasswordKey(password, proto, salt, iter)
			nBytes := webSRPN.Bytes()
			nLen := len(nBytes)
			gPad := webPadTo(webSRPG.Bytes(), nLen)

			// Server side computes verifier v = g^x mod N and B = k*v + g^b mod N.
			x := new(big.Int).SetBytes(webSHA256(salt, webSHA256([]byte(":"), pwKey)))
			v := new(big.Int).Exp(webSRPG, x, webSRPN)
			k := new(big.Int).SetBytes(webSHA256(nBytes, gPad))
			b := big.NewInt(987654321)
			gb := new(big.Int).Exp(webSRPG, b, webSRPN)
			B := new(big.Int).Mod(new(big.Int).Add(new(big.Int).Mul(k, v), gb), webSRPN)

			client, err := newWebSRPClient()
			if err != nil {
				t.Fatalf("newWebSRPClient: %v", err)
			}
			proof, err := client.process(username, pwKey, salt, B.Bytes())
			if err != nil {
				t.Fatalf("client.process: %v", err)
			}

			// Server computes S = (A * v^u)^b mod N and verifies M1/M2.
			A := new(big.Int).SetBytes(client.aPub)
			aPad := webPadTo(A.Bytes(), nLen)
			bPad := webPadTo(B.Bytes(), nLen)
			u := new(big.Int).SetBytes(webSHA256(aPad, bPad))
			vu := new(big.Int).Exp(v, u, webSRPN)
			S := new(big.Int).Exp(new(big.Int).Mod(new(big.Int).Mul(A, vu), webSRPN), b, webSRPN)
			srvKey := webSHA256(webPadTo(S.Bytes(), nLen))

			if !bytes.Equal(proof.Key, srvKey) {
				t.Fatalf("session key mismatch for %s", proto)
			}

			hn := webSHA256(nBytes)
			hg := webSHA256(gPad)
			for i := range hg {
				hg[i] ^= hn[i]
			}
			srvM1 := webSHA256(hg, webSHA256([]byte(username)), salt, aPad, bPad, srvKey)
			srvM2 := webSHA256(aPad, srvM1, srvKey)

			if !bytes.Equal(proof.M1, srvM1) {
				t.Fatalf("M1 mismatch for %s", proto)
			}
			if !bytes.Equal(proof.M2, srvM2) {
				t.Fatalf("M2 mismatch for %s", proto)
			}

			// Wrong password must yield a different M1.
			badKey := deriveWebSRPPasswordKey("wrong-password", proto, salt, iter)
			badProof, err := client.process(username, badKey, salt, B.Bytes())
			if err != nil {
				t.Fatalf("bad process: %v", err)
			}
			if bytes.Equal(badProof.M1, srvM1) {
				t.Fatalf("wrong password unexpectedly matched M1")
			}
		})
	}
}

func TestWebAuth2FAAndAutoTrustFlow(t *testing.T) {
	var sawRememberMe bool
	var sawTrustCall bool
	var sawExtendedLogin bool
	var sawTrustTokenInAccountLogin bool

	idmsa := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/appleauth/auth/signin/init":
			if r.Header.Get("X-Apple-Widget-Key") != icloudWebWidgetKey {
				t.Errorf("missing widget key")
			}
			bVal := base64.StdEncoding.EncodeToString(big.NewInt(1234567).Bytes())
			saltVal := base64.StdEncoding.EncodeToString([]byte("0123456789abcdef"))
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"iteration": 1000,
				"salt":      saltVal,
				"protocol":  "s2k",
				"b":         bVal,
				"c":         "challenge-token-1",
			})
		case "/appleauth/auth/signin/complete":
			if r.URL.Query().Get("isRememberMeEnabled") != "true" {
				t.Errorf("expected isRememberMeEnabled=true")
			}
			var body map[string]interface{}
			_ = json.NewDecoder(r.Body).Decode(&body)
			if rm, ok := body["rememberMe"].(bool); ok && rm {
				sawRememberMe = true
			}
			w.Header().Set("scnt", "scnt-abc")
			w.Header().Set("X-Apple-ID-Session-Id", "sess-123")
			w.WriteHeader(http.StatusConflict)
			_, _ = w.Write([]byte(`{"authType":"hsa2"}`))
		case "/appleauth/auth":
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"phoneNumberVerification": map[string]interface{}{
					"trustedPhoneNumbers": []map[string]interface{}{
						{"id": 1, "numberWithDialCode": "+86 ••• •••• 8899", "pushMode": "sms"},
					},
				},
				"trustedDeviceCount": 1,
			})
		case "/appleauth/auth/verify/trusteddevice/securitycode":
			if r.Method == http.MethodPut {
				w.WriteHeader(http.StatusAccepted)
				return
			}
			var body struct {
				SecurityCode struct {
					Code string `json:"code"`
				} `json:"securityCode"`
			}
			_ = json.NewDecoder(r.Body).Decode(&body)
			if body.SecurityCode.Code != "123456" {
				w.WriteHeader(http.StatusBadRequest)
				_, _ = w.Write([]byte(`{"serviceErrors":[{"code":"-21669","message":"Incorrect verification code."}]}`))
				return
			}
			w.WriteHeader(http.StatusNoContent)
		case "/appleauth/auth/2sv/trust":
			sawTrustCall = true
			w.Header().Set("X-Apple-Session-Token", "ds-session-token-xyz")
			w.Header().Set("X-Apple-Twosv-Trust-Token", "twosv-trust-token-999")
			w.WriteHeader(http.StatusNoContent)
		default:
			t.Errorf("unexpected idmsa path: %s", r.URL.Path)
			w.WriteHeader(http.StatusNotFound)
		}
	}))
	defer idmsa.Close()

	cnSetup := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/setup/ws/1/accountLogin" {
			t.Errorf("unexpected setup path: %s", r.URL.Path)
			w.WriteHeader(http.StatusNotFound)
			return
		}
		var body map[string]interface{}
		_ = json.NewDecoder(r.Body).Decode(&body)
		if ext, ok := body["extended_login"].(bool); ok && ext {
			sawExtendedLogin = true
		}
		if body["trustToken"] == "twosv-trust-token-999" {
			sawTrustTokenInAccountLogin = true
		}
		http.SetCookie(w, &http.Cookie{Name: "X-APPLE-WEBAUTH-TOKEN", Value: `"tok-1"`})
		http.SetCookie(w, &http.Cookie{Name: "X-APPLE-WEBAUTH-HSA-TRUST", Value: `"hsa-1"`})
		http.SetCookie(w, &http.Cookie{Name: "X-APPLE-WEBAUTH-PCS-CloudKit", Value: `"pcs-ck-1"`})
		http.SetCookie(w, &http.Cookie{Name: "X-APPLE-WEBAUTH-PCS-Photos", Value: `"pcs-ph-1"`})
		_, _ = w.Write([]byte(`{
			"dsInfo": {"dsid": "100200300", "hsaVersion": 2},
			"webservices": {
				"ckdatabasews": {"url": "https://p12-ckdatabasews.icloud.com.cn:443", "status": "active"},
				"drivews": {"url": "https://p12-drivews.icloud.com.cn:443", "status": "active"}
			}
		}`))
	}))
	defer cnSetup.Close()

	setupWebAuthEndpoints(t, idmsa.URL, cnSetup.URL, cnSetup.URL)

	// 1. Begin login -> NEED_CODE
	rawBegin := WebAuthBegin("alice@icloud.com", "secret", true)
	var beginRes WebAuthResult
	if err := json.Unmarshal([]byte(rawBegin), &beginRes); err != nil {
		t.Fatalf("unmarshal begin: %v", err)
	}
	if !beginRes.Success || beginRes.State != WebAuthStateNeedCode {
		t.Fatalf("expected NEED_CODE, got %+v", beginRes)
	}
	if len(beginRes.TrustedPhones) != 1 || beginRes.TrustedPhones[0].ID != 1 {
		t.Fatalf("expected 1 trusted phone, got %+v", beginRes.TrustedPhones)
	}
	if !sawRememberMe {
		t.Fatalf("expected rememberMe=true in signin/complete")
	}

	// 2. Resend device code works via PUT /verify/trusteddevice/securitycode
	rawResend := WebAuthResendDeviceCode()
	var resendRes WebAuthResult
	_ = json.Unmarshal([]byte(rawResend), &resendRes)
	if !resendRes.Success {
		t.Fatalf("expected resend device code ok, got %+v", resendRes)
	}

	// 3. Wrong code -> INVALID_CODE and flow remains alive
	rawBad := WebAuthVerifyCode("000000", false, 0)
	var badRes WebAuthResult
	_ = json.Unmarshal([]byte(rawBad), &badRes)
	if badRes.Success || badRes.ErrorCode != ErrCodeInvalidCode {
		t.Fatalf("expected INVALID_CODE, got %+v", badRes)
	}

	// 3. Correct code -> DONE with cookies and installed global session
	rawDone := WebAuthVerifyCode("123456", false, 0)
	var doneRes WebAuthResult
	if err := json.Unmarshal([]byte(rawDone), &doneRes); err != nil {
		t.Fatalf("unmarshal done: %v", err)
	}
	if !doneRes.Success || doneRes.State != WebAuthStateDone {
		t.Fatalf("expected DONE, got %+v", doneRes)
	}
	if !sawTrustCall || !sawExtendedLogin || !sawTrustTokenInAccountLogin {
		t.Fatalf("missing auto-trust/extended_login flags: trust=%v ext=%v trustTok=%v",
			sawTrustCall, sawExtendedLogin, sawTrustTokenInAccountLogin)
	}
	if doneRes.DSID != "100200300" || !doneRes.HasHsaTrust || !doneRes.IsChina {
		t.Fatalf("unexpected done fields: %+v", doneRes)
	}
	if !strings.Contains(doneRes.CookieString, "X-APPLE-WEBAUTH-TOKEN=tok-1") ||
		!strings.Contains(doneRes.CookieString, "X-APPLE-WEBAUTH-PCS-CloudKit=pcs-ck-1") {
		t.Fatalf("missing expected cookies in %q", doneRes.CookieString)
	}
	if GetSession() == nil || GetSession().DSID != "100200300" {
		t.Fatalf("expected currentSession to be installed after WebAuthVerifyCode")
	}
}

func TestWebAuthCrossRegionAutoFallback(t *testing.T) {
	idmsa := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/appleauth/auth/signin/init":
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"iteration": 100,
				"salt":      base64.StdEncoding.EncodeToString([]byte("0123456789abcdef")),
				"protocol":  "s2k_fo",
				"b":         base64.StdEncoding.EncodeToString(big.NewInt(654321).Bytes()),
				"c":         "c-token",
			})
		case "/appleauth/auth/signin/complete":
			w.Header().Set("X-Apple-Session-Token", "tok-direct")
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{}`))
		}
	}))
	defer idmsa.Close()

	globalSetup := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		// Rejects CN account with 421.
		w.WriteHeader(http.StatusMisdirectedRequest)
		_, _ = w.Write([]byte(`{"error":"Wrong region"}`))
	}))
	defer globalSetup.Close()

	cnSetup := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		http.SetCookie(w, &http.Cookie{Name: "X-APPLE-WEBAUTH-TOKEN", Value: "tok-cn"})
		http.SetCookie(w, &http.Cookie{Name: "X-APPLE-WEBAUTH-PCS-CloudKit", Value: "pcs-cn"})
		_, _ = w.Write([]byte(`{
			"dsInfo": {"dsid": "999888"},
			"webservices": {"ckdatabasews": {"url": "https://p55-ckdatabasews.icloud.com.cn"}}
		}`))
	}))
	defer cnSetup.Close()

	setupWebAuthEndpoints(t, idmsa.URL, cnSetup.URL, globalSetup.URL)

	// User picked Global (isChinaMainland = false), but account belongs to CN.
	raw := WebAuthBegin("cn-user@icloud.com", "pw", false)
	var res WebAuthResult
	_ = json.Unmarshal([]byte(raw), &res)
	if !res.Success || res.State != WebAuthStateDone {
		t.Fatalf("expected auto-fallback DONE, got %+v", res)
	}
	if !res.IsChina {
		t.Fatalf("expected corrected region IsChina=true, got false")
	}
	if res.DSID != "999888" {
		t.Fatalf("unexpected DSID %q", res.DSID)
	}
}

func TestWebAuthChallengeGateReturnsWebAuthRequired(t *testing.T) {
	idmsa := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Apple-HC-Bits", "11")
		w.Header().Set("X-Apple-HC-Challenge", "abc")
		w.WriteHeader(http.StatusForbidden)
		_, _ = w.Write([]byte(`{"error":"challenge required"}`))
	}))
	defer idmsa.Close()

	setupWebAuthEndpoints(t, idmsa.URL, idmsa.URL, idmsa.URL)

	raw := WebAuthBegin("user@icloud.com", "pw", true)
	var res WebAuthResult
	_ = json.Unmarshal([]byte(raw), &res)
	if res.Success || res.ErrorCode != ErrCodeWebAuthRequired {
		t.Fatalf("expected WEB_AUTH_REQUIRED, got %+v", res)
	}
}

func TestWebAuthSMSFlow(t *testing.T) {
	var requestedPhone int
	var verifiedPhone int

	idmsa := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/appleauth/auth/signin/init":
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"iteration": 100,
				"salt":      base64.StdEncoding.EncodeToString([]byte("0123456789abcdef")),
				"protocol":  "s2k",
				"b":         base64.StdEncoding.EncodeToString(big.NewInt(55555).Bytes()),
				"c":         "c-sms",
			})
		case "/appleauth/auth/signin/complete":
			w.Header().Set("scnt", "scnt-sms")
			w.Header().Set("X-Apple-ID-Session-Id", "sess-sms")
			w.WriteHeader(http.StatusConflict)
		case "/appleauth/auth":
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"trustedPhoneNumbers": []map[string]interface{}{
					{"id": 2, "numberWithDialCode": "+1 (•••) •••-4321"},
				},
				"noTrustedDevices": true,
			})
		case "/appleauth/auth/verify/phone":
			var body struct {
				PhoneNumber struct {
					ID int `json:"id"`
				} `json:"phoneNumber"`
			}
			_ = json.NewDecoder(r.Body).Decode(&body)
			requestedPhone = body.PhoneNumber.ID
			w.WriteHeader(http.StatusOK)
		case "/appleauth/auth/verify/phone/securitycode":
			var body struct {
				PhoneNumber struct {
					ID int `json:"id"`
				} `json:"phoneNumber"`
			}
			_ = json.NewDecoder(r.Body).Decode(&body)
			verifiedPhone = body.PhoneNumber.ID
			w.WriteHeader(http.StatusNoContent)
		case "/appleauth/auth/2sv/trust":
			w.Header().Set("X-Apple-Session-Token", "tok-sms")
			w.Header().Set("X-Apple-Twosv-Trust-Token", "trust-sms")
			w.WriteHeader(http.StatusNoContent)
		}
	}))
	defer idmsa.Close()

	setup := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		http.SetCookie(w, &http.Cookie{Name: "X-APPLE-WEBAUTH-TOKEN", Value: "tok-sms"})
		http.SetCookie(w, &http.Cookie{Name: "X-APPLE-WEBAUTH-PCS-CloudKit", Value: "pcs-sms"})
		_, _ = w.Write([]byte(`{"dsInfo":{"dsid":"777"},"webservices":{"ckdatabasews":{"url":"https://p1-ckdatabasews.icloud.com"}}}`))
	}))
	defer setup.Close()

	setupWebAuthEndpoints(t, idmsa.URL, setup.URL, setup.URL)

	rawBegin := WebAuthBegin("sms@icloud.com", "pw", false)
	var beginRes WebAuthResult
	_ = json.Unmarshal([]byte(rawBegin), &beginRes)
	if !beginRes.Success || !beginRes.SMSOnly {
		t.Fatalf("expected SMSOnly NEED_CODE, got %+v", beginRes)
	}

	rawReq := WebAuthRequestSMS(2)
	var reqRes WebAuthResult
	_ = json.Unmarshal([]byte(rawReq), &reqRes)
	if !reqRes.Success || requestedPhone != 2 {
		t.Fatalf("expected SMS request ok for phone 2, got %+v phone=%d", reqRes, requestedPhone)
	}

	rawVerify := WebAuthVerifyCode("654321", true, 2)
	var verifyRes WebAuthResult
	_ = json.Unmarshal([]byte(rawVerify), &verifyRes)
	if !verifyRes.Success || verifyRes.State != WebAuthStateDone || verifiedPhone != 2 {
		t.Fatalf("expected SMS verify DONE, got %+v phone=%d", verifyRes, verifiedPhone)
	}
}

func TestWebAuthSMSCooldownReturnsRateLimited(t *testing.T) {
	idmsa := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/appleauth/auth/signin/init":
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"iteration": 100,
				"salt":      base64.StdEncoding.EncodeToString([]byte("0123456789abcdef")),
				"protocol":  "s2k",
				"b":         base64.StdEncoding.EncodeToString(big.NewInt(55555).Bytes()),
				"c":         "c-cool",
			})
		case "/appleauth/auth/signin/complete":
			w.Header().Set("scnt", "scnt-cool")
			w.Header().Set("X-Apple-ID-Session-Id", "sess-cool")
			w.WriteHeader(http.StatusConflict)
		case "/appleauth/auth":
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"trustedPhoneNumbers": []map[string]interface{}{
					{"id": 1, "numberWithDialCode": "+86 ••• •••• 1111"},
					{"id": 2, "numberWithDialCode": "+86 ••• •••• 2222"},
				},
				"noTrustedDevices": true,
			})
		case "/appleauth/auth/verify/phone":
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte(`{
				"phoneNumber": {"id": 2},
				"securityCode": {"securityCodeCooldown": true, "tooManyCodesSent": false}
			}`))
		}
	}))
	defer idmsa.Close()

	setupWebAuthEndpoints(t, idmsa.URL, idmsa.URL, idmsa.URL)

	_ = WebAuthBegin("cool@icloud.com", "pw", true)
	rawReq := WebAuthRequestSMS(2)
	var reqRes WebAuthResult
	_ = json.Unmarshal([]byte(rawReq), &reqRes)
	if reqRes.Success || reqRes.ErrorCode != ErrCodeRateLimited {
		t.Fatalf("expected RATE_LIMITED on cooldown 200 body, got %+v", reqRes)
	}
}

func TestLogoutSessionCallsServerAndClearsGlobal(t *testing.T) {
	var called bool
	var gotTrustBrowsers string
	var gotAllBrowsers string
	var gotCookie string

	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/setup/ws/1/logout" {
			called = true
			gotTrustBrowsers = r.URL.Query().Get("trustBrowsers")
			gotAllBrowsers = r.URL.Query().Get("allBrowsers")
			gotCookie = r.Header.Get("Cookie")
			w.WriteHeader(http.StatusOK)
			return
		}
		w.WriteHeader(http.StatusNotFound)
	}))
	defer srv.Close()

	s, err := NewSession("X-APPLE-WEBAUTH-TOKEN=tok-123; X-APPLE-WEBAUTH-HSA-TRUST=hsa-456", true)
	if err != nil {
		t.Fatalf("NewSession: %v", err)
	}
	s.BaseURL = srv.URL
	installSessionForTest(t, s)

	raw := LogoutSession("", true)
	var res ResultBase
	if err := json.Unmarshal([]byte(raw), &res); err != nil {
		t.Fatalf("unmarshal: %v", err)
	}
	if !res.Success {
		t.Fatalf("expected logout success, got %+v", res)
	}
	if !called {
		t.Fatalf("expected /setup/ws/1/logout to be called")
	}
	if gotTrustBrowsers != "false" || gotAllBrowsers != "false" {
		t.Fatalf("expected trustBrowsers=false&allBrowsers=false, got %q / %q", gotTrustBrowsers, gotAllBrowsers)
	}
	if !strings.Contains(gotCookie, "X-APPLE-WEBAUTH-TOKEN=tok-123") {
		t.Fatalf("expected auth cookie in logout request, got %q", gotCookie)
	}
	if GetSession() != nil {
		t.Fatalf("expected global currentSession to be nil after LogoutSession")
	}
}
