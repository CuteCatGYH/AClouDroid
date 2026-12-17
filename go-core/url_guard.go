package icloudcore

import (
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
)

const (
	maxDriveIconBytes    int64 = 16 * 1024 * 1024
	maxErrorResponseBody int64 = 1024 * 1024
	maxRedirectHops            = 5
)

var trustedAppleDomainSuffixes = []string{
	"icloud.com",
	"icloud.com.cn",
	"icloud-content.com",
	"icloud-content.com.cn",
	"apple.com",
	"mzstatic.com",
}

var cookieBearingAppleSuffixes = []string{
	"icloud.com",
	"icloud.com.cn",
}

func normalizeURLHost(host string) string {
	return strings.TrimSuffix(strings.ToLower(strings.TrimSpace(host)), ".")
}

func hostMatchesSuffixes(host string, suffixes []string) bool {
	h := normalizeURLHost(host)
	if h == "" {
		return false
	}
	for _, sfx := range suffixes {
		if h == sfx || strings.HasSuffix(h, "."+sfx) {
			return true
		}
	}
	return false
}

func isTrustedAppleHost(host string) bool {
	return hostMatchesSuffixes(host, trustedAppleDomainSuffixes)
}

func isCookieBearingAppleHost(host string) bool {
	return hostMatchesSuffixes(host, cookieBearingAppleSuffixes)
}

func collectAllowedHosts(baseURLs ...string) map[string]bool {
	hosts := make(map[string]bool)
	for _, raw := range baseURLs {
		raw = strings.TrimSpace(raw)
		if raw == "" {
			continue
		}
		if u, err := url.Parse(raw); err == nil {
			if h := normalizeURLHost(u.Hostname()); h != "" {
				hosts[h] = true
			}
		}
	}
	return hosts
}

// validateAppleURL enforces HTTPS + trusted Apple/iCloud domain suffix (without userinfo),
// while permitting URLs whose host matches any explicitly configured endpoint in extraBaseURLs
// (so mock httptest endpoints on Session work cleanly in unit tests).
func validateAppleURL(rawURL string, extraBaseURLs ...string) (*url.URL, error) {
	u, err := url.Parse(strings.TrimSpace(rawURL))
	if err != nil || u.Host == "" || u.Hostname() == "" {
		return nil, errors.New("invalid URL")
	}
	if u.User != nil {
		return nil, errors.New("URL userinfo is not permitted")
	}
	host := normalizeURLHost(u.Hostname())
	extraHosts := collectAllowedHosts(extraBaseURLs...)
	if extraHosts[host] {
		return u, nil
	}
	if !strings.EqualFold(u.Scheme, "https") {
		return nil, fmt.Errorf("non-HTTPS scheme %q rejected", u.Scheme)
	}
	if !isTrustedAppleHost(host) {
		return nil, fmt.Errorf("untrusted host %q rejected", host)
	}
	return u, nil
}

func (s *Session) sessionEndpointHosts() map[string]bool {
	if s == nil {
		return nil
	}
	s.mu.RLock()
	baseURL := s.BaseURL
	ckURL := s.CKDatabaseURL
	driveURL := s.DrivewsURL
	calURL := s.CalendarwsURL
	contactsURL := s.ContactswsURL
	photosUploadURL := s.PhotosUploadURL
	accountInfo := s.AccountInfoJSON
	s.mu.RUnlock()

	docsURL := docsEndpointFromAccountInfo(accountInfo)
	return collectAllowedHosts(baseURL, ckURL, driveURL, calURL, contactsURL, photosUploadURL, docsURL)
}

func (s *Session) shouldAttachSessionCookies(u *url.URL) bool {
	if u == nil || u.User != nil {
		return false
	}
	host := normalizeURLHost(u.Hostname())
	if strings.EqualFold(u.Scheme, "https") && isCookieBearingAppleHost(host) {
		return true
	}
	return s.sessionEndpointHosts()[host]
}

func (s *Session) hardenedCheckRedirect(req *http.Request, via []*http.Request) error {
	if len(via) >= maxRedirectHops {
		return fmt.Errorf("stopped after %d redirects", maxRedirectHops)
	}
	if req.URL == nil || req.URL.User != nil {
		return errors.New("blocked redirect with userinfo")
	}
	prev := via[len(via)-1]
	if strings.EqualFold(prev.URL.Scheme, "https") && !strings.EqualFold(req.URL.Scheme, "https") {
		return fmt.Errorf("blocked https->http downgrade redirect to %s", req.URL.Hostname())
	}

	targetHost := normalizeURLHost(req.URL.Hostname())
	prevHost := normalizeURLHost(prev.URL.Hostname())
	sessionHosts := s.sessionEndpointHosts()
	sameTestHost := targetHost != "" && targetHost == prevHost && sessionHosts[targetHost]

	if !sameTestHost && (!strings.EqualFold(req.URL.Scheme, "https") || !isTrustedAppleHost(targetHost)) {
		return fmt.Errorf("blocked redirect to untrusted target %q", targetHost)
	}

	if !s.shouldAttachSessionCookies(req.URL) {
		req.Header.Del("Cookie")
		req.Header.Del("Origin")
		req.Header.Del("Referer")
	}
	return nil
}

// hardenedCDNCheckRedirect guards signed CDN / upload redirects without sending session cookies.
func hardenedCDNCheckRedirect(req *http.Request, via []*http.Request) error {
	if len(via) >= maxRedirectHops {
		return fmt.Errorf("stopped after %d redirects", maxRedirectHops)
	}
	if req.URL == nil || req.URL.User != nil {
		return errors.New("blocked redirect with userinfo")
	}
	prev := via[len(via)-1]
	if strings.EqualFold(prev.URL.Scheme, "https") && !strings.EqualFold(req.URL.Scheme, "https") {
		return fmt.Errorf("blocked https->http downgrade redirect to %s", req.URL.Hostname())
	}
	targetHost := normalizeURLHost(req.URL.Hostname())
	prevHost := normalizeURLHost(prev.URL.Hostname())
	sameHostRedirect := targetHost != "" && targetHost == prevHost
	if !sameHostRedirect && (!strings.EqualFold(req.URL.Scheme, "https") || !isTrustedAppleHost(targetHost)) {
		return fmt.Errorf("blocked redirect to untrusted target %q", targetHost)
	}
	req.Header.Del("Cookie")
	req.Header.Del("Origin")
	req.Header.Del("Referer")
	return nil
}

func readBoundedBody(r io.Reader, limit int64) ([]byte, error) {
	if r == nil || limit <= 0 {
		return nil, nil
	}
	return io.ReadAll(io.LimitReader(r, limit))
}
