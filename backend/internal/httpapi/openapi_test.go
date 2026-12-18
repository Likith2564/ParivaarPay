package httpapi

import (
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"gopkg.in/yaml.v3"
)

// TestOpenAPIContract validates docs/api/openapi.yaml structurally (parseable
// YAML, resolvable local $refs, operation metadata, path parameters) and checks
// that the M1a router surface matches the documented paths/methods.
func TestOpenAPIContract(t *testing.T) {
	path := filepath.Join("..", "..", "..", "docs", "api", "openapi.yaml")
	raw, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read openapi: %v", err)
	}
	var spec map[string]any
	if err := yaml.Unmarshal(raw, &spec); err != nil {
		t.Fatalf("openapi is not valid YAML: %v", err)
	}
	version, _ := spec["openapi"].(string)
	if !strings.HasPrefix(version, "3.0.") && !strings.HasPrefix(version, "3.1.") {
		t.Fatalf("unexpected openapi version %q", version)
	}
	comps, ok := spec["components"].(map[string]any)
	if !ok {
		t.Fatal("missing components")
	}
	for _, k := range []string{"schemas", "responses", "parameters", "headers", "securitySchemes"} {
		if _, ok := comps[k].(map[string]any); !ok {
			t.Fatalf("missing components.%s", k)
		}
	}

	resolve := func(ref string) (any, error) {
		if !strings.HasPrefix(ref, "#/") {
			return nil, fmt.Errorf("non-local ref %q", ref)
		}
		var cur any = spec
		for _, part := range strings.Split(strings.TrimPrefix(ref, "#/"), "/") {
			m, ok := cur.(map[string]any)
			if !ok {
				return nil, fmt.Errorf("ref %q: %q is not an object", ref, part)
			}
			next, ok := m[part]
			if !ok {
				return nil, fmt.Errorf("ref %q: missing key %q", ref, part)
			}
			cur = next
		}
		return cur, nil
	}
	var walkRefs func(v any) error
	walkRefs = func(v any) error {
		switch x := v.(type) {
		case map[string]any:
			for k, child := range x {
				if k == "$ref" {
					s, _ := child.(string)
					if _, err := resolve(s); err != nil {
						return err
					}
					continue
				}
				if err := walkRefs(child); err != nil {
					return err
				}
			}
		case []any:
			for _, child := range x {
				if err := walkRefs(child); err != nil {
					return err
				}
			}
		}
		return nil
	}
	if err := walkRefs(spec); err != nil {
		t.Fatalf("openapi refs: %v", err)
	}

	paths, ok := spec["paths"].(map[string]any)
	if !ok {
		t.Fatal("missing paths")
	}
	expected := map[string][]string{
		"/healthz":                              {"get"},
		"/readyz":                               {"get"},
		"/v1/devices":                           {"post"},
		"/v1/auth/challenge":                    {"post"},
		"/v1/auth/token":                        {"post"},
		"/v1/auth/refresh":                      {"post"},
		"/v1/auth/recovery":                     {"post"},
		"/v1/auth/recovery/{id}/cancel":         {"post"},
		"/v1/families":                          {"post"},
		"/v1/families/me":                       {"get"},
		"/v1/families/me/rules":                 {"patch"},
		"/v1/families/me/admin-transfer":        {"post"},
		"/v1/families/me/admin-transfer/cancel": {"post"},
		"/v1/families/me/delete":                {"post"},
		"/v1/invites":                           {"post"},
		"/v1/invites/{token}/redeem":            {"post"},
		"/v1/members/{id}":                      {"patch", "delete"},
		"/v1/members/{id}/confirm":              {"post"},
		"/v1/members/{id}/verify-admin-pin":     {"post"},
		"/v1/shops":                             {"get", "post"},
		"/v1/shops/{id}":                        {"patch", "delete"},
		"/v1/audit":                             {"get"},
		"/v1/requests":                          {"get", "post"},
		"/v1/requests/{id}":                     {"get"},
		"/v1/requests/{id}/cancel":              {"post"},
		"/v1/requests/{id}/decline":             {"post"},
		"/v1/requests/{id}/claim":               {"post"},
		"/v1/requests/{id}/cosign":              {"post"},
		"/v1/requests/{id}/launch":              {"post"},
		"/v1/requests/{id}/result":              {"post"},
		"/v1/requests/{id}/confirm":             {"post"},
		"/v1/requests/{id}/release":             {"post"},
		"/v1/safety-events":                     {"get", "post"},
		"/v1/safety-events/{id}/ack":            {"patch"},
		"/v1/fraud-reports":                     {"get", "post"},
		"/v1/devices/me/push-token":             {"put"},
		"/v1/ws/ticket":                         {"post"},
		"/v1/ws":                                {"get"},
	}
	methods := map[string]bool{"get": true, "post": true, "patch": true, "put": true, "delete": true}
	for p, itemAny := range paths {
		item, ok := itemAny.(map[string]any)
		if !ok {
			t.Fatalf("path %s is not an object", p)
		}
		gotMethods := map[string]bool{}
		for method, opAny := range item {
			if !methods[method] {
				continue
			}
			gotMethods[method] = true
			op, ok := opAny.(map[string]any)
			if !ok {
				t.Fatalf("%s %s is not an object", method, p)
			}
			if id, _ := op["operationId"].(string); id == "" {
				t.Errorf("%s %s missing operationId", method, p)
			}
			if _, ok := op["responses"].(map[string]any); !ok {
				t.Errorf("%s %s missing responses", method, p)
			}
			paramNames := map[string]bool{}
			params, _ := op["parameters"].([]any)
			for _, prmAny := range params {
				prm, _ := prmAny.(map[string]any)
				if ref, ok := prm["$ref"].(string); ok {
					target, err := resolve(ref)
					if err != nil {
						t.Fatalf("%s %s param ref: %v", method, p, err)
					}
					prm, _ = target.(map[string]any)
				}
				if name, ok := prm["name"].(string); ok {
					paramNames[name] = true
				}
			}
			for _, seg := range strings.Split(p, "{")[1:] {
				name := strings.SplitN(seg, "}", 2)[0]
				if !paramNames[name] {
					t.Errorf("%s %s missing path parameter %q", method, p, name)
				}
			}
			for _, respAny := range op["responses"].(map[string]any) {
				if resp, ok := respAny.(map[string]any); ok {
					if _, ok := resp["description"]; !ok {
						if _, isRef := resp["$ref"]; !isRef {
							t.Errorf("%s %s response missing description", method, p)
						}
					}
				}
			}
		}
		want := map[string]bool{}
		for _, m := range expected[p] {
			want[m] = true
		}
		if len(gotMethods) == 0 || len(want) == 0 {
			t.Errorf("path %s not in M1a contract (got %v want %v)", p, gotMethods, want)
			continue
		}
		for m := range want {
			if !gotMethods[m] {
				t.Errorf("%s %s missing from spec", m, p)
			}
		}
		for m := range gotMethods {
			if !want[m] {
				t.Errorf("%s %s unexpected in spec", m, p)
			}
		}
	}
	for p := range expected {
		if _, ok := paths[p]; !ok {
			t.Errorf("router path %s missing from spec", p)
		}
	}
}
