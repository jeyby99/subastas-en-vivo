# ADR-0005: Staff sign in with Microsoft Entra ID (OpenID Connect) when the admin features arrive

- **Jira:** GPW-137 (study of Active Directory sign-in)
- **Status:** Proposed. Waiting for team review.
- **Date:** 2026-12-08

## Context

Live Auctions has two kinds of people:

- **Buyers and sellers** are the public. They register with an e-mail and a password; the API stores a BCrypt hash and issues its own JWT (GPW-95, `user/` in `apps/api`). They are not part of any organization, so no directory knows them.
- **Staff** are the people who will moderate auctions and handle payment problems. The `ADMIN` role exists in `user/domain/Role.java`, but it is given by hand in the database, and no endpoint needs it yet.

The instructor asked how a system could sign users in with Active Directory. If staff belong to an organization, its directory should be the one place where their accounts are created, protected and removed. The background is in [the Active Directory study](../../training/active-directory/README.md).

The API runs on AWS (`infra/README.md`), outside any company network, and is already an OAuth 2.0 resource server that validates bearer JWTs (`shared/security/SecurityConfiguration.java`).

## Options

| Criterion | A. LDAP bind to on-premises AD DS | B. OpenID Connect with Microsoft Entra ID | C. Local accounts with the `ADMIN` role (today) |
|---|---|---|---|
| Where staff passwords are checked | The domain controller, but the password passes through our API | Microsoft only; our API never sees it | Our API (BCrypt) |
| Multi-factor authentication | Not in the protocol | Yes, by the organization's policy | Must be built by us |
| Removing a person who leaves | In the directory, at once | In the directory, at once | By hand in our database |
| Network from AWS | Needs a VPN or a private link to a domain controller | Public HTTPS | None |
| Changes in `apps/api` | `spring-security-ldap`, an LDAP authentication provider, group-to-role mapping | A second trusted issuer in the resource server, `roles` claim mapped to `ROLE_ADMIN` | None |
| Changes in `apps/web` | A staff sign-in form | A "Sign in with Microsoft" button for staff | None |
| Cost for the course | High: needs a Windows Server domain to test | Medium: a free Entra ID tenant and an app registration | None |

## Decision (proposed)

1. **Now:** keep option C. There is no admin feature in Sprint 3, so building a directory sign-in now would be work nobody uses (YAGNI, see [design principles](../design-principles.md)).
2. **When the first admin feature is planned:** use option B. Staff sign in with Microsoft Entra ID through OpenID Connect (authorization code flow with PKCE). An app role `Admin` defined in the Entra ID app registration becomes `ROLE_ADMIN` in the API.
3. **Buyers and sellers keep local accounts** in every case. A directory is for people an organization manages, not for the public.
4. **Option A is rejected** for this project: the API runs in the cloud, it would need a private network path to a domain controller, and it would handle staff passwords. It remains the right choice only for an on-premises system inside the same network as AD DS; an organization that has AD DS can synchronize its users to Entra ID and still use option B.

## Consequences

- No code changes in Sprint 3.
- When option B is built, `SecurityConfiguration` must accept two issuers: our own HS256 JWT for buyers and sellers, and Entra ID tokens validated with Entra ID's public keys (issuer `https://login.microsoftonline.com/{tenant}/v2.0`, audience = our app registration). The tenant id and the client id are configuration, never in the repository; the client secret, if the web sign-in needs one, follows the same rule as `APP_JWT_SECRET`.
- Admin endpoints will require `ROLE_ADMIN` and must reject a local account that only has `BUYER` and `SELLER`.
- The team needs an Entra ID tenant for tests; the university's tenant cannot be used without its IT department's approval.
- Open questions for the review: who the staff of Live Auctions would be in the course project, and whether the instructor expects a working demo of directory sign-in or only the design.

## Evidence

- Study notes: [`docs/training/active-directory/README.md`](../../training/active-directory/README.md).
- Current sign-in: `apps/api/src/main/java/com/liveauctions/api/user/` and `shared/security/SecurityConfiguration.java`.
- Microsoft. (n.d.). *OpenID Connect on the Microsoft identity platform*. Microsoft Learn. https://learn.microsoft.com/en-us/entra/identity-platform/v2-protocols-oidc
- Spring. (n.d.). *OAuth 2.0 resource server JWT*. Spring Security reference. https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html
