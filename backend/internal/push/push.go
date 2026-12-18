// Package push defines the FCM sender boundary (PRODUCT §9.5). Push is
// best-effort; Postgres and WebSocket are the source of truth. The M1b
// implementation is an in-process stub; a real FCM HTTP v1 sender can replace
// Sender without touching callers.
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

type Sender interface {
	Send(ctx context.Context, msg Message) error
}

// Stub records sends in memory for tests and logs nothing (no tokens/PII).
type Stub struct {
	mu   sync.Mutex
	sent []Message
}

func NewStub() *Stub { return &Stub{} }

func (s *Stub) Send(_ context.Context, msg Message) error {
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
	return nil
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
