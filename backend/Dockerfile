# syntax=docker/dockerfile:1
# Build context: backend/ (set Railway "Root Directory" to backend).
FROM golang:1.27-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY . .
RUN CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/api ./cmd/api \
 && CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/migrate ./cmd/migrate

FROM alpine:3.22
RUN apk add --no-cache ca-certificates tzdata \
 && adduser -D -H -u 10001 appuser
WORKDIR /app
COPY --from=build /out/api /out/migrate /app/
USER appuser
EXPOSE 8080
# Override the start command in Railway so migrations run before the API:
#   sh -c "/app/migrate up && exec /app/api"
CMD ["/app/api"]
