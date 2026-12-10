# Active Directory, LDAP and Microsoft Entra ID sign-in

Study notes for Jira task **GPW-137** (Sprint 3, epic E1 Technology training). Owner: Steven. Reviewer: Joel.
Input for [ADR-0005](../../architecture/adr/0005-staff-sign-in-directory.md), which proposes how staff could sign in to Live Auctions.

## The terms in one sentence each

- **Directory service**: a central database of users, groups, computers and their permissions that other systems ask "who is this, and what may they do?".
- **Active Directory Domain Services (AD DS)**: Microsoft's directory service for on-premises networks. Domain controllers keep the directory, authenticate users with Kerberos and apply Group Policy (Microsoft, n.d.-a).
- **LDAP** (Lightweight Directory Access Protocol): the standard protocol to search and update a directory and to check a password with a *bind* operation (Sermersheim, 2006). AD DS speaks LDAP on port 389, and LDAPS (LDAP over TLS) on 636.
- **Microsoft Entra ID** (formerly Azure Active Directory): Microsoft's cloud identity service. It does not speak LDAP to applications; it signs users in with OpenID Connect, SAML and OAuth 2.0 (Microsoft, n.d.-b).
- **OpenID Connect (OIDC)**: an identity layer on top of OAuth 2.0. The identity provider signs the user in and gives the application an **ID token** (a signed JWT) that says who the user is (Microsoft, n.d.-c).

## How AD DS and LDAP work

The directory is a tree. Each entry has a **distinguished name (DN)** that is its path in the tree, for example:

```text
CN=Ana Perez,OU=Staff,DC=liveauctions,DC=local
```

- `DC` (domain component) parts name the domain, `OU` (organizational unit) groups entries, `CN` (common name) is the entry.
- A user belongs to **groups** (for example `CN=Auction-Admins,OU=Groups,...`); applications map groups to their own roles.

Signing a user in with LDAP **bind authentication**:

1. The application connects to the directory over LDAPS.
2. It finds the user's DN from the login name, either with a pattern or with a search such as `(sAMAccountName={0})`.
3. It *binds* (signs in to the directory) as that DN with the password the user typed. If the bind succeeds, the password is right. The application never sees a password hash.
4. It reads the user's groups and turns them into roles.

The password travels from the browser to our API and from our API to the directory, so the API handles it on every sign-in. Multi-factor authentication is not part of the bind.

## How Entra ID with OpenID Connect works

The application never receives the password:

1. The user clicks "Sign in with Microsoft". The application redirects the browser to `https://login.microsoftonline.com/{tenant}/oauth2/v2.0/authorize` with its client id, the scopes `openid profile email` and a redirect address (authorization code flow with PKCE).
2. Entra ID signs the user in, with multi-factor authentication and conditional access if the organization requires them.
3. Entra ID redirects back with a one-time **code**. The application exchanges it at the token endpoint for an **ID token** (and an access token).
4. The application checks the token signature with Entra ID's public keys, the issuer, the audience and the expiry, then reads the claims: object id (`oid`), name, e-mail and, if configured, **app roles** or groups.

Users are managed in Entra ID; an organization with on-premises AD DS usually synchronizes its users to Entra ID, so the same account works for both.

## LDAP bind vs OIDC

| Criterion | LDAP bind to AD DS | OIDC with Entra ID |
|---|---|---|
| Where the password goes | Through our API to the directory | Only to Microsoft; our API never sees it |
| Multi-factor authentication | Not in the protocol | Yes, decided by the organization |
| Network | Our API must reach a domain controller (VPN or private network) | Public HTTPS endpoints |
| Single sign-on with other apps | No | Yes |
| Fits a cloud API on AWS | Poorly | Well |
| Fits an on-premises system in the same network | Well | Also works if users are synchronized |

## How staff could sign in to Live Auctions with Spring Security

Buyers and sellers keep their own accounts (`POST /api/auth/login`, BCrypt and our JWT, GPW-95). The question is only for **staff**, the people with the `ADMIN` role, which today is given by hand in the database (`user/domain/Role.java`).

**Option A: LDAP bind.** Add `spring-security-ldap` and an `ActiveDirectoryLdapAuthenticationProvider` (or an `LdapBindAuthenticationManagerFactory`) that binds against the domain controller, then map the group `Auction-Admins` to `ROLE_ADMIN` and issue our usual JWT (Spring, n.d.-a). It needs network access from AWS to the directory.

**Option B: OIDC with Entra ID.** Register Live Auctions as an application in Entra ID with an app role `Admin`. Two ways to connect it:

- *Web sign-in*: `spring-boot-starter-oauth2-client` with the Entra ID issuer (`https://login.microsoftonline.com/{tenant}/v2.0`) runs the code flow above and creates the session (Spring, n.d.-b).
- *API only*: the web app signs the admin in with Microsoft's browser library and sends the Entra ID access token. The API, which is already an OAuth 2.0 resource server for our own JWT (`SecurityConfiguration`), would accept a second issuer: Entra ID tokens validated with its public keys, and the `roles` claim mapped to `ROLE_ADMIN`.

**Option C: keep local accounts** with the `ADMIN` role, as today, and add multi-factor authentication later.

## When to use it and when not

- Use a directory when an **organization** owns the users: employees, students, staff. It gives one account per person, central removal when someone leaves, and the organization's password and MFA rules.
- Do not use it for **public customers**. Buyers and sellers of Live Auctions are not in any organization's directory, so they keep local accounts (or, later, social sign-in).

## References

- Microsoft. (n.d.-a). *Active Directory Domain Services overview*. Microsoft Learn. Retrieved December 8, 2026, from https://learn.microsoft.com/en-us/windows-server/identity/ad-ds/get-started/virtual-dc/active-directory-domain-services-overview
- Microsoft. (n.d.-b). *OAuth 2.0 and OpenID Connect (OIDC) in the Microsoft identity platform*. Microsoft Learn. Retrieved December 8, 2026, from https://learn.microsoft.com/en-us/entra/identity-platform/v2-protocols
- Microsoft. (n.d.-c). *OpenID Connect on the Microsoft identity platform*. Microsoft Learn. Retrieved December 8, 2026, from https://learn.microsoft.com/en-us/entra/identity-platform/v2-protocols-oidc
- Sermersheim, J. (Ed.). (2006). *Lightweight Directory Access Protocol (LDAP): The protocol* (RFC 4511). IETF. https://www.rfc-editor.org/rfc/rfc4511
- Spring. (n.d.-a). *LDAP authentication*. Spring Security reference. Retrieved December 8, 2026, from https://docs.spring.io/spring-security/reference/servlet/authentication/passwords/ldap.html
- Spring. (n.d.-b). *OAuth 2.0 login*. Spring Security reference. Retrieved December 8, 2026, from https://docs.spring.io/spring-security/reference/servlet/oauth2/login/index.html
