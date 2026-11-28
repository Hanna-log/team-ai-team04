SELECT json_build_object(
    'members', COALESCE(
        (SELECT json_agg(m ORDER BY id) FROM fixture_member AS m), '[]'::json
    ),
    'activity', COALESCE(
        (SELECT json_agg(a ORDER BY id) FROM fixture_activity AS a), '[]'::json
    )
);
