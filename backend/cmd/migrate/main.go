// Command migrate applies embedded SQL migrations with golang-migrate.
//
// Usage: go run ./cmd/migrate up | down [n] | version | force <v>
package main

import (
	"errors"
	"fmt"
	"log"
	"os"
	"strconv"

	"github.com/golang-migrate/migrate/v4"
	_ "github.com/golang-migrate/migrate/v4/database/postgres"
	"github.com/golang-migrate/migrate/v4/source/iofs"

	"parivaarpay/db"
)

func main() {
	if len(os.Args) < 2 {
		log.Fatal("usage: migrate up | down [n] | version | force <v>")
	}
	dsn := os.Getenv("DATABASE_URL")
	if dsn == "" {
		log.Fatal("DATABASE_URL is required")
	}
	src, err := iofs.New(db.Migrations, "migrations")
	if err != nil {
		log.Fatalf("embedded migrations: %v", err)
	}
	m, err := migrate.NewWithSourceInstance("iofs", src, dsn)
	if err != nil {
		log.Fatalf("migrate init: %v", err)
	}
	defer func() { _, _ = m.Close() }()

	switch os.Args[1] {
	case "up":
		err = m.Up()
	case "down":
		n := 1
		if len(os.Args) > 2 {
			if n, err = strconv.Atoi(os.Args[2]); err != nil {
				log.Fatalf("down n: %v", err)
			}
		}
		err = m.Steps(-n)
	case "version":
		v, dirty, verr := m.Version()
		if errors.Is(verr, migrate.ErrNilVersion) {
			fmt.Println("no migrations applied")
			return
		}
		fmt.Printf("version=%d dirty=%v\n", v, dirty)
		return
	case "force":
		if len(os.Args) < 3 {
			log.Fatal("force requires a version")
		}
		v, cerr := strconv.Atoi(os.Args[2])
		if cerr != nil {
			log.Fatalf("force v: %v", cerr)
		}
		err = m.Force(v)
	default:
		log.Fatalf("unknown command %q", os.Args[1])
	}
	if err != nil && !errors.Is(err, migrate.ErrNoChange) {
		log.Fatalf("migrate: %v", err)
	}
	fmt.Println("ok")
}
