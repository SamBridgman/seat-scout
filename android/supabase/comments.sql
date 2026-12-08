-- Run in the Supabase SQL Editor after creating public.study_area.
BEGIN;

CREATE TABLE public.location_comments (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    area_id bigint NOT NULL REFERENCES public.study_area(id) ON DELETE CASCADE,
    author_id uuid NOT NULL DEFAULT auth.uid() REFERENCES auth.users(id) ON DELETE CASCADE,
    body text NOT NULL CHECK (char_length(body) BETWEEN 1 AND 500 AND body ~ '[^[:space:]]'),
    created_at timestamptz NOT NULL DEFAULT statement_timestamp()
);

CREATE INDEX location_comments_area_created_idx
    ON public.location_comments (area_id, created_at DESC, id DESC);
CREATE INDEX location_comments_author_idx ON public.location_comments (author_id);

ALTER TABLE public.location_comments ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.location_comments FROM PUBLIC, anon, authenticated;
GRANT SELECT (id, area_id, body, created_at) ON public.location_comments TO anon, authenticated;
GRANT INSERT (id, area_id, body) ON public.location_comments TO authenticated;

CREATE SCHEMA IF NOT EXISTS seat_scout_private;

-- Read the current Auth record instead of trusting user-supplied metadata or an old email claim.
CREATE FUNCTION seat_scout_private.can_post_location_comment() RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
    SELECT EXISTS (
        SELECT 1
        FROM auth.users AS account
        WHERE account.id = (SELECT auth.uid())
          AND NOT account.is_anonymous
          AND account.email_confirmed_at IS NOT NULL
          AND account.email ~* '^[^@[:space:]]+@bu[.]edu$'
    );
$$;
REVOKE ALL ON FUNCTION seat_scout_private.can_post_location_comment() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION seat_scout_private.can_post_location_comment() TO authenticated;

CREATE POLICY "Read anonymous location comments" ON public.location_comments
    FOR SELECT TO anon, authenticated USING (true);
CREATE POLICY "Post with a verified BU email" ON public.location_comments
    FOR INSERT TO authenticated WITH CHECK (
        author_id = (SELECT auth.uid())
        AND (SELECT seat_scout_private.can_post_location_comment())
    );

-- Select this function as the Before User Created hook in Supabase Auth.
-- The existing condition-report flow still uses anonymous Auth accounts.
CREATE FUNCTION public.seat_scout_bu_signup(event jsonb) RETURNS jsonb
LANGUAGE sql STABLE SET search_path = '' AS $$
    SELECT CASE
        WHEN event->'user'->'is_anonymous' = 'true'::jsonb
          OR event->'user'->>'email' ~* '^[^@[:space:]]+@bu[.]edu$'
        THEN '{}'::jsonb
        ELSE '{"error":{"http_code":400,"message":"Sign up with a @bu.edu email address."}}'::jsonb
    END;
$$;
REVOKE ALL ON FUNCTION public.seat_scout_bu_signup(jsonb) FROM PUBLIC, anon, authenticated;
GRANT USAGE ON SCHEMA public TO supabase_auth_admin;
GRANT EXECUTE ON FUNCTION public.seat_scout_bu_signup(jsonb) TO supabase_auth_admin;

COMMIT;
