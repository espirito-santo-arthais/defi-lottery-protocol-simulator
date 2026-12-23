# 06 - Authentication and Authorization

## 1. Purpose

> **Status — planned extension:** These authentication and authorization rules are scheduled for session 15, after the file-ledger core. The current CLI demonstrator has no user login, wallet selector, HTTP session, or staff-management functionality.

The platform has two distinct identity domains:

1. **Players** select a seed mock-wallet address and operate under that synthetic identity.
2. **Platform staff** log in with an account managed by the platform, normally username and password.

For the MVP, player "wallet connection" is a mock account selector, not a real wallet
authentication flow. The MVP seed may include three mock player addresses. It must not
include an administrative mock wallet; staff access is always authenticated separately.

These domains must not be merged. A wallet address is not an administrator identity, and an email/password account is not by itself a wallet identity.

## 2. Public Views and Player Session

### 2.1 Wallet Connection

For the MVP, "wallet connection" means selecting a preseeded mock player account:

1. The player selects one of the three seed addresses.
2. The backend binds the application context to that synthetic player address.
3. The browser may remember the selection locally.
4. The selector never requests a key or signature.
5. Switching wallets changes only the player context and synthetic balance.

A real Sign-In with Ethereum challenge may be a future replacement, but it is not part
of the MVP and must not be presented as the current mock connection flow.

### 2.2 Betting Authorization

A selected mock player context can place a bet only when:

- the mock account context is active and bound to the expected player address;
- the round is in `OPEN`;
- the requested player address matches the authenticated wallet;
- the ticket price and token symbol are valid;
- an idempotency key is supplied;
- the vault or payment adapter has sufficient simulated or approved funds.

For the deterministic simulator, ticket purchases transfer synthetic `SIM-USDC` from a player account to the round pool. For a real deployment, payment can require an on-chain transfer or signed permit and must be confirmed before the ticket is accepted.

## 3. Administration Session

Administrators and operators authenticate through staff login:

- email;
- password;
- optional or required MFA;
- secure server-side session.

Passwords must be stored as salted Argon2id hashes, not plaintext or weak unsalted hashes. Failed-login throttling, breached-password policies, session rotation, and audit logs are required for production deployments.

Local simulator credentials must be seeded with clearly marked synthetic values and must never be reused from production.

### MVP bootstrap rule

- The first staff administrator is created during first start.
- Bootstrap credentials are supplied through protected local configuration.
- The repository must not contain a default username and password.
- Bootstrap is idempotent and must not overwrite an existing administrator.
- The last active super-administrator cannot be removed or disabled.
- A super-administrator can manage operators and additional administrators through explicit capabilities.
- No staff user can remove or disable their own account, or change their own role or capabilities.
- A user may change their own password through an authenticated password-change flow.
- Administrators may manage other staff accounts, subject to the last-super-administrator safeguard.

## 4. Authorization Model

Authorization should use roles plus capabilities, not checks embedded only in controllers.

| Role | Scope |
|---|---|
| `PLAYER` | Connect wallet, place bets, view owned tickets |
| `ROUND_OPERATOR` | Open, lock, draw, and settle rounds |
| `TREASURY_OPERATOR` | Fund synthetic accounts and reconcile balances |
| `FAULT_OPERATOR` | Enable controlled local mocks and fault scenarios |
| `AUDITOR` | Read round, ticket, ledger, and audit data |
| `USER_ADMIN` | Manage platform users and assign roles |
| `SUPER_ADMIN` | Emergency administrative operations |

Example capabilities:

```text
round.open
round.close
round.draw
round.settle
bet.purchase
bet.view-own
ledger.view
ledger.verify
vault.transfer
fault.inject
user.create
user.role.assign
audit.export
```

The following rules are mandatory:

- A role grants capabilities, not unrestricted access.
- Auditors cannot mutate protocol or vault state.
- Round operators cannot assign administrators or change their own roles.
- Wallet control and player purchase capability are separate from staff privileges.
- Privileged actions require server-side authorization after every authentication and session renewal.
- Destructive or settlement-changing operations require re-authentication or MFA in production.

## 5. Identity Separation

An operator or administrator may also inspect the player view in a later demo extension, but
staff and player identities remain separate:

```text
PlatformUser (email)  -> Staff roles
WalletIdentity        -> Player address
```

The account may link the two identities only when explicitly approved and displayed to the user. The betting use case uses the wallet identity; the administration use case uses the platform user and capabilities.

This prevents an operator password session from silently receiving player privileges or a wallet signature from silently receiving administrative privileges.

## 6. Sessions and Security

### 6.1 Player Sessions

- The player selects one of the seeded mock accounts; no signature or nonce challenge is used.
- Bind the server-side player context to the selected synthetic address.
- Revoke the player context when the wallet is disconnected or switched.
- Never request or store private keys, signatures, or wallet seed phrases.

### 6.2 Staff Sessions

- Use `HttpOnly`, `Secure`, and `SameSite=Lax` or `Strict` cookies.
- Store the session server-side or use signed opaque session references.
- Rotate the session after login and privilege changes.
- Apply absolute and idle expiry.
- Invalidate sessions after password or MFA changes.
- Set a short session lifetime for MFA and privileged operations.

CSRF protection is required for browser cookie sessions. A future real wallet-signature flow would also require anti-replay protection; it is outside the MVP.

## 7. Data and API Boundaries

Player endpoints:

```text
POST /api/v1/auth/mock-wallet/select
POST /api/v1/auth/mock-wallet/disconnect
POST /api/v1/rounds/{id}/bets
GET  /api/v1/players/me/tickets
GET  /api/v1/rounds
GET  /api/v1/audit/verify
```

Staff endpoints:

```text
POST /api/v1/admin/auth/login
POST /api/v1/admin/auth/mfa
POST /api/v1/admin/auth/logout
POST /api/v1/admin/rounds
POST /api/v1/admin/rounds/{id}/close
POST /api/v1/admin/rounds/{id}/draw
POST /api/v1/admin/rounds/{id}/settle
POST /api/v1/admin/users/{id}/roles
POST /api/v1/admin/faults/{name}
```

Only capability-appropriate endpoints are exposed. Administrative endpoints must not be mapped to public mock-wallet sessions.

## 8. Accounting and Identity

The immutable ledger records protocol movements, not password or wallet login events.

Authentication events are recorded separately in an access/audit log containing:

- timestamp;
- principal type;
- principal identifier;
- action;
- result;
- source IP or proxy identity;
- correlation ID;
- MFA result.

Login and authorization records must not modify ledger entries or protocol state.

## 9. Failure and Security Cases

| Scenario | Required behavior |
|---|---|
| Unknown or inactive mock account | Reject selection; do not create a player context |
| Wallet mismatch | Reject betting request |
| Invalid staff password | Reject and apply throttling |
| Staff account locked | Return generic access denied; notify administrator |
| Missing capability | Return `403 Forbidden` |
| Missing session | Return `401 Unauthorized` |
| Session privilege changed | Rotate or revoke session |
| MFA required but missing | Require MFA before privileged operations |
| Staff tries to bet | Require separate wallet session or player capability |

## 10. Deployment Profiles

### Local simulator

- Player access uses the mock account selector and does not verify real signatures.
- The initial super-administrator is created through the protected bootstrap configuration described above; no default credentials are seeded.
- MFA may be disabled for local demos.
- Fault injection endpoints are restricted to the mock/demo profile.

### Production-like deployment

- Password MFA is required for privileged roles.
- Staff sessions use HTTPS-only cookies.
- Wallet signatures and nonce stores use short expiries.
- External secret managers supply database and JWT/key material.
- Administrative actions are recorded in append-only operational audit logs.
- Browser, API, and infrastructure security controls are enabled outside the domain core.
