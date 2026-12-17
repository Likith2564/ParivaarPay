.PHONY: up down logs migrate migrate-down run build test lint tidy sqlc

up:
	docker compose -f infra/docker-compose.yml up -d
down:
	docker compose -f infra/docker-compose.yml down
logs:
	docker compose -f infra/docker-compose.yml logs -f postgres

migrate:
	cd backend && go run ./cmd/migrate up
migrate-down:
	cd backend && go run ./cmd/migrate down 1

run:
	cd backend && go run ./cmd/api
build:
	cd backend && go build ./...
# -race needs cgo/gcc; CI (Linux) runs `go test -race ./...`.
test:
	cd backend && go test ./...
lint:
	cd backend && go vet ./...
tidy:
	cd backend && go mod tidy
sqlc:
	cd backend && sqlc generate
