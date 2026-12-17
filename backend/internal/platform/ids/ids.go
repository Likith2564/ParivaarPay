// Package ids generates UUIDv7 identifiers (time-ordered, index-friendly).
package ids

import "github.com/google/uuid"

func New() uuid.UUID {
	id, err := uuid.NewV7()
	if err != nil {
		return uuid.New()
	}
	return id
}
