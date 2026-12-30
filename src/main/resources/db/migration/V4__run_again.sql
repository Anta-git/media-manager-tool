-- Asked for while it was already running, so it has to run once more: pictures may have been added behind its back.
ALTER TABLE jobs ADD COLUMN again boolean NOT NULL DEFAULT false;
