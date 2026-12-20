package push

import (
	"bytes"
	"context"
	"crypto/rsa"
	"crypto/x509"
	"encoding/json"
	"encoding/pem"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"

	"github.com/golang-jwt/jwt/v5"
)

const (
	defaultFCMBaseURL  = "https://fcm.googleapis.com"
	defaultOAuthURL    = "https://oauth2.googleapis.com/token"
	fcmScope           = "https://www.googleapis.com/auth/firebase.messaging"
	maxFCMResponseBody = 1 << 20
)

// FCMOptions tunes the factory sender. Zero values pick production defaults;
// tests override the URLs, clock and sleep.
type FCMOptions struct {
	Client      *http.Client
	Now         func() time.Time
	Sleep       func(ctx context.Context, d time.Duration) error
	BaseURL     string
	TokenURL    string
	MaxAttempts int
	BackoffBase time.Duration
}

type serviceAccount struct {
	Type         string `json:"type"`
	ProjectID    string `json:"project_id"`
	PrivateKeyID string `json:"private_key_id"`
	PrivateKey   string `json:"private_key"`
	ClientEmail  string `json:"client_email"`
	TokenURI     string `json:"token_uri"`
}

// FCMSender delivers data-only messages through FCM HTTP v1, exchanging a
// service-account JWT for OAuth2 access tokens and retrying transient failures
// with exponential backoff (PRODUCT §9.5; docs/BACKEND.md §9).
type FCMSender struct {
	client      *http.Client
	now         func() time.Time
	sleep       func(ctx context.Context, d time.Duration) error
	baseURL     string
	tokenURL    string
	projectID   string
	clientEmail string
	privateKey  *rsa.PrivateKey
	keyID       string
	maxAttempts int
	backoffBase time.Duration

	tokMu        sync.Mutex
	cachedToken  string
	cachedExpiry time.Time
}

// NewFCMSender parses a Google service account JSON key and builds a sender.
func NewFCMSender(serviceAccountJSON []byte, opts FCMOptions) (*FCMSender, error) {
	var sa serviceAccount
	if err := json.Unmarshal(serviceAccountJSON, &sa); err != nil {
		return nil, errors.New("push: service account is not valid JSON")
	}
	if strings.TrimSpace(sa.ProjectID) == "" || strings.TrimSpace(sa.ClientEmail) == "" ||
		strings.TrimSpace(sa.PrivateKey) == "" {
		return nil, errors.New("push: service account needs project_id, client_email and private_key")
	}
	key, err := parseRSAPrivateKey(sa.PrivateKey)
	if err != nil {
		return nil, err
	}
	opts = withFCMDefaults(opts, sa.TokenURI)
	return &FCMSender{
		client:      opts.Client,
		now:         opts.Now,
		sleep:       opts.Sleep,
		baseURL:     strings.TrimRight(opts.BaseURL, "/"),
		tokenURL:    opts.TokenURL,
		projectID:   sa.ProjectID,
		clientEmail: sa.ClientEmail,
		privateKey:  key,
		keyID:       sa.PrivateKeyID,
		maxAttempts: opts.MaxAttempts,
		backoffBase: opts.BackoffBase,
	}, nil
}

func withFCMDefaults(opts FCMOptions, saTokenURI string) FCMOptions {
	if opts.Client == nil {
		opts.Client = &http.Client{Timeout: 10 * time.Second}
	}
	if opts.Now == nil {
		opts.Now = time.Now
	}
	if opts.Sleep == nil {
		opts.Sleep = sleepCtx
	}
	if strings.TrimSpace(opts.BaseURL) == "" {
		opts.BaseURL = defaultFCMBaseURL
	}
	if strings.TrimSpace(opts.TokenURL) == "" {
		opts.TokenURL = saTokenURI
	}
	if strings.TrimSpace(opts.TokenURL) == "" {
		opts.TokenURL = defaultOAuthURL
	}
	if opts.MaxAttempts <= 0 {
		opts.MaxAttempts = 3
	}
	if opts.BackoffBase <= 0 {
		opts.BackoffBase = 250 * time.Millisecond
	}
	return opts
}

func parseRSAPrivateKey(pemText string) (*rsa.PrivateKey, error) {
	block, _ := pem.Decode([]byte(pemText))
	if block == nil {
		return nil, errors.New("push: service account private_key is not PEM")
	}
	if parsed, err := x509.ParsePKCS8PrivateKey(block.Bytes); err == nil {
		key, ok := parsed.(*rsa.PrivateKey)
		if !ok {
			return nil, errors.New("push: service account private_key is not RSA")
		}
		return key, nil
	}
	if key, err := x509.ParsePKCS1PrivateKey(block.Bytes); err == nil {
		return key, nil
	}
	return nil, errors.New("push: service account private_key could not be parsed")
}

func sleepCtx(ctx context.Context, d time.Duration) error {
	t := time.NewTimer(d)
	defer t.Stop()
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-t.C:
		return nil
	}
}

func (s *FCMSender) accessToken(ctx context.Context) (string, error) {
	s.tokMu.Lock()
	defer s.tokMu.Unlock()
	now := s.now()
	if s.cachedToken != "" && now.Before(s.cachedExpiry) {
		return s.cachedToken, nil
	}
	claims := jwt.MapClaims{
		"iss":   s.clientEmail,
		"scope": fcmScope,
		"aud":   s.tokenURL,
		"iat":   now.Unix(),
		"exp":   now.Add(time.Hour).Unix(),
	}
	assertion := jwt.NewWithClaims(jwt.SigningMethodRS256, claims)
	if s.keyID != "" {
		assertion.Header["kid"] = s.keyID
	}
	signed, err := assertion.SignedString(s.privateKey)
	if err != nil {
		return "", errors.New("push: sign oauth assertion")
	}
	form := url.Values{
		"grant_type": {"urn:ietf:params:oauth:grant-type:jwt-bearer"},
		"assertion":  {signed},
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, s.tokenURL, strings.NewReader(form.Encode()))
	if err != nil {
		return "", errors.New("push: build oauth request")
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	resp, err := s.client.Do(req)
	if err != nil {
		if ctx.Err() != nil {
			return "", ctx.Err()
		}
		return "", errors.New("push: oauth request failed")
	}
	defer resp.Body.Close() //nolint:errcheck
	body, _ := io.ReadAll(io.LimitReader(resp.Body, maxFCMResponseBody))
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("push: oauth status=%d", resp.StatusCode)
	}
	var tok struct {
		AccessToken string `json:"access_token"`
		ExpiresIn   int    `json:"expires_in"`
	}
	if err := json.Unmarshal(body, &tok); err != nil || tok.AccessToken == "" {
		return "", errors.New("push: oauth response malformed")
	}
	ttl := time.Duration(tok.ExpiresIn) * time.Second
	if ttl <= 0 {
		ttl = time.Hour
	}
	margin := time.Minute
	if ttl < 2*time.Minute {
		margin = ttl / 2
	}
	s.cachedToken = tok.AccessToken
	s.cachedExpiry = now.Add(ttl - margin)
	return s.cachedToken, nil
}

func (s *FCMSender) invalidateToken() {
	s.tokMu.Lock()
	s.cachedToken = ""
	s.cachedExpiry = time.Time{}
	s.tokMu.Unlock()
}

// Send delivers msg to each token. Invalid registration tokens are reported
// in Result.InvalidTokens; transient failures are retried with exponential
// backoff. Errors never contain tokens or FCM response bodies.
func (s *FCMSender) Send(ctx context.Context, msg Message) (Result, error) {
	var res Result
	var lastErr error
	endpoint := s.baseURL + "/v1/projects/" + url.PathEscape(s.projectID) + "/messages:send"
	for _, token := range msg.Tokens {
		if token == "" {
			continue
		}
		invalid, err := s.sendToken(ctx, endpoint, token, msg)
		if invalid {
			res.Failed++
			res.InvalidTokens = append(res.InvalidTokens, token)
			lastErr = err
			continue
		}
		if err != nil {
			res.Failed++
			lastErr = err
			continue
		}
		res.Delivered++
	}
	if res.Failed > 0 {
		if lastErr == nil {
			lastErr = errors.New("push: delivery failed")
		}
		return res, fmt.Errorf("push: %d of %d deliveries failed: %w", res.Failed, len(msg.Tokens), lastErr)
	}
	return res, nil
}

func (s *FCMSender) sendToken(ctx context.Context, endpoint, token string, msg Message) (invalid bool, err error) {
	payload := map[string]any{
		"message": map[string]any{
			"token": token,
			"data":  msg.Data,
			"android": map[string]any{
				"priority": priorityString(msg.HighPriority),
			},
		},
	}
	body, err := json.Marshal(payload)
	if err != nil {
		return false, errors.New("push: encode message")
	}
	for attempt := 0; attempt < s.maxAttempts; attempt++ {
		if ctx.Err() != nil {
			return false, ctx.Err()
		}
		access, tokErr := s.accessToken(ctx)
		if tokErr != nil {
			if attempt < s.maxAttempts-1 {
				if sleepErr := s.sleep(ctx, s.backoff(attempt)); sleepErr != nil {
					return false, sleepErr
				}
				continue
			}
			return false, tokErr
		}
		req, reqErr := http.NewRequestWithContext(ctx, http.MethodPost, endpoint, bytes.NewReader(body))
		if reqErr != nil {
			return false, errors.New("push: build request")
		}
		req.Header.Set("Authorization", "Bearer "+access)
		req.Header.Set("Content-Type", "application/json")
		resp, doErr := s.client.Do(req)
		if doErr != nil {
			if ctx.Err() != nil {
				return false, ctx.Err()
			}
			if attempt < s.maxAttempts-1 {
				if sleepErr := s.sleep(ctx, s.backoff(attempt)); sleepErr != nil {
					return false, sleepErr
				}
				continue
			}
			return false, errors.New("push: network request failed")
		}
		raw, _ := io.ReadAll(io.LimitReader(resp.Body, maxFCMResponseBody))
		_ = resp.Body.Close()
		if resp.StatusCode >= 200 && resp.StatusCode < 300 {
			return false, nil
		}
		fcmErr := parseFCMError(raw)
		if resp.StatusCode == http.StatusUnauthorized && attempt < s.maxAttempts-1 {
			s.invalidateToken()
			if sleepErr := s.sleep(ctx, s.backoff(attempt)); sleepErr != nil {
				return false, sleepErr
			}
			continue
		}
		if isInvalidTokenStatus(resp.StatusCode, fcmErr) {
			return true, fmt.Errorf("push: invalid token status=%d code=%s", resp.StatusCode, fcmErr.status)
		}
		if retryableStatus(resp.StatusCode) && attempt < s.maxAttempts-1 {
			if sleepErr := s.sleep(ctx, s.backoff(attempt)); sleepErr != nil {
				return false, sleepErr
			}
			continue
		}
		return false, fmt.Errorf("push: fcm status=%d code=%s", resp.StatusCode, fcmErr.status)
	}
	return false, errors.New("push: retries exhausted")
}

func priorityString(high bool) string {
	if high {
		return "HIGH"
	}
	return "NORMAL"
}

func (s *FCMSender) backoff(attempt int) time.Duration {
	d := s.backoffBase
	for i := 0; i < attempt; i++ {
		d *= 2
		if d > 2*time.Second {
			return 2 * time.Second
		}
	}
	return d
}

type fcmError struct {
	status    string
	message   string
	errorCode string
}

func parseFCMError(raw []byte) fcmError {
	var p struct {
		Error struct {
			Message string `json:"message"`
			Status  string `json:"status"`
			Details []struct {
				ErrorCode string `json:"errorCode"`
			} `json:"details"`
		} `json:"error"`
	}
	if err := json.Unmarshal(raw, &p); err != nil {
		return fcmError{}
	}
	e := fcmError{
		status:  strings.TrimSpace(p.Error.Status),
		message: strings.ToLower(p.Error.Message),
	}
	for _, d := range p.Error.Details {
		if strings.TrimSpace(d.ErrorCode) != "" {
			e.errorCode = strings.TrimSpace(d.ErrorCode)
			break
		}
	}
	if e.status == "" {
		e.status = e.errorCode
	}
	return e
}

func isInvalidTokenStatus(httpStatus int, e fcmError) bool {
	if e.status == "UNREGISTERED" || e.errorCode == "UNREGISTERED" {
		return true
	}
	msg := e.message
	tokenMessage := strings.Contains(msg, "registration token") || strings.Contains(msg, "registration_token")
	switch httpStatus {
	case http.StatusNotFound:
		return e.status == "NOT_FOUND" && tokenMessage
	case http.StatusBadRequest:
		return tokenMessage
	default:
		return false
	}
}

func retryableStatus(status int) bool {
	return status == http.StatusTooManyRequests || status >= 500
}
