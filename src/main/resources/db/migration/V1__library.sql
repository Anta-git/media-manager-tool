CREATE TABLE photos (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    path        text NOT NULL UNIQUE,
    folder      text NOT NULL,
    name        text NOT NULL,
    ext         text NOT NULL,
    size        bigint NOT NULL,
    modified_ns bigint NOT NULL,
    width       integer,
    height      integer,
    taken       timestamp NOT NULL,
    date_source text NOT NULL,
    camera      text,
    error       text,
    missing     boolean NOT NULL DEFAULT false,
    favorite    boolean NOT NULL DEFAULT false
);
CREATE INDEX photos_taken ON photos (taken DESC, id) WHERE NOT missing;

CREATE TABLE tags (
    id   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL UNIQUE
);

-- source says who added the tag: 'file' tags are replaced on a rescan, 'user' tags are not.
CREATE TABLE photo_tags (
    photo_id bigint NOT NULL REFERENCES photos ON DELETE CASCADE,
    tag_id   bigint NOT NULL REFERENCES tags ON DELETE CASCADE,
    source   text NOT NULL CHECK (source IN ('file', 'user')),
    PRIMARY KEY (photo_id, tag_id)
);
CREATE INDEX photo_tags_tag ON photo_tags (tag_id, photo_id);

CREATE TABLE jobs (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    type             text NOT NULL,
    argument         text NOT NULL,
    state            text NOT NULL DEFAULT 'queued'
                     CHECK (state IN ('queued', 'running', 'done', 'failed', 'cancelled')),
    message          text,
    done             integer NOT NULL DEFAULT 0,
    total            integer NOT NULL DEFAULT 0,
    attempts         integer NOT NULL DEFAULT 0,
    worker           uuid,
    lease_until      timestamptz,
    cancel_requested boolean NOT NULL DEFAULT false,
    created_at       timestamptz NOT NULL DEFAULT now(),
    finished_at      timestamptz
);
CREATE INDEX jobs_waiting ON jobs (id) WHERE state IN ('queued', 'running');
-- Asking twice for the same work gives one job.
CREATE UNIQUE INDEX jobs_no_twins ON jobs (type, argument) WHERE state IN ('queued', 'running');
