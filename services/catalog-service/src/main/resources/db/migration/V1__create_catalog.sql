CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS unaccent;

CREATE OR REPLACE FUNCTION immutable_unaccent(text)
RETURNS text
AS $$
    SELECT public.unaccent($1)
$$ LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT;

CREATE TABLE people (
    id UUID PRIMARY KEY,
    name TEXT NOT NULL,
    name_normalized TEXT GENERATED ALWAYS AS (lower(immutable_unaccent(name))) STORED,
    biography TEXT NOT NULL DEFAULT '',
    birth_year INTEGER,
    disciplines TEXT[] NOT NULL,
    archived BOOLEAN NOT NULL DEFAULT FALSE,
    version INTEGER NOT NULL DEFAULT 1,
    created_by TEXT NOT NULL DEFAULT 'system',
    updated_by TEXT NOT NULL DEFAULT 'system',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_people_name_non_blank CHECK (length(btrim(name)) > 0),
    CONSTRAINT chk_people_birth_year CHECK (birth_year IS NULL OR (birth_year >= 1850 AND birth_year <= 2030)),
    CONSTRAINT chk_people_disciplines_non_empty CHECK (cardinality(disciplines) > 0),
    CONSTRAINT chk_people_version_positive CHECK (version > 0)
);

CREATE INDEX idx_people_name_trgm ON people USING GIN (name_normalized gin_trgm_ops);
CREATE INDEX idx_people_name_id ON people (name_normalized ASC, id ASC);
CREATE INDEX idx_people_updated_id ON people (updated_at DESC, id DESC);
CREATE INDEX idx_people_disciplines ON people USING GIN (disciplines);
CREATE INDEX idx_people_archived ON people (archived);

CREATE TABLE artworks (
    id UUID PRIMARY KEY,
    storage_key TEXT NOT NULL UNIQUE,
    thumbnail_key TEXT NOT NULL UNIQUE,
    content_type TEXT NOT NULL,
    width INTEGER NOT NULL CHECK (width > 0),
    height INTEGER NOT NULL CHECK (height > 0),
    size_bytes BIGINT NOT NULL CHECK (size_bytes > 0),
    sha256 TEXT NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE movies (
    id UUID PRIMARY KEY,
    title TEXT NOT NULL,
    title_normalized TEXT GENERATED ALWAYS AS (lower(immutable_unaccent(title))) STORED,
    synopsis TEXT NOT NULL DEFAULT '',
    release_year INTEGER NOT NULL CHECK (release_year >= 1888 AND release_year <= 2035),
    runtime_minutes INTEGER NOT NULL CHECK (runtime_minutes >= 1 AND runtime_minutes <= 1440),
    genres TEXT[] NOT NULL,
    rating DOUBLE PRECISION CHECK (rating IS NULL OR (rating >= 0.0 AND rating <= 10.0)),
    artwork_id UUID REFERENCES artworks(id) ON DELETE SET NULL,
    version INTEGER NOT NULL DEFAULT 1 CHECK (version > 0),
    created_by TEXT NOT NULL DEFAULT 'system',
    updated_by TEXT NOT NULL DEFAULT 'system',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_movies_title_non_blank CHECK (length(btrim(title)) > 0),
    CONSTRAINT chk_movies_genres_non_empty CHECK (cardinality(genres) > 0)
);

CREATE INDEX idx_movies_title_trgm ON movies USING GIN (title_normalized gin_trgm_ops);
CREATE INDEX idx_movies_genres ON movies USING GIN (genres);
CREATE INDEX idx_movies_year_id ON movies (release_year DESC, id DESC);
CREATE INDEX idx_movies_title_id ON movies (title_normalized ASC, id ASC);
CREATE INDEX idx_movies_rating_id ON movies (COALESCE(rating, -1.0) DESC, id DESC);
CREATE INDEX idx_movies_updated_id ON movies (updated_at DESC, id DESC);

CREATE TABLE movie_credits (
    id UUID PRIMARY KEY,
    movie_id UUID NOT NULL REFERENCES movies(id) ON DELETE CASCADE,
    person_id UUID NOT NULL REFERENCES people(id) ON DELETE RESTRICT,
    role TEXT NOT NULL,
    character_name TEXT NOT NULL DEFAULT '',
    billing_order INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uq_movie_credit UNIQUE (movie_id, person_id, role, character_name)
);

CREATE INDEX idx_movie_credits_movie_id ON movie_credits (movie_id, billing_order ASC, id ASC);
CREATE INDEX idx_movie_credits_person_id ON movie_credits (person_id);

CREATE TABLE artwork_upload_jobs (
    id UUID PRIMARY KEY,
    movie_id UUID NOT NULL REFERENCES movies(id) ON DELETE CASCADE,
    staging_key TEXT NOT NULL UNIQUE,
    content_type TEXT NOT NULL,
    size_bytes BIGINT NOT NULL CHECK (size_bytes > 0),
    status TEXT NOT NULL,
    error_message TEXT,
    artwork_id UUID REFERENCES artworks(id) ON DELETE SET NULL,
    created_by TEXT NOT NULL DEFAULT 'system',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_artwork_jobs_movie_id ON artwork_upload_jobs (movie_id);

CREATE TABLE user_watchlists (
    user_id TEXT NOT NULL,
    movie_id UUID NOT NULL REFERENCES movies(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, movie_id)
);

CREATE INDEX idx_user_watchlists_user_created ON user_watchlists (user_id, created_at DESC);
