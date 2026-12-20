-- Local IDs stay stable when the provider corrects a title or episode number.
CREATE TABLE shows (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tvmaze_id BIGINT NOT NULL UNIQUE CHECK (tvmaze_id > 0),
    title TEXT NOT NULL CHECK (btrim(title) <> ''),
    summary TEXT,
    premiered_on DATE,
    source_url TEXT NOT NULL CHECK (btrim(source_url) <> '')
);

CREATE INDEX shows_title_idx ON shows (lower(title), id);

CREATE TABLE seasons (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    show_id BIGINT NOT NULL REFERENCES shows(id),
    tvmaze_id BIGINT NOT NULL UNIQUE CHECK (tvmaze_id > 0),
    season_number INTEGER NOT NULL CHECK (season_number >= 0),
    title TEXT,
    premiered_on DATE,
    UNIQUE (show_id, season_number)
);

CREATE TABLE episodes (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    season_id BIGINT NOT NULL REFERENCES seasons(id),
    tvmaze_id BIGINT NOT NULL UNIQUE CHECK (tvmaze_id > 0),
    -- Some specials and upcoming episodes have no assigned number.
    episode_number INTEGER CHECK (episode_number > 0),
    title TEXT,
    summary TEXT,
    aired_on DATE,
    UNIQUE (season_id, episode_number)
);

CREATE TABLE genres (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name TEXT NOT NULL CHECK (name = btrim(name) AND name <> '')
);
CREATE UNIQUE INDEX genres_name_idx ON genres (lower(name));

CREATE TABLE show_genres (
    show_id BIGINT NOT NULL REFERENCES shows(id),
    genre_id BIGINT NOT NULL REFERENCES genres(id),
    PRIMARY KEY (show_id, genre_id)
);
CREATE INDEX show_genres_by_genre_idx ON show_genres (genre_id, show_id);

GRANT SELECT, INSERT, UPDATE (title, summary, premiered_on, source_url) ON shows TO guardian_app;
GRANT SELECT, INSERT, UPDATE (season_number, title, premiered_on) ON seasons TO guardian_app;
GRANT SELECT, INSERT, UPDATE (episode_number, title, summary, aired_on) ON episodes TO guardian_app;
GRANT SELECT, INSERT ON genres TO guardian_app;
GRANT SELECT, INSERT, DELETE ON show_genres TO guardian_app;
