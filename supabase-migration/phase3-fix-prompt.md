# Phase 3 fix prompt — store-api auth session bugs + missing routes

Paste everything below the line to your Supabase builder AI. Attach
`StoreApi.java` and `src/main/java/com/astrolauncher/rank/RankSync.java`
(from the AstroCode repo) so it can match exact request/response shapes.

---

Continue the deployed `store-api` Edge Function. These already work — do not
break them: `GET /capes`, `GET /cosmetics`, `GET /me`, `GET /me/notifications`,
`POST /auth/refresh` (rotation), redeem, admin. Keep JWT verification OFF,
routing by finding the route segment anywhere in the path, service_role
server-side only, and `console.error` the full underlying Supabase error
before any 500. Error body everywhere:
`{"error":{"code":"...","message":"..."}}`.
Never log passwords, tokens or codes.

## Production evidence (verified by live probes, 2026-12-30)

- The deployed `store-api` function **does** serve `GET /capes`,
  `GET /cosmetics` and `GET /me` today (HTTP 200 from
  `/functions/v1/store-api/...`, also in the project's own function logs).
  If your local `index.ts` doesn't contain them, it is not the deployed
  source — first step when your connector is back: list functions, download
  the deployed `store-api` source, and diff before changing anything.
- Despite a claimed fix for the shared service-role client session bug,
  production still fails as of the latest probe:
  `POST /auth/register` → 500 `Account created but failed to start a
  session`; login with the correct password for that new account → 401
  `Invalid credentials`. So either the fix is not on the serving function/
  version, or there is a second cause. Read the underlying logged error in
  the dashboard Logs UI (expanded rows show console output; CSV export
  drops it) before rebuilding.
- The project's pre-existing `avero_*` / `rank_*` / `social_*` tables and
  `avero_refresh_rotate(...)` predate `store-api` (original backend's
  database). The launcher only cares about the HTTP contracts below;
  reuse those tables for `/me/rank` etc. if the schema fits.

## Bug 1 — register creates the account, then 500s

`POST /auth/register` currently returns HTTP 500
`{"error":"Account created but failed to start a session"}` (legacy string
shape) after the auth user is created, and that user then cannot sign in
with the correct password (401). Reproduce it, read the underlying error you
log, and fix the session start. Rules:

- Create the auth user with `email_confirm: true`. No mail provider is
  configured (every `mailSent` is false), so email verification codes can
  never arrive; `emailVerified` stays informational. **Never gate register
  completion or login on email verification.**
- Start the session exactly the way login does (one shared helper), and
  return the full token object the launcher parses:
  `{accessToken, refreshToken, sessionId, userId, username, email,
  emailVerified, accessExpiresIn}` with HTTP 200.
- All failures after user creation must still not orphan the account: if
  session start fails, roll back (delete the auth user) or return a coded
  error — never a bare 500 string after creation.

## Bug 2 — correct-password login 500s

Function logs (2026-12-28) show repeated `POST /auth/login` → 500 for real
attempts, while wrong passwords correctly get 401. Reproduce the happy path
with a test account, find where session creation fails after the password
verifies, and fix it (same helper as Bug 1). Requirements:

- Accept `{email, password, deviceName}` or `{username, password,
  deviceName}`; username lookup is case-insensitive (resolve via `profiles`,
  then sign in with the profile's email via `signInWithPassword`).
- No email-verification gate (see Bug 1).
- Wrong credentials → 401
  `{error:{code:"INVALID_CREDENTIALS", message:"Invalid credentials"}}`.
- Keep the existing refresh-token machinery untouched — rotation works.

## Missing routes (currently 404 in production logs)

Match `StoreApi.java` exactly (attach it). All authenticated unless noted:

1. `POST /me/profiles/offline` `{username}` → link a first-come player name.
   If the name exists at Mojang (GET
   `https://api.minecraftservices.com/minecraft/profile/lookup/name/{name}`
   returns 200), reject with `MOJANG_NAME` coded error. If another user owns
   it, reject as taken. On success store with
   `verified=false` and the standard offline UUID (name-based MD5 UUID from
   `"OfflinePlayer:"+name`, version 3, Minecraft offline format). Return
   `{profiles:[{uuid, username, verified}, ...]}` — all of the caller's links.
2. `POST /me/profiles/microsoft` `{minecraftAccessToken}` → call
   `GET https://api.minecraftservices.com/minecraft/profile` with that
   bearer token, link `{id, name}` with `verified=true`, discard the token
   (never store or log it). Return `{profiles:[...]}` as above.
3. `DELETE /me/profiles/:uuid` → unlink, return `{profiles:[...]}`.
4. `GET /sessions` → `{sessions:[{id, deviceName, current}]}`
   (`current` = the caller's own session). `DELETE /sessions/:id` → revoke
   and return the remaining `{sessions:[...]}`. `POST /sessions/logout-all`
   → revoke all others, return `{sessions:[current]}`.
5. `GET /me/referral` → `{code, invited, rewarded}` (generate one stable
   code per user on first request; count from the referrals records).
   `POST /me/referral/redeem` `{code}` → record inviter (reject
   self-referral and double-redeem with coded errors), return `{}`.
6. `GET /me/rank` → `{totalAp, daily:{day:"YYYY-MM-DD", playtimeAp},
   completedQuests:[{questId, periodKey}]}`. `POST /me/rank/events`
   `{events:[...], client:{configVersion}}` (event fields per attached
   `RankSync.java` and the rank model classes) → apply server-authoritatively
   (dedupe by event id; enforce the daily cap), return the GET fields plus
   `accepted:[eventIds]` and `rejected:[{id, reason}]`.
7. `GET /news/latest` — returning a coded 404 when nothing is published is
   correct and the launcher handles it; just make sure an empty/erroring
   news table can never produce a 500.

## Migration data check

List auth users; any with `email_confirmed_at = null` (import was specified
`email_confirm: true`) must be fixed (`auth.admin.updateUserById` with
`email_confirm: true`) so they can sign in. Also delete the leftover probe
account `probe231142` if present.

## Mail

No provider is configured (`mailSent:false` everywhere) — that behaviour is
fine and the launcher handles it. Do not block any auth flow on mail. Only
if a `RESEND_API_KEY`/SMTP secret already exists, keep sending codes through
it as before.

## Verify before finishing

End-to-end with a throwaway account, then delete it via the existing
`POST /me/delete`: register → login by email → login by username (different
case) → link an offline name → GET /sessions → GET /me/rank → logout.
Report each route's status, the underlying error you found for Bugs 1–2,
and any deviation from `StoreApi.java`.
