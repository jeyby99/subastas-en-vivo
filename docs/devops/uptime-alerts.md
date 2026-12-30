# Uptime checks with Site24x7

Jira: GPW-222, part of GPW-151. Owner: Joel.

[Site24x7](https://www.site24x7.com/free-website-monitoring-tool.html) asks QA and PROD from outside, so the team learns that they are down even when our API cannot say it. The alerts that the API writes itself are in [Alerts by e-mail](../../infra/beanstalk/README.md#alerts-by-e-mail-gpw-127-gpw-91).

## Monitors

All four are of type **Website**, with method `GET`, every 5 minutes, on the free plan.

| Name | Address | Correct answer |
|---|---|---|
| `QA - web` | `https://grupo2qa.programacionwebuce.net/health` | `200`, `{"status":"UP"}` |
| `QA - API` | `https://grupo2qa.programacionwebuce.net/api/auctions` | `200`, a JSON list |
| `PROD - web` | `https://grupo2prod.programacionwebuce.net/health` | `200`, `{"status":"UP"}` |
| `PROD - API` | `https://grupo2prod.programacionwebuce.net/api/auctions` | `200`, a JSON list, which can be empty |

- **Two for each environment.** Nginx answers `/health` without asking the API, so it says `UP` with the API down. `/api/auctions` goes through the API.
- **Not `/health/api` yet.** PROD `1.1.0` does not have it and answers `200` with the page of the web app, so that monitor would never fail. Change both API monitors to `/health/api` after the next release to PROD.
- **Location profile: `Ecuador` (Quito), not the default one.** On 2026-12-30 Cloudflare answered `403`, "Sorry, you have been blocked", to seven locations in the United States and Guatemala, and `200` to Quito. It looks like a country rule of the zone, which only the instructor can see. The monitors then show a configuration error, not "down".
- **Threshold profile: report as down from `All selected locations`.** The default asks for 3 locations, and we have one.

## Alerts by e-mail

The four members get the alerts through one group address, because the free plan is for one user. No e-mail address goes into the repository.

1. In [Google Groups](https://groups.google.com), create the group `Live Auctions alerts` with the four members. Anyone on the web can post to it, or the messages of Site24x7 do not arrive. Only members can read it.
2. In Site24x7, add the address of the group as a contact, and confirm the message that arrives to the group.
3. Set that contact to receive the alerts of every monitor.

If the free plan does not accept the group, forward the messages of Site24x7 to it with a filter in the mailbox of the account owner.

## Test the alerts

Never stop PROD to test an alert.

1. Add a fifth monitor, `Alert test`, on `https://grupo2qa.programacionwebuce.net/health`, and wait until it is up. If its first check fails, the e-mail says "configuration error", not "down".
2. Change its address to `https://grupo2qa.programacionwebuce.net/api/auctions/no-existe`. That auction does not exist, so it answers `404`.
3. Wait for the "down" e-mail. Each member confirms that it arrived.
4. Change the address back to `/health`, and wait for the "up" e-mail.
5. Take the screenshots and delete the monitor.

## When an alert arrives

1. Look first at the last deployment: `/api` does not answer for about a minute after a restart.
2. Ask the address of the monitor again:

   ```bash
   curl -i https://grupo2qa.programacionwebuce.net/api/auctions    # or the one in the e-mail
   ```

3. Read what is down:

   | Down | Where to look |
   |---|---|
   | Web and API | The server, the domain or [Cloudflare](../security/cloudflare.md) |
   | API only | The API or its database: [logs of the environment](../../infra/beanstalk/README.md) |

4. Tell the team. If the server or its data are lost, follow the [recovery guide](../release/recovery-guide.md).

## Evidence

The screenshots go in `docs/devops/site24x7/`, with every e-mail address covered:

- `monitors.png`: the four monitors up, with their response time.
- `alert-email.png`: the "down" e-mail of the test.
