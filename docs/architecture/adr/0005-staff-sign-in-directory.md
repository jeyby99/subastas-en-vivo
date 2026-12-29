# ADR-0005: Staff sign in with Keycloak (OpenID Connect); buyers and sellers keep our own accounts

- **Jira:** GPW-137 (study of Active Directory sign-in), GPW-146 (Keycloak)
- **Status:** Accepted with the spec of [GPW-146](../../specs/GPW-146-keycloak-staff.md), approved on 2026-12-27.
- **Date:** 2026-12-08; changed on 2026-12-27

> **What changed on 2026-12-27.** The first version proposed Microsoft Entra ID. The instructor's requirement 5 names Keycloak, and the Product Owner asked to write down which one we use and why (GPW-208). The options and the reasons against A and C stay; option D is new and is the decision.

## Context

Live Auctions has two kinds of people:

- **Buyers and sellers** are the public. They register with an e-mail and a password; the API stores a BCrypt hash and issues its own JWT (GPW-95, `user/` in `apps/api`). They are not part of any organization, so no directory knows them.
- **Staff** are the people who will moderate auctions and handle payment problems. The `ADMIN` role exists in `user/domain/Role.java`, but it is given by hand in the database, and no endpoint needs it yet.

The instructor asked how a system could sign users in with Active Directory. If staff belong to an organization, its directory should be the one place where their accounts are created, protected and removed. The background is in [the Active Directory study](../../training/active-directory/README.md).

The API runs on AWS (`infra/README.md`), outside any company network, and is already an OAuth 2.0 resource server that validates bearer JWTs (`shared/security/SecurityConfiguration.java`).

## Options

| Criterion | A. LDAP bind to on-premises AD DS | B. OpenID Connect with Microsoft Entra ID | C. Local accounts with the `ADMIN` role (today) | D. OpenID Connect with Keycloak |
|---|---|---|---|---|
| Where staff passwords are checked | The domain controller, but the password passes through our API | Microsoft only; our API never sees it | Our API (BCrypt) | Keycloak only; our API never sees it |
| Multi-factor authentication | Not in the protocol | Yes, by the organization's policy | Must be built by us | Yes, included (one-time codes) |
| Removing a person who leaves | In the directory, at once | In the directory, at once | By hand in our database | In Keycloak; a token already issued works until it expires (5 minutes). It can also read an LDAP or AD directory |
| Network from AWS | Needs a VPN or a private link to a domain controller | Public HTTPS | None | None: it runs next to the API |
| Changes in `apps/api` | `spring-security-ldap`, an LDAP authentication provider, group-to-role mapping | A second trusted issuer in the resource server, `roles` claim mapped to `ROLE_ADMIN` | None | The same as B, with the claim `realm_access.roles` |
| Changes in `apps/web` | A staff sign-in form | A "Sign in with Microsoft" button for staff | None | None in the first version; later a staff sign-in button |
| Cost for the course | High: needs a Windows Server domain to test | Medium: a free Entra ID tenant and an app registration | None | Medium: no account to ask for, but one more server to run and update |

## Decision (proposed)

1. **Staff sign in with Keycloak** (option D) through OpenID Connect: authorization code flow with PKCE. The realm role `ADMIN` becomes `ROLE_ADMIN` in the API.
2. **Buyers and sellers keep our own accounts and JWT** in every case. A directory is for people an organization manages, not for the public.
3. **Two separate doors.** Staff routes (`/api/admin/**`) accept only Keycloak tokens, and the other routes only ours. A mistake on one side does not open the other.
4. **The first version runs in Docker Compose on our computers**, and the staff routes answer `404` where Keycloak is not configured.

**Why Keycloak and not Entra ID.** Both speak OpenID Connect, so the work in the API is almost the same. Keycloak is what the course asks for; anybody can start it from the repository without a Microsoft tenant, and the university's one needs the approval of its IT department. If a company with Entra ID used the platform, it could be connected behind Keycloak, or replace it by changing the configuration and the name of the roles claim.

**Why not the others.** Option A gives staff passwords to our API and needs a private network to a domain controller; Keycloak can read that directory for us. Option C leaves us to build multi-factor authentication and to remove people by hand.

## Consequences

- We run one more server, with its updates and its security. Entra ID would save us that.
- Keycloak recommends a limit of 2 GB for small production use, and the QA server (`t3.small`) has 2 GB for everything. QA and PROD would need their own server and database for it, so that is a later decision with its cost.
- The `ADMIN` rows of `user_roles` open nothing: a local account never reaches a staff route.
- The realm is a file in the repository, without passwords.

## Evidence

- Study notes: [`docs/training/active-directory/README.md`](../../training/active-directory/README.md).
- Current sign-in: `apps/api/src/main/java/com/liveauctions/api/user/` and `shared/security/SecurityConfiguration.java`.
- Microsoft. (n.d.). *OpenID Connect on the Microsoft identity platform*. Microsoft Learn. https://learn.microsoft.com/en-us/entra/identity-platform/v2-protocols-oidc
- Keycloak. (n.d.). *Running Keycloak in a container*. https://www.keycloak.org/server/containers
- Keycloak. (n.d.). *Importing and exporting realms*. https://www.keycloak.org/server/importExport
- Spring. (n.d.). *OAuth 2.0 resource server JWT*. Spring Security reference. https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html
