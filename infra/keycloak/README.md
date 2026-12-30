# Keycloak: sign-in of the staff

[Keycloak](https://www.keycloak.org) with the realm `live-auctions`, for the people of the team who will read the staff routes. Buyers and sellers do not use it: they keep our own accounts. Jira: GPW-146.

**Only for your computer.** It runs in development mode, over HTTP and without a volume. QA and PROD do not have it.

## Start it

1. Write two passwords in the `.env` file next to `compose.yaml`. Git ignores that file. Use only letters and digits: other characters can break the realm file. `openssl rand -hex 16` gives a good one.

   | Name | For |
   |---|---|
   | `KEYCLOAK_ADMIN_PASSWORD` | `admin`, who manages Keycloak |
   | `KEYCLOAK_STAFF_PASSWORD` | `staff`, the test account with the role `ADMIN` |

2. With Docker running, from the root of the repository:

   ```bash
   docker compose up keycloak --wait          # only Keycloak
   docker compose --profile staff up --build  # the whole stack and Keycloak
   ```

The first start can take more than a minute. The console is on http://localhost:8180; `KEYCLOAK_PORT` changes the port. Stop it with `docker compose rm --stop --force keycloak`.

Without the profile `staff` the stack starts as before, also without a `.env` file.

## Get a token with Postman

In the **Authorization** tab choose **OAuth 2.0**, mark **Authorize using browser** and write:

| Field | Value |
|---|---|
| Grant type | Authorization Code (With PKCE) |
| Auth URL | `http://localhost:8180/realms/live-auctions/protocol/openid-connect/auth` |
| Access Token URL | `http://localhost:8180/realms/live-auctions/protocol/openid-connect/token` |
| Client ID | `live-auctions-staff` |
| Client Secret | empty |
| Code Challenge Method | SHA-256 |
| Scope | `openid` |

Press **Get New Access Token** and sign in as `staff`. The token lasts 5 minutes.

## Open the staff routes of the API

Add this line to the same `.env` file and start the API again. With another `KEYCLOAK_PORT`, write that port here too:

```
APP_STAFF_ISSUER=http://localhost:8180/realms/live-auctions
```

Send the token to `GET http://localhost:8081/api/admin/auctions`. Without that line the staff routes answer `404`, as in QA and PROD.

## Run the folder of Postman

The folder **7. Staff sign-in (local only)** of `docs/api/postman/live-auctions.postman_collection.json` does the sign-in without the browser and checks the staff route:

| Who calls `GET /api/admin/auctions` | Answer |
|---|---|
| `staff`, with the role `ADMIN` | `200` |
| Nobody: without a token | `401` |
| A new user of the realm, without the role | `403` |

The realm has only one account, so the administrator of Keycloak creates the second one in each run, with a random password. It disappears with the container.

1. Write the two passwords and `APP_STAFF_ISSUER` in the `.env` file, as above, and start the whole stack: `docker compose --profile staff up --build`.
2. In Postman, import the collection and `local.postman_environment.json`, and choose **Live Auctions local**.
3. In that environment, write `KEYCLOAK_STAFF_PASSWORD` in the **Current value** of `keycloakStaffPassword`, and `KEYCLOAK_ADMIN_PASSWORD` in the one of `keycloakAdminPassword`. Leave the initial values empty: the current ones stay on your computer. With another `KEYCLOAK_PORT`, change `keycloakUrl` too.
4. Run only the folder 7, in order. Every test must be green.

With Newman, from the root of the repository. The first line reads the passwords from your `.env` file:

```bash
set -a; . ./.env; set +a
npx newman run docs/api/postman/live-auctions.postman_collection.json \
  --environment docs/api/postman/local.postman_environment.json \
  --folder "7. Staff sign-in (local only)" \
  --env-var "keycloakStaffPassword=$KEYCLOAK_STAFF_PASSWORD" \
  --env-var "keycloakAdminPassword=$KEYCLOAK_ADMIN_PASSWORD"
```

Without the two passwords, or with an address that is not `localhost`, the folder sends nothing and says so in the console. Do not share a report or an export made after a run: it can have tokens.

## What the realm has

- The role `ADMIN` and the account `staff`. Nobody can register.
- The client `live-auctions-staff`: authorization code with PKCE, without a secret. The password is typed only in the page of Keycloak.
- The audience `live-auctions-api` in the access token, so the API can refuse the tokens of other clients.

Keycloak reads `live-auctions-realm.json` only when the realm does not exist. After changing that file, run `docker compose up keycloak --force-recreate --wait`. What you change in the console is lost with the container.

## Check it

```bash
bash infra/keycloak/check.sh
```

It starts another Keycloak with random passwords, signs in as a browser does and removes it. The second check also starts the database and the API, and calls the staff route with the token of a real sign-in:

```bash
python3 -IB infra/keycloak/check_staff_route.py
```

Both need Docker and Python 3. The pipeline runs them in `api-integration.yml`.

## Common problems

| Problem | Fix |
|---|---|
| `KEYCLOAK_... is missing` in the log | Write that password in the `.env` file and start it again |
| `address already in use` for 8180 | Set `KEYCLOAK_PORT` to another port, and use it in Postman too |
| The container stops without an error | It has a limit of 1 GB of memory. Give more memory to Docker Desktop |
