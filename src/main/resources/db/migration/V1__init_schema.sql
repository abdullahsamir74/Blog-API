-- =====================================================
-- V1: Initial Blog API Schema
-- PostgreSQL 18+
-- =====================================================
-- =====================================================
-- 1. USERS
-- =====================================================
CREATE TABLE users (
  id uuid PRIMARY KEY DEFAULT uuidv7(),
  username varchar(50) NOT NULL,
  email varchar(254) NOT NULL,
  password_hash varchar(255) NOT NULL,
  role varchar(50) NOT NULL DEFAULT 'USER',
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_users_role CHECK (role IN ('USER', 'ADMIN')),
  CONSTRAINT chk_users_username CHECK (LENGTH(TRIM(username)) > 0),
  CONSTRAINT chk_users_email CHECK (LENGTH(TRIM(email)) > 0)
);


CREATE UNIQUE INDEX uk_users_username_lower ON users (LOWER(username));


CREATE UNIQUE INDEX uk_users_email_lower ON users (LOWER(email));


-- =====================================================
-- 2. REFRESH TOKENS
-- =====================================================
CREATE TABLE refresh_tokens (
  id uuid PRIMARY KEY DEFAULT uuidv7(),
  user_id uuid NOT NULL,
  token_hash varchar(64) NOT NULL,
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_refresh_tokens_hash UNIQUE (token_hash),
  CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
  CONSTRAINT chk_refresh_tokens_expiration CHECK (expires_at > created_at),
  CONSTRAINT chk_refresh_tokens_hash CHECK (token_hash ~ '^[0-9a-f]{64}$')
);


CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens (user_id);


-- =====================================================
-- 3. ARTICLES
-- =====================================================
CREATE TABLE articles (
  id uuid PRIMARY KEY DEFAULT uuidv7(),
  author_id uuid NOT NULL,
  title varchar(255) NOT NULL,
  slug varchar(255) NOT NULL,
  content text NOT NULL,
  status varchar(20) NOT NULL DEFAULT 'DRAFT',
  published_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_articles_author FOREIGN KEY (author_id) REFERENCES users (id) ON DELETE RESTRICT,
  CONSTRAINT chk_articles_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
  CONSTRAINT chk_articles_title CHECK (LENGTH(TRIM(title)) > 0),
  CONSTRAINT chk_articles_slug CHECK (LENGTH(TRIM(slug)) > 0),
  CONSTRAINT chk_articles_content CHECK (LENGTH(TRIM(content)) > 0),
  CONSTRAINT chk_articles_published_at CHECK (
    status <> 'PUBLISHED'
    OR published_at IS NOT NULL
  )
);


CREATE UNIQUE INDEX uk_articles_slug_lower ON articles (LOWER(slug));


CREATE INDEX idx_articles_author_id ON articles (author_id);


CREATE INDEX idx_articles_published_at ON articles (published_at DESC)
WHERE
  status = 'PUBLISHED';


-- =====================================================
-- 4. CATEGORIES
-- =====================================================
CREATE TABLE categories (
  id uuid PRIMARY KEY DEFAULT uuidv7(),
  name varchar(100) NOT NULL,
  slug varchar(100) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_categories_name CHECK (LENGTH(TRIM(name)) > 0),
  CONSTRAINT chk_categories_slug CHECK (LENGTH(TRIM(slug)) > 0)
);


CREATE UNIQUE INDEX uk_categories_name_lower ON categories (LOWER(name));


CREATE UNIQUE INDEX uk_categories_slug_lower ON categories (LOWER(slug));


-- =====================================================
-- 5. ARTICLE CATEGORIES
-- =====================================================
CREATE TABLE article_categories (
  article_id uuid NOT NULL,
  category_id uuid NOT NULL,
  CONSTRAINT pk_article_categories PRIMARY KEY (article_id, category_id),
  CONSTRAINT fk_article_categories_article FOREIGN KEY (article_id) REFERENCES articles (id) ON DELETE CASCADE,
  CONSTRAINT fk_article_categories_category FOREIGN KEY (category_id) REFERENCES categories (id) ON DELETE RESTRICT
);


CREATE INDEX idx_article_categories_category_id ON article_categories (category_id);


-- =====================================================
-- 6. COMMENTS
-- =====================================================
CREATE TABLE comments (
  id uuid PRIMARY KEY DEFAULT uuidv7(),
  article_id uuid NOT NULL,
  author_id uuid NOT NULL,
  content text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_comments_article FOREIGN KEY (article_id) REFERENCES articles (id) ON DELETE CASCADE,
  CONSTRAINT fk_comments_author FOREIGN KEY (author_id) REFERENCES users (id) ON DELETE RESTRICT,
  CONSTRAINT chk_comments_content CHECK (LENGTH(TRIM(content)) > 0)
);


CREATE INDEX idx_comments_article_created ON comments (article_id, created_at DESC);


CREATE INDEX idx_comments_author_id ON comments (author_id);