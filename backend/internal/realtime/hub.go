// Package realtime implements the WebSocket hub (docs/BACKEND.md §7, D-13).
// Events are notifications only; Postgres remains the source of truth.
package realtime

import (
	"context"
	"encoding/json"
	"sync"
	"time"

	"github.com/coder/websocket"
	"github.com/google/uuid"
)

const sendBuffer = 64

// Event is the server->client WebSocket frame (PRODUCT §9.3, BACKEND §7).
type Event struct {
	Type     string          `json:"type"`
	FamilyID uuid.UUID       `json:"familyId"`
	EntityID *uuid.UUID      `json:"entityId,omitempty"`
	Version  int             `json:"version"`
	Data     json.RawMessage `json:"data"`
}

type Client struct {
	familyID uuid.UUID
	memberID uuid.UUID
	conn     *websocket.Conn
	send     chan []byte
	done     chan struct{}
	once     sync.Once
}

func (c *Client) close() {
	c.once.Do(func() { close(c.done) })
}

// SendRaw queues a pre-encoded frame; returns false if the client is slow or
// closed (slow consumers are dropped).
func (h *Hub) enqueue(c *Client, msg []byte) bool {
	select {
	case c.send <- msg:
		return true
	case <-c.done:
		return false
	default:
		return false
	}
}

type Hub struct {
	mu       sync.RWMutex
	families map[uuid.UUID]map[*Client]struct{}
	closed   bool
	// active counts Serve handlers still draining (CloseAll clears families but
	// handlers finish asynchronously; shutdown waits for active to reach 0).
	active int
}

func NewHub() *Hub {
	return &Hub{families: make(map[uuid.UUID]map[*Client]struct{})}
}

func (h *Hub) add(familyID, memberID uuid.UUID, conn *websocket.Conn) *Client {
	c := &Client{
		familyID: familyID,
		memberID: memberID,
		conn:     conn,
		send:     make(chan []byte, sendBuffer),
		done:     make(chan struct{}),
	}
	h.mu.Lock()
	defer h.mu.Unlock()
	if h.closed {
		c.close()
		return c
	}
	set := h.families[familyID]
	if set == nil {
		set = make(map[*Client]struct{})
		h.families[familyID] = set
	}
	set[c] = struct{}{}
	return c
}

func (h *Hub) remove(c *Client) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if set := h.families[c.familyID]; set != nil {
		delete(set, c)
		if len(set) == 0 {
			delete(h.families, c.familyID)
		}
	}
	c.close()
}

// Publish enqueues event for every connection in familyID. Never blocks:
// slow consumers (buffer 64 full) are disconnected.
func (h *Hub) Publish(familyID uuid.UUID, ev Event) {
	raw, err := json.Marshal(ev)
	if err != nil {
		return
	}
	h.mu.Lock()
	defer h.mu.Unlock()
	set := h.families[familyID]
	for c := range set {
		if !h.enqueue(c, raw) {
			delete(set, c)
			c.close()
		}
	}
	if len(set) == 0 {
		delete(h.families, familyID)
	}
}

// Serve registers a connection and pumps messages until the client closes, the
// connection errors, or the hub shuts down. It blocks; the HTTP handler holds
// the request context for the lifetime of the socket.
func (h *Hub) Serve(ctx context.Context, familyID, memberID uuid.UUID, conn *websocket.Conn, hello Event) error {
	h.mu.Lock()
	h.active++
	h.mu.Unlock()
	defer func() {
		h.mu.Lock()
		h.active--
		h.mu.Unlock()
	}()
	c := h.add(familyID, memberID, conn)
	defer h.remove(c)
	select {
	case <-c.done:
		if h.isClosed() {
			_ = conn.CloseNow()
		} else {
			_ = conn.Close(websocket.StatusNormalClosure, "closing")
		}
		return nil
	default:
	}
	if raw, err := json.Marshal(hello); err == nil {
		if !h.enqueue(c, raw) {
			return nil
		}
	}
	readDone := make(chan struct{})
	go func() {
		defer close(readDone)
		for {
			if _, _, err := conn.Read(ctx); err != nil {
				c.close()
				return
			}
		}
	}()
	ping := time.NewTicker(30 * time.Second)
	defer ping.Stop()
	for {
		select {
		case <-ctx.Done():
			c.close()
			_ = conn.CloseNow()
			return nil
		case <-c.done:
			if h.isClosed() {
				// Graceful shutdown must not wait on a slow peer's close
				// handshake (coder/websocket Close blocks up to 5 s).
				_ = conn.CloseNow()
			} else {
				_ = conn.Close(websocket.StatusNormalClosure, "closed")
			}
			return nil
		case <-readDone:
			return nil
		case msg := <-c.send:
			wctx, cancel := context.WithTimeout(ctx, 5*time.Second)
			err := conn.Write(wctx, websocket.MessageText, msg)
			cancel()
			if err != nil {
				c.close()
				_ = conn.Close(websocket.StatusInternalError, "write failed")
				return nil
			}
		case <-ping.C:
			pctx, cancel := context.WithTimeout(ctx, 5*time.Second)
			err := conn.Ping(pctx)
			cancel()
			if err != nil {
				c.close()
				return nil
			}
		}
	}
}

// CloseAll closes every connection (graceful shutdown, BACKEND §10).
func (h *Hub) CloseAll() {
	h.mu.Lock()
	defer h.mu.Unlock()
	h.closed = true
	for _, set := range h.families {
		for c := range set {
			c.close()
		}
	}
	h.families = make(map[uuid.UUID]map[*Client]struct{})
}

// Count returns registered connection count for tests/metrics.
func (h *Hub) Count() int {
	h.mu.RLock()
	defer h.mu.RUnlock()
	n := 0
	for _, set := range h.families {
		n += len(set)
	}
	return n
}

// ActiveCount returns the number of Serve handlers still running, including
// connections closed by CloseAll that are draining.
func (h *Hub) ActiveCount() int {
	h.mu.RLock()
	defer h.mu.RUnlock()
	return h.active
}

func (h *Hub) isClosed() bool {
	h.mu.RLock()
	defer h.mu.RUnlock()
	return h.closed
}
