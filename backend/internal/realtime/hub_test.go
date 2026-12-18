package realtime

import (
	"encoding/json"
	"testing"

	"github.com/google/uuid"
)

func TestPublishEnqueuesAndSlowConsumerDropped(t *testing.T) {
	h := NewHub()
	familyID := uuid.New()
	memberID := uuid.New()
	c := h.add(familyID, memberID, nil)
	if h.Count() != 1 {
		t.Fatalf("Count=%d, want 1", h.Count())
	}
	ev := Event{Type: "request.created", FamilyID: familyID, Version: 1, Data: json.RawMessage(`{"requestId":"x"}`)}
	h.Publish(familyID, ev)
	select {
	case raw := <-c.send:
		var got Event
		if err := json.Unmarshal(raw, &got); err != nil {
			t.Fatalf("event json: %v", err)
		}
		if got.Type != ev.Type || got.Version != 1 || string(got.Data) != string(ev.Data) {
			t.Fatalf("published event = %+v, want %+v", got, ev)
		}
	default:
		t.Fatal("Publish did not enqueue event")
	}

	// Fill the slow consumer buffer; the next Publish must drop it without
	// blocking and remove it from the hub.
	for i := 0; i < sendBuffer; i++ {
		c.send <- []byte(`{}`)
	}
	h.Publish(familyID, ev)
	if h.Count() != 0 {
		t.Fatalf("slow consumer not dropped: Count=%d", h.Count())
	}
	select {
	case <-c.done:
	default:
		t.Fatal("slow consumer done channel not closed")
	}
}

func TestCloseAllClosesClients(t *testing.T) {
	h := NewHub()
	familyID := uuid.New()
	c1 := h.add(familyID, uuid.New(), nil)
	c2 := h.add(uuid.New(), uuid.New(), nil)
	h.CloseAll()
	for _, c := range []*Client{c1, c2} {
		select {
		case <-c.done:
		default:
			t.Fatal("client not closed by CloseAll")
		}
	}
	if h.Count() != 0 {
		t.Fatalf("Count after CloseAll=%d", h.Count())
	}
}
