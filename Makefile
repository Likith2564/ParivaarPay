.PHONY: up down logs migrate migrate-down run build test test-race lint lint-full tidy sqlc mobile-i18n mobile-test mobile-apk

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
test-race:
	cd backend && go test -race ./...
lint:
	cd backend && go vet ./...
# Full linter used by CI (golangci-lint v2, installed outside the repo per ADR-010).
lint-full:
	cd backend && golangci-lint run ./...
tidy:
	cd backend && go mod tidy
sqlc:
	cd backend && sqlc generate

# Mobile (KMP/Compose). CI/Linux uses Android SDK + JDK 21 from the runner.
mobile-i18n:
	python3 scripts/check_mobile_i18n.py
mobile-test: mobile-i18n
	cd mobile && ./gradlew :shared:allTests :composeApp:testDebugUnitTest --console=plain
mobile-apk:
	cd mobile && ./gradlew :androidApp:assembleDebug --console=plain
