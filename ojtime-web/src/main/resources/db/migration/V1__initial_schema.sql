-- PostgreSQL 15/16. Initial schema for an empty OJTime database at v1.1.0.
-- Existing installations enter at baseline 1 and keep their roles and site settings.
CREATE TABLE public.ai_conversation (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    title character varying(120) DEFAULT '新对话'::character varying NOT NULL,
    problem_id bigint,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.ai_conversation_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.ai_conversation_id_seq OWNED BY public.ai_conversation.id;

CREATE TABLE public.ai_credit_balance (
    user_id bigint NOT NULL,
    remaining integer DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.ai_maker_message (
    id bigint NOT NULL,
    session_id bigint NOT NULL,
    role character varying(16) NOT NULL,
    content text NOT NULL,
    attachment_ids text,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.ai_maker_message ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.ai_maker_message_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.ai_maker_session (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    username character varying(64),
    title character varying(120),
    status character varying(16) DEFAULT 'active'::character varying NOT NULL,
    problem_id bigint,
    problem_pid character varying(16),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    retry_count integer DEFAULT 0 NOT NULL
);

ALTER TABLE public.ai_maker_session ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.ai_maker_session_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.ai_maker_task (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    username character varying(64),
    prompt text NOT NULL,
    status character varying(16) DEFAULT 'queued'::character varying NOT NULL,
    result text,
    problem_id bigint,
    problem_pid character varying(16),
    error text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.ai_maker_task ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.ai_maker_task_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.ai_message (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    role character varying(16) NOT NULL,
    content text NOT NULL,
    problem_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    conversation_id bigint,
    reasoning text
);

ALTER TABLE public.ai_message ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.ai_message_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.ai_quota (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    quota_date date NOT NULL,
    used integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.ai_quota ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.ai_quota_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.ai_task (
    id bigint NOT NULL,
    task_type character varying(32) NOT NULL,
    status character varying(16) DEFAULT 'PENDING'::character varying NOT NULL,
    input_hash character varying(64) NOT NULL,
    input_json text,
    system_prompt text,
    user_prompt text,
    fallback_text text,
    output_text text,
    provider character varying(64),
    model character varying(128),
    error_msg text,
    requested_by bigint,
    ref_type character varying(32),
    ref_id bigint,
    student_id bigint,
    anon_id character varying(32),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    started_at timestamp with time zone,
    finished_at timestamp with time zone,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.ai_task ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.ai_task_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.announcement (
    id bigint NOT NULL,
    title character varying(200) NOT NULL,
    content text,
    highlight boolean DEFAULT false NOT NULL,
    pin integer DEFAULT 0 NOT NULL,
    published boolean DEFAULT true NOT NULL,
    views bigint DEFAULT 0 NOT NULL,
    owner_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    popup boolean DEFAULT false NOT NULL,
    popup_deadline timestamp with time zone
);

ALTER TABLE public.announcement ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.announcement_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.announcement_popup_read (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    announcement_id bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.announcement_popup_read ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.announcement_popup_read_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.anti_ai_violation (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    record_id bigint,
    problem_id bigint,
    contest_id bigint,
    matched_var character varying(64),
    code_snippet text,
    action_taken text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    revoked boolean DEFAULT false,
    revoked_at timestamp with time zone,
    revoked_by bigint,
    revoke_reason character varying(500),
    source character varying(20) DEFAULT 'auto'::character varying,
    original_role_ids text,
    manual_reason character varying(500)
);

ALTER TABLE public.anti_ai_violation ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.anti_ai_violation_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.audit_alert (
    id bigint NOT NULL,
    rule character varying(64) NOT NULL,
    rule_label character varying(64),
    actor_id bigint,
    actor_name character varying(64),
    alarm_count integer DEFAULT 0 NOT NULL,
    threshold integer DEFAULT 0 NOT NULL,
    window_start timestamp with time zone NOT NULL,
    window_end timestamp with time zone NOT NULL,
    detail text,
    ack_status smallint DEFAULT 0 NOT NULL,
    ack_by bigint,
    ack_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.audit_alert ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.audit_alert_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.audit_log (
    id bigint NOT NULL,
    actor_id bigint,
    actor_name character varying(64),
    action character varying(64) NOT NULL,
    target_type character varying(32),
    target_id character varying(64),
    target_name character varying(160),
    success boolean DEFAULT true NOT NULL,
    detail text,
    ip character varying(64),
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.audit_log ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.audit_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.badge (
    key character varying(50) NOT NULL,
    name character varying(100) NOT NULL,
    description character varying(255),
    icon character varying(50),
    sort integer DEFAULT 0 NOT NULL,
    display character varying(32),
    bg_color character varying(20),
    text_color character varying(20),
    font_size integer,
    bold boolean
);

CREATE TABLE public.banner (
    id bigint NOT NULL,
    title character varying(128) NOT NULL,
    image_url character varying(512) NOT NULL,
    link_url character varying(512),
    sort integer DEFAULT 0 NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    start_at timestamp with time zone,
    end_at timestamp with time zone
);

ALTER TABLE public.banner ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.banner_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.changelog (
    id bigint NOT NULL,
    version character varying(32) NOT NULL,
    released_at date DEFAULT CURRENT_DATE NOT NULL,
    items text DEFAULT ''::text NOT NULL,
    note character varying(255),
    created_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.changelog_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.changelog_id_seq OWNED BY public.changelog.id;

CREATE TABLE public.checkin_record (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    checkin_date date NOT NULL,
    continuous_days integer DEFAULT 1 NOT NULL,
    reward_amount integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    luck integer DEFAULT 0 NOT NULL,
    luck_name text,
    luck_color text,
    luck_desc text
);

ALTER TABLE public.checkin_record ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.checkin_record_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.checkin_user_luck (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    tier_value integer NOT NULL,
    tier_name character varying(32) NOT NULL,
    tier_color character varying(16),
    tier_desc character varying(200),
    mode character varying(16) DEFAULT 'PERMANENT'::character varying NOT NULL,
    target_date date,
    enabled boolean DEFAULT true NOT NULL,
    remark character varying(200),
    created_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.checkin_user_luck ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.checkin_user_luck_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.class_kp_taught (
    id bigint NOT NULL,
    class_id bigint NOT NULL,
    kp_id bigint NOT NULL,
    taught_at timestamp with time zone DEFAULT now() NOT NULL,
    operator_id bigint NOT NULL
);

CREATE SEQUENCE public.class_kp_taught_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.class_kp_taught_id_seq OWNED BY public.class_kp_taught.id;

CREATE TABLE public.class_schedule (
    id bigint NOT NULL,
    class_id bigint NOT NULL,
    day_of_week smallint NOT NULL,
    start_time character varying(5) NOT NULL,
    end_time character varying(5) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT class_schedule_day_of_week_check CHECK (((day_of_week >= 1) AND (day_of_week <= 7)))
);

CREATE SEQUENCE public.class_schedule_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.class_schedule_id_seq OWNED BY public.class_schedule.id;

CREATE TABLE public.clazz (
    id bigint NOT NULL,
    name character varying(128) NOT NULL,
    owner_id bigint NOT NULL,
    description text,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    grade_id bigint
);

CREATE TABLE public.clazz_attendance (
    id bigint NOT NULL,
    clazz_id bigint NOT NULL,
    started_at timestamp with time zone NOT NULL,
    deadline timestamp with time zone NOT NULL,
    network cidr
);

CREATE TABLE public.clazz_attendance_change (
    id bigint NOT NULL,
    session_id bigint NOT NULL,
    user_id bigint NOT NULL,
    actor_id bigint NOT NULL,
    action character varying(16) NOT NULL,
    previous_value text,
    new_value text,
    reason text,
    created_at timestamp with time zone DEFAULT clock_timestamp() NOT NULL
);

CREATE SEQUENCE public.clazz_attendance_change_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.clazz_attendance_change_id_seq OWNED BY public.clazz_attendance_change.id;

CREATE SEQUENCE public.clazz_attendance_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.clazz_attendance_id_seq OWNED BY public.clazz_attendance.id;

CREATE TABLE public.clazz_attendance_leave (
    id bigint NOT NULL,
    clazz_id bigint NOT NULL,
    user_id bigint NOT NULL,
    session_id bigint,
    begins_at timestamp with time zone,
    ends_at timestamp with time zone,
    reason character varying(500) NOT NULL,
    status character varying(16) DEFAULT 'PENDING'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT clock_timestamp() NOT NULL,
    reviewed_by bigint,
    reviewed_at timestamp with time zone,
    CONSTRAINT clazz_attendance_leave_check CHECK ((((session_id IS NOT NULL) AND (begins_at IS NULL) AND (ends_at IS NULL)) OR ((session_id IS NULL) AND (begins_at IS NOT NULL) AND (ends_at IS NOT NULL) AND (begins_at < ends_at)))),
    CONSTRAINT clazz_attendance_leave_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[])))
);

CREATE SEQUENCE public.clazz_attendance_leave_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.clazz_attendance_leave_id_seq OWNED BY public.clazz_attendance_leave.id;

CREATE TABLE public.clazz_attendance_student (
    session_id bigint NOT NULL,
    user_id bigint NOT NULL,
    username text NOT NULL,
    realname text,
    reported_name character varying(60),
    seat character varying(32),
    signed_at timestamp with time zone,
    ip inet,
    correction character varying(16),
    login_at timestamp with time zone,
    device_id character varying(64),
    CONSTRAINT clazz_attendance_student_correction_check CHECK (((correction)::text = ANY ((ARRAY['PRESENT'::character varying, 'ABSENT'::character varying])::text[])))
);

CREATE TABLE public.clazz_feature (
    clazz_id bigint NOT NULL,
    feature character varying(32) NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.clazz_group (
    id bigint NOT NULL,
    clazz_id bigint NOT NULL,
    name character varying(40) NOT NULL,
    CONSTRAINT clazz_group_name_check CHECK ((btrim((name)::text) <> ''::text))
);

ALTER TABLE public.clazz_group ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.clazz_group_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.clazz_group_member (
    clazz_id bigint NOT NULL,
    user_id bigint NOT NULL,
    group_id bigint NOT NULL,
    leader boolean DEFAULT false NOT NULL
);

ALTER TABLE public.clazz ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.clazz_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.clazz_member (
    clazz_id bigint NOT NULL,
    user_id bigint NOT NULL,
    role smallint DEFAULT 0 NOT NULL,
    joined_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.clazz_teach_plan (
    id bigint NOT NULL,
    clazz_id bigint NOT NULL,
    teach_plan_id bigint NOT NULL,
    current_stage_seq integer DEFAULT 1 NOT NULL,
    bound_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.clazz_teach_plan_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.clazz_teach_plan_id_seq OWNED BY public.clazz_teach_plan.id;

CREATE TABLE public.code_draft (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    language character varying(16) DEFAULT 'cpp'::character varying NOT NULL,
    code text DEFAULT ''::text NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.code_draft_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.code_draft_id_seq OWNED BY public.code_draft.id;

CREATE TABLE public.coin_first_ac (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.coin_first_ac ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.coin_first_ac_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.coin_pending_award (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    contest_id bigint NOT NULL,
    record_id bigint,
    amount integer DEFAULT 0 NOT NULL,
    reason character varying(255),
    status character varying(16) DEFAULT 'PENDING'::character varying NOT NULL,
    settled_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.coin_pending_award_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.coin_pending_award_id_seq OWNED BY public.coin_pending_award.id;

CREATE TABLE public.coin_transaction (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    amount integer NOT NULL,
    balance_after bigint NOT NULL,
    reason character varying(100),
    related_type character varying(30),
    related_id bigint,
    operator_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.coin_transaction ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.coin_transaction_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.content_version (
    id bigint NOT NULL,
    content_type character varying(32) NOT NULL,
    content_id bigint NOT NULL,
    version_no integer NOT NULL,
    title character varying(255),
    content text,
    action character varying(16) NOT NULL,
    operator_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.content_version_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.content_version_id_seq OWNED BY public.content_version.id;

CREATE TABLE public.contest (
    id bigint NOT NULL,
    title character varying(255) NOT NULL,
    kind character varying(16) DEFAULT 'contest'::character varying NOT NULL,
    rule character varying(8) DEFAULT 'ACM'::character varying NOT NULL,
    begin_at timestamp with time zone,
    end_at timestamp with time zone,
    lock_at timestamp with time zone,
    is_public boolean DEFAULT true NOT NULL,
    allow_register boolean DEFAULT false NOT NULL,
    problem_public boolean DEFAULT false NOT NULL,
    owner_id bigint,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    clazz_id bigint,
    ladder_enabled boolean DEFAULT true NOT NULL,
    content text,
    hide_problems boolean DEFAULT true NOT NULL,
    allow_late_submit boolean DEFAULT true NOT NULL,
    banner_url character varying(512),
    journey_student_id bigint
);

CREATE TABLE public.contest_ai_analysis (
    id bigint NOT NULL,
    contest_id bigint NOT NULL,
    user_id bigint NOT NULL,
    teacher_id bigint NOT NULL,
    model character varying(128),
    overall_score integer,
    overall_comment text,
    problem_details text,
    knowledge_summary text,
    teaching_advice text,
    tokens_used integer DEFAULT 0,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.contest_ai_analysis ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.contest_ai_analysis_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.contest_announcement (
    id bigint NOT NULL,
    contest_id bigint NOT NULL,
    title character varying(200) NOT NULL,
    content text NOT NULL,
    is_urgent boolean DEFAULT false NOT NULL,
    sender_id bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.contest_announcement ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.contest_announcement_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.contest_award (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    applicant_name character varying(100) NOT NULL,
    competition character varying(8) NOT NULL,
    award_year integer NOT NULL,
    division character varying(80),
    prize character varying(80) NOT NULL,
    proof_url character varying(1500),
    proof_kind character varying(12),
    proof_bytes bytea,
    status character varying(10) DEFAULT 'pending'::character varying NOT NULL,
    displayed boolean DEFAULT false NOT NULL,
    review_reason character varying(500),
    reviewer_id bigint,
    reviewed_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    score numeric(9,3),
    certificate_number character varying(80),
    score_displayed boolean DEFAULT true NOT NULL,
    CONSTRAINT contest_award_check CHECK (((NOT displayed) OR ((status)::text = 'approved'::text))),
    CONSTRAINT contest_award_check1 CHECK (((proof_url IS NOT NULL) OR (proof_bytes IS NOT NULL))),
    CONSTRAINT contest_award_check2 CHECK (((proof_kind IS NULL) = (proof_bytes IS NULL))),
    CONSTRAINT contest_award_competition_check CHECK (((competition)::text = ANY ((ARRAY['CSP-J'::character varying, 'CSP-S'::character varying, 'NOIP'::character varying, 'NOI'::character varying])::text[]))),
    CONSTRAINT contest_award_status_check CHECK (((status)::text = ANY ((ARRAY['pending'::character varying, 'approved'::character varying, 'rejected'::character varying, 'revoked'::character varying])::text[])))
);

ALTER TABLE public.contest_award ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.contest_award_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.contest_clazz (
    contest_id bigint NOT NULL,
    clazz_id bigint NOT NULL
);

CREATE TABLE public.contest_excluded_user (
    contest_id bigint NOT NULL,
    user_id bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.contest_file (
    id bigint NOT NULL,
    contest_id bigint NOT NULL,
    filename character varying(255) NOT NULL,
    storage_path character varying(512) NOT NULL,
    size_bytes bigint DEFAULT 0 NOT NULL,
    content_type character varying(128),
    uploaded_by bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.contest_file ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.contest_file_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

ALTER TABLE public.contest ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.contest_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.contest_participant (
    contest_id bigint NOT NULL,
    user_id bigint NOT NULL,
    joined_at timestamp with time zone DEFAULT now() NOT NULL,
    ranked boolean DEFAULT true NOT NULL
);

CREATE TABLE public.contest_problem (
    contest_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    display_order integer DEFAULT 0 NOT NULL,
    score integer DEFAULT 100 NOT NULL
);

CREATE TABLE public.discussion (
    id bigint NOT NULL,
    title character varying(255) NOT NULL,
    content text,
    category character varying(16) DEFAULT 'other'::character varying NOT NULL,
    problem_id bigint,
    author_id bigint,
    pinned boolean DEFAULT false NOT NULL,
    featured boolean DEFAULT false NOT NULL,
    locked boolean DEFAULT false NOT NULL,
    views integer DEFAULT 0 NOT NULL,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    contest_id bigint
);

ALTER TABLE public.discussion ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.discussion_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.discussion_reply (
    id bigint NOT NULL,
    discussion_id bigint NOT NULL,
    content text,
    author_id bigint,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    parent_id bigint,
    review_status character varying(16) DEFAULT 'approved'::character varying,
    review_label character varying(64),
    review_engine character varying(16),
    reviewed_at timestamp with time zone,
    ai_review_allow boolean,
    ai_review_reason character varying(500),
    ai_reviewed_at timestamp with time zone
);

ALTER TABLE public.discussion_reply ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.discussion_reply_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.duel_draft (
    match_id bigint NOT NULL,
    user_id bigint NOT NULL,
    language text NOT NULL,
    code text NOT NULL,
    revision bigint NOT NULL
);

CREATE TABLE public.duel_match (
    id bigint NOT NULL,
    player_a bigint NOT NULL,
    player_b bigint NOT NULL,
    difficulty integer NOT NULL,
    problem_id bigint NOT NULL,
    started_at timestamp with time zone NOT NULL,
    ends_at timestamp with time zone NOT NULL,
    settled_at timestamp with time zone,
    result jsonb,
    CONSTRAINT duel_match_check CHECK ((player_a <> player_b))
);

ALTER TABLE public.duel_match ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.duel_match_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.duel_queue (
    user_id bigint NOT NULL,
    difficulty integer NOT NULL,
    queued_at timestamp with time zone DEFAULT now() NOT NULL,
    heartbeat_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.duel_queue_page (
    user_id bigint NOT NULL,
    ticket uuid NOT NULL,
    heartbeat_at timestamp with time zone DEFAULT now() NOT NULL,
    paused boolean DEFAULT false NOT NULL
);

CREATE TABLE public.duel_rating_change (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    contest_id bigint NOT NULL,
    old_rating integer NOT NULL,
    new_rating integer NOT NULL,
    delta integer NOT NULL,
    rank integer,
    participants integer,
    computed_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.duel_rating_change ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.duel_rating_change_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.duel_submission (
    match_id bigint NOT NULL,
    record_id bigint NOT NULL,
    submitted_at timestamp with time zone NOT NULL
);

CREATE TABLE public.duel_user_rating (
    user_id bigint NOT NULL,
    rating integer DEFAULT 1000 NOT NULL,
    contests_count integer DEFAULT 0 NOT NULL,
    last_contest_id bigint,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.email_change_token (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    new_email character varying(255) NOT NULL,
    token_hash character varying(64) NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    used boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    request_ip character varying(64)
);

ALTER TABLE public.email_change_token ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.email_change_token_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.file_object (
    id bigint NOT NULL,
    owner_id bigint,
    hash character(64) NOT NULL,
    mime character varying(64) NOT NULL,
    ext character varying(16) NOT NULL,
    size_bytes bigint NOT NULL,
    width integer,
    height integer,
    storage_path character varying(512) NOT NULL,
    scope character varying(32) DEFAULT 'common'::character varying NOT NULL,
    ref_count integer DEFAULT 0 NOT NULL,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.file_object ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.file_object_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.force_notice (
    id bigint NOT NULL,
    title character varying(200) NOT NULL,
    content text NOT NULL,
    sender_id bigint,
    target_type character varying(16) DEFAULT 'all'::character varying NOT NULL,
    target_ids text,
    level character varying(16) DEFAULT 'normal'::character varying NOT NULL,
    contest_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone
);

ALTER TABLE public.force_notice ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.force_notice_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.force_notice_read (
    notice_id bigint NOT NULL,
    user_id bigint NOT NULL,
    read_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.friend_link (
    id bigint NOT NULL,
    name character varying(128) NOT NULL,
    url character varying(512) NOT NULL,
    description character varying(255),
    sort integer DEFAULT 0 NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.friend_link ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.friend_link_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.goods_coupon (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    goods_id bigint NOT NULL,
    source character varying(100) DEFAULT ''::character varying NOT NULL,
    note character varying(255),
    used boolean DEFAULT false NOT NULL,
    used_order_id bigint,
    used_at timestamp with time zone,
    expires_at timestamp with time zone,
    created_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.goods_coupon_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.goods_coupon_id_seq OWNED BY public.goods_coupon.id;

CREATE TABLE public.grade (
    id bigint NOT NULL,
    name character varying(32) NOT NULL,
    sort integer DEFAULT 0 NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.grade ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.grade_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.journey_assignment (
    contest_id bigint NOT NULL,
    teacher_id bigint NOT NULL,
    student_id bigint NOT NULL,
    scope text NOT NULL,
    goal text,
    evidence text,
    uncertainty text,
    published_at timestamp with time zone,
    batch_id uuid NOT NULL
);

CREATE TABLE public.journey_item (
    stage_id bigint NOT NULL,
    seq integer NOT NULL,
    problem_id bigint NOT NULL,
    help_seen_at timestamp with time zone,
    help_reported boolean DEFAULT false NOT NULL
);

CREATE TABLE public.journey_review_view (
    assignment_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    first_seen_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.journey_stage (
    id bigint NOT NULL,
    assignment_id bigint NOT NULL,
    seq integer NOT NULL,
    title text NOT NULL,
    material text DEFAULT ''::text NOT NULL
);

ALTER TABLE public.journey_stage ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.journey_stage_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.knowledge_prerequisite (
    tag_id bigint NOT NULL,
    prerequisite_tag_id bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_knowledge_prerequisite_self CHECK ((tag_id <> prerequisite_tag_id))
);

CREATE TABLE public.kp (
    id bigint NOT NULL,
    name character varying(64) NOT NULL,
    sort_order integer DEFAULT 0 NOT NULL,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.kp_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.kp_id_seq OWNED BY public.kp.id;

CREATE TABLE public.kp_prereq (
    id bigint NOT NULL,
    kp_id bigint NOT NULL,
    prereq_kp_id bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_kp_prereq_self CHECK ((kp_id <> prereq_kp_id))
);

CREATE SEQUENCE public.kp_prereq_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.kp_prereq_id_seq OWNED BY public.kp_prereq.id;

CREATE TABLE public.ladder_settled_contest (
    contest_id bigint NOT NULL,
    participants integer,
    applied boolean DEFAULT true NOT NULL,
    note character varying(128),
    computed_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.lecture (
    id bigint NOT NULL,
    title character varying(255) NOT NULL,
    content_markdown text DEFAULT ''::text NOT NULL,
    questions text,
    owner_id bigint,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.lecture ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.lecture_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.objective_draft (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    answers text DEFAULT '{}'::text NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.objective_draft ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.objective_draft_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.oj_rating (
    user_id bigint NOT NULL,
    problem_score double precision DEFAULT 0 NOT NULL,
    contest_score double precision DEFAULT 0 NOT NULL,
    behavior_score double precision DEFAULT 0 NOT NULL,
    violation_score double precision DEFAULT 0 NOT NULL,
    total_score double precision DEFAULT 0 NOT NULL,
    display_value bigint DEFAULT 0 NOT NULL,
    window_problem_count integer DEFAULT 0 NOT NULL,
    active_days integer DEFAULT 0 NOT NULL,
    contest_rating integer,
    detail_json text,
    computed_at timestamp with time zone DEFAULT now() NOT NULL,
    percentile numeric(5,2),
    tier_key character varying(20)
);

CREATE TABLE public.page_view (
    id bigint NOT NULL,
    target_type character varying(16) NOT NULL,
    target_id bigint NOT NULL,
    viewer_key character varying(64) NOT NULL,
    view_date date NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.page_view ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.page_view_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.password_reset_token (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    token_hash character varying(64) NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    used boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    request_ip character varying(64)
);

ALTER TABLE public.password_reset_token ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.password_reset_token_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.paste (
    id bigint NOT NULL,
    short_id character varying(16) NOT NULL,
    user_id bigint NOT NULL,
    title character varying(200),
    content text NOT NULL,
    visibility character varying(16) DEFAULT 'private'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_paste_visibility CHECK (((visibility)::text = ANY ((ARRAY['private'::character varying, 'public'::character varying])::text[])))
);

ALTER TABLE public.paste ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.paste_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.pm_conversation (
    id bigint NOT NULL,
    type character varying(16) NOT NULL,
    title character varying(200),
    owner_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    last_message_at timestamp with time zone,
    deleted boolean DEFAULT false NOT NULL,
    CONSTRAINT pm_conversation_type_check CHECK (((type)::text = ANY ((ARRAY['direct'::character varying, 'group'::character varying])::text[])))
);

ALTER TABLE public.pm_conversation ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.pm_conversation_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.pm_conversation_member (
    id bigint NOT NULL,
    conversation_id bigint NOT NULL,
    user_id bigint NOT NULL,
    joined_at timestamp with time zone DEFAULT now() NOT NULL,
    last_read_at timestamp with time zone,
    muted boolean DEFAULT false NOT NULL
);

ALTER TABLE public.pm_conversation_member ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.pm_conversation_member_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.pm_message (
    id bigint NOT NULL,
    from_id bigint NOT NULL,
    to_id bigint NOT NULL,
    content text NOT NULL,
    problem_id bigint,
    read_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    deleted_by bigint,
    file_id bigint,
    file_name character varying(255),
    file_size bigint,
    review_status character varying(16) DEFAULT 'approved'::character varying NOT NULL,
    review_label character varying(128),
    review_engine character varying(32),
    reviewed_at timestamp with time zone,
    ai_review_allow boolean,
    ai_review_reason character varying(500),
    ai_reviewed_at timestamp with time zone,
    conversation_id bigint
);

ALTER TABLE public.pm_message ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.pm_message_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.problem (
    id bigint NOT NULL,
    pid character varying(16) NOT NULL,
    title character varying(255) NOT NULL,
    difficulty smallint,
    time_ms integer DEFAULT 1000 NOT NULL,
    memory_kb integer DEFAULT 262144 NOT NULL,
    type character varying(16) DEFAULT 'normal'::character varying NOT NULL,
    content text,
    owner_id bigint,
    is_public boolean DEFAULT true NOT NULL,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    objective_answers text,
    total_score integer DEFAULT 100 NOT NULL,
    anti_ai_var character varying(64),
    hint_text text
);

CREATE TABLE public.problem_attachment (
    id bigint NOT NULL,
    problem_id bigint NOT NULL,
    filename character varying(255) NOT NULL,
    ext character varying(32) DEFAULT ''::character varying NOT NULL,
    mime character varying(128) DEFAULT 'application/octet-stream'::character varying NOT NULL,
    size_bytes bigint DEFAULT 0 NOT NULL,
    hash character varying(64),
    storage_path character varying(512) NOT NULL,
    sort integer DEFAULT 0 NOT NULL,
    uploader_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.problem_attachment ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.problem_attachment_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.problem_data (
    id bigint NOT NULL,
    problem_id bigint NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    case_count integer DEFAULT 0 NOT NULL,
    checker_type character varying(16) DEFAULT 'diff'::character varying NOT NULL,
    spj_path character varying(512),
    storage_path character varying(512) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    case_scores text,
    subtask_config text,
    scorer_path character varying(512)
);

ALTER TABLE public.problem_data ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.problem_data_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.problem_gap (
    id bigint NOT NULL,
    kp_id bigint NOT NULL,
    level character varying(8) NOT NULL,
    student_count integer DEFAULT 1 NOT NULL,
    status character varying(8) DEFAULT 'open'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    closed_at timestamp with time zone,
    CONSTRAINT ck_problem_gap_level CHECK (((level)::text = ANY ((ARRAY['basic'::character varying, 'adv'::character varying])::text[]))),
    CONSTRAINT ck_problem_gap_status CHECK (((status)::text = ANY ((ARRAY['open'::character varying, 'closed'::character varying])::text[])))
);

CREATE SEQUENCE public.problem_gap_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.problem_gap_id_seq OWNED BY public.problem_gap.id;

ALTER TABLE public.problem ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.problem_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.problem_kp (
    id bigint NOT NULL,
    problem_id bigint NOT NULL,
    kp_id bigint NOT NULL,
    level character varying(8) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_problem_kp_level CHECK (((level)::text = ANY ((ARRAY['basic'::character varying, 'adv'::character varying])::text[])))
);

CREATE SEQUENCE public.problem_kp_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.problem_kp_id_seq OWNED BY public.problem_kp.id;

CREATE TABLE public.problem_pid_seq (
    prefix character varying(16) NOT NULL,
    next_val bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.problem_tag (
    problem_id bigint NOT NULL,
    tag_id bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.problem_variant (
    id bigint NOT NULL,
    source_problem_id bigint,
    ai_task_id bigint,
    title character varying(255),
    statement text,
    std_code text,
    brute_code text,
    gen_code text,
    language character varying(16) DEFAULT 'cpp'::character varying,
    origin character varying(16) DEFAULT 'MANUAL'::character varying NOT NULL,
    verify_status character varying(16) DEFAULT 'PENDING'::character varying NOT NULL,
    verify_detail text,
    verify_cases integer,
    status character varying(16) DEFAULT 'DRAFT'::character varying NOT NULL,
    problem_id bigint,
    created_by bigint,
    reviewed_by bigint,
    reviewed_at timestamp with time zone,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    gap_tag_id bigint,
    gap_difficulty integer,
    gap_reason text,
    gap_suggest_count integer,
    t_pid character varying(32),
    published_at timestamp with time zone,
    regen_count integer DEFAULT 0
);

ALTER TABLE public.problem_variant ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.problem_variant_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.rating_change (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    contest_id bigint NOT NULL,
    old_rating integer NOT NULL,
    new_rating integer NOT NULL,
    delta integer NOT NULL,
    rank integer,
    participants integer,
    computed_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.rating_change ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.rating_change_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.reaction (
    id bigint NOT NULL,
    target_type character varying(16) NOT NULL,
    target_id bigint NOT NULL,
    user_id bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.reaction ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.reaction_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.record (
    id bigint NOT NULL,
    problem_id bigint NOT NULL,
    contest_id bigint,
    user_id bigint NOT NULL,
    language character varying(16) DEFAULT 'cpp'::character varying NOT NULL,
    code_path character varying(512) NOT NULL,
    status character varying(16) DEFAULT 'WAITING'::character varying NOT NULL,
    score integer DEFAULT 0 NOT NULL,
    time_ms integer,
    memory_kb integer,
    compiler_msg text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    judged_at timestamp with time zone,
    std character varying(8),
    optimize boolean,
    rejudge_count integer DEFAULT 0 NOT NULL,
    last_rejudge_at timestamp with time zone,
    judging_at timestamp with time zone,
    subtask_results text,
    canceled boolean DEFAULT false NOT NULL,
    canceled_at timestamp with time zone,
    canceled_by bigint,
    orig_status character varying(16),
    orig_score integer,
    orig_time_ms integer,
    orig_memory_kb integer,
    contest_mode boolean DEFAULT false NOT NULL,
    code_restored smallint DEFAULT 0 NOT NULL,
    aid_level_at_submit character varying(8) DEFAULT 'none'::character varying NOT NULL,
    judge_attempt uuid,
    CONSTRAINT ck_record_aid_level CHECK (((aid_level_at_submit)::text = ANY ((ARRAY['none'::character varying, 'hint'::character varying, 'ai'::character varying, 'solution'::character varying])::text[])))
);

CREATE TABLE public.record_case (
    id bigint NOT NULL,
    record_id bigint NOT NULL,
    case_idx integer NOT NULL,
    status character varying(16) NOT NULL,
    score integer DEFAULT 0 NOT NULL,
    time_ms integer,
    memory_kb integer,
    message character varying(512),
    max_score integer DEFAULT 0 NOT NULL,
    subtask_id text
);

ALTER TABLE public.record_case ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.record_case_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

ALTER TABLE public.record ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.record_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.record_judge_history (
    id bigint NOT NULL,
    record_id bigint NOT NULL,
    round integer NOT NULL,
    status character varying(16) NOT NULL,
    score integer DEFAULT 0 NOT NULL,
    time_ms integer,
    memory_kb integer,
    cases_json text,
    judged_at timestamp with time zone,
    archived_at timestamp with time zone DEFAULT now() NOT NULL,
    operator_id bigint,
    operator_name character varying(64)
);

CREATE SEQUENCE public.record_judge_history_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.record_judge_history_id_seq OWNED BY public.record_judge_history.id;

CREATE TABLE public.rejudge_log (
    id bigint NOT NULL,
    scope character varying(16) NOT NULL,
    target_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    record_count integer DEFAULT 0 NOT NULL,
    skipped_count integer DEFAULT 0 NOT NULL,
    operator_id bigint,
    operator_name character varying(64),
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.rejudge_log ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.rejudge_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.report (
    id bigint NOT NULL,
    target_type character varying(16) NOT NULL,
    target_id bigint NOT NULL,
    reporter_id bigint NOT NULL,
    reason character varying(255) NOT NULL,
    status character varying(16) DEFAULT 'pending'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    resolution_reason character varying(255),
    handled_at timestamp with time zone,
    handled_by bigint
);

ALTER TABLE public.report ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.report_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.role (
    id bigint NOT NULL,
    name character varying(32) NOT NULL,
    description character varying(255),
    permissions text DEFAULT '[]'::text NOT NULL,
    builtin boolean DEFAULT false NOT NULL,
    sort integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deny_permissions text DEFAULT '[]'::text NOT NULL
);

ALTER TABLE public.role ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.role_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.sensitive_allow_word (
    id bigint NOT NULL,
    word character varying(255) NOT NULL,
    remark character varying(255),
    created_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.sensitive_allow_word_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.sensitive_allow_word_id_seq OWNED BY public.sensitive_allow_word.id;

CREATE TABLE public.sensitive_hit_log (
    id bigint NOT NULL,
    user_id bigint,
    word character varying(255),
    level smallint,
    scope character varying(32),
    content_excerpt character varying(220),
    action character varying(16) NOT NULL,
    mute_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    source character varying(16) DEFAULT 'text'::character varying NOT NULL
);

CREATE SEQUENCE public.sensitive_hit_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.sensitive_hit_log_id_seq OWNED BY public.sensitive_hit_log.id;

CREATE TABLE public.sensitive_word (
    id bigint NOT NULL,
    word character varying(255) NOT NULL,
    level smallint DEFAULT 2 NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    remark character varying(255),
    created_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    category character varying(32)
);

CREATE SEQUENCE public.sensitive_word_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.sensitive_word_id_seq OWNED BY public.sensitive_word.id;

CREATE TABLE public.sensitive_word_log (
    id bigint NOT NULL,
    action character varying(16) NOT NULL,
    word character varying(255),
    level smallint,
    before_value text,
    after_value text,
    remark character varying(500),
    operator_id bigint,
    operator_name character varying(64),
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.sensitive_word_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.sensitive_word_log_id_seq OWNED BY public.sensitive_word_log.id;

CREATE TABLE public.shop_clazz_catalog (
    clazz_id bigint NOT NULL,
    goods_ids bigint[] DEFAULT '{}'::bigint[] NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.shop_goods (
    id bigint NOT NULL,
    name character varying(100) NOT NULL,
    description text,
    price integer DEFAULT 0 NOT NULL,
    stock bigint DEFAULT '-1'::integer NOT NULL,
    pic_url character varying(500),
    is_published boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    grant_type character varying(20) DEFAULT 'none'::character varying NOT NULL,
    badge_key character varying(50)
);

ALTER TABLE public.shop_goods ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.shop_goods_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.shop_order (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    goods_id bigint NOT NULL,
    goods_name character varying(100),
    price_cost integer DEFAULT 0 NOT NULL,
    quantity integer DEFAULT 1 NOT NULL,
    status character varying(20) DEFAULT 'DONE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    grant_type character varying(20),
    grant_status character varying(20),
    custom_style text,
    reject_reason character varying(255),
    reviewed_by bigint,
    reviewed_at timestamp with time zone
);

ALTER TABLE public.shop_order ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.shop_order_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.site_tool (
    id bigint NOT NULL,
    name character varying(64) NOT NULL,
    short_name character varying(16),
    url character varying(512) NOT NULL,
    description character varying(255),
    sort integer DEFAULT 0 NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.site_tool ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.site_tool_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.solution (
    id bigint NOT NULL,
    problem_id bigint NOT NULL,
    title character varying(255),
    content text,
    author_id bigint,
    views integer DEFAULT 0 NOT NULL,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    status character varying(16) DEFAULT 'approved'::character varying NOT NULL,
    review_reason character varying(500),
    reviewed_at timestamp with time zone,
    reviewed_by bigint,
    is_official boolean DEFAULT false NOT NULL,
    review_round integer DEFAULT 1 NOT NULL
);

ALTER TABLE public.solution ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.solution_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.solution_reply (
    id bigint NOT NULL,
    solution_id bigint NOT NULL,
    content text,
    author_id bigint,
    parent_id bigint,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.solution_reply ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.solution_reply_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.specialty_assignment (
    training_id bigint NOT NULL,
    clazz_id bigint NOT NULL
);

CREATE TABLE public.specialty_participant (
    training_id bigint NOT NULL,
    user_id bigint NOT NULL,
    clazz_id bigint NOT NULL,
    joined_at timestamp with time zone DEFAULT clock_timestamp() NOT NULL
);

CREATE TABLE public.specialty_progress (
    training_id bigint NOT NULL,
    user_id bigint NOT NULL,
    stage_id bigint NOT NULL,
    opened_at timestamp with time zone DEFAULT clock_timestamp() NOT NULL,
    passed_at timestamp with time zone
);

CREATE TABLE public.specialty_stage (
    id bigint NOT NULL,
    training_id bigint NOT NULL,
    "position" integer NOT NULL,
    title character varying(255) NOT NULL,
    description text DEFAULT ''::text NOT NULL,
    required_ac integer NOT NULL,
    CONSTRAINT specialty_stage_required_ac_check CHECK ((required_ac > 0))
);

ALTER TABLE public.specialty_stage ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.specialty_stage_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.specialty_stage_problem (
    stage_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    "position" integer NOT NULL
);

CREATE TABLE public.specialty_training (
    id bigint NOT NULL,
    owner_id bigint NOT NULL,
    title character varying(255) NOT NULL,
    description text DEFAULT ''::text NOT NULL
);

ALTER TABLE public.specialty_training ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.specialty_training_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.student_kp (
    id bigint NOT NULL,
    student_id bigint NOT NULL,
    kp_id bigint NOT NULL,
    state character varying(16) DEFAULT 'unlearned'::character varying NOT NULL,
    solved integer DEFAULT 0 NOT NULL,
    solved_adv integer DEFAULT 0 NOT NULL,
    fail_streak integer DEFAULT 0 NOT NULL,
    retest_due_at timestamp with time zone,
    state_since timestamp with time zone DEFAULT now() NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_student_kp_nonneg CHECK (((solved >= 0) AND (solved_adv >= 0) AND (fail_streak >= 0))),
    CONSTRAINT ck_student_kp_state CHECK (((state)::text = ANY ((ARRAY['unlearned'::character varying, 'learning'::character varying, 'retest'::character varying, 'mastered'::character varying])::text[])))
);

CREATE SEQUENCE public.student_kp_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.student_kp_id_seq OWNED BY public.student_kp.id;

CREATE TABLE public.student_kp_log (
    id bigint NOT NULL,
    student_id bigint NOT NULL,
    kp_id bigint NOT NULL,
    from_state character varying(16),
    to_state character varying(16) NOT NULL,
    submission_id bigint,
    operator_id bigint,
    reason character varying(32),
    note text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_student_kp_log_from CHECK (((from_state IS NULL) OR ((from_state)::text = ANY ((ARRAY['unlearned'::character varying, 'learning'::character varying, 'retest'::character varying, 'mastered'::character varying])::text[])))),
    CONSTRAINT ck_student_kp_log_to CHECK (((to_state)::text = ANY ((ARRAY['unlearned'::character varying, 'learning'::character varying, 'retest'::character varying, 'mastered'::character varying])::text[])))
);

CREATE SEQUENCE public.student_kp_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.student_kp_log_id_seq OWNED BY public.student_kp_log.id;

CREATE TABLE public.student_kp_solve (
    id bigint NOT NULL,
    student_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    kp_id bigint NOT NULL,
    level character varying(8) NOT NULL,
    submission_id bigint NOT NULL,
    counted boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_student_kp_solve_level CHECK (((level)::text = ANY ((ARRAY['basic'::character varying, 'adv'::character varying])::text[])))
);

CREATE SEQUENCE public.student_kp_solve_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.student_kp_solve_id_seq OWNED BY public.student_kp_solve.id;

CREATE TABLE public.system_setting (
    key character varying(64) NOT NULL,
    value text NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.tag_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

CREATE TABLE public.tag (
    id bigint DEFAULT nextval('public.tag_id_seq'::regclass) NOT NULL,
    name character varying(64) NOT NULL,
    dimension character varying(16) NOT NULL,
    parent_id bigint,
    level smallint,
    is_leaf boolean DEFAULT true NOT NULL,
    sort_order integer DEFAULT 0 NOT NULL,
    path character varying(255),
    code character varying(32),
    color character varying(16),
    source character varying(16) DEFAULT 'library'::character varying NOT NULL,
    source_tag_id bigint,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.tag_alias (
    alias character varying(64) NOT NULL,
    tag_id bigint NOT NULL
);

CREATE TABLE public.task_group (
    id bigint NOT NULL,
    student_id bigint NOT NULL,
    finished_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.task_group_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.task_group_id_seq OWNED BY public.task_group.id;

CREATE TABLE public.task_item (
    id bigint NOT NULL,
    group_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    kp_id bigint NOT NULL,
    is_retest boolean DEFAULT false NOT NULL,
    status character varying(16) DEFAULT 'todo'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    finished_at timestamp with time zone,
    CONSTRAINT ck_task_item_status CHECK (((status)::text = ANY ((ARRAY['todo'::character varying, 'ac'::character varying, 'given_up'::character varying])::text[])))
);

CREATE SEQUENCE public.task_item_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.task_item_id_seq OWNED BY public.task_item.id;

CREATE TABLE public.teach_plan (
    id bigint NOT NULL,
    title character varying(200) NOT NULL,
    grade_id bigint,
    term character varying(32),
    description text,
    owner_id bigint NOT NULL,
    scope character varying(16) DEFAULT 'site'::character varying NOT NULL,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.teach_plan_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.teach_plan_id_seq OWNED BY public.teach_plan.id;

CREATE TABLE public.teach_plan_stage (
    id bigint NOT NULL,
    plan_id bigint NOT NULL,
    seq integer NOT NULL,
    title character varying(200) NOT NULL,
    objective text,
    tag_ids text,
    difficulty_min integer,
    difficulty_max integer,
    lesson_count integer,
    problems_per_lesson integer,
    pass_rule text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.teach_plan_stage_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.teach_plan_stage_id_seq OWNED BY public.teach_plan_stage.id;

CREATE TABLE public.teach_stage_progress (
    id bigint NOT NULL,
    clazz_id bigint NOT NULL,
    teach_plan_id bigint NOT NULL,
    stage_seq integer NOT NULL,
    train_plan_id bigint,
    status character varying(16) DEFAULT 'pending'::character varying NOT NULL,
    passed_at timestamp with time zone,
    confirmed_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.teach_stage_progress_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.teach_stage_progress_id_seq OWNED BY public.teach_stage_progress.id;

CREATE TABLE public.teacher_ai_config (
    user_id bigint NOT NULL,
    name character varying(64),
    base_url character varying(255),
    api_key_enc text,
    model character varying(128),
    enabled boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.teacher_ai_grant (
    user_id bigint NOT NULL,
    granted_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.train_analysis_run (
    id bigint NOT NULL,
    owner_teacher_id bigint NOT NULL,
    plan_id bigint,
    trigger_type character varying(16) DEFAULT 'manual'::character varying NOT NULL,
    mode character varying(16) NOT NULL,
    period_days integer,
    status character varying(16) DEFAULT 'ok'::character varying NOT NULL,
    message text,
    todo_count integer DEFAULT 0 NOT NULL,
    summary_count integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.train_analysis_run_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_analysis_run_id_seq OWNED BY public.train_analysis_run.id;

CREATE TABLE public.train_direction (
    plan_id bigint NOT NULL,
    tag_ids text,
    difficulty_min integer,
    difficulty_max integer,
    description text,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    intent text,
    ai_analysis text
);

CREATE TABLE public.train_exam (
    id bigint NOT NULL,
    plan_id bigint,
    owner_teacher_id bigint NOT NULL,
    title character varying(200),
    scope character varying(16),
    clazz_id bigint,
    student_id bigint,
    mode character varying(16) DEFAULT 'rule'::character varying NOT NULL,
    status character varying(24) DEFAULT 'draft'::character varying NOT NULL,
    total_score integer DEFAULT 100 NOT NULL,
    duration_minutes integer DEFAULT 120 NOT NULL,
    difficulty_ratio text,
    lesson_seq integer,
    problems text,
    weak_points text,
    contest_id bigint,
    contest_kind character varying(16),
    exam_rule character varying(16),
    suggestions text,
    review text,
    next_plan text,
    next_plan_applied boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    maker_prompt text
);

CREATE SEQUENCE public.train_exam_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_exam_id_seq OWNED BY public.train_exam.id;

CREATE TABLE public.train_gen_task (
    id bigint NOT NULL,
    plan_id bigint NOT NULL,
    owner_teacher_id bigint NOT NULL,
    status character varying(16) DEFAULT 'running'::character varying NOT NULL,
    mode character varying(16),
    result_mode character varying(16),
    suggestions text,
    error text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    student_id bigint,
    kind character varying(16) DEFAULT 'plan'::character varying NOT NULL,
    params text
);

CREATE SEQUENCE public.train_gen_task_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_gen_task_id_seq OWNED BY public.train_gen_task.id;

CREATE TABLE public.train_node (
    id bigint NOT NULL,
    plan_id bigint NOT NULL,
    seq integer NOT NULL,
    title character varying(200),
    target text,
    unlock character varying(64) DEFAULT 'none'::character varying NOT NULL,
    status character varying(16) DEFAULT 'draft'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deadline timestamp with time zone
);

CREATE SEQUENCE public.train_node_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_node_id_seq OWNED BY public.train_node.id;

CREATE TABLE public.train_node_problem (
    id bigint NOT NULL,
    node_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    required boolean DEFAULT true NOT NULL,
    target character varying(200),
    sort_order integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.train_node_problem_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_node_problem_id_seq OWNED BY public.train_node_problem.id;

CREATE TABLE public.train_node_release (
    id bigint NOT NULL,
    plan_id bigint NOT NULL,
    student_id bigint,
    seq integer NOT NULL,
    released_by bigint NOT NULL,
    note character varying(200),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.train_node_release_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_node_release_id_seq OWNED BY public.train_node_release.id;

CREATE TABLE public.train_plan (
    id bigint NOT NULL,
    title character varying(200) NOT NULL,
    owner_teacher_id bigint NOT NULL,
    scope character varying(16) NOT NULL,
    clazz_id bigint,
    student_id bigint,
    status character varying(16) DEFAULT 'draft'::character varying NOT NULL,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    activated_at timestamp with time zone,
    teach_stage_id bigint,
    source character varying(16) DEFAULT 'free'::character varying NOT NULL,
    is_template boolean DEFAULT false NOT NULL
);

CREATE SEQUENCE public.train_plan_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_plan_id_seq OWNED BY public.train_plan.id;

CREATE TABLE public.train_plan_student (
    id bigint NOT NULL,
    plan_id bigint NOT NULL,
    student_id bigint NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    version_id bigint
);

CREATE SEQUENCE public.train_plan_student_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_plan_student_id_seq OWNED BY public.train_plan_student.id;

CREATE TABLE public.train_plan_version (
    id bigint NOT NULL,
    plan_id bigint NOT NULL,
    version integer NOT NULL,
    reason character varying(200),
    snapshot text,
    todo_id bigint,
    created_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    node_count integer
);

CREATE SEQUENCE public.train_plan_version_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_plan_version_id_seq OWNED BY public.train_plan_version.id;

CREATE TABLE public.train_setting (
    owner_teacher_id bigint NOT NULL,
    setting_key character varying(64) NOT NULL,
    setting_value text,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.train_student_dir (
    plan_id bigint NOT NULL,
    student_id bigint NOT NULL,
    tag_ids text,
    difficulty_min integer,
    difficulty_max integer,
    description text,
    intent text,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.train_student_override (
    id bigint NOT NULL,
    plan_id bigint NOT NULL,
    student_id bigint NOT NULL,
    seq integer NOT NULL,
    title character varying(200),
    target text,
    unlock character varying(64),
    problems text,
    removed boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.train_student_override_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_student_override_id_seq OWNED BY public.train_student_override.id;

CREATE TABLE public.train_summary (
    id bigint NOT NULL,
    owner_teacher_id bigint NOT NULL,
    plan_id bigint,
    scope character varying(16),
    clazz_id bigint,
    student_id bigint,
    period_days integer,
    source character varying(16) DEFAULT 'rule'::character varying NOT NULL,
    content text,
    data_json text,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.train_summary_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_summary_id_seq OWNED BY public.train_summary.id;

CREATE TABLE public.train_teacher_todo (
    id bigint NOT NULL,
    owner_teacher_id bigint NOT NULL,
    plan_id bigint,
    student_id bigint,
    type character varying(32) NOT NULL,
    title character varying(200),
    content text,
    basis text,
    source character varying(16) DEFAULT 'rule'::character varying NOT NULL,
    status character varying(16) DEFAULT 'pending'::character varying NOT NULL,
    accept_note text,
    resolved_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE SEQUENCE public.train_teacher_todo_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.train_teacher_todo_id_seq OWNED BY public.train_teacher_todo.id;

CREATE TABLE public.training (
    id bigint NOT NULL,
    title character varying(255) NOT NULL,
    description text,
    owner_id bigint,
    is_public boolean DEFAULT false NOT NULL,
    clazz_id bigint,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    visibility character varying(16) DEFAULT 'private'::character varying
);

ALTER TABLE public.training ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.training_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.training_problem (
    training_id bigint NOT NULL,
    problem_id bigint NOT NULL,
    sort_order integer DEFAULT 0 NOT NULL
);

CREATE TABLE public.user_badge (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    badge_key character varying(50) NOT NULL,
    awarded_at timestamp with time zone DEFAULT now() NOT NULL,
    displayed boolean DEFAULT false NOT NULL
);

ALTER TABLE public.user_badge ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.user_badge_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.user_file (
    id bigint NOT NULL,
    owner_id bigint NOT NULL,
    file_name character varying(255) NOT NULL,
    mime character varying(128) NOT NULL,
    ext character varying(16) NOT NULL,
    size_bytes bigint NOT NULL,
    hash character(64) NOT NULL,
    storage_path character varying(512) NOT NULL,
    deleted boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    public_reference boolean DEFAULT false NOT NULL
);

ALTER TABLE public.user_file ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.user_file_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.user_file_share (
    id bigint NOT NULL,
    file_id bigint NOT NULL,
    owner_id bigint NOT NULL,
    token character varying(64) NOT NULL,
    expire_at timestamp with time zone,
    download_count bigint DEFAULT 0 NOT NULL,
    last_download_at timestamp with time zone,
    revoked boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

ALTER TABLE public.user_file_share ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.user_file_share_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.user_mute (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    scope text NOT NULL,
    reason character varying(500),
    muted_by bigint,
    muted_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone,
    lifted_at timestamp with time zone,
    lifted_by bigint,
    active boolean DEFAULT true NOT NULL
);

ALTER TABLE public.user_mute ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.user_mute_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.user_rating (
    user_id bigint NOT NULL,
    rating integer DEFAULT 1500 NOT NULL,
    contests_count integer DEFAULT 0 NOT NULL,
    last_contest_id bigint,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

CREATE TABLE public.user_role (
    user_id bigint NOT NULL,
    role_id bigint NOT NULL
);

CREATE TABLE public.user_ui_pref (
    user_id bigint NOT NULL,
    admin_card_order text DEFAULT '[]'::text NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    ide_font_size integer DEFAULT 13 NOT NULL,
    ide_font_family character varying(32) DEFAULT ''::character varying NOT NULL,
    ide_theme character varying(16) DEFAULT 'site'::character varying NOT NULL,
    code_templates text,
    ide_layout character varying(16) DEFAULT 'normal'::character varying NOT NULL
);

CREATE TABLE public.users (
    id bigint NOT NULL,
    username character varying(64) NOT NULL,
    password_hash character varying(255) NOT NULL,
    email character varying(128),
    realname character varying(64),
    school character varying(128),
    permission smallint DEFAULT 0 NOT NULL,
    status smallint DEFAULT 0 NOT NULL,
    last_login_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    password_salt character varying(64),
    hash_type character varying(16) DEFAULT 'bcrypt'::character varying NOT NULL,
    coin_balance bigint DEFAULT 0 NOT NULL,
    coin_total bigint DEFAULT 0 NOT NULL,
    grade character varying(16),
    is_owner boolean DEFAULT false NOT NULL,
    realname_status smallint DEFAULT 0 NOT NULL,
    realname_submit_at timestamp with time zone,
    realname_review_by bigint,
    realname_review_at timestamp with time zone,
    realname_reject_reason character varying(255),
    grade_id bigint,
    avatar_file_id bigint,
    rename_count integer DEFAULT 0 NOT NULL,
    last_rename_at timestamp with time zone,
    signature character varying(1000),
    records_public boolean DEFAULT true NOT NULL,
    is_system boolean DEFAULT false NOT NULL,
    contest_mode boolean DEFAULT false NOT NULL,
    show_in_ranking boolean DEFAULT false NOT NULL,
    last_active_at timestamp with time zone,
    flagged_cheater boolean DEFAULT false,
    avatar_rejected_at timestamp with time zone,
    avatar_reject_reason character varying(255),
    cheater_until timestamp with time zone
);

ALTER TABLE public.users ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME public.users_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

ALTER TABLE ONLY public.ai_conversation ALTER COLUMN id SET DEFAULT nextval('public.ai_conversation_id_seq'::regclass);

ALTER TABLE ONLY public.changelog ALTER COLUMN id SET DEFAULT nextval('public.changelog_id_seq'::regclass);

ALTER TABLE ONLY public.class_kp_taught ALTER COLUMN id SET DEFAULT nextval('public.class_kp_taught_id_seq'::regclass);

ALTER TABLE ONLY public.class_schedule ALTER COLUMN id SET DEFAULT nextval('public.class_schedule_id_seq'::regclass);

ALTER TABLE ONLY public.clazz_attendance ALTER COLUMN id SET DEFAULT nextval('public.clazz_attendance_id_seq'::regclass);

ALTER TABLE ONLY public.clazz_attendance_change ALTER COLUMN id SET DEFAULT nextval('public.clazz_attendance_change_id_seq'::regclass);

ALTER TABLE ONLY public.clazz_attendance_leave ALTER COLUMN id SET DEFAULT nextval('public.clazz_attendance_leave_id_seq'::regclass);

ALTER TABLE ONLY public.clazz_teach_plan ALTER COLUMN id SET DEFAULT nextval('public.clazz_teach_plan_id_seq'::regclass);

ALTER TABLE ONLY public.code_draft ALTER COLUMN id SET DEFAULT nextval('public.code_draft_id_seq'::regclass);

ALTER TABLE ONLY public.coin_pending_award ALTER COLUMN id SET DEFAULT nextval('public.coin_pending_award_id_seq'::regclass);

ALTER TABLE ONLY public.content_version ALTER COLUMN id SET DEFAULT nextval('public.content_version_id_seq'::regclass);

ALTER TABLE ONLY public.goods_coupon ALTER COLUMN id SET DEFAULT nextval('public.goods_coupon_id_seq'::regclass);

ALTER TABLE ONLY public.kp ALTER COLUMN id SET DEFAULT nextval('public.kp_id_seq'::regclass);

ALTER TABLE ONLY public.kp_prereq ALTER COLUMN id SET DEFAULT nextval('public.kp_prereq_id_seq'::regclass);

ALTER TABLE ONLY public.problem_gap ALTER COLUMN id SET DEFAULT nextval('public.problem_gap_id_seq'::regclass);

ALTER TABLE ONLY public.problem_kp ALTER COLUMN id SET DEFAULT nextval('public.problem_kp_id_seq'::regclass);

ALTER TABLE ONLY public.record_judge_history ALTER COLUMN id SET DEFAULT nextval('public.record_judge_history_id_seq'::regclass);

ALTER TABLE ONLY public.sensitive_allow_word ALTER COLUMN id SET DEFAULT nextval('public.sensitive_allow_word_id_seq'::regclass);

ALTER TABLE ONLY public.sensitive_hit_log ALTER COLUMN id SET DEFAULT nextval('public.sensitive_hit_log_id_seq'::regclass);

ALTER TABLE ONLY public.sensitive_word ALTER COLUMN id SET DEFAULT nextval('public.sensitive_word_id_seq'::regclass);

ALTER TABLE ONLY public.sensitive_word_log ALTER COLUMN id SET DEFAULT nextval('public.sensitive_word_log_id_seq'::regclass);

ALTER TABLE ONLY public.student_kp ALTER COLUMN id SET DEFAULT nextval('public.student_kp_id_seq'::regclass);

ALTER TABLE ONLY public.student_kp_log ALTER COLUMN id SET DEFAULT nextval('public.student_kp_log_id_seq'::regclass);

ALTER TABLE ONLY public.student_kp_solve ALTER COLUMN id SET DEFAULT nextval('public.student_kp_solve_id_seq'::regclass);

ALTER TABLE ONLY public.task_group ALTER COLUMN id SET DEFAULT nextval('public.task_group_id_seq'::regclass);

ALTER TABLE ONLY public.task_item ALTER COLUMN id SET DEFAULT nextval('public.task_item_id_seq'::regclass);

ALTER TABLE ONLY public.teach_plan ALTER COLUMN id SET DEFAULT nextval('public.teach_plan_id_seq'::regclass);

ALTER TABLE ONLY public.teach_plan_stage ALTER COLUMN id SET DEFAULT nextval('public.teach_plan_stage_id_seq'::regclass);

ALTER TABLE ONLY public.teach_stage_progress ALTER COLUMN id SET DEFAULT nextval('public.teach_stage_progress_id_seq'::regclass);

ALTER TABLE ONLY public.train_analysis_run ALTER COLUMN id SET DEFAULT nextval('public.train_analysis_run_id_seq'::regclass);

ALTER TABLE ONLY public.train_exam ALTER COLUMN id SET DEFAULT nextval('public.train_exam_id_seq'::regclass);

ALTER TABLE ONLY public.train_gen_task ALTER COLUMN id SET DEFAULT nextval('public.train_gen_task_id_seq'::regclass);

ALTER TABLE ONLY public.train_node ALTER COLUMN id SET DEFAULT nextval('public.train_node_id_seq'::regclass);

ALTER TABLE ONLY public.train_node_problem ALTER COLUMN id SET DEFAULT nextval('public.train_node_problem_id_seq'::regclass);

ALTER TABLE ONLY public.train_node_release ALTER COLUMN id SET DEFAULT nextval('public.train_node_release_id_seq'::regclass);

ALTER TABLE ONLY public.train_plan ALTER COLUMN id SET DEFAULT nextval('public.train_plan_id_seq'::regclass);

ALTER TABLE ONLY public.train_plan_student ALTER COLUMN id SET DEFAULT nextval('public.train_plan_student_id_seq'::regclass);

ALTER TABLE ONLY public.train_plan_version ALTER COLUMN id SET DEFAULT nextval('public.train_plan_version_id_seq'::regclass);

ALTER TABLE ONLY public.train_student_override ALTER COLUMN id SET DEFAULT nextval('public.train_student_override_id_seq'::regclass);

ALTER TABLE ONLY public.train_summary ALTER COLUMN id SET DEFAULT nextval('public.train_summary_id_seq'::regclass);

ALTER TABLE ONLY public.train_teacher_todo ALTER COLUMN id SET DEFAULT nextval('public.train_teacher_todo_id_seq'::regclass);

ALTER TABLE ONLY public.ai_conversation
    ADD CONSTRAINT ai_conversation_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.ai_credit_balance
    ADD CONSTRAINT ai_credit_balance_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY public.ai_maker_message
    ADD CONSTRAINT ai_maker_message_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.ai_maker_session
    ADD CONSTRAINT ai_maker_session_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.ai_maker_task
    ADD CONSTRAINT ai_maker_task_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.ai_message
    ADD CONSTRAINT ai_message_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.ai_quota
    ADD CONSTRAINT ai_quota_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.ai_task
    ADD CONSTRAINT ai_task_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.announcement
    ADD CONSTRAINT announcement_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.announcement_popup_read
    ADD CONSTRAINT announcement_popup_read_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.anti_ai_violation
    ADD CONSTRAINT anti_ai_violation_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.audit_alert
    ADD CONSTRAINT audit_alert_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.audit_log
    ADD CONSTRAINT audit_log_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.badge
    ADD CONSTRAINT badge_pkey PRIMARY KEY (key);

ALTER TABLE ONLY public.banner
    ADD CONSTRAINT banner_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.changelog
    ADD CONSTRAINT changelog_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.checkin_record
    ADD CONSTRAINT checkin_record_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.checkin_user_luck
    ADD CONSTRAINT checkin_user_luck_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.class_kp_taught
    ADD CONSTRAINT class_kp_taught_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.class_schedule
    ADD CONSTRAINT class_schedule_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.clazz_attendance_change
    ADD CONSTRAINT clazz_attendance_change_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.clazz_attendance_leave
    ADD CONSTRAINT clazz_attendance_leave_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.clazz_attendance
    ADD CONSTRAINT clazz_attendance_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.clazz_attendance_student
    ADD CONSTRAINT clazz_attendance_student_pkey PRIMARY KEY (session_id, user_id);

ALTER TABLE ONLY public.clazz_feature
    ADD CONSTRAINT clazz_feature_pkey PRIMARY KEY (clazz_id, feature);

ALTER TABLE ONLY public.clazz_group
    ADD CONSTRAINT clazz_group_clazz_id_id_key UNIQUE (clazz_id, id);

ALTER TABLE ONLY public.clazz_group_member
    ADD CONSTRAINT clazz_group_member_pkey PRIMARY KEY (clazz_id, user_id);

ALTER TABLE ONLY public.clazz_group
    ADD CONSTRAINT clazz_group_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.clazz_member
    ADD CONSTRAINT clazz_member_pkey PRIMARY KEY (clazz_id, user_id);

ALTER TABLE ONLY public.clazz
    ADD CONSTRAINT clazz_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.clazz_teach_plan
    ADD CONSTRAINT clazz_teach_plan_clazz_id_key UNIQUE (clazz_id);

ALTER TABLE ONLY public.clazz_teach_plan
    ADD CONSTRAINT clazz_teach_plan_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.code_draft
    ADD CONSTRAINT code_draft_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.coin_first_ac
    ADD CONSTRAINT coin_first_ac_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.coin_pending_award
    ADD CONSTRAINT coin_pending_award_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.coin_transaction
    ADD CONSTRAINT coin_transaction_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.content_version
    ADD CONSTRAINT content_version_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.contest_ai_analysis
    ADD CONSTRAINT contest_ai_analysis_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.contest_announcement
    ADD CONSTRAINT contest_announcement_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.contest_award
    ADD CONSTRAINT contest_award_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.contest_clazz
    ADD CONSTRAINT contest_clazz_pkey PRIMARY KEY (contest_id, clazz_id);

ALTER TABLE ONLY public.contest_excluded_user
    ADD CONSTRAINT contest_excluded_user_pkey PRIMARY KEY (contest_id, user_id);

ALTER TABLE ONLY public.contest_file
    ADD CONSTRAINT contest_file_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.contest_participant
    ADD CONSTRAINT contest_participant_pkey PRIMARY KEY (contest_id, user_id);

ALTER TABLE ONLY public.contest
    ADD CONSTRAINT contest_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.contest_problem
    ADD CONSTRAINT contest_problem_pkey PRIMARY KEY (contest_id, problem_id);

ALTER TABLE ONLY public.discussion
    ADD CONSTRAINT discussion_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.discussion_reply
    ADD CONSTRAINT discussion_reply_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.duel_draft
    ADD CONSTRAINT duel_draft_pkey PRIMARY KEY (match_id, user_id);

ALTER TABLE ONLY public.duel_match
    ADD CONSTRAINT duel_match_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.duel_queue_page
    ADD CONSTRAINT duel_queue_page_pkey PRIMARY KEY (user_id, ticket);

ALTER TABLE ONLY public.duel_queue
    ADD CONSTRAINT duel_queue_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY public.duel_rating_change
    ADD CONSTRAINT duel_rating_change_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.duel_rating_change
    ADD CONSTRAINT duel_rating_change_user_id_contest_id_key UNIQUE (user_id, contest_id);

ALTER TABLE ONLY public.duel_submission
    ADD CONSTRAINT duel_submission_pkey PRIMARY KEY (record_id);

ALTER TABLE ONLY public.duel_user_rating
    ADD CONSTRAINT duel_user_rating_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY public.email_change_token
    ADD CONSTRAINT email_change_token_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.file_object
    ADD CONSTRAINT file_object_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.force_notice
    ADD CONSTRAINT force_notice_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.force_notice_read
    ADD CONSTRAINT force_notice_read_pkey PRIMARY KEY (notice_id, user_id);

ALTER TABLE ONLY public.friend_link
    ADD CONSTRAINT friend_link_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.goods_coupon
    ADD CONSTRAINT goods_coupon_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.grade
    ADD CONSTRAINT grade_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.journey_assignment
    ADD CONSTRAINT journey_assignment_pkey PRIMARY KEY (contest_id);

ALTER TABLE ONLY public.journey_assignment
    ADD CONSTRAINT journey_assignment_teacher_id_batch_id_student_id_key UNIQUE (teacher_id, batch_id, student_id);

ALTER TABLE ONLY public.journey_item
    ADD CONSTRAINT journey_item_pkey PRIMARY KEY (stage_id, problem_id);

ALTER TABLE ONLY public.journey_item
    ADD CONSTRAINT journey_item_stage_id_seq_key UNIQUE (stage_id, seq);

ALTER TABLE ONLY public.journey_review_view
    ADD CONSTRAINT journey_review_view_pkey PRIMARY KEY (assignment_id, problem_id);

ALTER TABLE ONLY public.journey_stage
    ADD CONSTRAINT journey_stage_assignment_id_seq_key UNIQUE (assignment_id, seq);

ALTER TABLE ONLY public.journey_stage
    ADD CONSTRAINT journey_stage_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.knowledge_prerequisite
    ADD CONSTRAINT knowledge_prerequisite_pkey1 PRIMARY KEY (tag_id, prerequisite_tag_id);

ALTER TABLE ONLY public.kp
    ADD CONSTRAINT kp_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.kp_prereq
    ADD CONSTRAINT kp_prereq_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.ladder_settled_contest
    ADD CONSTRAINT ladder_settled_contest_pkey PRIMARY KEY (contest_id);

ALTER TABLE ONLY public.lecture
    ADD CONSTRAINT lecture_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.objective_draft
    ADD CONSTRAINT objective_draft_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.objective_draft
    ADD CONSTRAINT objective_draft_user_problem_uk UNIQUE (user_id, problem_id);

ALTER TABLE ONLY public.oj_rating
    ADD CONSTRAINT oj_rating_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY public.page_view
    ADD CONSTRAINT page_view_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.password_reset_token
    ADD CONSTRAINT password_reset_token_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.paste
    ADD CONSTRAINT paste_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.pm_conversation_member
    ADD CONSTRAINT pm_conversation_member_conversation_id_user_id_key UNIQUE (conversation_id, user_id);

ALTER TABLE ONLY public.pm_conversation_member
    ADD CONSTRAINT pm_conversation_member_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.pm_conversation
    ADD CONSTRAINT pm_conversation_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.pm_message
    ADD CONSTRAINT pm_message_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.problem_attachment
    ADD CONSTRAINT problem_attachment_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.problem_data
    ADD CONSTRAINT problem_data_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.problem_data
    ADD CONSTRAINT problem_data_problem_id_version_key UNIQUE (problem_id, version);

ALTER TABLE ONLY public.problem_gap
    ADD CONSTRAINT problem_gap_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.problem_kp
    ADD CONSTRAINT problem_kp_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.problem_pid_seq
    ADD CONSTRAINT problem_pid_seq_pkey PRIMARY KEY (prefix);

ALTER TABLE ONLY public.problem
    ADD CONSTRAINT problem_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.problem_tag
    ADD CONSTRAINT problem_tag_pkey1 PRIMARY KEY (problem_id, tag_id);

ALTER TABLE ONLY public.problem_variant
    ADD CONSTRAINT problem_variant_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.rating_change
    ADD CONSTRAINT rating_change_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.reaction
    ADD CONSTRAINT reaction_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.record_case
    ADD CONSTRAINT record_case_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.record_judge_history
    ADD CONSTRAINT record_judge_history_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.record
    ADD CONSTRAINT record_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.rejudge_log
    ADD CONSTRAINT rejudge_log_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.report
    ADD CONSTRAINT report_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.role
    ADD CONSTRAINT role_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.sensitive_allow_word
    ADD CONSTRAINT sensitive_allow_word_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.sensitive_hit_log
    ADD CONSTRAINT sensitive_hit_log_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.sensitive_word_log
    ADD CONSTRAINT sensitive_word_log_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.sensitive_word
    ADD CONSTRAINT sensitive_word_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.shop_clazz_catalog
    ADD CONSTRAINT shop_clazz_catalog_pkey PRIMARY KEY (clazz_id);

ALTER TABLE ONLY public.shop_goods
    ADD CONSTRAINT shop_goods_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.shop_order
    ADD CONSTRAINT shop_order_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.site_tool
    ADD CONSTRAINT site_tool_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.solution
    ADD CONSTRAINT solution_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.solution_reply
    ADD CONSTRAINT solution_reply_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.specialty_assignment
    ADD CONSTRAINT specialty_assignment_pkey PRIMARY KEY (training_id, clazz_id);

ALTER TABLE ONLY public.specialty_participant
    ADD CONSTRAINT specialty_participant_pkey PRIMARY KEY (training_id, user_id);

ALTER TABLE ONLY public.specialty_progress
    ADD CONSTRAINT specialty_progress_pkey PRIMARY KEY (training_id, user_id, stage_id);

ALTER TABLE ONLY public.specialty_stage
    ADD CONSTRAINT specialty_stage_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.specialty_stage_problem
    ADD CONSTRAINT specialty_stage_problem_pkey PRIMARY KEY (stage_id, problem_id);

ALTER TABLE ONLY public.specialty_stage_problem
    ADD CONSTRAINT specialty_stage_problem_stage_id_position_key UNIQUE (stage_id, "position");

ALTER TABLE ONLY public.specialty_stage
    ADD CONSTRAINT specialty_stage_training_id_position_key UNIQUE (training_id, "position");

ALTER TABLE ONLY public.specialty_training
    ADD CONSTRAINT specialty_training_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.student_kp_log
    ADD CONSTRAINT student_kp_log_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.student_kp
    ADD CONSTRAINT student_kp_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.student_kp_solve
    ADD CONSTRAINT student_kp_solve_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.system_setting
    ADD CONSTRAINT system_setting_pkey PRIMARY KEY (key);

ALTER TABLE ONLY public.tag_alias
    ADD CONSTRAINT tag_alias_pkey PRIMARY KEY (alias);

ALTER TABLE ONLY public.tag
    ADD CONSTRAINT tag_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.task_group
    ADD CONSTRAINT task_group_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.task_item
    ADD CONSTRAINT task_item_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.teach_plan
    ADD CONSTRAINT teach_plan_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.teach_plan_stage
    ADD CONSTRAINT teach_plan_stage_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.teach_plan_stage
    ADD CONSTRAINT teach_plan_stage_plan_id_seq_key UNIQUE (plan_id, seq);

ALTER TABLE ONLY public.teach_stage_progress
    ADD CONSTRAINT teach_stage_progress_clazz_id_teach_plan_id_stage_seq_key UNIQUE (clazz_id, teach_plan_id, stage_seq);

ALTER TABLE ONLY public.teach_stage_progress
    ADD CONSTRAINT teach_stage_progress_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.teacher_ai_config
    ADD CONSTRAINT teacher_ai_config_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY public.teacher_ai_grant
    ADD CONSTRAINT teacher_ai_grant_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY public.train_analysis_run
    ADD CONSTRAINT train_analysis_run_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_direction
    ADD CONSTRAINT train_direction_pkey PRIMARY KEY (plan_id);

ALTER TABLE ONLY public.train_exam
    ADD CONSTRAINT train_exam_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_gen_task
    ADD CONSTRAINT train_gen_task_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_node
    ADD CONSTRAINT train_node_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_node_problem
    ADD CONSTRAINT train_node_problem_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_node_release
    ADD CONSTRAINT train_node_release_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_plan
    ADD CONSTRAINT train_plan_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_plan_student
    ADD CONSTRAINT train_plan_student_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_plan_version
    ADD CONSTRAINT train_plan_version_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_setting
    ADD CONSTRAINT train_setting_pkey PRIMARY KEY (owner_teacher_id, setting_key);

ALTER TABLE ONLY public.train_student_dir
    ADD CONSTRAINT train_student_dir_pkey PRIMARY KEY (plan_id, student_id);

ALTER TABLE ONLY public.train_student_override
    ADD CONSTRAINT train_student_override_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_student_override
    ADD CONSTRAINT train_student_override_plan_id_student_id_seq_key UNIQUE (plan_id, student_id, seq);

ALTER TABLE ONLY public.train_summary
    ADD CONSTRAINT train_summary_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.train_teacher_todo
    ADD CONSTRAINT train_teacher_todo_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.training
    ADD CONSTRAINT training_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.training_problem
    ADD CONSTRAINT training_problem_pkey PRIMARY KEY (training_id, problem_id);

ALTER TABLE ONLY public.announcement_popup_read
    ADD CONSTRAINT uq_ann_popup_read UNIQUE (user_id, announcement_id);

ALTER TABLE ONLY public.class_kp_taught
    ADD CONSTRAINT uq_class_kp_taught UNIQUE (class_id, kp_id);

ALTER TABLE ONLY public.kp
    ADD CONSTRAINT uq_kp_name UNIQUE (name);

ALTER TABLE ONLY public.kp_prereq
    ADD CONSTRAINT uq_kp_prereq UNIQUE (kp_id, prereq_kp_id);

ALTER TABLE ONLY public.problem_kp
    ADD CONSTRAINT uq_problem_kp_problem UNIQUE (problem_id);

ALTER TABLE ONLY public.rating_change
    ADD CONSTRAINT uq_rating_change_user_contest UNIQUE (user_id, contest_id);

ALTER TABLE ONLY public.student_kp
    ADD CONSTRAINT uq_student_kp UNIQUE (student_id, kp_id);

ALTER TABLE ONLY public.student_kp_solve
    ADD CONSTRAINT uq_student_kp_solve UNIQUE (student_id, problem_id);

ALTER TABLE ONLY public.user_badge
    ADD CONSTRAINT uq_user_badge UNIQUE (user_id, badge_key);

ALTER TABLE ONLY public.user_badge
    ADD CONSTRAINT user_badge_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.user_file
    ADD CONSTRAINT user_file_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.user_file_share
    ADD CONSTRAINT user_file_share_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.user_mute
    ADD CONSTRAINT user_mute_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.user_rating
    ADD CONSTRAINT user_rating_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY public.user_role
    ADD CONSTRAINT user_role_pkey PRIMARY KEY (user_id, role_id);

ALTER TABLE ONLY public.user_ui_pref
    ADD CONSTRAINT user_ui_pref_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_username_key UNIQUE (username);

CREATE INDEX clazz_attendance_history ON public.clazz_attendance USING btree (clazz_id, id DESC);

CREATE INDEX clazz_attendance_leave_lookup ON public.clazz_attendance_leave USING btree (clazz_id, user_id);

CREATE INDEX clazz_group_member_group ON public.clazz_group_member USING btree (clazz_id, group_id);

CREATE UNIQUE INDEX clazz_group_name_unique ON public.clazz_group USING btree (clazz_id, lower((name)::text));

CREATE UNIQUE INDEX clazz_group_one_leader ON public.clazz_group_member USING btree (clazz_id, group_id) WHERE leader;

CREATE UNIQUE INDEX code_draft_user_problem_lang_uk ON public.code_draft USING btree (user_id, problem_id, language);

CREATE INDEX duel_match_player_a ON public.duel_match USING btree (player_a, id DESC);

CREATE INDEX duel_match_player_b ON public.duel_match USING btree (player_b, id DESC);

CREATE INDEX duel_match_unsettled ON public.duel_match USING btree (id) WHERE (settled_at IS NULL);

CREATE INDEX duel_queue_find ON public.duel_queue USING btree (difficulty, queued_at);

CREATE INDEX duel_rating_change_contest_id_idx ON public.duel_rating_change USING btree (contest_id);

CREATE INDEX duel_rating_change_user_id_id_idx ON public.duel_rating_change USING btree (user_id, id DESC);

CREATE INDEX duel_submission_match ON public.duel_submission USING btree (match_id);

CREATE INDEX duel_user_rating_rating_idx ON public.duel_user_rating USING btree (rating DESC);

CREATE INDEX idx_ai_conv_user ON public.ai_conversation USING btree (user_id, updated_at DESC);

CREATE INDEX idx_ai_maker_message_session ON public.ai_maker_message USING btree (session_id, id);

CREATE INDEX idx_ai_maker_session_created ON public.ai_maker_session USING btree (user_id, created_at DESC);

CREATE INDEX idx_ai_maker_session_user ON public.ai_maker_session USING btree (user_id, updated_at DESC);

CREATE INDEX idx_ai_maker_task_created ON public.ai_maker_task USING btree (created_at DESC);

CREATE INDEX idx_ai_maker_task_status ON public.ai_maker_task USING btree (status) WHERE ((status)::text = ANY ((ARRAY['queued'::character varying, 'running'::character varying])::text[]));

CREATE INDEX idx_ai_maker_task_user ON public.ai_maker_task USING btree (user_id, created_at DESC);

CREATE INDEX idx_ai_msg_conv ON public.ai_message USING btree (conversation_id, id);

CREATE INDEX idx_ai_task_cache ON public.ai_task USING btree (task_type, input_hash);

CREATE INDEX idx_ai_task_requester ON public.ai_task USING btree (requested_by, created_at DESC);

CREATE INDEX idx_ai_task_type_status ON public.ai_task USING btree (task_type, status, created_at DESC);

CREATE INDEX idx_ai_user_created ON public.ai_message USING btree (user_id, created_at DESC);

CREATE INDEX idx_ann_popup_read_user ON public.announcement_popup_read USING btree (user_id);

CREATE INDEX idx_announcement_popup ON public.announcement USING btree (created_at DESC) WHERE ((popup = true) AND (published = true));

CREATE INDEX idx_announcement_published ON public.announcement USING btree (pin DESC, created_at DESC) WHERE (published = true);

CREATE INDEX idx_anti_ai_violation_revoked ON public.anti_ai_violation USING btree (revoked);

CREATE INDEX idx_anti_ai_violation_source ON public.anti_ai_violation USING btree (source);

CREATE INDEX idx_anti_ai_violation_user ON public.anti_ai_violation USING btree (user_id, created_at DESC);

CREATE INDEX idx_audit_alert_ack_status ON public.audit_alert USING btree (ack_status);

CREATE INDEX idx_audit_alert_actor_id ON public.audit_alert USING btree (actor_id);

CREATE INDEX idx_audit_alert_created_at ON public.audit_alert USING btree (created_at DESC);

CREATE INDEX idx_audit_log_action ON public.audit_log USING btree (action);

CREATE INDEX idx_audit_log_actor_id ON public.audit_log USING btree (actor_id);

CREATE INDEX idx_audit_log_created_at ON public.audit_log USING btree (created_at DESC);

CREATE INDEX idx_banner_enabled_sort ON public.banner USING btree (enabled, sort);

CREATE INDEX idx_banner_window ON public.banner USING btree (enabled, start_at, end_at);

CREATE INDEX idx_changelog_released_at ON public.changelog USING btree (released_at DESC, id DESC);

CREATE INDEX idx_changelog_version ON public.changelog USING btree (version DESC);

CREATE INDEX idx_checkin_user_luck_user ON public.checkin_user_luck USING btree (user_id);

CREATE INDEX idx_class_kp_taught_kp ON public.class_kp_taught USING btree (kp_id);

CREATE INDEX idx_class_schedule_class ON public.class_schedule USING btree (class_id, day_of_week, start_time);

CREATE INDEX idx_clazz_feature_feature ON public.clazz_feature USING btree (feature);

CREATE INDEX idx_clazz_grade_id ON public.clazz USING btree (grade_id);

CREATE INDEX idx_clazz_member_user ON public.clazz_member USING btree (user_id);

CREATE INDEX idx_clazz_owner ON public.clazz USING btree (owner_id) WHERE (deleted = false);

CREATE INDEX idx_code_draft_user ON public.code_draft USING btree (user_id);

CREATE INDEX idx_coin_pending_award_status ON public.coin_pending_award USING btree (status, contest_id);

CREATE INDEX idx_coin_transaction_user ON public.coin_transaction USING btree (user_id, id DESC);

CREATE INDEX idx_content_version_lookup ON public.content_version USING btree (content_type, content_id, version_no DESC);

CREATE INDEX idx_contest_ai_analysis_contest ON public.contest_ai_analysis USING btree (contest_id, teacher_id);

CREATE UNIQUE INDEX idx_contest_ai_analysis_unique ON public.contest_ai_analysis USING btree (contest_id, user_id, teacher_id);

CREATE INDEX idx_contest_ann_contest ON public.contest_announcement USING btree (contest_id, created_at DESC);

CREATE UNIQUE INDEX idx_contest_award_active_score ON public.contest_award USING btree (user_id, competition, award_year, score, prize, COALESCE(certificate_number, ''::character varying)) WHERE (((status)::text = ANY ((ARRAY['pending'::character varying, 'approved'::character varying])::text[])) AND (division IS NULL));

CREATE INDEX idx_contest_award_queue ON public.contest_award USING btree (status, id DESC);

CREATE INDEX idx_contest_award_user ON public.contest_award USING btree (user_id, id DESC);

CREATE INDEX idx_contest_clazz ON public.contest USING btree (clazz_id) WHERE (deleted = false);

CREATE INDEX idx_contest_clazz_clazz ON public.contest_clazz USING btree (clazz_id);

CREATE INDEX idx_contest_file_contest ON public.contest_file USING btree (contest_id, created_at DESC);

CREATE INDEX idx_discussion_category ON public.discussion USING btree (category);

CREATE INDEX idx_discussion_contest ON public.discussion USING btree (contest_id);

CREATE INDEX idx_discussion_created ON public.discussion USING btree (created_at DESC);

CREATE INDEX idx_discussion_problem ON public.discussion USING btree (problem_id);

CREATE INDEX idx_discussion_reply_discussion ON public.discussion_reply USING btree (discussion_id);

CREATE INDEX idx_discussion_reply_parent ON public.discussion_reply USING btree (parent_id);

CREATE INDEX idx_ect_user ON public.email_change_token USING btree (user_id);

CREATE INDEX idx_file_object_owner ON public.file_object USING btree (owner_id, created_at DESC);

CREATE INDEX idx_force_notice_contest ON public.force_notice USING btree (contest_id) WHERE (contest_id IS NOT NULL);

CREATE INDEX idx_force_notice_created ON public.force_notice USING btree (created_at DESC);

CREATE INDEX idx_force_notice_read_user ON public.force_notice_read USING btree (user_id);

CREATE INDEX idx_friend_link_enabled_sort ON public.friend_link USING btree (enabled, sort);

CREATE INDEX idx_goods_coupon_goods ON public.goods_coupon USING btree (goods_id);

CREATE INDEX idx_goods_coupon_user ON public.goods_coupon USING btree (user_id, used);

CREATE INDEX idx_kp_prereq_kp ON public.kp_prereq USING btree (kp_id);

CREATE INDEX idx_kp_prereq_pre ON public.kp_prereq USING btree (prereq_kp_id);

CREATE INDEX idx_lecture_owner ON public.lecture USING btree (owner_id) WHERE (deleted = false);

CREATE INDEX idx_objective_draft_user ON public.objective_draft USING btree (user_id);

CREATE INDEX idx_oj_rating_total ON public.oj_rating USING btree (total_score DESC);

CREATE INDEX idx_paste_user_created ON public.paste USING btree (user_id, created_at DESC);

CREATE INDEX idx_pm_conv_last_msg ON public.pm_conversation USING btree (last_message_at DESC);

CREATE INDEX idx_pm_conv_member_user ON public.pm_conversation_member USING btree (user_id);

CREATE INDEX idx_pm_from_created ON public.pm_message USING btree (from_id, created_at DESC);

CREATE INDEX idx_pm_message_alive ON public.pm_message USING btree (from_id, to_id, created_at DESC) WHERE (deleted_at IS NULL);

CREATE INDEX idx_pm_message_conv ON public.pm_message USING btree (conversation_id, id);

CREATE INDEX idx_pm_review_status ON public.pm_message USING btree (review_status) WHERE (deleted_at IS NULL);

CREATE INDEX idx_pm_to_created ON public.pm_message USING btree (to_id, created_at DESC);

CREATE INDEX idx_pm_to_read ON public.pm_message USING btree (to_id, read_at);

CREATE INDEX idx_problem_attachment_problem ON public.problem_attachment USING btree (problem_id);

CREATE INDEX idx_problem_gap_status ON public.problem_gap USING btree (status);

CREATE INDEX idx_problem_kp_kp_level ON public.problem_kp USING btree (kp_id, level);

CREATE INDEX idx_problem_tag_tag ON public.problem_tag USING btree (tag_id);

CREATE INDEX idx_problem_variant_gap ON public.problem_variant USING btree (gap_tag_id, gap_difficulty);

CREATE INDEX idx_problem_variant_source ON public.problem_variant USING btree (source_problem_id, deleted);

CREATE INDEX idx_problem_variant_status ON public.problem_variant USING btree (status, verify_status);

CREATE INDEX idx_prt_user ON public.password_reset_token USING btree (user_id);

CREATE INDEX idx_rating_change_contest ON public.rating_change USING btree (contest_id);

CREATE INDEX idx_rating_change_user ON public.rating_change USING btree (user_id, id DESC);

CREATE INDEX idx_reaction_target ON public.reaction USING btree (target_type, target_id);

CREATE INDEX idx_record_case_record ON public.record_case USING btree (record_id);

CREATE INDEX idx_record_contest ON public.record USING btree (contest_id);

CREATE INDEX idx_record_judging_at ON public.record USING btree (judging_at) WHERE ((status)::text = 'JUDGING'::text);

CREATE INDEX idx_record_pending ON public.record USING btree (created_at) WHERE ((status)::text = ANY (ARRAY[('WAITING'::character varying)::text, ('JUDGING'::character varying)::text]));

CREATE INDEX idx_record_problem ON public.record USING btree (problem_id);

CREATE INDEX idx_record_user ON public.record USING btree (user_id, created_at DESC);

CREATE INDEX idx_record_user_created ON public.record USING btree (user_id, created_at);

CREATE INDEX idx_record_user_problem_status ON public.record USING btree (user_id, problem_id, status);

CREATE INDEX idx_rejudge_log_problem_created ON public.rejudge_log USING btree (problem_id, created_at DESC);

CREATE INDEX idx_report_reporter_target ON public.report USING btree (reporter_id, target_type, target_id);

CREATE INDEX idx_report_status_created ON public.report USING btree (status, created_at DESC);

CREATE INDEX idx_rjh_record ON public.record_judge_history USING btree (record_id, id DESC);

CREATE INDEX idx_shop_order_grant_status ON public.shop_order USING btree (grant_status);

CREATE INDEX idx_shop_order_user ON public.shop_order USING btree (user_id, id DESC);

CREATE INDEX idx_site_tool_enabled_sort ON public.site_tool USING btree (enabled, sort);

CREATE INDEX idx_solution_author ON public.solution USING btree (author_id);

CREATE INDEX idx_solution_created ON public.solution USING btree (created_at DESC);

CREATE INDEX idx_solution_problem ON public.solution USING btree (problem_id);

CREATE INDEX idx_solution_reply_parent ON public.solution_reply USING btree (parent_id);

CREATE INDEX idx_solution_reply_solution ON public.solution_reply USING btree (solution_id);

CREATE INDEX idx_solution_status ON public.solution USING btree (status);

CREATE INDEX idx_specialty_participant_user ON public.specialty_participant USING btree (user_id);

CREATE INDEX idx_student_kp_kp_state ON public.student_kp USING btree (kp_id, state);

CREATE INDEX idx_student_kp_log_student_kp ON public.student_kp_log USING btree (student_id, kp_id, created_at);

CREATE INDEX idx_student_kp_solve_kp ON public.student_kp_solve USING btree (kp_id);

CREATE INDEX idx_student_kp_student_state ON public.student_kp USING btree (student_id, state);

CREATE INDEX idx_tag_alias_tag ON public.tag_alias USING btree (tag_id);

CREATE INDEX idx_tag_deleted ON public.tag USING btree (deleted);

CREATE INDEX idx_tag_dim ON public.tag USING btree (dimension);

CREATE INDEX idx_tag_dim_leaf ON public.tag USING btree (dimension, is_leaf);

CREATE INDEX idx_tag_parent ON public.tag USING btree (parent_id);

CREATE INDEX idx_task_group_student_created ON public.task_group USING btree (student_id, created_at);

CREATE INDEX idx_task_item_group ON public.task_item USING btree (group_id);

CREATE INDEX idx_task_item_problem ON public.task_item USING btree (problem_id);

CREATE INDEX idx_train_exam_contest ON public.train_exam USING btree (contest_id);

CREATE INDEX idx_train_exam_owner ON public.train_exam USING btree (owner_teacher_id, id);

CREATE INDEX idx_train_exam_plan ON public.train_exam USING btree (plan_id);

CREATE INDEX idx_train_gen_task_owner_status ON public.train_gen_task USING btree (owner_teacher_id, status);

CREATE INDEX idx_train_gen_task_plan ON public.train_gen_task USING btree (plan_id);

CREATE INDEX idx_train_node_deadline ON public.train_node USING btree (plan_id, deadline) WHERE (deadline IS NOT NULL);

CREATE INDEX idx_train_node_plan ON public.train_node USING btree (plan_id, seq);

CREATE INDEX idx_train_np_node ON public.train_node_problem USING btree (node_id, sort_order);

CREATE INDEX idx_train_plan_clazz ON public.train_plan USING btree (clazz_id);

CREATE INDEX idx_train_plan_owner ON public.train_plan USING btree (owner_teacher_id);

CREATE INDEX idx_train_plan_student ON public.train_plan USING btree (student_id);

CREATE INDEX idx_train_plan_student_student ON public.train_plan_student USING btree (student_id);

CREATE UNIQUE INDEX idx_train_plan_student_unique ON public.train_plan_student USING btree (plan_id, student_id);

CREATE INDEX idx_train_plan_student_version ON public.train_plan_student USING btree (version_id) WHERE (version_id IS NOT NULL);

CREATE INDEX idx_train_plan_teach_stage ON public.train_plan USING btree (teach_stage_id);

CREATE INDEX idx_train_plan_template ON public.train_plan USING btree (is_template) WHERE (is_template = true);

CREATE INDEX idx_train_planver_plan ON public.train_plan_version USING btree (plan_id, version);

CREATE INDEX idx_train_rel_plan ON public.train_node_release USING btree (plan_id);

CREATE INDEX idx_train_run_owner ON public.train_analysis_run USING btree (owner_teacher_id, trigger_type, created_at);

CREATE INDEX idx_train_so_plan_stu ON public.train_student_override USING btree (plan_id, student_id);

CREATE INDEX idx_train_summary_owner ON public.train_summary USING btree (owner_teacher_id, id);

CREATE INDEX idx_train_todo_owner ON public.train_teacher_todo USING btree (owner_teacher_id, status, id);

CREATE INDEX idx_train_todo_plan ON public.train_teacher_todo USING btree (plan_id);

CREATE INDEX idx_training_clazz ON public.training USING btree (clazz_id) WHERE (deleted = false);

CREATE INDEX idx_training_owner ON public.training USING btree (owner_id) WHERE (deleted = false);

CREATE INDEX idx_training_visibility ON public.training USING btree (visibility) WHERE (deleted = false);

CREATE INDEX idx_user_badge_user ON public.user_badge USING btree (user_id);

CREATE INDEX idx_user_file_hash ON public.user_file USING btree (hash);

CREATE INDEX idx_user_file_owner ON public.user_file USING btree (owner_id, created_at DESC);

CREATE INDEX idx_user_file_owner_alive ON public.user_file USING btree (owner_id) WHERE (deleted = false);

CREATE INDEX idx_user_file_share_file ON public.user_file_share USING btree (file_id, created_at DESC);

CREATE INDEX idx_user_file_share_owner ON public.user_file_share USING btree (owner_id, created_at DESC);

CREATE INDEX idx_user_mute_expires ON public.user_mute USING btree (expires_at) WHERE (active AND (expires_at IS NOT NULL));

CREATE INDEX idx_user_mute_user_active ON public.user_mute USING btree (user_id) WHERE active;

CREATE INDEX idx_user_rating_rating ON public.user_rating USING btree (rating DESC);

CREATE INDEX idx_user_role_role ON public.user_role USING btree (role_id);

CREATE INDEX idx_users_avatar_file ON public.users USING btree (avatar_file_id);

CREATE INDEX idx_users_contest_mode ON public.users USING btree (contest_mode);

CREATE INDEX idx_users_grade_id ON public.users USING btree (grade_id);

CREATE INDEX idx_users_last_active_at ON public.users USING btree (last_active_at);

CREATE INDEX idx_users_realname_status ON public.users USING btree (realname_status);

CREATE INDEX ix_sensitive_word_enabled ON public.sensitive_word USING btree (enabled);

CREATE INDEX ix_sensitive_word_level ON public.sensitive_word USING btree (level);

CREATE INDEX ix_shl_action ON public.sensitive_hit_log USING btree (action);

CREATE INDEX ix_shl_level ON public.sensitive_hit_log USING btree (level);

CREATE INDEX ix_shl_source ON public.sensitive_hit_log USING btree (source);

CREATE INDEX ix_shl_user_time ON public.sensitive_hit_log USING btree (user_id, created_at DESC);

CREATE INDEX ix_swl_action ON public.sensitive_word_log USING btree (action);

CREATE INDEX ix_swl_time ON public.sensitive_word_log USING btree (created_at DESC);

CREATE INDEX journey_problem_idx ON public.journey_item USING btree (problem_id, stage_id);

CREATE INDEX journey_student_idx ON public.journey_assignment USING btree (student_id, contest_id);

CREATE UNIQUE INDEX problem_pid_key ON public.problem USING btree (pid);

CREATE UNIQUE INDEX uq_ai_quota_user_date ON public.ai_quota USING btree (user_id, quota_date);

CREATE UNIQUE INDEX uq_audit_alert_rule_actor_window ON public.audit_alert USING btree (rule, actor_id, window_start);

CREATE UNIQUE INDEX uq_checkin_record ON public.checkin_record USING btree (user_id, checkin_date);

CREATE UNIQUE INDEX uq_coin_first_ac ON public.coin_first_ac USING btree (user_id, problem_id);

CREATE UNIQUE INDEX uq_coin_pending_award ON public.coin_pending_award USING btree (contest_id, user_id, problem_id);

CREATE UNIQUE INDEX uq_content_version_no ON public.content_version USING btree (content_type, content_id, version_no);

CREATE UNIQUE INDEX uq_ect_token_hash ON public.email_change_token USING btree (token_hash);

CREATE UNIQUE INDEX uq_file_object_hash ON public.file_object USING btree (hash) WHERE (deleted = false);

CREATE UNIQUE INDEX uq_page_view ON public.page_view USING btree (target_type, target_id, viewer_key, view_date);

CREATE UNIQUE INDEX uq_paste_short_id ON public.paste USING btree (short_id);

CREATE UNIQUE INDEX uq_problem_gap_open ON public.problem_gap USING btree (kp_id, level) WHERE ((status)::text = 'open'::text);

CREATE UNIQUE INDEX uq_problem_variant_tpid ON public.problem_variant USING btree (t_pid) WHERE (t_pid IS NOT NULL);

CREATE UNIQUE INDEX uq_prt_token_hash ON public.password_reset_token USING btree (token_hash);

CREATE UNIQUE INDEX uq_reaction_user_target ON public.reaction USING btree (target_type, target_id, user_id);

CREATE UNIQUE INDEX uq_solution_official ON public.solution USING btree (problem_id) WHERE (is_official AND (deleted = false));

CREATE UNIQUE INDEX uq_tag_alias_lower ON public.tag_alias USING btree (lower((alias)::text));

CREATE UNIQUE INDEX uq_tag_dim_name ON public.tag USING btree (dimension, name);

CREATE UNIQUE INDEX uq_task_group_open ON public.task_group USING btree (student_id) WHERE (finished_at IS NULL);

CREATE UNIQUE INDEX uq_train_rel_plan_nullseq ON public.train_node_release USING btree (plan_id, seq) WHERE (student_id IS NULL);

CREATE UNIQUE INDEX uq_train_rel_plan_stu_seq ON public.train_node_release USING btree (plan_id, student_id, seq) WHERE (student_id IS NOT NULL);

CREATE UNIQUE INDEX uq_user_file_share_token ON public.user_file_share USING btree (token);

CREATE UNIQUE INDEX uq_users_email ON public.users USING btree (lower((email)::text)) WHERE ((email IS NOT NULL) AND ((email)::text <> ''::text));

CREATE UNIQUE INDEX ux_grade_name ON public.grade USING btree (name);

CREATE UNIQUE INDEX ux_role_name ON public.role USING btree (name);

CREATE UNIQUE INDEX ux_sensitive_allow_word_word ON public.sensitive_allow_word USING btree (word);

CREATE UNIQUE INDEX ux_sensitive_word_word_level ON public.sensitive_word USING btree (word, level);

ALTER TABLE ONLY public.ai_credit_balance
    ADD CONSTRAINT ai_credit_balance_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.ai_maker_message
    ADD CONSTRAINT ai_maker_message_session_id_fkey FOREIGN KEY (session_id) REFERENCES public.ai_maker_session(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.ai_maker_session
    ADD CONSTRAINT ai_maker_session_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.ai_maker_task
    ADD CONSTRAINT ai_maker_task_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.ai_message
    ADD CONSTRAINT ai_message_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.ai_quota
    ADD CONSTRAINT ai_quota_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.ai_task
    ADD CONSTRAINT ai_task_requested_by_fkey FOREIGN KEY (requested_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.announcement
    ADD CONSTRAINT announcement_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.announcement_popup_read
    ADD CONSTRAINT announcement_popup_read_announcement_id_fkey FOREIGN KEY (announcement_id) REFERENCES public.announcement(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.announcement_popup_read
    ADD CONSTRAINT announcement_popup_read_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.checkin_record
    ADD CONSTRAINT checkin_record_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.checkin_user_luck
    ADD CONSTRAINT checkin_user_luck_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.class_kp_taught
    ADD CONSTRAINT class_kp_taught_class_id_fkey FOREIGN KEY (class_id) REFERENCES public.clazz(id);

ALTER TABLE ONLY public.class_kp_taught
    ADD CONSTRAINT class_kp_taught_kp_id_fkey FOREIGN KEY (kp_id) REFERENCES public.kp(id);

ALTER TABLE ONLY public.class_kp_taught
    ADD CONSTRAINT class_kp_taught_operator_id_fkey FOREIGN KEY (operator_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.class_schedule
    ADD CONSTRAINT class_schedule_class_id_fkey FOREIGN KEY (class_id) REFERENCES public.clazz(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.clazz_attendance_change
    ADD CONSTRAINT clazz_attendance_change_session_id_user_id_fkey FOREIGN KEY (session_id, user_id) REFERENCES public.clazz_attendance_student(session_id, user_id);

ALTER TABLE ONLY public.clazz_attendance
    ADD CONSTRAINT clazz_attendance_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id);

ALTER TABLE ONLY public.clazz_attendance_leave
    ADD CONSTRAINT clazz_attendance_leave_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id);

ALTER TABLE ONLY public.clazz_attendance_leave
    ADD CONSTRAINT clazz_attendance_leave_session_id_fkey FOREIGN KEY (session_id) REFERENCES public.clazz_attendance(id);

ALTER TABLE ONLY public.clazz_attendance_student
    ADD CONSTRAINT clazz_attendance_student_session_id_fkey FOREIGN KEY (session_id) REFERENCES public.clazz_attendance(id);

ALTER TABLE ONLY public.clazz_feature
    ADD CONSTRAINT clazz_feature_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.clazz
    ADD CONSTRAINT clazz_grade_id_fkey FOREIGN KEY (grade_id) REFERENCES public.grade(id) ON DELETE SET NULL;

ALTER TABLE ONLY public.clazz_group
    ADD CONSTRAINT clazz_group_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.clazz_group_member
    ADD CONSTRAINT clazz_group_member_clazz_id_group_id_fkey FOREIGN KEY (clazz_id, group_id) REFERENCES public.clazz_group(clazz_id, id) ON DELETE CASCADE;

ALTER TABLE ONLY public.clazz_group_member
    ADD CONSTRAINT clazz_group_member_clazz_id_user_id_fkey FOREIGN KEY (clazz_id, user_id) REFERENCES public.clazz_member(clazz_id, user_id) ON DELETE CASCADE;

ALTER TABLE ONLY public.clazz_member
    ADD CONSTRAINT clazz_member_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id);

ALTER TABLE ONLY public.clazz_member
    ADD CONSTRAINT clazz_member_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.clazz
    ADD CONSTRAINT clazz_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.clazz_teach_plan
    ADD CONSTRAINT clazz_teach_plan_teach_plan_id_fkey FOREIGN KEY (teach_plan_id) REFERENCES public.teach_plan(id);

ALTER TABLE ONLY public.code_draft
    ADD CONSTRAINT code_draft_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.code_draft
    ADD CONSTRAINT code_draft_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.coin_first_ac
    ADD CONSTRAINT coin_first_ac_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.coin_transaction
    ADD CONSTRAINT coin_transaction_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.contest_announcement
    ADD CONSTRAINT contest_announcement_contest_id_fkey FOREIGN KEY (contest_id) REFERENCES public.contest(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.contest_announcement
    ADD CONSTRAINT contest_announcement_sender_id_fkey FOREIGN KEY (sender_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.contest_award
    ADD CONSTRAINT contest_award_reviewer_id_fkey FOREIGN KEY (reviewer_id) REFERENCES public.users(id) ON DELETE SET NULL;

ALTER TABLE ONLY public.contest_award
    ADD CONSTRAINT contest_award_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.contest_clazz
    ADD CONSTRAINT contest_clazz_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.contest_clazz
    ADD CONSTRAINT contest_clazz_contest_id_fkey FOREIGN KEY (contest_id) REFERENCES public.contest(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.contest
    ADD CONSTRAINT contest_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id);

ALTER TABLE ONLY public.contest_excluded_user
    ADD CONSTRAINT contest_excluded_user_contest_id_fkey FOREIGN KEY (contest_id) REFERENCES public.contest(id);

ALTER TABLE ONLY public.contest_excluded_user
    ADD CONSTRAINT contest_excluded_user_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.contest_file
    ADD CONSTRAINT contest_file_contest_id_fkey FOREIGN KEY (contest_id) REFERENCES public.contest(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.contest_file
    ADD CONSTRAINT contest_file_uploaded_by_fkey FOREIGN KEY (uploaded_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.contest
    ADD CONSTRAINT contest_journey_student_id_fkey FOREIGN KEY (journey_student_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.contest
    ADD CONSTRAINT contest_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.contest_participant
    ADD CONSTRAINT contest_participant_contest_id_fkey FOREIGN KEY (contest_id) REFERENCES public.contest(id);

ALTER TABLE ONLY public.contest_participant
    ADD CONSTRAINT contest_participant_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.contest_problem
    ADD CONSTRAINT contest_problem_contest_id_fkey FOREIGN KEY (contest_id) REFERENCES public.contest(id);

ALTER TABLE ONLY public.contest_problem
    ADD CONSTRAINT contest_problem_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.discussion
    ADD CONSTRAINT discussion_author_id_fkey FOREIGN KEY (author_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.discussion
    ADD CONSTRAINT discussion_contest_id_fkey FOREIGN KEY (contest_id) REFERENCES public.contest(id);

ALTER TABLE ONLY public.discussion
    ADD CONSTRAINT discussion_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.discussion_reply
    ADD CONSTRAINT discussion_reply_author_id_fkey FOREIGN KEY (author_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.discussion_reply
    ADD CONSTRAINT discussion_reply_discussion_id_fkey FOREIGN KEY (discussion_id) REFERENCES public.discussion(id);

ALTER TABLE ONLY public.duel_draft
    ADD CONSTRAINT duel_draft_match_id_fkey FOREIGN KEY (match_id) REFERENCES public.duel_match(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.duel_draft
    ADD CONSTRAINT duel_draft_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.duel_match
    ADD CONSTRAINT duel_match_player_a_fkey FOREIGN KEY (player_a) REFERENCES public.users(id);

ALTER TABLE ONLY public.duel_match
    ADD CONSTRAINT duel_match_player_b_fkey FOREIGN KEY (player_b) REFERENCES public.users(id);

ALTER TABLE ONLY public.duel_match
    ADD CONSTRAINT duel_match_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.duel_queue_page
    ADD CONSTRAINT duel_queue_page_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.duel_queue(user_id) ON DELETE CASCADE;

ALTER TABLE ONLY public.duel_queue
    ADD CONSTRAINT duel_queue_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.duel_submission
    ADD CONSTRAINT duel_submission_match_id_fkey FOREIGN KEY (match_id) REFERENCES public.duel_match(id);

ALTER TABLE ONLY public.duel_submission
    ADD CONSTRAINT duel_submission_record_id_fkey FOREIGN KEY (record_id) REFERENCES public.record(id);

ALTER TABLE ONLY public.email_change_token
    ADD CONSTRAINT email_change_token_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.file_object
    ADD CONSTRAINT file_object_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.force_notice_read
    ADD CONSTRAINT force_notice_read_notice_id_fkey FOREIGN KEY (notice_id) REFERENCES public.force_notice(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.force_notice_read
    ADD CONSTRAINT force_notice_read_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.force_notice
    ADD CONSTRAINT force_notice_sender_id_fkey FOREIGN KEY (sender_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.goods_coupon
    ADD CONSTRAINT goods_coupon_goods_id_fkey FOREIGN KEY (goods_id) REFERENCES public.shop_goods(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.goods_coupon
    ADD CONSTRAINT goods_coupon_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.journey_assignment
    ADD CONSTRAINT journey_assignment_contest_id_fkey FOREIGN KEY (contest_id) REFERENCES public.contest(id);

ALTER TABLE ONLY public.journey_assignment
    ADD CONSTRAINT journey_assignment_student_id_fkey FOREIGN KEY (student_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.journey_assignment
    ADD CONSTRAINT journey_assignment_teacher_id_fkey FOREIGN KEY (teacher_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.journey_item
    ADD CONSTRAINT journey_item_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.journey_item
    ADD CONSTRAINT journey_item_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES public.journey_stage(id);

ALTER TABLE ONLY public.journey_review_view
    ADD CONSTRAINT journey_review_view_assignment_id_fkey FOREIGN KEY (assignment_id) REFERENCES public.journey_assignment(contest_id);

ALTER TABLE ONLY public.journey_review_view
    ADD CONSTRAINT journey_review_view_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.journey_stage
    ADD CONSTRAINT journey_stage_assignment_id_fkey FOREIGN KEY (assignment_id) REFERENCES public.journey_assignment(contest_id);

ALTER TABLE ONLY public.knowledge_prerequisite
    ADD CONSTRAINT knowledge_prerequisite_prerequisite_tag_id_fkey1 FOREIGN KEY (prerequisite_tag_id) REFERENCES public.tag(id);

ALTER TABLE ONLY public.knowledge_prerequisite
    ADD CONSTRAINT knowledge_prerequisite_tag_id_fkey1 FOREIGN KEY (tag_id) REFERENCES public.tag(id);

ALTER TABLE ONLY public.kp_prereq
    ADD CONSTRAINT kp_prereq_kp_id_fkey FOREIGN KEY (kp_id) REFERENCES public.kp(id);

ALTER TABLE ONLY public.kp_prereq
    ADD CONSTRAINT kp_prereq_prereq_kp_id_fkey FOREIGN KEY (prereq_kp_id) REFERENCES public.kp(id);

ALTER TABLE ONLY public.lecture
    ADD CONSTRAINT lecture_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.objective_draft
    ADD CONSTRAINT objective_draft_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.objective_draft
    ADD CONSTRAINT objective_draft_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.password_reset_token
    ADD CONSTRAINT password_reset_token_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.paste
    ADD CONSTRAINT paste_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.pm_conversation_member
    ADD CONSTRAINT pm_conversation_member_conversation_id_fkey FOREIGN KEY (conversation_id) REFERENCES public.pm_conversation(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.pm_conversation_member
    ADD CONSTRAINT pm_conversation_member_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.pm_conversation
    ADD CONSTRAINT pm_conversation_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.pm_message
    ADD CONSTRAINT pm_message_conversation_id_fkey FOREIGN KEY (conversation_id) REFERENCES public.pm_conversation(id);

ALTER TABLE ONLY public.pm_message
    ADD CONSTRAINT pm_message_from_id_fkey FOREIGN KEY (from_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.pm_message
    ADD CONSTRAINT pm_message_to_id_fkey FOREIGN KEY (to_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.problem_attachment
    ADD CONSTRAINT problem_attachment_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.problem_data
    ADD CONSTRAINT problem_data_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.problem_gap
    ADD CONSTRAINT problem_gap_kp_id_fkey FOREIGN KEY (kp_id) REFERENCES public.kp(id);

ALTER TABLE ONLY public.problem_kp
    ADD CONSTRAINT problem_kp_kp_id_fkey FOREIGN KEY (kp_id) REFERENCES public.kp(id);

ALTER TABLE ONLY public.problem_kp
    ADD CONSTRAINT problem_kp_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.problem
    ADD CONSTRAINT problem_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.problem_tag
    ADD CONSTRAINT problem_tag_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.problem_tag
    ADD CONSTRAINT problem_tag_tag_id_fkey FOREIGN KEY (tag_id) REFERENCES public.tag(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.reaction
    ADD CONSTRAINT reaction_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.record_case
    ADD CONSTRAINT record_case_record_id_fkey FOREIGN KEY (record_id) REFERENCES public.record(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.record
    ADD CONSTRAINT record_contest_fk FOREIGN KEY (contest_id) REFERENCES public.contest(id) ON DELETE SET NULL;

ALTER TABLE ONLY public.record
    ADD CONSTRAINT record_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.record
    ADD CONSTRAINT record_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.report
    ADD CONSTRAINT report_reporter_id_fkey FOREIGN KEY (reporter_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.shop_clazz_catalog
    ADD CONSTRAINT shop_clazz_catalog_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.shop_order
    ADD CONSTRAINT shop_order_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.solution
    ADD CONSTRAINT solution_author_id_fkey FOREIGN KEY (author_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.solution
    ADD CONSTRAINT solution_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.solution_reply
    ADD CONSTRAINT solution_reply_author_id_fkey FOREIGN KEY (author_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.solution_reply
    ADD CONSTRAINT solution_reply_solution_id_fkey FOREIGN KEY (solution_id) REFERENCES public.solution(id);

ALTER TABLE ONLY public.specialty_assignment
    ADD CONSTRAINT specialty_assignment_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id);

ALTER TABLE ONLY public.specialty_assignment
    ADD CONSTRAINT specialty_assignment_training_id_fkey FOREIGN KEY (training_id) REFERENCES public.specialty_training(id);

ALTER TABLE ONLY public.specialty_participant
    ADD CONSTRAINT specialty_participant_training_id_clazz_id_fkey FOREIGN KEY (training_id, clazz_id) REFERENCES public.specialty_assignment(training_id, clazz_id);

ALTER TABLE ONLY public.specialty_participant
    ADD CONSTRAINT specialty_participant_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.specialty_progress
    ADD CONSTRAINT specialty_progress_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES public.specialty_stage(id);

ALTER TABLE ONLY public.specialty_progress
    ADD CONSTRAINT specialty_progress_training_id_user_id_fkey FOREIGN KEY (training_id, user_id) REFERENCES public.specialty_participant(training_id, user_id);

ALTER TABLE ONLY public.specialty_stage_problem
    ADD CONSTRAINT specialty_stage_problem_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.specialty_stage_problem
    ADD CONSTRAINT specialty_stage_problem_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES public.specialty_stage(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.specialty_stage
    ADD CONSTRAINT specialty_stage_training_id_fkey FOREIGN KEY (training_id) REFERENCES public.specialty_training(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.specialty_training
    ADD CONSTRAINT specialty_training_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.student_kp
    ADD CONSTRAINT student_kp_kp_id_fkey FOREIGN KEY (kp_id) REFERENCES public.kp(id);

ALTER TABLE ONLY public.student_kp_log
    ADD CONSTRAINT student_kp_log_kp_id_fkey FOREIGN KEY (kp_id) REFERENCES public.kp(id);

ALTER TABLE ONLY public.student_kp_log
    ADD CONSTRAINT student_kp_log_operator_id_fkey FOREIGN KEY (operator_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.student_kp_log
    ADD CONSTRAINT student_kp_log_student_id_fkey FOREIGN KEY (student_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.student_kp_log
    ADD CONSTRAINT student_kp_log_submission_id_fkey FOREIGN KEY (submission_id) REFERENCES public.record(id);

ALTER TABLE ONLY public.student_kp_solve
    ADD CONSTRAINT student_kp_solve_kp_id_fkey FOREIGN KEY (kp_id) REFERENCES public.kp(id);

ALTER TABLE ONLY public.student_kp_solve
    ADD CONSTRAINT student_kp_solve_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.student_kp_solve
    ADD CONSTRAINT student_kp_solve_student_id_fkey FOREIGN KEY (student_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.student_kp_solve
    ADD CONSTRAINT student_kp_solve_submission_id_fkey FOREIGN KEY (submission_id) REFERENCES public.record(id);

ALTER TABLE ONLY public.student_kp
    ADD CONSTRAINT student_kp_student_id_fkey FOREIGN KEY (student_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.tag_alias
    ADD CONSTRAINT tag_alias_tag_id_fkey FOREIGN KEY (tag_id) REFERENCES public.tag(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.tag
    ADD CONSTRAINT tag_parent_id_fkey FOREIGN KEY (parent_id) REFERENCES public.tag(id);

ALTER TABLE ONLY public.task_group
    ADD CONSTRAINT task_group_student_id_fkey FOREIGN KEY (student_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.task_item
    ADD CONSTRAINT task_item_group_id_fkey FOREIGN KEY (group_id) REFERENCES public.task_group(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.task_item
    ADD CONSTRAINT task_item_kp_id_fkey FOREIGN KEY (kp_id) REFERENCES public.kp(id);

ALTER TABLE ONLY public.task_item
    ADD CONSTRAINT task_item_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.teach_plan_stage
    ADD CONSTRAINT teach_plan_stage_plan_id_fkey FOREIGN KEY (plan_id) REFERENCES public.teach_plan(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.train_direction
    ADD CONSTRAINT train_direction_plan_id_fkey FOREIGN KEY (plan_id) REFERENCES public.train_plan(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.train_gen_task
    ADD CONSTRAINT train_gen_task_plan_id_fkey FOREIGN KEY (plan_id) REFERENCES public.train_plan(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.train_node
    ADD CONSTRAINT train_node_plan_id_fkey FOREIGN KEY (plan_id) REFERENCES public.train_plan(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.train_node_problem
    ADD CONSTRAINT train_node_problem_node_id_fkey FOREIGN KEY (node_id) REFERENCES public.train_node(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.train_plan_student
    ADD CONSTRAINT train_plan_student_plan_id_fkey FOREIGN KEY (plan_id) REFERENCES public.train_plan(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.train_plan_student
    ADD CONSTRAINT train_plan_student_version_id_fkey FOREIGN KEY (version_id) REFERENCES public.train_plan_version(id) ON DELETE SET NULL;

ALTER TABLE ONLY public.training
    ADD CONSTRAINT training_clazz_id_fkey FOREIGN KEY (clazz_id) REFERENCES public.clazz(id);

ALTER TABLE ONLY public.training
    ADD CONSTRAINT training_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.training_problem
    ADD CONSTRAINT training_problem_problem_id_fkey FOREIGN KEY (problem_id) REFERENCES public.problem(id);

ALTER TABLE ONLY public.training_problem
    ADD CONSTRAINT training_problem_training_id_fkey FOREIGN KEY (training_id) REFERENCES public.training(id);

ALTER TABLE ONLY public.user_badge
    ADD CONSTRAINT user_badge_badge_key_fkey FOREIGN KEY (badge_key) REFERENCES public.badge(key);

ALTER TABLE ONLY public.user_badge
    ADD CONSTRAINT user_badge_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.user_file
    ADD CONSTRAINT user_file_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.user_file_share
    ADD CONSTRAINT user_file_share_file_id_fkey FOREIGN KEY (file_id) REFERENCES public.user_file(id);

ALTER TABLE ONLY public.user_file_share
    ADD CONSTRAINT user_file_share_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.user_role
    ADD CONSTRAINT user_role_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.role(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.user_role
    ADD CONSTRAINT user_role_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.user_ui_pref
    ADD CONSTRAINT user_ui_pref_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_avatar_file_id_fkey FOREIGN KEY (avatar_file_id) REFERENCES public.file_object(id);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_grade_id_fkey FOREIGN KEY (grade_id) REFERENCES public.grade(id) ON DELETE SET NULL;

CREATE FUNCTION public.journey_windows(assignment bigint) RETURNS TABLE(stage_id bigint, opened timestamp with time zone, completed timestamp with time zone)
    LANGUAGE sql STABLE
    AS $$
 WITH RECURSIVE windows(seq,opened) AS (
   SELECT 1,published_at FROM journey_assignment WHERE contest_id=assignment AND published_at IS NOT NULL
   UNION ALL
   SELECT w.seq+1, pass.finished FROM windows w
   JOIN journey_stage s ON s.assignment_id=assignment AND s.seq=w.seq
   CROSS JOIN LATERAL (
      SELECT CASE WHEN count(*)=count(ac.at) THEN max(ac.at) END AS finished
      FROM journey_item i LEFT JOIN LATERAL (
        SELECT min(greatest(r.created_at,r.judged_at)) AS at FROM record r
        JOIN journey_assignment j ON j.student_id=r.user_id AND j.contest_id=assignment
        WHERE r.problem_id=i.problem_id AND r.created_at>=w.opened AND r.status='AC'
      ) ac ON true WHERE i.stage_id=s.id
   ) pass WHERE pass.finished IS NOT NULL
 )
 SELECT s.id,w.opened,n.opened FROM journey_stage s
 LEFT JOIN windows w ON w.seq=s.seq LEFT JOIN windows n ON n.seq=s.seq+1
 WHERE s.assignment_id=assignment
$$;

CREATE FUNCTION public.journey_waiting_for_attempt(student bigint) RETURNS TABLE(problem_id bigint)
    LANGUAGE sql STABLE
    AS $$
 SELECT DISTINCT i.problem_id FROM journey_assignment j
 CROSS JOIN LATERAL journey_windows(j.contest_id) w
 JOIN journey_item i ON i.stage_id=w.stage_id
 WHERE j.student_id=student AND w.opened IS NOT NULL AND w.completed IS NULL
 AND NOT EXISTS (SELECT 1 FROM record r WHERE r.user_id=student AND r.problem_id=i.problem_id AND r.created_at>=w.opened)
$$;

-- Initial roles for new databases, based on RolePermissions. Account provisioning is separate.
INSERT INTO public.role (name, builtin, sort, permissions) VALUES
    ('学生', true, 1, '[
        "ai.use", "announcement.view", "checkin.use", "clazz.self", "coin.exchange",
        "coin.view", "content.report", "contest.participate.student", "contest.view", "discuss.post",
        "discuss.view", "file.upload", "me.files", "me.profile", "message.send",
        "password.change", "plan.use", "problem.submit", "problem.view", "ranking.view",
        "realname.submit", "record.view.self", "settings.view", "share.view", "shop.view",
        "solution.post", "solution.view", "training.learn", "training.view"
    ]'),
    ('教师', true, 2, '[
        "ai.use", "announcement.manage", "announcement.view", "banner.manage", "checkin.use",
        "clazz.create", "clazz.delete", "clazz.edit.own", "clazz.member", "clazz.self",
        "clazz.view.staff", "coin.batch", "coin.exchange", "coin.manage", "coin.overview",
        "coin.view", "content.moderate", "content.report", "contest.create", "contest.delete",
        "contest.edit.own", "contest.participant", "contest.participate.student", "contest.ranking.staff", "contest.view",
        "contest.view.staff", "discuss.moderate", "discuss.post", "discuss.view", "file.upload",
        "force.notice.send", "identity.teacher", "me.files", "me.profile", "message.send",
        "password.change", "plan.board.view", "plan.kp.manage", "plan.label.manage", "plan.teach.manage",
        "plan.use", "problem.checker", "problem.create", "problem.data", "problem.delete",
        "problem.delete.own", "problem.edit.own", "problem.submit", "problem.tag", "problem.view",
        "problem.view.staff", "ranking.view", "realname.submit", "record.score.manage", "record.view.self",
        "record.view.staff", "settings.view", "share.view", "shop.view", "solution.moderate",
        "solution.post", "solution.view", "stats.view", "train.manage", "train.view.staff",
        "training.create", "training.delete", "training.edit.own", "training.learn", "training.view",
        "training.view.staff", "user.role.assign"
    ]'),
    ('管理员', true, 3, '[
        "ai.manage", "ai.use", "announcement.manage", "announcement.view", "antiai.mark",
        "antiai.revoke", "antiai.view", "award.review", "badge.manage", "banner.manage",
        "checkin.use", "clazz.create", "clazz.delete", "clazz.edit.any", "clazz.edit.own",
        "clazz.member", "clazz.self", "clazz.view.staff", "coin.adjust", "coin.batch",
        "coin.exchange", "coin.manage", "coin.overview", "coin.view", "content.moderate",
        "content.report", "contest.create", "contest.delete", "contest.edit.any", "contest.edit.own",
        "contest.participant", "contest.participate.student", "contest.ranking.staff", "contest.view", "contest.view.staff",
        "discuss.moderate", "discuss.post", "discuss.view", "file.manage", "file.upload",
        "force.notice.all", "force.notice.send", "grade.manage", "identity.admin", "identity.teacher",
        "judge.rejudge", "ladder.manage", "link.manage", "me.files", "me.profile",
        "message.send", "mute.apply", "mute.lift", "mute.view", "password.change",
        "paste.manage", "plan.board.view", "plan.kp.manage", "plan.label.manage", "plan.state.manage",
        "plan.teach.manage", "plan.use", "pm.delete", "pm.restore", "pm.view",
        "problem.checker", "problem.create", "problem.data", "problem.delete", "problem.delete.own",
        "problem.edit.any", "problem.edit.own", "problem.submit", "problem.tag", "problem.tag.manage",
        "problem.view", "problem.view.staff", "ranking.view", "realname.review", "realname.submit",
        "record.score.manage", "record.view.self", "record.view.staff", "role.manage", "settings.view",
        "share.view", "shop.view", "solution.moderate", "solution.post", "solution.view",
        "stats.view", "system.audit", "system.backup", "system.changelog", "system.monitor",
        "system.sensitive", "system.setting", "tool.manage", "train.ai.grant", "train.manage",
        "train.view.staff", "training.create", "training.delete", "training.edit.any", "training.edit.own",
        "training.learn", "training.view", "training.view.staff", "user.group", "user.manage",
        "user.role.assign", "user.view"
    ]'),
    ('未实名组', true, 4, '[
        "realname.submit", "settings.view"
    ]'),
    ('待审组', true, 5, '[
        "announcement.view", "contest.view", "discuss.view", "problem.view", "ranking.view",
        "realname.submit", "settings.view", "share.view", "shop.view", "solution.view",
        "training.view", "record.view.self", "problem.submit"
    ]'),
    ('游客', true, 6, '[
        "announcement.view", "contest.view", "discuss.view", "problem.view", "ranking.view",
        "realname.submit", "settings.view", "share.view", "shop.view", "solution.view",
        "training.view"
    ]');

INSERT INTO public.system_setting (key, value) VALUES ('auth.allowRegister', 'false');

-- 基础字典仅供全新安装。现有站点跳过 V1，保留管理员的定义和分组。
INSERT INTO public.badge (key, name, description, icon, sort, display)
SELECT b.key, b.name, b.description, b.icon, b.sort, b.name
FROM (VALUES
    ('first_ac',      '初露锋芒', '首次通过（AC）一道题',   'Sunrise',   10),
    ('ac_10',         '小有成',   '累计通过 10 道题',        'Star',      20),
    ('ac_50',         '题海行者', '累计通过 50 道题',        'Ship',      30),
    ('ac_100',        '百题斩',   '累计通过 100 道题',       'Trophy',    40),
    ('checkin_7',     '勤学七日', '连续签到 7 天',           'Calendar',  50),
    ('checkin_30',    '月度不辍', '连续签到 30 天',          'AlarmClock',60),
    ('first_contest', '初登赛场', '首次参加比赛',            'Flag',      70),
    ('init_badge',   '初入门径', '商城兑换徽章：初入门径', 'Compass',   110),
    ('master_badge', '神功大成', '商城兑换徽章：神功大成', 'GoldMedal', 120),
    ('devil_badge',  '绝世魔头', '商城兑换徽章：绝世魔头', 'Lightning', 130)
) AS b(key, name, description, icon, sort);

INSERT INTO public.system_setting (key, value)
SELECT 'realname.role.' || m.state, r.id::text
FROM (VALUES ('unverified','未实名组'), ('pending','待审组'), ('approved','学生')) AS m(state, name)
JOIN public.role r ON r.name = m.name AND r.builtin;

INSERT INTO public.train_setting (owner_teacher_id, setting_key, setting_value)
VALUES (0, 'points.perAc', '10'), (0, 'points.perLesson', '50');
