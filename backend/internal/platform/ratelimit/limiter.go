// Package ratelimit implements an in-process token-bucket limiter (D-6).
// Single-instance assumption per NFR-06; a second process would keep its own
// buckets, which is acceptable while the pilot runs one API instance.
package ratelimit

import (
	"sync"
	"time"
)

type bucket struct {
	tokens float64
	last   time.Time
}

type bucketSpec struct {
	capacity float64
	rate     float64
}

type Limiter struct {
	mu      sync.Mutex
	now     func() time.Time
	buckets map[string]*bucket
	specs   map[string]bucketSpec
	// lastSweep bounds memory; idle buckets are dropped opportunistically.
	lastSweep time.Time
}

func New(now func() time.Time) *Limiter {
	if now == nil {
		now = time.Now
	}
	return &Limiter{now: now, buckets: make(map[string]*bucket), specs: make(map[string]bucketSpec), lastSweep: now()}
}

// Configure registers a named bucket shape: capacity is the burst size and
// refill is the number of tokens regained per window. Call at startup before
// serving. Allow can also be called ad hoc without Configure.
func (l *Limiter) Configure(name string, capacity int, refill int, window time.Duration) {
	if capacity <= 0 || refill <= 0 || window <= 0 {
		return
	}
	l.mu.Lock()
	defer l.mu.Unlock()
	l.specs[name] = bucketSpec{capacity: float64(capacity), rate: float64(refill) / window.Seconds()}
}

// Allow consumes one token from key's bucket using a named spec configured via
// Configure. Unknown names allow unconditionally (fail-open for test setups).
func (l *Limiter) Allow(name, key string) (bool, int) {
	l.mu.Lock()
	spec, ok := l.specs[name]
	l.mu.Unlock()
	if !ok {
		return true, 0
	}
	return l.consume(name+":"+key, spec.capacity, spec.rate)
}

// AllowBurst consumes one token with an ad hoc capacity/refill shape. limit is
// the burst capacity and window is the time to refill `refill` tokens (pass
// refill = capacity for the simple "limit per window" behaviour).
func (l *Limiter) AllowBurst(key string, capacity, refill int, window time.Duration) (bool, int) {
	if capacity <= 0 || refill <= 0 || window <= 0 {
		return true, 0
	}
	return l.consume(key, float64(capacity), float64(refill)/window.Seconds())
}

func (l *Limiter) consume(key string, capacity, rate float64) (bool, int) {
	l.mu.Lock()
	defer l.mu.Unlock()
	now := l.now()

	if now.Sub(l.lastSweep) > 10*time.Minute {
		for k, b := range l.buckets {
			if now.Sub(b.last) > 30*time.Minute {
				delete(l.buckets, k)
			}
		}
		l.lastSweep = now
	}

	b, ok := l.buckets[key]
	if !ok {
		b = &bucket{tokens: capacity, last: now}
		l.buckets[key] = b
	}
	elapsed := now.Sub(b.last).Seconds()
	if elapsed > 0 {
		b.tokens += elapsed * rate
		if b.tokens > capacity {
			b.tokens = capacity
		}
		b.last = now
	}
	if b.tokens >= 1 {
		b.tokens--
		return true, 0
	}
	waitSec := (1 - b.tokens) / rate
	sec := int(waitSec)
	if waitSec > float64(sec) {
		sec++
	}
	if sec < 1 {
		sec = 1
	}
	return false, sec
}

// Reset clears all buckets (tests only). Specs are kept.
func (l *Limiter) Reset() {
	l.mu.Lock()
	defer l.mu.Unlock()
	l.buckets = make(map[string]*bucket)
	l.lastSweep = l.now()
}
