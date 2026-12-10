package icloudcore

import (
	"bytes"
	"crypto/tls"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"net/http/cookiejar"
	"strings"
	"sync"
	"time"
)

const (
	// Public Apple iCloud web OAuth client / widget key used by icloud.com & icloud.com.cn.
	icloudWebWidgetKey = "d39ba9916b7251055b22c7f910e2ea796ee65e98b2ddecea8f5dde8d9d1a815d"
	defaultIDMSABase   = "https://idmsa.apple.com"
)

// Package-level endpoints overridden only by tests.
var (
	webAuthIDMSABase = defaultIDMSABase
	webAuthCNSetup   = ChinaMainlandBaseURL
	webAuthGlobSetup = GlobalBaseURL
)

// WebAuthState values reported to Kotlin.
const (
	WebAuthStateDone     = "DONE"
	WebAuthStateNeedCode = "NEED_CODE"
)

// TrustedPhone describes a trusted SMS phone number returned by Apple 2FA options.
type TrustedPhone struct {
	ID                int    `json:"id"`
	NumberWithDialCode string `json:"numberWithDialCode"`
	ObfuscatedNumber  string `json:"obfuscatedNumber,omitempty"`
	PushMode          string `json:"pushMode,omitempty"`
}

// WebAuthResult is returned as JSON by WebAuthBegin / WebAuthVerifyCode / WebAuthRequestSMS / WebAuthResendDeviceCode.
type WebAuthResult struct {
	ResultBase
	State         string         `json:"state,omitempty"`
	SMSOnly       bool           `json:"smsOnly,omitempty"`
	TrustedPhones []TrustedPhone `json:"trustedPhones,omitempty"`

	// Populated when State == DONE:
	CookieString  string `json:"cookieString,omitempty"`
	DSID          string `json:"dsid,omitempty"`
	CKDatabaseURL string `json:"ckDatabaseUrl,omitempty"`
	DrivewsURL    string `json:"drivewsUrl,omitempty"`
	CalendarwsURL string `json:"calendarwsUrl,omitempty"`
	ContactswsURL string `json:"contactswsUrl,omitempty"`
	IsChina       bool   `json:"isChina"`
	HasHsaTrust   bool   `json:"hasHsaTrust,omitempty"`
}

type webLoginFlow struct {
	client          *http.Client
	appleID         string
	isChinaMainland bool
	frameID         string
	scnt            string
	sessionID       string
	sessionToken    string
	trustToken      string
	trustedPhones   []TrustedPhone
	smsOnly         bool
}

var (
	webAuthMu      sync.Mutex
	webAuthPending *webLoginFlow
)

// WebAuthBegin starts a direct (non-WebView) iCloud web sign-in using Apple IDMS SRP-6a.
// Always requests persistent login (`isRememberMeEnabled=true`, `rememberMe=true`, `extended_login=true`).
// If Apple requires 2FA, returns State="NEED_CODE" and keeps the intermediate flow in memory.
// If Apple requires a web-only challenge/captcha/Passkey, returns ErrorCode="WEB_AUTH_REQUIRED".
func WebAuthBegin(appleID string, password string, isChinaMainland bool) string {
	webAuthMu.Lock()
	defer webAuthMu.Unlock()

	webAuthPending = nil

	appleID = strings.TrimSpace(appleID)
	if appleID == "" || password == "" {
		return marshalJSON(WebAuthResult{
			ResultBase: failBase(ErrCodeInvalidCredentials, 0, "Apple ID and password are required"),
			IsChina:    isChinaMainland,
		})
	}

	jar, _ := cookiejar.New(nil)
	flow := &webLoginFlow{
		client: &http.Client{
			Jar:     jar,
			Timeout: 30 * time.Second,
			Transport: &http.Transport{
				TLSClientConfig: &tls.Config{InsecureSkipVerify: false},
			},
		},
		appleID:         appleID,
		isChinaMainland: isChinaMainland,
		frameID:         generateClientID(),
	}

	res := flow.begin(password)
	if res.Success && res.State == WebAuthStateNeedCode {
		webAuthPending = flow
	}
	return marshalJSON(res)
}

// WebAuthVerifyCode submits a 6-digit 2FA verification code (trusted device or SMS),
// automatically calls /appleauth/auth/2sv/trust ("trust this browser"), and exchanges
// the tokens via /setup/ws/1/accountLogin for a complete iCloud Web session.
func WebAuthVerifyCode(code string, isSMS bool, phoneID int) string {
	webAuthMu.Lock()
	defer webAuthMu.Unlock()

	flow := webAuthPending
	if flow == nil {
		return marshalJSON(WebAuthResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "No pending sign-in session. Please sign in again."),
		})
	}

	cleanCode := strings.TrimSpace(code)
	if len(cleanCode) != 6 {
		return marshalJSON(WebAuthResult{
			ResultBase:    failBase(ErrCodeInvalidCode, 0, "Verification code must be 6 digits"),
			State:         WebAuthStateNeedCode,
			SMSOnly:       flow.smsOnly,
			TrustedPhones: flow.trustedPhones,
			IsChina:       flow.isChinaMainland,
		})
	}

	res := flow.verifyCode(cleanCode, isSMS, phoneID)
	if res.Success && res.State == WebAuthStateDone {
		webAuthPending = nil
	} else if res.ErrorCode == ErrCodeAuthExpired || res.ErrorCode == ErrCodeWebAuthRequired {
		webAuthPending = nil
	}
	return marshalJSON(res)
}

// WebAuthRequestSMS triggers an SMS verification code to the selected trusted phone ID.
func WebAuthRequestSMS(phoneID int) string {
	webAuthMu.Lock()
	defer webAuthMu.Unlock()

	flow := webAuthPending
	if flow == nil {
		return marshalJSON(WebAuthResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "No pending sign-in session. Please sign in again."),
		})
	}

	if phoneID <= 0 && len(flow.trustedPhones) > 0 {
		phoneID = flow.trustedPhones[0].ID
	}
	if phoneID <= 0 {
		return marshalJSON(WebAuthResult{
			ResultBase:    failBase(ErrCodeUnknown, 0, "No trusted phone number available for SMS"),
			State:         WebAuthStateNeedCode,
			SMSOnly:       flow.smsOnly,
			TrustedPhones: flow.trustedPhones,
			IsChina:       flow.isChinaMainland,
		})
	}

	res := flow.requestSMS(phoneID)
	return marshalJSON(res)
}

// WebAuthResendDeviceCode requests a new 6-digit push notification to trusted Apple devices.
func WebAuthResendDeviceCode() string {
	webAuthMu.Lock()
	defer webAuthMu.Unlock()

	flow := webAuthPending
	if flow == nil {
		return marshalJSON(WebAuthResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "No pending sign-in session. Please sign in again."),
		})
	}

	res := flow.resendDeviceCode()
	return marshalJSON(res)
}

// WebAuthCancel discards any in-progress non-WebView login state.
func WebAuthCancel() {
	webAuthMu.Lock()
	defer webAuthMu.Unlock()
	webAuthPending = nil
}

func (f *webLoginFlow) redirectURI() string {
	if f.isChinaMainland {
		return ChinaMainlandOrigin
	}
	return GlobalOrigin
}

func (f *webLoginFlow) idmsaHeaders(req *http.Request, hasBody bool) {
	req.Header.Set("User-Agent", DefaultUserAgent)
	req.Header.Set("Accept", "application/json")
	if hasBody {
		req.Header.Set("Content-Type", "application/json")
	}
	req.Header.Set("Origin", webAuthIDMSABase)
	req.Header.Set("Referer", webAuthIDMSABase+"/")
	req.Header.Set("X-Apple-Widget-Key", icloudWebWidgetKey)
	req.Header.Set("X-Apple-OAuth-Client-Id", icloudWebWidgetKey)
	req.Header.Set("X-Apple-OAuth-Client-Type", "firstPartyAuth")
	req.Header.Set("X-Apple-OAuth-Redirect-URI", f.redirectURI())
	req.Header.Set("X-Apple-OAuth-Require-Grant-Code", "true")
	req.Header.Set("X-Apple-OAuth-Response-Mode", "web_message")
	req.Header.Set("X-Apple-OAuth-Response-Type", "code")
	req.Header.Set("X-Apple-Frame-Id", f.frameID)
	req.Header.Set("X-Requested-With", "XMLHttpRequest")
	if f.scnt != "" {
		req.Header.Set("scnt", f.scnt)
	}
	if f.sessionID != "" {
		req.Header.Set("X-Apple-ID-Session-Id", f.sessionID)
	}
}

func (f *webLoginFlow) captureAuthHeaders(resp *http.Response) {
	if v := resp.Header.Get("scnt"); v != "" {
		f.scnt = v
	}
	if v := resp.Header.Get("X-Apple-ID-Session-Id"); v != "" {
		f.sessionID = v
	}
	if v := resp.Header.Get("X-Apple-Session-Token"); v != "" {
		f.sessionToken = v
	}
	if v := resp.Header.Get("X-Apple-Twosv-Trust-Token"); v != "" {
		f.trustToken = v
	}
}

func (f *webLoginFlow) doIDMSA(method, path string, payload interface{}) (int, http.Header, []byte, error) {
	var bodyReader io.Reader
	hasBody := payload != nil
	if hasBody {
		b, err := json.Marshal(payload)
		if err != nil {
			return 0, nil, nil, err
		}
		bodyReader = bytes.NewReader(b)
	}
	req, err := http.NewRequest(method, webAuthIDMSABase+path, bodyReader)
	if err != nil {
		return 0, nil, nil, err
	}
	f.idmsaHeaders(req, hasBody)

	resp, err := f.client.Do(req)
	if err != nil {
		log.Printf("[WebAuth] %s %s -> net err: %v", method, path, err)
		return 0, nil, nil, err
	}
	defer resp.Body.Close()

	f.captureAuthHeaders(resp)
	body, err := io.ReadAll(resp.Body)
	log.Printf("[WebAuth] %s %s -> HTTP %d (body=%dB, scnt=%v, sid=%v)",
		method, path, resp.StatusCode, len(body), f.scnt != "", f.sessionID != "")
	if err != nil {
		return resp.StatusCode, resp.Header, nil, err
	}
	return resp.StatusCode, resp.Header, body, nil
}

// isChallengeGate detects anti-bot / proof-of-work / CAPTCHA / Passkey gates returned by Apple.
// We never attempt to compute or bypass these gates; we surface WEB_AUTH_REQUIRED so the user
// can complete Apple's official flow in the visible WebView.
func isChallengeGate(status int, headers http.Header, body []byte) bool {
	if headers != nil {
		if headers.Get("X-Apple-HC-Bits") != "" || headers.Get("X-Apple-HC-Challenge") != "" {
			return true
		}
	}
	if status == http.StatusForbidden {
		return true
	}
	lower := strings.ToLower(string(body))
	if strings.Contains(lower, "captcha") ||
		strings.Contains(lower, "hashcash") ||
		strings.Contains(lower, "passkey") {
		return true
	}
	return false
}

type idmsaServiceError struct {
	Code    string `json:"code"`
	Message string `json:"message"`
}

type idmsaErrorBody struct {
	ServiceErrors []idmsaServiceError `json:"serviceErrors"`
	ServiceError  *idmsaServiceError  `json:"service_errors"`
}

func parseIDMSAError(status int, headers http.Header, body []byte) (string, string) {
	if isChallengeGate(status, headers, body) {
		return ErrCodeWebAuthRequired, "Apple requires interactive web verification. Please switch to Web Login."
	}

	var parsed idmsaErrorBody
	_ = json.Unmarshal(body, &parsed)

	var firstCode, firstMsg string
	if len(parsed.ServiceErrors) > 0 {
		firstCode = strings.TrimSpace(parsed.ServiceErrors[0].Code)
		firstMsg = strings.TrimSpace(parsed.ServiceErrors[0].Message)
	}

	switch firstCode {
	case "-20101", "-22406":
		return ErrCodeInvalidCredentials, fallbackStr(firstMsg, "Incorrect Apple ID or password.")
	case "-21669", "-21667":
		return ErrCodeInvalidCode, fallbackStr(firstMsg, "Incorrect or expired verification code.")
	case "-20209", "-20751":
		return ErrCodeAccountLocked, fallbackStr(firstMsg, "This Apple Account has been locked or disabled.")
	case "-28248", "-22938":
		return ErrCodeWebAuthRequired, fallbackStr(firstMsg, "Apple requires interactive web verification.")
	}

	if status == http.StatusUnauthorized {
		return ErrCodeInvalidCredentials, fallbackStr(firstMsg, "Incorrect Apple ID or password.")
	}
	if status == http.StatusBadRequest && firstMsg != "" {
		return ErrCodeUnknown, firstMsg
	}
	if status == http.StatusTooManyRequests {
		return ErrCodeRateLimited, fallbackStr(firstMsg, "Too many attempts. Please try again later.")
	}
	if status == http.StatusPreconditionFailed || status == http.StatusForbidden {
		return ErrCodeWebAuthRequired, fallbackStr(firstMsg, "Apple requires interactive web verification.")
	}

	msg := firstMsg
	if msg == "" {
		preview := strings.TrimSpace(string(body))
		if len(preview) > 160 {
			preview = preview[:160] + "..."
		}
		if preview != "" {
			msg = fmt.Sprintf("HTTP %d: %s", status, preview)
		} else {
			msg = fmt.Sprintf("HTTP %d", status)
		}
	}
	return ClassifyHTTPStatus(status), msg
}

func fallbackStr(val, def string) string {
	if strings.TrimSpace(val) != "" {
		return val
	}
	return def
}

func (f *webLoginFlow) begin(password string) WebAuthResult {
	srp, err := newWebSRPClient()
	if err != nil {
		return WebAuthResult{
			ResultBase: failBase(ErrCodeUnknown, 0, fmt.Sprintf("SRP init failed: %v", err)),
			IsChina:    f.isChinaMainland,
		}
	}

	// Step 1: POST /appleauth/auth/signin/init
	initPayload := map[string]interface{}{
		"a":           base64.StdEncoding.EncodeToString(srp.aPub),
		"accountName": f.appleID,
		"protocols":   []string{"s2k", "s2k_fo"},
	}
	status, headers, body, err := f.doIDMSA(http.MethodPost, "/appleauth/auth/signin/init", initPayload)
	if err != nil {
		return WebAuthResult{
			ResultBase: failBase(ClassifyNetErr(err), 0, err.Error()),
			IsChina:    f.isChinaMainland,
		}
	}
	if isChallengeGate(status, headers, body) {
		return WebAuthResult{
			ResultBase: failBase(ErrCodeWebAuthRequired, status, "Apple requires interactive web verification."),
			IsChina:    f.isChinaMainland,
		}
	}
	if status != http.StatusOK {
		code, msg := parseIDMSAError(status, headers, body)
		return WebAuthResult{
			ResultBase: failBase(code, status, msg),
			IsChina:    f.isChinaMainland,
		}
	}

	var initResp struct {
		Iteration int    `json:"iteration"`
		Salt      string `json:"salt"`
		Protocol  string `json:"protocol"`
		B         string `json:"b"`
		C         string `json:"c"`
	}
	if err := json.Unmarshal(body, &initResp); err != nil {
		return WebAuthResult{
			ResultBase: failBase(ErrCodeParse, status, fmt.Sprintf("Failed to parse SRP init response: %v", err)),
			IsChina:    f.isChinaMainland,
		}
	}
	if initResp.Salt == "" || initResp.B == "" || initResp.C == "" || initResp.Iteration <= 0 {
		return WebAuthResult{
			ResultBase: failBase(ErrCodeWebAuthRequired, status, "Incomplete SRP challenge from Apple; please use Web Login."),
			IsChina:    f.isChinaMainland,
		}
	}

	saltBytes, err := base64.StdEncoding.DecodeString(initResp.Salt)
	if err != nil {
		return WebAuthResult{
			ResultBase: failBase(ErrCodeParse, status, "Invalid SRP salt encoding"),
			IsChina:    f.isChinaMainland,
		}
	}
	bBytes, err := base64.StdEncoding.DecodeString(initResp.B)
	if err != nil {
		return WebAuthResult{
			ResultBase: failBase(ErrCodeParse, status, "Invalid SRP B encoding"),
			IsChina:    f.isChinaMainland,
		}
	}

	pwKey := deriveWebSRPPasswordKey(password, initResp.Protocol, saltBytes, initResp.Iteration)
	proof, err := srp.process(f.appleID, pwKey, saltBytes, bBytes)
	// Wipe derived password key bytes immediately.
	for i := range pwKey {
		pwKey[i] = 0
	}
	if err != nil {
		return WebAuthResult{
			ResultBase: failBase(ErrCodeUnknown, 0, fmt.Sprintf("SRP proof failed: %v", err)),
			IsChina:    f.isChinaMainland,
		}
	}

	// Step 2: POST /appleauth/auth/signin/complete?isRememberMeEnabled=true
	completePayload := map[string]interface{}{
		"accountName": f.appleID,
		"rememberMe":  true,
		"trustTokens": []string{},
		"m1":          base64.StdEncoding.EncodeToString(proof.M1),
		"c":           initResp.C,
		"m2":          base64.StdEncoding.EncodeToString(proof.M2),
	}
	status, headers, body, err = f.doIDMSA(http.MethodPost, "/appleauth/auth/signin/complete?isRememberMeEnabled=true", completePayload)
	if err != nil {
		return WebAuthResult{
			ResultBase: failBase(ClassifyNetErr(err), 0, err.Error()),
			IsChina:    f.isChinaMainland,
		}
	}

	if status == http.StatusConflict {
		// 409 = 2FA required. First fetch auth options (trusted phone numbers / device count),
		// then actively trigger a trusted-device 6-digit push unless account has no trusted devices.
		f.fetchAuthOptions()
		if !f.smsOnly {
			_, _, _, _ = f.triggerTrustedDevicePush()
		}
		return WebAuthResult{
			ResultBase:    okBase(),
			State:         WebAuthStateNeedCode,
			SMSOnly:       f.smsOnly,
			TrustedPhones: f.trustedPhones,
			IsChina:       f.isChinaMainland,
		}
	}

	if status != http.StatusOK {
		code, msg := parseIDMSAError(status, headers, body)
		return WebAuthResult{
			ResultBase: failBase(code, status, msg),
			IsChina:    f.isChinaMainland,
		}
	}

	// Signed in directly without 2FA.
	return f.completeAccountLogin()
}

func (f *webLoginFlow) fetchAuthOptions() {
	status, _, body, err := f.doIDMSA(http.MethodGet, "/appleauth/auth", nil)
	if err != nil || status != http.StatusOK {
		return
	}
	f.parseAuthOptionsBody(body)
}

func (f *webLoginFlow) parseAuthOptionsBody(body []byte) {
	if len(body) == 0 {
		return
	}
	type rawPhone struct {
		ID                 int    `json:"id"`
		NumberWithDialCode string `json:"numberWithDialCode"`
		ObfuscatedNumber   string `json:"obfuscatedNumber"`
		PushMode           string `json:"pushMode"`
	}
	var opts struct {
		TrustedPhoneNumbers     []rawPhone `json:"trustedPhoneNumbers"`
		NoTrustedDevices        bool       `json:"noTrustedDevices"`
		TrustedDeviceCount      *int       `json:"trustedDeviceCount"`
		PhoneNumberVerification *struct {
			TrustedPhoneNumbers []rawPhone `json:"trustedPhoneNumbers"`
		} `json:"phoneNumberVerification"`
		Direct *struct {
			TrustedPhoneNumbers []rawPhone `json:"trustedPhoneNumbers"`
			NoTrustedDevices    bool       `json:"noTrustedDevices"`
		} `json:"direct"`
	}
	if err := json.Unmarshal(body, &opts); err != nil {
		return
	}

	rawList := opts.TrustedPhoneNumbers
	if len(rawList) == 0 && opts.PhoneNumberVerification != nil {
		rawList = opts.PhoneNumberVerification.TrustedPhoneNumbers
	}
	if len(rawList) == 0 && opts.Direct != nil {
		rawList = opts.Direct.TrustedPhoneNumbers
	}

	if len(rawList) > 0 {
		phones := make([]TrustedPhone, 0, len(rawList))
		for _, p := range rawList {
			if p.ID <= 0 {
				continue
			}
			phones = append(phones, TrustedPhone{
				ID:                 p.ID,
				NumberWithDialCode: p.NumberWithDialCode,
				ObfuscatedNumber:   p.ObfuscatedNumber,
				PushMode:           p.PushMode,
			})
		}
		if len(phones) > 0 {
			f.trustedPhones = phones
		}
	}

	if opts.NoTrustedDevices || (opts.Direct != nil && opts.Direct.NoTrustedDevices) {
		f.smsOnly = true
	} else if opts.TrustedDeviceCount != nil && *opts.TrustedDeviceCount == 0 {
		f.smsOnly = true
	}
	log.Printf("[WebAuth] parsed auth options: phones=%d smsOnly=%v", len(f.trustedPhones), f.smsOnly)
}

// triggerTrustedDevicePush asks Apple IDMS to push a 6-digit code to trusted Apple devices.
// Apple's web auth uses PUT /appleauth/auth/verify/trusteddevice/securitycode (and historically
// GET /appleauth/auth/verify/trusteddevice). Try PUT first, falling back to GET if 405/404.
func (f *webLoginFlow) triggerTrustedDevicePush() (int, http.Header, []byte, error) {
	status, headers, body, err := f.doIDMSA(http.MethodPut, "/appleauth/auth/verify/trusteddevice/securitycode", map[string]interface{}{})
	if err == nil && (status == http.StatusOK || status == http.StatusAccepted || status == http.StatusNoContent) {
		f.parseAuthOptionsBody(body)
		return status, headers, body, nil
	}
	if err == nil && (status == http.StatusMethodNotAllowed || status == http.StatusNotFound || status == http.StatusBadRequest) {
		status2, headers2, body2, err2 := f.doIDMSA(http.MethodGet, "/appleauth/auth/verify/trusteddevice", nil)
		if err2 == nil && (status2 == http.StatusOK || status2 == http.StatusAccepted || status2 == http.StatusNoContent) {
			f.parseAuthOptionsBody(body2)
		}
		return status2, headers2, body2, err2
	}
	return status, headers, body, err
}

func (f *webLoginFlow) requestSMS(phoneID int) WebAuthResult {
	payload := map[string]interface{}{
		"phoneNumber": map[string]interface{}{
			"id": phoneID,
		},
		"mode": "sms",
	}
	status, headers, body, err := f.doIDMSA(http.MethodPut, "/appleauth/auth/verify/phone", payload)
	if err != nil {
		return WebAuthResult{
			ResultBase:    failBase(ClassifyNetErr(err), 0, err.Error()),
			State:         WebAuthStateNeedCode,
			SMSOnly:       f.smsOnly,
			TrustedPhones: f.trustedPhones,
			IsChina:       f.isChinaMainland,
		}
	}
	if status != http.StatusOK && status != http.StatusAccepted && status != http.StatusNoContent {
		code, msg := parseIDMSAError(status, headers, body)
		return WebAuthResult{
			ResultBase:    failBase(code, status, msg),
			State:         WebAuthStateNeedCode,
			SMSOnly:       f.smsOnly,
			TrustedPhones: f.trustedPhones,
			IsChina:       f.isChinaMainland,
		}
	}

	var smsResp struct {
		PhoneNumber *struct {
			ID int `json:"id"`
		} `json:"phoneNumber"`
		SecurityCode *struct {
			TooManyCodesSent      bool `json:"tooManyCodesSent"`
			TooManyCodesValidated bool `json:"tooManyCodesValidated"`
			SecurityCodeLocked    bool `json:"securityCodeLocked"`
			SecurityCodeCooldown  bool `json:"securityCodeCooldown"`
		} `json:"securityCode"`
	}
	_ = json.Unmarshal(body, &smsResp)

	respPhoneID := 0
	if smsResp.PhoneNumber != nil {
		respPhoneID = smsResp.PhoneNumber.ID
	}
	cooldown := smsResp.SecurityCode != nil && smsResp.SecurityCode.SecurityCodeCooldown
	tooMany := smsResp.SecurityCode != nil && smsResp.SecurityCode.TooManyCodesSent
	locked := smsResp.SecurityCode != nil && smsResp.SecurityCode.SecurityCodeLocked
	log.Printf("[WebAuth] requestSMS reqPhoneId=%d respPhoneId=%d cooldown=%v tooMany=%v locked=%v",
		phoneID, respPhoneID, cooldown, tooMany, locked)

	if cooldown || tooMany || locked {
		return WebAuthResult{
			ResultBase:    failBase(ErrCodeRateLimited, status, "SMS verification is cooling down or rate-limited by Apple."),
			State:         WebAuthStateNeedCode,
			SMSOnly:       f.smsOnly,
			TrustedPhones: f.trustedPhones,
			IsChina:       f.isChinaMainland,
		}
	}

	return WebAuthResult{
		ResultBase:    okBase(),
		State:         WebAuthStateNeedCode,
		SMSOnly:       f.smsOnly,
		TrustedPhones: f.trustedPhones,
		IsChina:       f.isChinaMainland,
	}
}

func (f *webLoginFlow) resendDeviceCode() WebAuthResult {
	status, headers, body, err := f.triggerTrustedDevicePush()
	if err != nil {
		return WebAuthResult{
			ResultBase:    failBase(ClassifyNetErr(err), 0, err.Error()),
			State:         WebAuthStateNeedCode,
			SMSOnly:       f.smsOnly,
			TrustedPhones: f.trustedPhones,
			IsChina:       f.isChinaMainland,
		}
	}
	if status != http.StatusOK && status != http.StatusAccepted && status != http.StatusNoContent {
		code, msg := parseIDMSAError(status, headers, body)
		return WebAuthResult{
			ResultBase:    failBase(code, status, msg),
			State:         WebAuthStateNeedCode,
			SMSOnly:       f.smsOnly,
			TrustedPhones: f.trustedPhones,
			IsChina:       f.isChinaMainland,
		}
	}
	return WebAuthResult{
		ResultBase:    okBase(),
		State:         WebAuthStateNeedCode,
		SMSOnly:       f.smsOnly,
		TrustedPhones: f.trustedPhones,
		IsChina:       f.isChinaMainland,
	}
}

func (f *webLoginFlow) verifyCode(code string, isSMS bool, phoneID int) WebAuthResult {
	var path string
	var payload map[string]interface{}
	if isSMS {
		if phoneID <= 0 && len(f.trustedPhones) > 0 {
			phoneID = f.trustedPhones[0].ID
		}
		path = "/appleauth/auth/verify/phone/securitycode"
		payload = map[string]interface{}{
			"securityCode": map[string]interface{}{"code": code},
			"phoneNumber":  map[string]interface{}{"id": phoneID},
			"mode":         "sms",
		}
	} else {
		path = "/appleauth/auth/verify/trusteddevice/securitycode"
		payload = map[string]interface{}{
			"securityCode": map[string]interface{}{"code": code},
		}
	}

	status, headers, body, err := f.doIDMSA(http.MethodPost, path, payload)
	if err != nil {
		return WebAuthResult{
			ResultBase:    failBase(ClassifyNetErr(err), 0, err.Error()),
			State:         WebAuthStateNeedCode,
			SMSOnly:       f.smsOnly,
			TrustedPhones: f.trustedPhones,
			IsChina:       f.isChinaMainland,
		}
	}
	if status != http.StatusOK && status != http.StatusNoContent {
		errCode, msg := parseIDMSAError(status, headers, body)
		if status == http.StatusBadRequest && errCode == ErrCodeUnknown {
			errCode = ErrCodeInvalidCode
		}
		return WebAuthResult{
			ResultBase:    failBase(errCode, status, msg),
			State:         WebAuthStateNeedCode,
			SMSOnly:       f.smsOnly,
			TrustedPhones: f.trustedPhones,
			IsChina:       f.isChinaMainland,
		}
	}

	// Step 4: Automatically trust this browser ("信任此浏览器") to obtain X-Apple-Twosv-Trust-Token.
	trustStatus, _, _, trustErr := f.doIDMSA(http.MethodGet, "/appleauth/auth/2sv/trust", nil)
	if trustErr != nil {
		return WebAuthResult{
			ResultBase: failBase(ClassifyNetErr(trustErr), 0, fmt.Sprintf("Failed to trust browser: %v", trustErr)),
			IsChina:    f.isChinaMainland,
		}
	}
	if trustStatus != http.StatusOK && trustStatus != http.StatusNoContent {
		return WebAuthResult{
			ResultBase: failBase(ClassifyHTTPStatus(trustStatus), trustStatus, fmt.Sprintf("Trust browser failed: HTTP %d", trustStatus)),
			IsChina:    f.isChinaMainland,
		}
	}

	// Step 5: Exchange sessionToken + trustToken for full iCloud Web cookies & route table.
	return f.completeAccountLogin()
}

func (f *webLoginFlow) completeAccountLogin() WebAuthResult {
	if f.sessionToken == "" {
		return WebAuthResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "Apple did not return X-Apple-Session-Token"),
			IsChina:    f.isChinaMainland,
		}
	}

	sess, res, err := f.doAccountLogin(f.isChinaMainland)
	if err != nil {
		// Automatic cross-region correction: if the user chose CN for a Global account (or vice versa),
		// Apple responds with 421 / region mismatch. Try the alternate setup endpoint automatically.
		altRegion := !f.isChinaMainland
		if altSess, altRes, altErr := f.doAccountLogin(altRegion); altErr == nil && altSess != nil && altRes != nil {
			sess = altSess
			res = altRes
			f.isChinaMainland = altRegion
			err = nil
		}
	}

	if err != nil || sess == nil || res == nil {
		var status int
		var statusErr *accountLoginHTTPError
		if errors.As(err, &statusErr) {
			status = statusErr.status
		}
		code := ErrCodeUnknown
		if status != 0 {
			code = ClassifyHTTPStatus(status)
		} else if err != nil {
			code = ClassifyNetErr(err)
		}
		msg := "accountLogin failed"
		if err != nil {
			msg = err.Error()
		}
		return WebAuthResult{
			ResultBase: failBase(code, status, msg),
			IsChina:    f.isChinaMainland,
		}
	}

	// Install the authenticated session globally so all Go APIs work immediately.
	sessionMu.Lock()
	currentSession = sess
	sessionMu.Unlock()

	cookieStr := sess.BuildCookieHeader()
	hasHsaTrust := sess.HasCookieIgnoreCase("X-APPLE-WEBAUTH-HSA-TRUST")

	return WebAuthResult{
		ResultBase:    okBase(),
		State:         WebAuthStateDone,
		CookieString:  cookieStr,
		DSID:          res.DSID,
		CKDatabaseURL: res.CKDatabaseURL,
		DrivewsURL:    res.DrivewsURL,
		CalendarwsURL: res.CalendarwsURL,
		ContactswsURL: res.ContactswsURL,
		IsChina:       res.IsChina,
		HasHsaTrust:   hasHsaTrust,
	}
}

type accountLoginHTTPError struct {
	status int
	body   string
}

func (e *accountLoginHTTPError) Error() string {
	return fmt.Sprintf("accountLogin HTTP %d: %s", e.status, e.body)
}

func (f *webLoginFlow) doAccountLogin(isChina bool) (*Session, *SessionInitResult, error) {
	sess, err := NewSession("", isChina)
	if err != nil {
		return nil, nil, err
	}
	if isChina {
		sess.BaseURL = webAuthCNSetup
	} else {
		sess.BaseURL = webAuthGlobSetup
	}

	payload := map[string]interface{}{
		"accountCountryCode": "",
		"dsWebAuthToken":     f.sessionToken,
		"extended_login":     true,
	}
	if f.trustToken != "" {
		payload["trustToken"] = f.trustToken
	}

	reqBody, err := json.Marshal(payload)
	if err != nil {
		return nil, nil, err
	}

	loginURL := fmt.Sprintf(
		"%s/setup/ws/1/accountLogin?clientBuildNumber=2422Hotfix23&clientMasteringNumber=2422Hotfix23&clientId=%s",
		sess.BaseURL,
		sess.ClientID,
	)

	req, err := sess.NewRequest(http.MethodPost, loginURL, string(reqBody))
	if err != nil {
		return nil, nil, err
	}

	resp, err := sess.Client.Do(req)
	if err != nil {
		return nil, nil, err
	}
	defer resp.Body.Close()

	sess.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return nil, nil, err
	}
	if resp.StatusCode != http.StatusOK {
		preview := string(bodyBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return nil, nil, &accountLoginHTTPError{status: resp.StatusCode, body: preview}
	}

	// Ensure HSA trust cookie is present if Apple returned it only in the trust token header.
	if f.trustToken != "" && !sess.HasCookieIgnoreCase("X-APPLE-WEBAUTH-HSA-TRUST") {
		sess.mu.Lock()
		sess.CookieMap["X-APPLE-WEBAUTH-HSA-TRUST"] = f.trustToken
		sess.UpdatedCookies = true
		sess.mu.Unlock()
	}

	result, err := sess.handleValidateResponse(bodyBytes, isChina)
	if err != nil {
		return nil, nil, err
	}
	return sess, result, nil
}
