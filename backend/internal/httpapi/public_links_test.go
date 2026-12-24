package httpapi

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestAssetLinks(t *testing.T) {
	t.Run("404 when no fingerprint configured", func(t *testing.T) {
		srv := httptest.NewServer(NewRouter(Deps{}))
		defer srv.Close()
		resp, err := http.Get(srv.URL + "/.well-known/assetlinks.json")
		if err != nil {
			t.Fatal(err)
		}
		defer resp.Body.Close()
		if resp.StatusCode != http.StatusNotFound {
			t.Fatalf("status = %d, want 404", resp.StatusCode)
		}
	})

	t.Run("serves configured fingerprints", func(t *testing.T) {
		fp := "AA:BB:CC:DD"
		srv := httptest.NewServer(NewRouter(Deps{
			AndroidPackageName: "com.parivaarpay.app",
			AndroidCertSHA256:  []string{fp},
		}))
		defer srv.Close()
		resp, err := http.Get(srv.URL + "/.well-known/assetlinks.json")
		if err != nil {
			t.Fatal(err)
		}
		defer resp.Body.Close()
		if resp.StatusCode != http.StatusOK {
			t.Fatalf("status = %d, want 200", resp.StatusCode)
		}
		var got []assetLinkEntry
		if err := json.NewDecoder(resp.Body).Decode(&got); err != nil {
			t.Fatal(err)
		}
		if len(got) != 1 || len(got[0].Target.SHA256CertList) != 1 || got[0].Target.SHA256CertList[0] != fp {
			t.Fatalf("unexpected assetlinks body: %+v", got)
		}
		if got[0].Target.PackageName != "com.parivaarpay.app" || got[0].Target.Namespace != "android_app" {
			t.Fatalf("unexpected target: %+v", got[0].Target)
		}
	})
}

func TestInviteLanding(t *testing.T) {
	srv := httptest.NewServer(NewRouter(Deps{BaseURL: "https://api.example.test"}))
	defer srv.Close()

	resp, err := http.Get(srv.URL + "/i/AbCdEfGh_jKlMnOpQrStUv")
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", resp.StatusCode)
	}
	if ct := resp.Header.Get("Content-Type"); !strings.HasPrefix(ct, "text/html") {
		t.Fatalf("content-type = %q, want text/html", ct)
	}

	bad, err := http.Get(srv.URL + "/i/short")
	if err != nil {
		t.Fatal(err)
	}
	defer bad.Body.Close()
	if bad.StatusCode != http.StatusNotFound {
		t.Fatalf("invalid token status = %d, want 404", bad.StatusCode)
	}
}
