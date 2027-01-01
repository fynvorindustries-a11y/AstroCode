# Launcher → store-api contract (extracted from StoreApi.java / RankSync.java)

Base URL baked into the launcher:
`https://rzgojdzvscarhytixszk.supabase.co/functions/v1/store-api/api/v1`

Full sources (public repo, branch `main`):
- StoreApi: https://raw.githubusercontent.com/fynvorindustries-a11y/AstroCode/main/src/main/java/com/astrolauncher/store/StoreApi.java
- RankSync: https://raw.githubusercontent.com/fynvorindustries-a11y/AstroCode/main/src/main/java/com/astrolauncher/rank/RankSync.java
- RankEvent: https://raw.githubusercontent.com/fynvorindustries-a11y/AstroCode/main/src/main/java/com/astrolauncher/rank/RankEvent.java

## Error shapes — NO migration needed

The launcher's parser accepts BOTH, on every route:
- legacy: `{"error": "message"}` → message shown, code = `INVALID_REQUEST`
- coded: `{"error": {"code": "...", "message": "..."}}` → code preserved
  (e.g. refresh already returns `TOKEN_REVOKED` this way in production)

Guidance: leave every existing flat-string route exactly as-is. New routes
should use the coded shape. The only client branch on an error code is
`EMAIL_NOT_VERIFIED` at login — recommendation stands: do not gate login on
email verification at all (no mail provider is configured), so no client
ever needs that code.

## Auth

### POST /auth/register
Request: `{username, email, password, deviceName}`
Success 200: `{accessToken, refreshToken, sessionId, userId, username,
email, emailVerified, accessExpiresIn}` (accessExpiresIn = seconds).
Client validation mirrors: username `[A-Za-z0-9_]{3,20}`, email shape,
password ≥ 8.

### POST /auth/login
Request: `{email, password, deviceName}` OR `{username, password,
deviceName}` (client sends `username` when the typed identifier has no `@`).
Success: same token object as register. Wrong credentials must be
401 `Invalid credentials`.

### POST /auth/refresh
Request: `{refreshToken}` → same token object (rotation: old token dies).
Invalid → 401 `{error:{code:"TOKEN_REVOKED", message:"..."}}` (already works).

### POST /auth/logout (exists) · POST /auth/username-check?name=X
→ `{available: bool, code: "INVALID"|"USERNAME_TAKEN"|"MOJANG_NAME"|null,
reason: string|null}` (never fails hard; errors read as available).

## Player-name linking (all authenticated, return caller's full list)

LinkedProfile: `{uuid: string, username: string, verified: bool}`

### POST /me/profiles/offline
Request: `{username}`. Response: `{profiles: [LinkedProfile...]}`.
Reject Mojang-owned names (code `MOJANG_NAME`) and names owned by another
user. Offline UUID = Minecraft standard: MD5 of `"OfflinePlayer:"+username`
as a version-3 name UUID (the launcher undashes it for display).

### POST /me/profiles/microsoft
Request: `{minecraftAccessToken}`. Server calls
`GET https://api.minecraftservices.com/minecraft/profile` (Bearer = token),
links `{id → uuid (undashed by client where needed), name → username,
verified: true}`. Token used once, never stored/logged.
Response: `{profiles: [...]}`.

### DELETE /me/profiles/{uuid}
Response: `{profiles: [...]}` (remaining links).

## Sessions (authenticated)

SessionInfo: `{id, deviceName, createdAt, lastUsedAt, expiresAt, current}`
- `GET /sessions` → `{sessions: [SessionInfo...]}` (`current` = caller's sessionId)
- `DELETE /sessions/{id}` → `{sessions: [...]}` (remaining)
- `POST /sessions/logout-all` → `{sessions: [...]}` (current only)

## Referral (authenticated)

- `GET /me/referral` → `{code: string, invited: int, rewarded: int}`
- `POST /me/referral/redeem` `{code}` → `{}` on success

## Rank (authenticated) — per RankSync.java

### GET /me/rank
`{totalAp: int, daily: {day: "YYYY-MM-DD", playtimeAp: int},
 completedQuests: [{questId, periodKey, ap?}]}`

### POST /me/rank/events
Request: `{events: [RankEvent...], client: {configVersion: int}}`
RankEvent fields (Gson, exact names):
`id` (dedupe key; `pt:<sessionId>:<seq>` for PLAYTIME,
`q:<questId>:<periodKey>` for QUEST), `type` ("PLAYTIME"|"QUEST"),
`at` (epoch ms), `ap` (client-granted, server recomputes),
`day` (UTC day, PLAYTIME), `sessionId`, `verifiedSeconds`, `afkSeconds`,
`source` (e.g. "windows-ps"), `serverAddress` (nullable),
`questId`, `periodKey`.
Response: same fields as GET /me/rank PLUS `accepted: [eventId...]` and
`rejected: [{id, reason}]`.
Client treats 404/405/501 as "not deployed yet" (local-only mode) — safe to
add anytime. Note: this project already has `rank_*` tables from the
original backend; reuse them if the schema fits these fields.

## News

### GET /news/latest
NewsItem: `{id, title, description, imageUrl, publishedAt}`.
Coded 404 when nothing is published is correct (production returns
`{"error":"No news yet"}` — fine). Just never 500 on an empty table.
