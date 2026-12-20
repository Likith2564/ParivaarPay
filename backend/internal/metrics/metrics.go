// Package metrics exposes lightweight, dependency-free Prometheus text metrics
// for the API (docs/BACKEND.md §10). Labels are limited to HTTP method, chi
// route pattern and status code — never member ids, VPAs, amounts or paths.
package metrics

import (
	"fmt"
	"io"
	"sort"
	"strings"
	"sync"
	"time"
)

type httpKey struct {
	method string
	route  string
	status int
}

// Registry holds in-process counters and gauges. The API is single-instance per
// NFR-06, so in-memory counters are sufficient.
type Registry struct {
	mu      sync.Mutex
	http    map[httpKey]uint64
	outbox  uint64
	pushOK  uint64
	pushErr uint64
	gauges  map[string]func() int
	started time.Time
}

func New() *Registry {
	return &Registry{
		http:    make(map[httpKey]uint64),
		gauges:  make(map[string]func() int),
		started: time.Now().UTC(),
	}
}

// ObserveHTTP increments the request counter for a route pattern and status.
func (r *Registry) ObserveHTTP(method, route string, status int) {
	r.mu.Lock()
	defer r.mu.Unlock()
	r.http[httpKey{method: method, route: route, status: status}]++
}

// AddOutboxDelivered adds to the outbox delivery counter.
func (r *Registry) AddOutboxDelivered(n int) {
	if n <= 0 {
		return
	}
	r.mu.Lock()
	defer r.mu.Unlock()
	r.outbox += uint64(n)
}

// AddPushSent adds successful push deliveries.
func (r *Registry) AddPushSent(n int) {
	if n <= 0 {
		return
	}
	r.mu.Lock()
	defer r.mu.Unlock()
	r.pushOK += uint64(n)
}

// AddPushFailed adds failed push deliveries (including invalid tokens).
func (r *Registry) AddPushFailed(n int) {
	if n <= 0 {
		return
	}
	r.mu.Lock()
	defer r.mu.Unlock()
	r.pushErr += uint64(n)
}

// SetGauge registers a callback sampled at scrape time.
func (r *Registry) SetGauge(name string, fn func() int) {
	r.mu.Lock()
	defer r.mu.Unlock()
	r.gauges[name] = fn
}

// WritePrometheus renders the registry in Prometheus text exposition format.
func (r *Registry) WritePrometheus(w io.Writer) {
	r.mu.Lock()
	http := make(map[httpKey]uint64, len(r.http))
	for k, v := range r.http {
		http[k] = v
	}
	outbox := r.outbox
	pushOK := r.pushOK
	pushErr := r.pushErr
	gauges := make(map[string]func() int, len(r.gauges))
	for k, fn := range r.gauges {
		gauges[k] = fn
	}
	started := r.started
	r.mu.Unlock()

	_, _ = fmt.Fprintln(w, "# HELP parivaarpay_http_requests_total HTTP requests by method, route pattern and status.")
	_, _ = fmt.Fprintln(w, "# TYPE parivaarpay_http_requests_total counter")
	keys := make([]httpKey, 0, len(http))
	for k := range http {
		keys = append(keys, k)
	}
	sort.Slice(keys, func(i, j int) bool {
		if keys[i].route != keys[j].route {
			return keys[i].route < keys[j].route
		}
		if keys[i].method != keys[j].method {
			return keys[i].method < keys[j].method
		}
		return keys[i].status < keys[j].status
	})
	for _, k := range keys {
		_, _ = fmt.Fprintf(w, "parivaarpay_http_requests_total{method=\"%s\",route=\"%s\",status=\"%s\"} %d\n",
			escapeLabel(k.method), escapeLabel(k.route), escapeLabel(fmt.Sprint(k.status)), http[k])
	}

	_, _ = fmt.Fprintln(w, "# HELP parivaarpay_outbox_delivered_total Outbox events delivered to WebSocket hub and push.")
	_, _ = fmt.Fprintln(w, "# TYPE parivaarpay_outbox_delivered_total counter")
	_, _ = fmt.Fprintf(w, "parivaarpay_outbox_delivered_total %d\n", outbox)

	_, _ = fmt.Fprintln(w, "# HELP parivaarpay_push_sent_total Successful FCM data-message deliveries.")
	_, _ = fmt.Fprintln(w, "# TYPE parivaarpay_push_sent_total counter")
	_, _ = fmt.Fprintf(w, "parivaarpay_push_sent_total %d\n", pushOK)

	_, _ = fmt.Fprintln(w, "# HELP parivaarpay_push_failures_total Failed FCM data-message deliveries.")
	_, _ = fmt.Fprintln(w, "# TYPE parivaarpay_push_failures_total counter")
	_, _ = fmt.Fprintf(w, "parivaarpay_push_failures_total %d\n", pushErr)

	_, _ = fmt.Fprintln(w, "# HELP parivaarpay_start_time_seconds Process start time in Unix seconds.")
	_, _ = fmt.Fprintln(w, "# TYPE parivaarpay_start_time_seconds gauge")
	_, _ = fmt.Fprintf(w, "parivaarpay_start_time_seconds %d\n", started.Unix())

	names := make([]string, 0, len(gauges))
	for name := range gauges {
		names = append(names, name)
	}
	sort.Strings(names)
	for _, name := range names {
		val := gauges[name]()
		_, _ = fmt.Fprintf(w, "# TYPE %s gauge\n", name)
		_, _ = fmt.Fprintf(w, "%s %d\n", name, val)
	}
}

func escapeLabel(s string) string {
	if !strings.ContainsAny(s, "\\\"\n") {
		return s
	}
	s = strings.ReplaceAll(s, "\\", "\\\\")
	s = strings.ReplaceAll(s, "\"", "\\\"")
	s = strings.ReplaceAll(s, "\n", "\\n")
	return s
}
