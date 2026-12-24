package family

import "testing"

func TestValidPhone(t *testing.T) {
	tests := []struct {
		name string
		in   string
		want string
		ok   bool
	}{
		{name: "empty clears number", in: "", want: "", ok: true},
		{name: "formats international number", in: " +91 (98765) 43210 ", want: "+919876543210", ok: true},
		{name: "local digits", in: "9876543210", want: "9876543210", ok: true},
		{name: "too short", in: "123456", ok: false},
		{name: "letters rejected", in: "98765HELLO", ok: false},
		{name: "double plus rejected", in: "++919876543210", ok: false},
		{name: "too many digits", in: "+1234567890123456", ok: false},
	}
	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			got, err := validPhone("phone", tt.in)
			if tt.ok && err != nil {
				t.Fatalf("validPhone(%q) error = %v", tt.in, err)
			}
			if !tt.ok && err == nil {
				t.Fatalf("validPhone(%q) expected validation error", tt.in)
			}
			if tt.ok && got != tt.want {
				t.Fatalf("validPhone(%q) = %q, want %q", tt.in, got, tt.want)
			}
		})
	}
}
