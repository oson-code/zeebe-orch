# Security

## Who can sign in

| Who | How |
|---|---|
| People in the browser | User name and password, single sign-on (OpenID Connect), or both |
| Scripts | `Authorization: Basic`, a JWT from the identity provider, or a token |
| Workers | A token |

- `ACCESS_BASIC_ENABLED` and `OIDC_ENABLED` decide what the sign-in page offers.
- **There is no default password.** The first administrator is created from `FIRST_ADMIN_USERNAME` and `FIRST_ADMIN_PASSWORD` when there are no users yet. Change the password in the UI afterwards; the setting has no further effect.
- After 5 wrong passwords, the account is locked for 15 minutes. The answer is the same as for a wrong password.
- The browser gets a session cookie that scripts on the page can't read, with protection against requests from other sites. It never stores a password or token. Browsers send this cookie only over HTTPS, unless `SESSION_COOKIE_SECURE=false`.

### Single sign-on

```properties
OIDC_ENABLED=true
OIDC_ISSUER_URI=https://login.example.com/realms/company
OIDC_CLIENT_ID=zeebe-orch
OIDC_CLIENT_SECRET=…
OIDC_ADMIN_ROLE=zeebe-orch-admin
```

- Register `https://<your UI>/login/oauth2/code/oidc` as the redirect address.
- **Set `OIDC_ADMIN_ROLE` if passwords are off.** Otherwise nobody is an administrator.
- Roles are read from the claim `realm_access.roles`, as Keycloak sends them. `OIDC_ROLES_CLAIM` changes that.
- Everyone else starts without rights. They see an ID that an administrator enters under Access. Rights can also be given to a role of the identity provider.
- Access tokens of scripts must name `zeebe-orch` as their audience (`OIDC_AUDIENCE`).

`make dev-oidc` starts a Keycloak to try this. The users are `ann` (administrator) and `bob` (no rights), with the password `KEYCLOAK_PASSWORD`.

## Roles

| Role | May |
|---|---|
| Viewer | Look at jobs, workers, routes and code |
| Operator | Also decide about held jobs, change routes, drain workers, deploy code, manage secrets, and see and change processes through Camunda's API |
| Administrator | Also manage users, tokens and rights |
| Worker | Register and work on jobs. For tokens |
| Runtime | Run the workers written in the UI. For the project's own runtimes |

A right can be limited to an environment, a tenant and a pattern of job types. **Give each worker program its own token,** limited to its job types. A token is shown once and stored as a hash.

A worker id belongs to the token that registered it. Another token gets it only with the `ownerEpoch` from the last registration, a number that cannot be guessed.

Everything that people change is in the audit log.

## Camunda's API

Only the orchestrator knows Camunda's address and credentials. Calls go through `/v1/environments/{name}/camunda/v2`. Viewers may read there, but not process data such as variables, documents and message subscriptions, and they may not search by variables. That and every change needs the Operator role.

- **Commands that settle jobs are blocked there,** because they would go around the protection from repeated runs.
- **Closed until you open them** with `gateway-areas`: Camunda's secrets, the engine's clock, cluster recovery, and changes to Camunda's users.
- **Tenants:** give each tenant its own Camunda credentials (`services.camunda.environments.<name>.tenants`). Camunda itself then keeps them apart. Without such an entry, callers limited to the tenant `<default>` use the sign-in of the whole environment. **If your Camunda has several tenants, add an entry for `<default>` as well,** or these callers see all that this sign-in sees.
- **Documents** and all other answers are marked so that a browser runs no script in them.

## Secrets of workers

They are encrypted with AES-256-GCM before they reach the database, and never shown again. A worker version gets only the secrets it was given. The value is replaced by its name in logs and error messages.

`SECRETS_KEYS_<NAME>` holds a key of 32 bytes in Base64, and `SECRETS_ACTIVE_KEY` names the one in use. To change the key:

1. Add a second key, make it the active one, and restart.
2. Call `POST /v1/secrets/reencrypt` as an administrator.
3. Remove the old key.

**Keep the key apart from database backups.** Without it, the secrets can't be read. With both, anyone can read them.

## Code written in the UI

Whoever may deploy code can make it do anything its version is allowed to: call the listed hosts, use the listed secrets, and change process variables. Give the Operator role accordingly. Code that calls Camunda's API needs an author with a right for the whole tenant, because that API knows no job types. The sandboxes protect the rest of the system from mistakes and from malicious libraries:

| | JavaScript | Scala |
|---|---|---|
| Runs in | An isolate per version, inside the runtime | A process per version, each with its own system user, in a container of its own |
| Files, environment, other processes | None | None that belong to others |
| Network | None. `ctx.http` goes through the runtime, to listed hosts only | The same. The container has no network |
| Limits | Processor time, memory, output and time | The same. The process is killed |
| Building | Packages come from the npm registry only, and their scripts never run | In the same container, without secrets, because Scala macros run code while compiling. The runtime downloads libraries from one Maven repository and never runs them itself |

Private and local addresses are refused, also when a public name points to one.

## Between the parts

The Compose files are for one machine: ports are open locally only, and the parts talk to each other without encryption. On a real network:

- Put a proxy with HTTPS in front of the UI and of the API, and set `SESSION_COOKIE_SECURE=true`.
- Use the encrypted addresses of PostgreSQL, the brokers and Camunda (`rediss://`, `amqps://`, `ssl://`, `https://`).
- Keep port 8081 (health and metrics) inside your network. It needs no sign-in.

**Personal data:** process variables go through the broker and are kept with finished runs for 30 days. Set `fetchVariables` in a route to send only what its workers need, and `JOB_FLOW_KEEP_FINISHED` to keep runs for a shorter time.
