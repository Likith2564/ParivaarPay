// Package apperr defines domain errors that map to stable problem+json codes.
// Only httpapi knows about HTTP status codes; domain packages construct errors
// with these helpers so codes stay consistent (docs/BACKEND.md §6).
package apperr

import (
	"errors"
	"fmt"
	"net/http"
)

type FieldError struct {
	Field   string `json:"field"`
	Message string `json:"message"`
}

type Error struct {
	Status        int
	Code          string
	Detail        string
	Fields        []FieldError
	RetryAfterSec int
	Details       map[string]any
}

func (e *Error) Error() string { return fmt.Sprintf("%s: %s", e.Code, e.Detail) }

func New(status int, code, detail string) *Error {
	return &Error{Status: status, Code: code, Detail: detail}
}

func Validation(fields ...FieldError) *Error {
	e := New(http.StatusBadRequest, "VALIDATION_FAILED", "Request validation failed")
	e.Fields = fields
	return e
}

func Field(field, msg string) *Error {
	return Validation(FieldError{Field: field, Message: msg})
}

func Invalid(detail string) *Error { return New(http.StatusBadRequest, "VALIDATION_FAILED", detail) }

func BadRequest(code, detail string) *Error { return New(http.StatusBadRequest, code, detail) }

func Unauthorized(code, detail string) *Error {
	return New(http.StatusUnauthorized, code, detail)
}

func Forbidden(code, detail string) *Error {
	return New(http.StatusForbidden, code, detail)
}

func NotFound(code, detail string) *Error {
	if code == "" {
		code = "NOT_FOUND"
	}
	return New(http.StatusNotFound, code, detail)
}

func Conflict(code, detail string) *Error {
	return New(http.StatusConflict, code, detail)
}

func Unprocessable(code, detail string) *Error {
	return New(http.StatusUnprocessableEntity, code, detail)
}

func TooMany(retryAfterSec int) *Error {
	if retryAfterSec < 1 {
		retryAfterSec = 1
	}
	e := New(http.StatusTooManyRequests, "RATE_LIMITED", "Too many requests")
	e.RetryAfterSec = retryAfterSec
	return e
}

func Locked(code, detail string, retryAfterSec int) *Error {
	e := New(http.StatusLocked, code, detail)
	e.RetryAfterSec = retryAfterSec
	return e
}

func Internal(err error) *Error {
	e := New(http.StatusInternalServerError, "INTERNAL", "Something went wrong")
	_ = err
	return e
}

// As extracts *Error from an error chain.
func As(err error) (*Error, bool) {
	var ae *Error
	if errors.As(err, &ae) {
		return ae, true
	}
	return nil, false
}
