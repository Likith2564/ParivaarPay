// Package push defines the FCM sender boundary (PRODUCT §9.5; docs/BACKEND.md
// §1, §9). Push is best-effort; Postgres and WebSocket are the source of truth.
// Messages are data-only so the app owns display and localization.
package push

import (
	"context"
	"sync"
)

// Message is a data-only push (no notification payload; the app localizes).
type Message struct {
	Tokens       []string
	Data         map[string]string
	HighPriority bool
}

// Result reports per-message delivery outcome. InvalidTokens are registration
// tokens that FCM rejected permanently and callers should drop.
type Result struct {
	Delivered     int
	Failed        int
	InvalidTokens []string
}

type Sender interface {
	Send(ctx context.Context, msg Message) (Result, error)
}

// Stub records sends in memory for tests and logs nothing (no tokens/PII).
type Stub struct {
	mu   sync.Mutex
	sent []Message
}

func NewStub() *Stub { return &Stub{} }

func (s *Stub) Send(_ context.Context, msg Message) (Result, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	cp := Message{
		Tokens:       append([]string(nil), msg.Tokens...),
		Data:         make(map[string]string, len(msg.Data)),
		HighPriority: msg.HighPriority,
	}
	for k, v := range msg.Data {
		cp.Data[k] = v
	}
	s.sent = append(s.sent, cp)
	return Result{Delivered: len(msg.Tokens)}, nil
}

func (s *Stub) Sent() []Message {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := make([]Message, len(s.sent))
	copy(out, s.sent)
	return out
}

func (s *Stub) Reset() {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.sent = nil
}
