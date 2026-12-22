-- GET /backup/v1/changes pages by whole commits (a page never cuts a commit): each commit records the last journal
-- number it wrote and how many entries it carried.
ALTER TABLE backup_commit
    ADD COLUMN last_seq    bigint  NOT NULL,
    ADD COLUMN entry_count integer NOT NULL,
    ADD CONSTRAINT backup_commit_entries CHECK (entry_count >= 0);
CREATE INDEX backup_commit_last_seq_idx ON backup_commit (user_id, last_seq);
-- Lazy release of expired upload reservations, per account (no cross-account job needed).
CREATE INDEX backup_object_pending_idx ON backup_object (user_id, created_at) WHERE status = 'PENDING';
