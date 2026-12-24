# project-inventory

A PostgreSQL database for tracking disc golf discs, molds, throws and photos.

## Prerequisites

This project assumes you already have:

- [Flyway](https://documentation.red-gate.com/flyway) installed (tested with 13.15; on a Mac, `brew install flyway`)
- An empty PostgreSQL database and a user that can create tables in it (tested with PostgreSQL 17)

Flyway sets up everything else inside that database: the tables, keys, indexes and
its own `flyway_schema_history` table.

## Set up the database

From the root of this repo, point Flyway at your database:

```bash
export FLYWAY_DB_URL="jdbc:postgresql://localhost:5432/inventory"
export FLYWAY_DB_USER="postgres"
export FLYWAY_DB_TOKEN="your-password"
```

Then create everything:

```bash
flyway -workingDirectory=db -configFiles=db/flyway.toml migrate
```

It is safe to run again: Flyway only applies migrations that are new. To see what has
been applied, use `info` in place of `migrate`.

## What it creates

| Table | Holds |
|---|---|
| `manufacturer` | Disc makers |
| `mold` | Disc models and their flight numbers |
| `disc` | Individual discs |
| `throw` | Recorded throws and distances |
| `disc_image` | S3 keys for photos of each disc |

The tables start out empty.

## Changing the schema

Add a new file to `db/migrations/`; never edit one that has already been applied. Merging
to `main` applies new migrations to the Aurora database through GitHub Actions.
See [db/README.md](db/README.md) for naming rules and the AWS setup.
