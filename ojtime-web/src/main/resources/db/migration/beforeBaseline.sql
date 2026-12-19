-- Fail before marking an unrelated or partially upgraded schema as v1.1.0.
DO $check$
BEGIN
    PERFORM is_owner, is_system, realname_status FROM public.users WHERE false;
    PERFORM permissions, deny_permissions FROM public.role WHERE false;
    PERFORM pid, deleted, is_public FROM public.problem WHERE false;
    PERFORM version, storage_path, case_scores, subtask_config FROM public.problem_data WHERE false;
    PERFORM judge_attempt, subtask_results, rejudge_count FROM public.record WHERE false;
    PERFORM record_id, cases_json FROM public.record_judge_history WHERE false;
    PERFORM session_id, user_id FROM public.clazz_attendance_student WHERE false;
    PERFORM training_id, opened_at FROM public.specialty_progress WHERE false;
    PERFORM key, value FROM public.system_setting WHERE false;
END
$check$;
