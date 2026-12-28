-- Remembered between searches, and only trusted while the file's size and time still match.
CREATE TABLE fingerprints (
    photo_id    bigint PRIMARY KEY REFERENCES photos ON DELETE CASCADE,
    size        bigint NOT NULL,
    modified_ns bigint NOT NULL,
    sha256      bytea,
    signature   bytea -- empty if the picture can only match an identical file, such as an animation
);

CREATE TABLE duplicates (
    photo_id    bigint PRIMARY KEY REFERENCES photos ON DELETE CASCADE,
    group_id    integer NOT NULL,
    size        bigint NOT NULL, -- the file as it was when it was compared
    modified_ns bigint NOT NULL,
    match       text NOT NULL CHECK (match IN ('best', 'exact', 'picture')),
    keep        boolean NOT NULL,
    removing    boolean NOT NULL DEFAULT false, -- the user confirmed this one
    CHECK (NOT (keep AND removing))
);
CREATE INDEX duplicates_group ON duplicates (group_id);

-- A file that was edited and scanned again is no longer known to be a copy of anything.
CREATE VIEW current_duplicates AS
    SELECT d.* FROM duplicates d JOIN photos p ON p.id = d.photo_id
    WHERE NOT p.missing AND p.size = d.size AND p.modified_ns = d.modified_ns;

CREATE TABLE removals (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    removed_at timestamptz NOT NULL DEFAULT now(),
    path       text NOT NULL,
    kept       text,
    size       bigint NOT NULL,
    error      text -- why the file was left alone
);
