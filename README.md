# Blog API

A RESTful Blog API built with **Java 25**, **Spring Boot 4.2.1**, **PostgreSQL 18**, and **Flyway**. It implements stateless JWT authentication with rotating SHA-256-hashed refresh tokens and reuse detection, role- and ownership-based authorization, article lifecycle management, nested comments, dynamic pagination and filtering, RFC 9457 `ProblemDetail` error responses, and Testcontainers integration tests running against real PostgreSQL 18.

## Tech Stack

| Component | Version / Detail |
| --- | --- |
| Language | Java 25 |
| Framework | Spring Boot `4.2.1` (Web MVC, Validation, Data JPA, Security, OAuth2 Resource Server) |
| Persistence | Hibernate ORM `7.4` (`ddl-auto=validate`, `open-in-view=false`, UTC JDBC timezone) |
| Database | PostgreSQL `18` (`uuidv7()`, `timestamptz`, functional & partial indexes, `CHECK` constraints) |
| Migrations | Flyway (`V1__init_schema.sql`, `V2__add_refresh_token_rotation_columns.sql`) |
| Auth | HS256 JWT access tokens (`NimbusJwtEncoder` / `NimbusJwtDecoder`), BCrypt passwords, opaque SHA-256-hashed refresh tokens |
| Build & Dev | Maven Wrapper (`./mvnw`), Lombok, Spring Boot DevTools, Spring Boot Docker Compose |
| Testing | JUnit, MockMvc, AssertJ, Testcontainers `2.0.5` (`postgres:18`) |

## Key Features

- **Stateless JWT + Rotating Refresh Tokens:** Short-lived HS256 access tokens (`15m`) paired with opaque Base64URL refresh tokens (`7d`) stored only as lowercase 64-character SHA-256 hex digests. Rotating a token marks the previous row revoked and links `replaced_by_id`; reusing any revoked token revokes its entire `family_id`.
- **RBAC & Ownership Enforcement:** Two roles (`USER`, `ADMIN`). Public read endpoints for published content, admin-only category management, owner/admin article edits and comment moderation, and author-only comment editing.
- **Article Lifecycle & Safe Slugs:** Articles start as `DRAFT` and transition explicitly to `PUBLISHED` or `ARCHIVED`. Slugs normalize Unicode diacritics, deduplicate collisions (`hello-world-2`, ...), and reserve `me` so article routes never collide with `/api/v1/articles/me`.
- **N+1-Free Pagination & Filtering:** Paginated article queries fetch only the `author` (`to-one`) in the paged query and batch-load `categories` in a single follow-up query, avoiding Hibernate's in-memory collection pagination pitfall. Filtering by category and search query uses Spring Data Criteria `Specification`s.
- **Database-First Integrity:** Flyway owns the schema while Hibernate runs with `ddl-auto=validate`. Constraints enforce lowercase case-insensitive uniqueness, non-blank strings, valid SHA-256 hashes, token expiration order, and published timestamps.
- **Consistent Error Responses:** Controller and security filter-chain errors return RFC 9457 `ProblemDetail` JSON with field-level validation messages under `errors`.
- **Real PostgreSQL Integration Tests:** A shared singleton Testcontainers `postgres:18` instance (`AbstractIntegrationTest`) runs Flyway migrations and end-to-end MockMvc flows once per suite (with `@Testcontainers(disabledWithoutDocker = true)` so builds degrade gracefully when Docker is unavailable).

## Database Schema

The schema is managed exclusively by Flyway migrations (`V1__init_schema.sql` and `V2__add_refresh_token_rotation_columns.sql`):

```mermaid
erDiagram
    users {
        uuid id PK "DEFAULT uuidv7()"
        varchar_50 username "UNIQUE LOWER(username)"
        varchar_254 email "UNIQUE LOWER(email)"
        varchar_255 password_hash
        varchar_50 role "USER | ADMIN"
        timestamptz created_at
        timestamptz updated_at
    }

    refresh_tokens {
        uuid id PK "DEFAULT uuidv7()"
        uuid user_id FK "ON DELETE CASCADE"
        uuid family_id "indexed"
        uuid replaced_by_id FK "nullable, ON DELETE SET NULL"
        varchar_64 token_hash "UNIQUE, SHA-256 hex"
        timestamptz expires_at "> created_at"
        timestamptz revoked_at "nullable"
        timestamptz created_at
    }

    articles {
        uuid id PK "DEFAULT uuidv7()"
        uuid author_id FK "ON DELETE RESTRICT"
        varchar_255 title
        varchar_255 slug "UNIQUE LOWER(slug)"
        text content
        varchar_20 status "DRAFT | PUBLISHED | ARCHIVED"
        timestamptz published_at "required when PUBLISHED"
        timestamptz created_at
        timestamptz updated_at
    }

    categories {
        uuid id PK "DEFAULT uuidv7()"
        varchar_100 name "UNIQUE LOWER(name)"
        varchar_100 slug "UNIQUE LOWER(slug)"
        timestamptz created_at
        timestamptz updated_at
    }

    article_categories {
        uuid article_id PK,FK "ON DELETE CASCADE"
        uuid category_id PK,FK "ON DELETE RESTRICT"
    }

    comments {
        uuid id PK "DEFAULT uuidv7()"
        uuid article_id FK "ON DELETE CASCADE"
        uuid author_id FK "ON DELETE RESTRICT"
        text content
        timestamptz created_at
        timestamptz updated_at
    }

    users ||--o{ refresh_tokens : "owns"
    refresh_tokens o|--o| refresh_tokens : "replaced_by"
    users ||--o{ articles : "authors"
    users ||--o{ comments : "writes"
    articles ||--o{ comments : "has"
    articles ||--o{ article_categories : "tagged"
    categories ||--o{ article_categories : "contains"
```

Notable PostgreSQL details:
- **UUIDv7 primary keys:** Hibernate generates UUIDv7 identifiers (`@UuidGenerator(style = VERSION_7)`) and SQL defaults also use PostgreSQL 18's `uuidv7()`.
- **Case-insensitive uniqueness:** Functional unique indexes on `LOWER(username)`, `LOWER(email)`, `LOWER(articles.slug)`, `LOWER(categories.name)`, and `LOWER(categories.slug)`.
- **Read-optimized indexes:** Partial index `idx_articles_published_at ON articles (published_at DESC) WHERE status = 'PUBLISHED'`, and composite index `idx_comments_article_created ON comments (article_id, created_at DESC)`.
- **Check constraints:** Enforces valid roles/statuses, non-blank text columns, `published_at IS NOT NULL` when `status = 'PUBLISHED'`, `expires_at > created_at`, and lowercase hex SHA-256 format (`^[0-9a-f]{64}$`) for `token_hash`.
- **Referential integrity:** Deleting an article cascades its `article_categories` links and `comments`. Deleting a category that is still referenced by articles is blocked (`ON DELETE RESTRICT`) and returns `409 Conflict` from the API.

## Authentication & Refresh Token Rotation

```mermaid
sequenceDiagram
    participant Client
    participant API as Blog API
    participant DB as PostgreSQL

    Client->>API: POST /api/v1/auth/login (identifier, password)
    API->>DB: Verify BCrypt password, insert refresh_token (hash, new family_id)
    API-->>Client: 200 OK (accessToken, refreshToken_1, expiresIn, user)

    Client->>API: Request protected endpoint (Authorization: Bearer accessToken)
    API-->>Client: 200 OK

    Client->>API: POST /api/v1/auth/refresh (refreshToken_1)
    API->>DB: Hash token, verify active & unexpired
    API->>DB: Insert refreshToken_2 (same family_id), revoke token_1 (replaced_by_id = token_2)
    API-->>Client: 200 OK (new accessToken, refreshToken_2)

    Note over Client,DB: Reuse detection if a revoked token is replayed
    Client->>API: POST /api/v1/auth/refresh (refreshToken_1)
    API->>DB: Revoke all active tokens in family_id (committed via noRollbackFor)
    API-->>Client: 401 Unauthorized
```

- **Access token (JWT, HS256):** Signed with `app.security.jwt.secret` (must Base64-decode to at least 32 bytes; validated at startup). Claims: `iss`, `sub` (user UUID), `iat`, `exp`, `username`, and `role`. The `role` claim maps to `ROLE_USER` or `ROLE_ADMIN`.
- **Refresh token (opaque):** 32 cryptographically random bytes encoded as unpadded Base64URL. Only its lowercase SHA-256 hex digest is persisted in `refresh_tokens`.
- **Logout:** `POST /api/v1/auth/logout` revokes the supplied refresh token (idempotent; always returns `204 No Content`). Note that presenting a revoked token later at `/api/v1/auth/refresh` triggers family revocation and returns `401`.
- **Enumeration protection:** Login accepts either username or email (case-insensitive) and returns a uniform `401 Unauthorized` (`"Invalid credentials"`) for unknown accounts or wrong passwords.
- **Reserved identifiers:** Username `me` (case-insensitive) is reserved and rejected with `409 Conflict` so it never collides with `GET /api/v1/users/me`.

## Authorization Matrix

| Action | Anonymous | Authenticated `USER` | Owner | `ADMIN` |
| --- | :---: | :---: | :---: | :---: |
| Register / Login / Refresh / Logout | Yes | Yes | Yes | Yes |
| View own profile (`GET /users/me`) | No (`401`) | Yes | Yes | Yes |
| View public profile (`GET /users/{username}`) | Yes | Yes | Yes | Yes |
| List / view categories | Yes | Yes | Yes | Yes |
| Create / update / delete categories | No (`401`) | No (`403`) | No (`403`) | Yes |
| List published articles & comments | Yes | Yes | Yes | Yes |
| View own articles (`GET /articles/me`) | No (`401`) | Yes | Yes | Yes |
| View unpublished article (`DRAFT`/`ARCHIVED`) | No (`404`) | No (`404`) | Yes | Yes |
| Create article | No (`401`) | Yes | Yes | Yes |
| Update / publish / archive / delete article | No (`401`) | No (`403`) | Yes | Yes |
| Post comment on `PUBLISHED` article | No (`401`) | Yes | Yes | Yes |
| Post comment on unpublished article | No (`401`) | No (`404`) | No (`409`) | No (`409`) |
| Edit comment | No (`401`) | No (`403`) | Yes | No (`403`) |
| Delete comment | No (`401`) | No (`403`) | Yes | Yes |

## Getting Started

### Prerequisites

- **Java 25**
- **Docker** (used by Spring Boot Docker Compose for local PostgreSQL `18` and by Testcontainers during tests)

### Configuration

All settings live in `src/main/resources/application.properties` and can be overridden with environment variables:

| Environment Variable | Property | Default |
| --- | --- | --- |
| `DB_URL` | `spring.datasource.url` | `jdbc:postgresql://localhost:5433/blog` |
| `DB_USERNAME` | `spring.datasource.username` | `blog` |
| `DB_PASSWORD` | `spring.datasource.password` | `blog` |
| `JWT_SECRET` | `app.security.jwt.secret` | Dev-only Base64 secret *(must override in production with a Base64-encoded 32+ byte secret)* |
| — | `app.security.jwt.issuer` | `blog-api` |
| — | `app.security.jwt.access-token-ttl` | `15m` |
| — | `app.security.jwt.refresh-token-ttl` | `7d` |
| — | `spring.docker.compose.lifecycle-management` | `start_only` |
| — | `spring.jpa.hibernate.ddl-auto` | `validate` |
| — | `spring.jpa.open-in-view` | `false` |
| — | `spring.jpa.properties.hibernate.jdbc.time_zone` | `UTC` |

Generate a strong production `JWT_SECRET`:

```bash
openssl rand -base64 48
```

### Run Locally

```bash
./mvnw spring-boot:run
```

Spring Boot Docker Compose automatically starts the `postgres:18` service defined in `compose.yaml` (port `5433` on host → `5432` in container, volume mounted at `/var/lib/postgresql`), Flyway applies `V1` and `V2`, and Hibernate validates every entity mapping against the schema. Because `lifecycle-management=start_only` is set, the Postgres container stays running across dev restarts.

To start or stop PostgreSQL manually:

```bash
docker compose up -d
docker compose down
```

The API listens on `http://localhost:8080` by default.

### Run Tests

```bash
./mvnw test
```

The test suite includes:
- `SlugUtilsTest` — unit tests for slug normalization, diacritics, fallbacks, and truncation.
- `ArticleSpecificationsTest` — unit test for SQL `LIKE` wildcard/backslash escaping.
- `BlogApplicationTests` — verifies Flyway migrations and all schema tables on `postgres:18`.
- `AuthIntegrationTest` — registration, duplicate detection, login by email/username, validation `ProblemDetail`, `/users/me` and public profiles, refresh rotation, reuse-detection family revocation, and logout.
- `CategoryArticleIntegrationTest` — category RBAC, duplicate conflicts, slug collisions and reserved `me`, draft visibility, ownership checks, filtering by category/search (including literal `%` wildcard escaping), `VIA_DTO` pagination metadata, archiving, FK-protected category deletion, malformed UUID `400`, and wrong HTTP method `405`.
- `CommentIntegrationTest` — anonymous reads, draft comment rejection (`404`/`409`), validation errors, author-only edits (including denying `ADMIN`), and `ADMIN` comment moderation deletes.

### Creating the First `ADMIN` User

Public registration (`POST /api/v1/auth/register`) always assigns the `USER` role. To promote an existing user to `ADMIN` locally:

```sql
UPDATE users SET role = 'ADMIN' WHERE LOWER(username) = 'your_username';
```

After updating the role, log in again or refresh tokens to receive a JWT with `"role": "ADMIN"`.

## API Reference

All endpoints are prefixed with `/api/v1`. Protected routes require:

```http
Authorization: Bearer <accessToken>
```

### Auth (`/api/v1/auth`)

| Method | Path | Auth | Success | Description |
| --- | --- | --- | --- | --- |
| `POST` | `/auth/register` | Public | `201 Created` | Registers a `USER` and returns `AuthResponse`. Username `me` is reserved (`409`). |
| `POST` | `/auth/login` | Public | `200 OK` | Authenticates by `identifier` (username or email) and `password`. Returns `AuthResponse`. |
| `POST` | `/auth/refresh` | Public | `200 OK` | Rotates a valid refresh token and returns a new `AuthResponse`. |
| `POST` | `/auth/logout` | Public | `204 No Content` | Revokes the supplied refresh token (idempotent). |

Request validation rules:
- `RegisterRequest`: `username` (`@NotBlank`, 3–50 chars, `^[a-zA-Z0-9_-]+$`), `email` (`@NotBlank`, `@Email`, max 254), `password` (`@NotBlank`, 8–100 chars).
- `LoginRequest`: `identifier` (`@NotBlank`), `password` (`@NotBlank`).
- `RefreshTokenRequest`: `refreshToken` (`@NotBlank`).

`AuthResponse` fields: `accessToken`, `tokenType` (`"Bearer"`), `expiresIn` (seconds, default `900`), `refreshToken`, `user` (`id`, `username`, `email`, `role`, `createdAt`).

### Users (`/api/v1/users`)

| Method | Path | Auth | Success | Description |
| --- | --- | --- | --- | --- |
| `GET` | `/users/me` | Authenticated | `200 OK` | Returns `UserResponse` (`id`, `username`, `email`, `role`, `createdAt`). |
| `GET` | `/users/{username}` | Public | `200 OK` | Returns `PublicUserResponse` (`id`, `username`, `createdAt` — omits `email`). Case-insensitive lookup. |

### Categories (`/api/v1/categories`)

| Method | Path | Auth | Success | Description |
| --- | --- | --- | --- | --- |
| `GET` | `/categories` | Public | `200 OK` | Lists all categories sorted by `name` ascending. |
| `GET` | `/categories/{slug}` | Public | `200 OK` | Fetches a single category by slug (case-insensitive). |
| `POST` | `/categories` | `ADMIN` | `201 Created` | Creates a category and generates its slug (`409` on duplicate name/slug). |
| `PUT` | `/categories/{id}` | `ADMIN` | `200 OK` | Updates category name and regenerates slug (`409` on conflict). |
| `DELETE` | `/categories/{id}` | `ADMIN` | `204 No Content` | Deletes a category (`409` if still assigned to any article). |

Request validation rules:
- `CreateCategoryRequest` / `UpdateCategoryRequest`: `name` (`@NotBlank`, max 100 chars).

`CategoryResponse` fields: `id`, `name`, `slug`, `createdAt`, `updatedAt`.

### Articles (`/api/v1/articles`)

| Method | Path | Auth | Query Params | Success | Description |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/articles` | Public | `category`, `q`, `page`, `size`, `sort` | `200 OK` | Paginated list of `PUBLISHED` articles (default `size=10`, `sort=publishedAt,desc`). |
| `GET` | `/articles/me` | Authenticated | `status`, `page`, `size`, `sort` | `200 OK` | Paginated list of caller's own articles (default `size=10`, `sort=updatedAt,desc`). |
| `GET` | `/articles/{slug}` | Optional | — | `200 OK` | Full article details. Unpublished articles return `404` unless caller is owner or `ADMIN`. |
| `POST` | `/articles` | Authenticated | — | `201 Created` | Creates a `DRAFT` article with a unique slug (`me` is reserved → `me-2`). |
| `PUT` | `/articles/{id}` | Owner / `ADMIN` | — | `200 OK` | Updates `title`, `content`, and replaces `categories`. Slug is unchanged. |
| `POST` | `/articles/{id}/publish` | Owner / `ADMIN` | — | `200 OK` | Sets status to `PUBLISHED` and sets `publishedAt` if not already set. |
| `POST` | `/articles/{id}/archive` | Owner / `ADMIN` | — | `200 OK` | Sets status to `ARCHIVED` (retains `publishedAt`). |
| `DELETE` | `/articles/{id}` | Owner / `ADMIN` | — | `204 No Content` | Deletes the article and cascades its category links and comments. |

Request validation & behavior notes:
- `CreateArticleRequest` / `UpdateArticleRequest`: `title` (`@NotBlank`, max 255 chars), `content` (`@NotBlank`), `categoryIds` (optional `Set<UUID>`; returns `404` if any ID is missing).
- On `PUT /articles/{id}`, omitting `categoryIds` or passing `[]` clears all categories assigned to the article.
- `ArticleSummaryResponse` includes an auto-generated `excerpt` (up to 200 characters, trimmed cleanly at a word boundary with `...` when truncated) instead of full `content`.
- `ArticleResponse` returns full `content`, `status`, `publishedAt`, `createdAt`, `updatedAt`, `author` (`id`, `username`), and sorted `categories` (`id`, `name`, `slug`).
- Query parameter `q` performs a case-insensitive substring match against `title` and `content` (literal `%`, `_`, and `\` characters are escaped).
- Paginated responses use Spring Data's stable `VIA_DTO` JSON structure (`content` array + `page` object with `size`, `number`, `totalElements`, `totalPages`).

### Comments (`/api/v1`)

| Method | Path | Auth | Query Params | Success | Description |
| --- | --- | --- | --- | --- | --- |
| `GET` | `/articles/{slug}/comments` | Optional | `page`, `size`, `sort` | `200 OK` | Paginated comments (default `size=20`, `sort=createdAt,desc`). Returns `404` for hidden drafts/archived articles. |
| `POST` | `/articles/{slug}/comments` | Authenticated | — | `201 Created` | Posts a comment on a `PUBLISHED` article (`404` for others' unpublished articles, `409` for owner/admin on unpublished articles). |
| `PUT` | `/comments/{id}` | Author only | — | `200 OK` | Updates comment content (`403` for non-authors, including `ADMIN`). |
| `DELETE` | `/comments/{id}` | Author / `ADMIN` | — | `204 No Content` | Deletes a comment. |

Request validation rules:
- `CreateCommentRequest` / `UpdateCommentRequest`: `content` (`@NotBlank`, max 5000 chars).

`CommentResponse` fields: `id`, `articleId`, `content`, `author` (`id`, `username`), `createdAt`, `updatedAt`.

## Error Handling

Errors use RFC 9457 `ProblemDetail` JSON (`application/problem+json` from security filters and MVC exception handling).

Example validation error (`400 Bad Request`):

```json
{
  "type": "about:blank",
  "title": "Validation Failed",
  "status": 400,
  "detail": "One or more fields are invalid",
  "errors": {
    "username": "Username must be between 3 and 50 characters",
    "email": "Email must be valid",
    "password": "Password must be between 8 and 100 characters"
  }
}
```

| Status | Title | Trigger |
| --- | --- | --- |
| `400` | `Validation Failed` / `Malformed Request` / `Invalid Parameter` / `Missing Parameter` | Bean validation errors, constraint violations, unreadable JSON, malformed UUID/typed parameters, missing required query params |
| `401` | `Unauthorized` | Missing/invalid/expired JWT, invalid credentials, invalid/expired/reused refresh token |
| `403` | `Forbidden` | Insufficient role or ownership violation |
| `404` | `Not Found` | Missing entity, missing referenced category, unknown route, or inaccessible draft/archived article |
| `405` | `Method Not Allowed` | Unsupported HTTP method for an endpoint |
| `409` | `Conflict` | Duplicate username/email/category, reserved username `me`, deleting a category in use, commenting on an unpublished article, or DB integrity conflict |
| `500` | `Internal Server Error` | Unexpected server error (stack trace logged server-side, safe message returned) |

## Quick `curl` Walkthrough

```bash
# 1. Register and capture tokens (requires jq)
AUTH=$(curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"alice","email":"alice@example.com","password":"strong-password-1"}')

TOKEN=$(echo "$AUTH" | jq -r '.accessToken')
REFRESH=$(echo "$AUTH" | jq -r '.refreshToken')

# 2. Fetch authenticated profile
curl -s http://localhost:8080/api/v1/users/me \
  -H "Authorization: Bearer $TOKEN"

# 3. Create and publish an article
ARTICLE=$(curl -s -X POST http://localhost:8080/api/v1/articles \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"title":"Getting Started with Spring Boot","content":"PostgreSQL 18 and Flyway make schema management predictable."}')

ARTICLE_ID=$(echo "$ARTICLE" | jq -r '.id')
ARTICLE_SLUG=$(echo "$ARTICLE" | jq -r '.slug')

curl -s -X POST "http://localhost:8080/api/v1/articles/$ARTICLE_ID/publish" \
  -H "Authorization: Bearer $TOKEN"

# 4. Comment on the published article
curl -s -X POST "http://localhost:8080/api/v1/articles/$ARTICLE_SLUG/comments" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"content":"First comment!"}'

# 5. Query public articles
curl -s "http://localhost:8080/api/v1/articles?q=spring&page=0&size=10"

# 6. Rotate refresh token and log out
NEW_REFRESH=$(curl -s -X POST http://localhost:8080/api/v1/auth/refresh \
  -H "Content-Type: application/json" \
  -d "{\"refreshToken\":\"$REFRESH\"}" | jq -r '.refreshToken')

curl -i -X POST http://localhost:8080/api/v1/auth/logout \
  -H "Content-Type: application/json" \
  -d "{\"refreshToken\":\"$NEW_REFRESH\"}"
```

## Notes

- **Override `JWT_SECRET` outside local development:** The default value in `application.properties` is strictly for local runs.
- **Bootstrap `ADMIN` via SQL:** There is no public endpoint or startup seed that creates an `ADMIN` account.
