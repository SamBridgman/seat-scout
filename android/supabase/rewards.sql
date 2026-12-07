-- Apply after reports.sql. Use the SQL Editor as the project owner to manage rounds and prizes.
BEGIN;

CREATE TABLE public.reward_rounds (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    prize_label text NOT NULL CHECK (length(btrim(prize_label)) BETWEEN 1 AND 120),
    starts_at timestamptz NOT NULL UNIQUE,
    ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
    drawn_at timestamptz,
    finalists jsonb,
    winner_id uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    gift_card_code text CHECK (length(btrim(gift_card_code)) BETWEEN 1 AND 300),
    CHECK ((drawn_at IS NULL AND finalists IS NULL AND winner_id IS NULL AND gift_card_code IS NULL)
        OR (drawn_at IS NOT NULL AND finalists IS NOT NULL)),
    EXCLUDE USING gist (tstzrange(starts_at, ends_at, '[)') WITH &&)
);

CREATE TABLE public.reward_contributions (
    round_id uuid NOT NULL REFERENCES public.reward_rounds(id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    area_id text NOT NULL,
    report_day date NOT NULL,
    reported_at timestamptz NOT NULL,
    PRIMARY KEY (round_id, user_id, area_id, report_day)
);

ALTER TABLE public.reward_rounds ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.reward_contributions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.reward_rounds, public.reward_contributions FROM PUBLIC, anon, authenticated;

CREATE FUNCTION public.reward_credit_report() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    submitted_at timestamptz := statement_timestamp();
BEGIN
    INSERT INTO public.reward_contributions (round_id, user_id, area_id, report_day, reported_at)
    SELECT r.id, NEW.user_id, NEW.area_id, (submitted_at AT TIME ZONE 'America/New_York')::date, submitted_at
    FROM public.reward_rounds AS r
    WHERE submitted_at >= r.starts_at AND submitted_at < r.ends_at AND r.drawn_at IS NULL
    FOR SHARE
    ON CONFLICT DO NOTHING;
    RETURN NEW;
END;
$$;

CREATE TRIGGER reward_credit_report AFTER INSERT OR UPDATE ON public.reports
    FOR EACH ROW EXECUTE FUNCTION public.reward_credit_report();

CREATE FUNCTION public.reward_rankings(target_round uuid)
RETURNS TABLE (user_id uuid, updates bigint, place bigint)
LANGUAGE sql STABLE SET search_path = '' AS $$
    SELECT c.user_id, count(*),
        row_number() OVER (ORDER BY count(*) DESC, min(c.reported_at), c.user_id)
    FROM public.reward_contributions AS c
    WHERE c.round_id = target_round
    GROUP BY c.user_id
$$;

-- Serialize draws for the same round and return the recorded winner on retries.
CREATE FUNCTION public.reward_draw(round_id uuid) RETURNS text
LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    round public.reward_rounds%ROWTYPE;
    pool uuid[];
    snapshot jsonb;
    winner uuid;
BEGIN
    SELECT * INTO STRICT round FROM public.reward_rounds AS r WHERE r.id = round_id FOR UPDATE;
    IF round.drawn_at IS NOT NULL THEN
        RETURN left(md5(round.winner_id::text), 12);
    END IF;
    IF statement_timestamp() < round.ends_at THEN
        RAISE EXCEPTION 'The reward round is still open';
    END IF;
    SELECT array_agg(r.user_id ORDER BY r.place), jsonb_agg(jsonb_build_object(
        'contributor', left(md5(r.user_id::text), 12), 'updates', r.updates, 'place', r.place
    ) ORDER BY r.place) INTO pool, snapshot
    FROM public.reward_rankings(round.id) AS r WHERE r.place <= 5;
    IF coalesce(cardinality(pool), 0) < 5 THEN
        RAISE EXCEPTION 'At least five contributors are needed for this draw';
    END IF;
    SELECT candidate INTO STRICT winner FROM unnest(pool) AS candidate ORDER BY gen_random_uuid() LIMIT 1;
    UPDATE public.reward_rounds AS r
    SET winner_id = winner, finalists = snapshot, drawn_at = statement_timestamp()
    WHERE r.id = round_id;
    RETURN left(md5(winner::text), 12);
END;
$$;

CREATE FUNCTION public.reward_status() RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    viewer uuid := auth.uid();
    round public.reward_rounds%ROWTYPE;
    prizes jsonb;
    leaders jsonb;
    own_count bigint;
BEGIN
    SELECT jsonb_agg(jsonb_build_object('id', r.id, 'label', r.prize_label,
        'ready', r.gift_card_code IS NOT NULL) ORDER BY r.drawn_at DESC) INTO prizes
    FROM public.reward_rounds AS r WHERE r.winner_id = viewer;
    SELECT * INTO round FROM public.reward_rounds AS r WHERE r.starts_at <= statement_timestamp()
    ORDER BY (r.ends_at > statement_timestamp()) DESC, r.starts_at DESC LIMIT 1;
    IF round.id IS NOT NULL THEN
        IF round.drawn_at IS NULL THEN
            SELECT jsonb_agg(jsonb_build_object(
                'contributor', left(md5(r.user_id::text), 12), 'updates', r.updates, 'place', r.place
            ) ORDER BY r.place) INTO leaders
            FROM public.reward_rankings(round.id) AS r WHERE r.place <= 5;
        ELSE
            leaders := round.finalists;
        END IF;
        SELECT count(*) INTO own_count FROM public.reward_contributions AS c
        WHERE c.user_id = viewer AND c.round_id = round.id;
    END IF;
    RETURN jsonb_build_object(
        'round_label', round.prize_label,
        'ends_at_ms', (extract(epoch FROM round.ends_at) * 1000)::bigint,
        'closed', coalesce(round.ends_at <= statement_timestamp(), false),
        'drawn', round.drawn_at IS NOT NULL,
        'leaders', coalesce(leaders, '[]'::jsonb),
        'contributor', left(md5(viewer::text), 12),
        'own_count', coalesce(own_count, 0),
        'winner', left(md5(round.winner_id::text), 12),
        'prizes', coalesce(prizes, '[]'::jsonb)
    );
END;
$$;

CREATE FUNCTION public.reward_claim(round_id uuid) RETURNS jsonb
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
    SELECT jsonb_build_object('code', (
        SELECT r.gift_card_code FROM public.reward_rounds AS r
        WHERE r.id = round_id AND r.winner_id = auth.uid()
    ))
$$;

REVOKE ALL ON FUNCTION public.reward_credit_report(), public.reward_rankings(uuid),
    public.reward_draw(uuid), public.reward_status(), public.reward_claim(uuid)
    FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.reward_status() TO anon, authenticated;
GRANT EXECUTE ON FUNCTION public.reward_claim(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.reward_draw(uuid) TO service_role;

COMMIT;
