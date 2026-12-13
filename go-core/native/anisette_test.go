package native

import "testing"

func TestValidateAnisetteURL(t *testing.T) {
	allowed := []string{
		"https://new.ani.sidestore.io/",
		"https://anisette.example.com:8443/v1",
		"http://127.0.0.1:6969",
		"http://localhost:6969",
		"http://[::1]:6969",
		"http://192.168.31.10:6969",
		"http://10.0.0.5:6969",
		"http://172.16.5.20:6969",
		"http://macbook.local:6969",
	}
	for _, u := range allowed {
		if err := ValidateAnisetteURL(u); err != nil {
			t.Errorf("expected allowed URL %q, got error: %v", u, err)
		}
	}

	rejected := []string{
		"",
		"http://example.com/anisette",
		"http://8.8.8.8:6969",
		"http://172.32.0.1:6969",
		"file:///etc/passwd",
		"ftp://192.168.1.2/a",
		"javascript:alert(1)",
	}
	for _, u := range rejected {
		if err := ValidateAnisetteURL(u); err == nil {
			t.Errorf("expected rejected URL %q, got nil", u)
		}
	}
}
