-- Export old avero accounts from avero_kv into the CSV format convert_export.py expects.
-- Verified schema (2026-12-28): avero_kv(coll, id, value jsonb, updated_at);
--   users        -> {id, username, email, passwordHash, emailVerified, disabled, createdAt, lastLoginAt, updatedAt}
--   profileMeta  -> {minecraftUsername, displayName, avatar, createdAt, updatedAt}   (keyed by user id)
--   equipped     -> jsonb string cape id                                            (keyed by user id)
--   entitlements -> jsonb array of cape ids                                         (keyed by user id)
-- Premium was NOT stored by the old backend: the premium/granted_ap columns below are
-- placeholders — edit them in the CSV before converting if you know who was premium.
-- The old passwordHash field is deliberately NOT selected.
select
    u.value->>'username'                          as username,
    u.value->>'email'                             as email,
    false                                         as premium,
    coalesce(u.value->>'disabled', 'false')      as disabled,
    false                                         as is_admin,
    0                                             as granted_ap,
    coalesce(pm.value->>'minecraftUsername',
             u.value->>'username')                as minecraft_username,
    eq.value #>> '{}'                             as cape_equipped,
    ent.entitlements                              as entitlements,
    u.value->>'createdAt'                         as created_at,
    u.value->>'lastLoginAt'                       as last_login_at
from public.avero_kv u
left join public.avero_kv pm
       on pm.coll = 'profileMeta' and pm.id = u.id
left join public.avero_kv eq
       on eq.coll = 'equipped' and eq.id = u.id
left join (
    select e.id, string_agg(elem, ';') as entitlements
    from public.avero_kv e,
         lateral jsonb_array_elements_text(e.value) as elem
    where e.coll = 'entitlements'
    group by e.id
) ent on ent.id = u.id
where u.coll = 'users'
order by u.value->>'createdAt';
