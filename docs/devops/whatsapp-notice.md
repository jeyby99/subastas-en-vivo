# WhatsApp notice for pull requests to main (GPW-162)

When a pull request to `main` is opened, reopened or marked ready for review, the workflow
[`notify-main-pr.yml`](../../.github/workflows/notify-main-pr.yml) sends one WhatsApp message with
the group, the pull request number and title, the author, a short summary and the link. Spec:
[`docs/specs/GPW-162-whatsapp-main-pr.md`](../specs/GPW-162-whatsapp-main-pr.md).

> **Status on 2027-01-01: no message is sent.** The two secrets are not set, so the job only writes a warning. Until someone does the set-up below, send the link of the pull request by hand.

## How it works

```
Pull request to main ──► GitHub Actions (job "notify", environment "notifications")
                          ├─ builds the text from the pull request
                          └─ GET https://api.callmebot.com/whatsapp.php?phone=…&text=…&apikey=…
                                 └─► WhatsApp message to the number in WHATSAPP_PHONE
```

WhatsApp only lets a program message someone who agreed to it. With CallMeBot, the recipient agrees
by sending one activation message from their own WhatsApp, and gets a personal API key.

## Set-up

1. **Recipient** (first Jhon, for the tests): save `+34 644 66 32 62` in the phone's contacts and
   send it, from WhatsApp, the text `I allow callmebot to send me messages`. The reply has the API
   key. If no key arrives within two minutes, try again after 24 hours.
2. **Repository admin**: *Settings → Environments → New environment* `notifications`, then add two
   environment secrets:
   - `WHATSAPP_PHONE`: the number with its country code, for example `+5939…`.
   - `CALLMEBOT_APIKEY`: the key from step 1.
3. **Test before it reaches `main`**: GitHub only shows *Run workflow* for workflows that are
   already on the default branch, and nothing reaches `main` before the instructor approves. So
   the same call is checked first from a PowerShell terminal on the recipient's computer (the key
   stays on that computer):

   ```powershell
   $phone = Read-Host "Phone with country code"; $key = Read-Host "CallMeBot key"
   $text = [uri]::EscapeDataString("Live Auctions (Grupo 2) - test of the WhatsApp notice (GPW-162)")
   Invoke-WebRequest "https://api.callmebot.com/whatsapp.php?phone=$([uri]::EscapeDataString($phone))&text=$text&apikey=$key" -UseBasicParsing | Select-Object StatusCode
   ```

   `StatusCode 200` and a WhatsApp message within a minute mean the number and the key work.
   Once the workflow is on `main`: *Actions → WhatsApp notice for pull requests to main → Run
   workflow*.

Never write the number or the key in the repository, in a pull request, in Jira or in a chat.

## Switch to the instructor

Only after he agrees: he does step 1 on his phone and sends the key privately to the admin, who
replaces both secrets. Nothing in the repository changes.

## Rotate the key or turn it off

- New key: repeat step 1 and replace `CALLMEBOT_APIKEY`.
- Turn it off: *Actions → the workflow → … → Disable workflow*, or delete the secrets (the job then
  only writes a warning).

## Limits

- CallMeBot's free plan is meant for personal use and is not an official WhatsApp service. The
  official path is the WhatsApp Cloud API with an approved template (Sprint 4 if needed).
- If CallMeBot is down, the message is lost; the pull request is not affected.
