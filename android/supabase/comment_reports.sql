-- Run after comments.sql to add the private comment moderation queue.
BEGIN;

CREATE TABLE public.location_comment_reports (
    comment_id uuid NOT NULL REFERENCES public.location_comments(id) ON DELETE CASCADE,
    reporter_id uuid NOT NULL DEFAULT auth.uid() REFERENCES auth.users(id) ON DELETE CASCADE,
    reason text NOT NULL CHECK (reason IN ('spam', 'harassment', 'other')),
    created_at timestamptz NOT NULL DEFAULT statement_timestamp(),
    PRIMARY KEY (comment_id, reporter_id)
);

CREATE INDEX location_comment_reports_created_idx ON public.location_comment_reports (created_at DESC);
CREATE INDEX location_comment_reports_reporter_idx ON public.location_comment_reports (reporter_id);

ALTER TABLE public.location_comment_reports ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.location_comment_reports FROM PUBLIC, anon, authenticated;
GRANT INSERT (comment_id, reason) ON public.location_comment_reports TO authenticated;

CREATE POLICY "Report with a verified BU email" ON public.location_comment_reports
    FOR INSERT TO authenticated WITH CHECK (
        reporter_id = (SELECT auth.uid())
        AND (SELECT seat_scout_private.can_post_location_comment())
    );

COMMIT;
