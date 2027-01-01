# Builder prompt — store-api Phase 2 (remaining routes + user migration import)

Paste everything below the line to your Supabase builder AI. Attach
`StoreApi.java` (from the AstroCode repo) so it can match exact request/response
shapes, and `import-payload.json` only if you choose to let the builder run the
import for you (preferred: deploy first, then POST the payload yourself — see
README.md).

---

Continue the deployed `store-api` Edge Function. Auth, admin, news,
notifications and redeem already work — do not break them. Keep JWT
verification OFF, keep routing by finding the `/admin|/news|/me|/auth` segment
anywhere in the path, keep using the service_role client server-side only, and
`console.error` the full underlying Supabase error before any 500. Error body:
`{"error":{"code":"...","message":"..."}}` (the launcher also tolerates the
legacy `{"error":"..."}` shape).

## 1. New tables

- `entitlements` — `user_id` (FK profiles), `item_id` text, `source` text
  (`purchase|redeem|gift|migration|admin`), `granted_at` timestamptz,
  unique(`user_id`,`item_id`).
- `catalog_items` — `id` text PK, `name`, `description`, `price_cents` int,
  `limited` bool, `kind` (`cape|cosmetic|background`). Seed it from the
  launcher's `demoCatalog()` in `StoreApi.java` (same ids/names/prices), plus
  backgrounds `bg_castle-daybreak` and `bg_dragon-moon`.
- `password_reset_codes` / `email_codes` — `user_id`, `code_hash` (sha256),
  `purpose` (`reset|verify`), `expires_at`, `used_at`. Codes are single-use,
  15-minute expiry. Never store or log plaintext codes/passwords/tokens.

## 2. Routes to add (exact shapes are in StoreApi.java — read it)

Auth completion:
- `POST /auth/forgot-password {email}` → always 200 for a valid email shape;
  create a reset code, email it, return `{mailSent: bool}` (false when no mail
  provider is configured — never claim success otherwise).
- `POST /auth/reset-password {code, password}` → accepts the short emailed
  code or the link token; single-use; set the password via
  `auth.admin.updateUserById` and clear `must_change_password`.
- `POST /auth/verify-email {code}`, `POST /auth/resend-verification {email}`
  → same `mailSent` semantics.
- Mail sending: use the configured SMTP/Resend secret if present; keep every
  auth response field unchanged (`accessToken, refreshToken, sessionId,
  userId, username, email, emailVerified, accessExpiresIn`).

Catalog & wardrobe (authenticated unless noted):
- `GET /capes` (catalog list), `POST /capes/equip`, `POST /capes/unequip`.
- `GET /cosmetics` and `GET /entitlements` → `{entitlements: [itemId, ...]}`.
- `GET /me/capes` → `{owned:[...], equipped: itemId|null}`.
- `POST /me/checkout {capeId}` → `{url}` hosted-checkout placeholder that
  grants the entitlement on completion (keep it a stub that does not charge).
- `POST /me/redeem` (already exists — keep), `GET/POST /me/profiles/...`
  (offline + Microsoft link per StoreApi), `POST /me/change-email`,
  `POST /me/change-password`, `POST /me/delete` (deletes auth user + profile).
- `GET /leaderboard?limit=N` → match `StoreApi.Leaderboard` parsing exactly.
- `GET /me` must return the full profile fields the launcher parses
  (premium, disabled, grantedAp, minecraftUsername, capeEquipped, capeCount…).

## 3. Migration import endpoint (the important new piece)

`POST /admin/import-users` — require a valid access token whose profile has
`is_admin = true`, else 403. Request body (produced by `convert_export.py`, do
not change the field names):

```json
{"users":[{"username":"...","email":"...","premium":true,"disabled":false,
"isAdmin":false,"grantedAp":1500,"minecraftUsername":"...","capeEquipped":"storm",
"entitlements":["storm","frostfire"],"createdAt":"2025-01-15T10:30:00Z",
"lastLoginAt":"...","temporaryPassword":"..."}]}
```

Per user, idempotently:
1. If an auth user with that email already exists, skip creation and only
   upsert the profile (count as `updated`).
2. Otherwise `auth.admin.createUser({email, password: temporaryPassword,
   email_confirm: true, user_metadata: {username, must_change_password: true}})`.
3. Upsert `profiles` with `id` = auth user id and all supplied fields
   (`premium, disabled, is_admin, granted_ap, minecraft_username,
   cape_equipped, last_login_at`; set `created_at` from `createdAt` when
   provided).
4. Insert each entitlement (`source='migration'`, ignore conflicts).
   Migrated ids are raw old ids (`aurora_v2`, `ember`, `ember_v2`, `frost`):
   the launcher auto-maps `_v2` suffixes to catalog ids, but `frost` matches
   nothing in the current catalog (`frostfire`) — alias `frost` → `frostfire`
   on import, or seed a `frost` catalog item so those players keep their cape.
5. Continue on per-user failure; collect `{email, error}`.

Response: `{created: n, updated: n, failed: [{email, error}]}`. Never include
passwords in logs or the response. Finish by re-deploying and listing exactly
which routes you added and any deviation from `StoreApi.java`.
