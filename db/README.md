# Database migrations

GitHub Actions runs Flyway (`.github/workflows/migrate.yml`):

- **Pull request:** applies all migrations to a throwaway PostgreSQL 17.
- **Merge to `main`:** repeats that test, then applies pending migrations to Aurora.
- **Manual:** Actions > Database migrations > Run workflow, on `main`.

Name files `V<number>__<description>.sql`, for example `V1__create_items.sql`
(two underscores). Never edit a migration after it has been applied; add a new one.

## Setup

Deploy `infra/github-migrations-role.yaml`, then add two repository secrets:
`AWS_ROLE_ARN` (the stack's `RoleArn` output) and `DB_HOST` (the cluster endpoint).
