// Package config loads and validates backend configuration from environment
// variables. Secrets are never logged (docs/BACKEND.md §1).
package config

import (
	"encoding/base64"
	"errors"
	"fmt"
	"os"
	"strconv"
	"strings"
)

type Config struct {
	HTTPAddr       string
	DatabaseURL    string
	LogLevel       string
	JWTSeed        []byte // 32-byte Ed25519 seed
	PublicBaseURL  string
	TrustedProxies []string // CIDRs allowed to set X-Forwarded-For (D-6)
	MetricsToken   string   // bearer token protecting /metrics on the main listener; empty disables it
	MetricsAddr    string   // optional separate bind address for /metrics (BACKEND §10)
	FCMCredentials []byte   // Google service account JSON for FCM HTTP v1; nil keeps the in-process stub
	// Android App Links verification (/.well-known/assetlinks.json). Served only
	// when at least one SHA-256 signing-certificate fingerprint is configured.
	AndroidPackageName string
	AndroidCertSHA256  []string
}

func Load() (Config, error) {
	c := Config{
		HTTPAddr:      env("HTTP_ADDR", ":8080"),
		DatabaseURL:   os.Getenv("DATABASE_URL"),
		LogLevel:      strings.ToLower(env("LOG_LEVEL", "info")),
		PublicBaseURL: strings.TrimRight(env("PUBLIC_BASE_URL", "http://localhost:8080"), "/"),
		MetricsToken:  strings.TrimSpace(os.Getenv("METRICS_TOKEN")),
		MetricsAddr:   strings.TrimSpace(os.Getenv("METRICS_ADDR")),

		AndroidPackageName: env("ANDROID_PACKAGE_NAME", "com.parivaarpay.app"),
	}
	if raw := strings.TrimSpace(os.Getenv("TRUSTED_PROXIES")); raw != "" {
		for _, part := range strings.Split(raw, ",") {
			if p := strings.TrimSpace(part); p != "" {
				c.TrustedProxies = append(c.TrustedProxies, p)
			}
		}
	}
	if raw := strings.TrimSpace(os.Getenv("ANDROID_CERT_SHA256")); raw != "" {
		for _, part := range strings.Split(raw, ",") {
			if fp := strings.TrimSpace(part); fp != "" {
				c.AndroidCertSHA256 = append(c.AndroidCertSHA256, fp)
			}
		}
	}
	if c.DatabaseURL == "" {
		return c, errors.New("config: DATABASE_URL is required")
	}
	switch c.LogLevel {
	case "debug", "info", "warn", "error":
	default:
		return c, fmt.Errorf("config: invalid LOG_LEVEL %q", c.LogLevel)
	}
	seedB64 := os.Getenv("JWT_ED25519_SEED")
	if seedB64 == "" {
		return c, errors.New("config: JWT_ED25519_SEED is required (base64 of 32 random bytes)")
	}
	seed, err := base64.StdEncoding.DecodeString(seedB64)
	if err != nil || len(seed) != 32 {
		return c, errors.New("config: JWT_ED25519_SEED must be base64 of exactly 32 bytes")
	}
	c.JWTSeed = seed
	if raw := strings.TrimSpace(os.Getenv("FCM_SERVICE_ACCOUNT_JSON")); raw != "" {
		c.FCMCredentials = []byte(raw)
	} else if path := strings.TrimSpace(os.Getenv("FCM_SERVICE_ACCOUNT_FILE")); path != "" {
		raw, err := os.ReadFile(path)
		if err != nil {
			return c, errors.New("config: FCM_SERVICE_ACCOUNT_FILE cannot be read")
		}
		c.FCMCredentials = raw
	}
	return c, nil
}

// EnvInt reads an optional integer env var for tuning knobs (jobs, limits).
func EnvInt(name string, def int) int {
	v := os.Getenv(name)
	if v == "" {
		return def
	}
	n, err := strconv.Atoi(v)
	if err != nil {
		return def
	}
	return n
}

func env(name, def string) string {
	if v := os.Getenv(name); v != "" {
		return v
	}
	return def
}
