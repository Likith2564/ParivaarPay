package metrics

import (
	"bytes"
	"strings"
	"testing"
)

func TestRegistryWritePrometheusAndEscaping(t *testing.T) {
	r := New()
	r.ObserveHTTP("GET", `/v1/a"b\c`, 200)
	r.ObserveHTTP("POST", "/v1/x", 401)
	r.ObserveHTTP("POST", "/v1/x", 401)
	r.AddOutboxDelivered(2)
	r.AddOutboxDelivered(0)
	r.AddOutboxDelivered(-1)
	r.SetGauge("parivaarpay_ws_connections", func() int { return 7 })

	var buf bytes.Buffer
	r.WritePrometheus(&buf)
	out := buf.String()
	for _, want := range []string{
		`parivaarpay_http_requests_total{method="GET",route="/v1/a\"b\\c",status="200"} 1`,
		`parivaarpay_http_requests_total{method="POST",route="/v1/x",status="401"} 2`,
		"parivaarpay_outbox_delivered_total 2",
		"parivaarpay_ws_connections 7",
		"# TYPE parivaarpay_ws_connections gauge",
	} {
		if !strings.Contains(out, want) {
			t.Errorf("output missing %q\n%s", want, out)
		}
	}
}
