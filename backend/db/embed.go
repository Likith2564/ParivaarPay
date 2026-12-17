// Package db embeds SQL migrations so the binary (and tests) can migrate without
// external tooling. Migrations are applied by cmd/migrate using golang-migrate.
package db

import "embed"

//go:embed migrations/*.sql
var Migrations embed.FS
