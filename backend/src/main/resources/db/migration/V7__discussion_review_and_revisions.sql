-- PostgreSQL enforces each review against the current revision at commit.
-- A concurrent edit and review cannot approve stale content.
CREATE FUNCTION validate_post_review() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    current_revision INTEGER;
    author BIGINT;
    reviewer_role TEXT;
BEGIN
    PERFORM 1 FROM posts WHERE id = NEW.post_id FOR UPDATE;
    SELECT max(revision) INTO current_revision FROM post_revisions WHERE post_id = NEW.post_id;
    IF current_revision IS DISTINCT FROM NEW.revision THEN
        RAISE EXCEPTION 'review must match current revision' USING ERRCODE = '23514';
    END IF;

    SELECT author_id INTO author FROM posts WHERE id = NEW.post_id;
    SELECT role INTO reviewer_role FROM users WHERE id = NEW.reviewer_id;
    IF author = NEW.reviewer_id OR reviewer_role NOT IN ('MODERATOR', 'ADMIN') THEN
        RAISE EXCEPTION 'reviewer is not authorized' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER post_reviews_validate_current
BEFORE INSERT ON post_reviews
FOR EACH ROW EXECUTE FUNCTION validate_post_review();

-- Review decisions are append-only. Repeated reviews for one version are errors.
REVOKE UPDATE, DELETE, TRUNCATE ON post_reviews FROM guardian_app;

