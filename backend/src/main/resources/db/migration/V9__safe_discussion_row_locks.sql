-- The app role can request these locks without gaining UPDATE permission on posts.
CREATE FUNCTION lock_discussion_post(target_post BIGINT, target_episode BIGINT)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    PERFORM 1 FROM public.posts WHERE id = target_post AND episode_id = target_episode FOR UPDATE;
    RETURN FOUND;
END;
$$;

REVOKE ALL ON FUNCTION lock_discussion_post(BIGINT, BIGINT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION lock_discussion_post(BIGINT, BIGINT) TO guardian_app;

CREATE OR REPLACE FUNCTION validate_post_review() RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    current_revision INTEGER;
    author BIGINT;
    reviewer_role TEXT;
BEGIN
    PERFORM 1 FROM public.posts WHERE id = NEW.post_id FOR UPDATE;
    SELECT max(revision) INTO current_revision FROM public.post_revisions WHERE post_id = NEW.post_id;
    IF current_revision IS DISTINCT FROM NEW.revision THEN
        RAISE EXCEPTION 'review must match current revision' USING ERRCODE = '23514';
    END IF;

    SELECT author_id INTO author FROM public.posts WHERE id = NEW.post_id;
    SELECT role INTO reviewer_role FROM public.users WHERE id = NEW.reviewer_id;
    IF author = NEW.reviewer_id OR reviewer_role NOT IN ('MODERATOR', 'ADMIN') THEN
        RAISE EXCEPTION 'reviewer is not authorized' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
