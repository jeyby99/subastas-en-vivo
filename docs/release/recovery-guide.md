# Recovery guide: QA and PROD (GPW-92)

Something is broken and people are waiting. Choose your case, follow the steps in order, and write down the times.

| What you see | Go to |
|---|---|
| The new version has errors, and the server answers | [A. Go back to the previous version](#a-go-back-to-the-previous-version) |
| The server or the environment is gone, or the auctions and users are gone | [B. Create the server again and restore the data](#b-create-the-server-again-and-restore-the-data) |

**Goals:** at most **24 hours of data lost**, and the service back **within 4 hours**. **Time measured in a drill: pending.** Nobody has done the drill in QA yet.\
**Who:** Jhon owns the AWS account and is the only one who can run the AWS commands of this guide. Call Jhon first. The others can read the health, the events and the logs in AWS, restart the app, and use GitHub.\
**What has been tested:** each step says it. **[CI]** means that a check runs it on GitHub with a temporary database. **[NEVER RUN IN AWS]** means that nobody has done it on a real server: read the answer of each command before the next one.

> [!WARNING]
> Case B needs a backup. On 2026-12-27 the [spec](../specs/GPW-92-database-backups.md) still has the task "Jhon runs `enable-backups.sh`" open. Until it is done in an environment, a lost server there means that **all its data is lost**. The restore command comes with promotion #274: a version older than it cannot follow case B, and PROD 1.1.0 is older.

Start in AWS CloudShell, region us-east-1. For PROD, change the first two values to `prod` and `live-auctions-prod`:

```bash
TARGET=qa ENV_NAME=live-auctions-api-qa
export AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""
aws elasticbeanstalk describe-environments --environment-names "$ENV_NAME" --no-include-deleted \
  --query 'Environments[0].[Status,Health,VersionLabel,EndpointURL]' --output text
```

An answer with a version: the environment exists. `None`: it is gone, so go to case B. **Write down the version and the IP.**

## A. Go back to the previous version

The data stays: the database is in a volume that a new version does not touch. The new tables stay too, and the previous version ignores them. The CI job *API - go back to the previous version* starts the previous API on the new tables in every pull request **[CI]**.

1. Tell the team: **nobody merges into `test` (QA) or `main` (PROD)**. A merge deploys again.
2. Find the previous version. **[NEVER RUN IN AWS]**

   ```bash
   aws elasticbeanstalk describe-application-versions --application-name live-auctions \
     --query 'ApplicationVersions[].[DateCreated,VersionLabel,Description]' --output text | grep "($TARGET)" | sort -r | head -5
   ```

   Choose the one before the bad one. It must start with `sha-`. **Never choose `initial-qa` or `initial-prod`:** they use the images `qa` and `prod`, which are always the newest ones, so they bring the bad version back.
3. Deploy it. `/api` answers `502` for about a minute. **[NEVER RUN IN AWS]** by hand; the pipeline uses the same commands.

   ```bash
   VERSION=sha-...    # the label of step 2
   aws elasticbeanstalk update-environment --environment-name "$ENV_NAME" --version-label "$VERSION" > /dev/null
   aws elasticbeanstalk wait environment-updated --environment-names "$ENV_NAME"
   ```

4. [Check that it works](#c-check-that-it-works). In QA, the CloudFront address still shows the new web: its files are in S3.
5. Fix the error in a `hotfix/GPW-<n>-<name>` branch, and only then merge again.

**Jhon does not answer?** In GitHub > Actions > CI/CD, open the last good run of `test` (or `main`), and run again only the job **Deploy QA to Beanstalk** (or **PROD**, which needs its reviewer). It deploys the images of that run. GitHub allows it for 30 days; if the release job after it fails, ignore it. For the web of CloudFront, do the same with **Deploy QA web to S3**. **[NEVER RUN IN AWS]**

## B. Create the server again and restore the data

[`restore-server.sh`](../../infra/beanstalk/restore-server.sh) puts the data back. A check runs it with a pretend AWS, and its restore command with real temporary databases **[CI]**. **All of this case is [NEVER RUN IN AWS].**

If the environment exists but its server was lost, Beanstalk should start a new one alone, with the same version and an **empty** database: skip steps 2 and 3.

1. Get the scripts, and look at the dates of the copies. The last one before the problem says how much data is lost.

   ```bash
   for f in create-environment restore-backup restore-server enable-backups; do
     curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/$f.sh
   done
   aws s3 ls "s3://live-auctions-backups-$(aws sts get-caller-identity --query Account --output text)/$TARGET/"
   ```

2. Create the environment, 5 to 10 minutes: `bash create-environment.sh "$TARGET"`. It makes a new database password and a new JWT key, so everybody signs in again.
3. Deploy the last good version, found as in case A. The first version of a new environment does not have the restore command. In QA the API does not start with the docs on and no docs password, so this also turns them off:

   ```bash
   VERSION=sha-...
   aws elasticbeanstalk update-environment --environment-name "$ENV_NAME" --version-label "$VERSION" --option-settings \
     Namespace=aws:elasticbeanstalk:application:environment,OptionName=APP_DOCS_ENABLED,Value=false > /dev/null
   aws elasticbeanstalk wait environment-updated --environment-names "$ENV_NAME"
   ```

4. Restore the data: `bash restore-server.sh "$TARGET"`. Nothing changes until you type the name of the environment.
   - It takes the newest copy that has users: a new, empty server also makes a copy at 03:00. For another one, add its name: `bash restore-server.sh "$TARGET" 2026-...dump`.
   - If it fails or you press Ctrl+C, it starts the API and removes its temporary permission. Read the message and run it again.
   - If it says that the database already has rows, **stop and ask whose data it is**. `--replace` deletes that data, after a copy to S3.
5. Turn the backups on again: `bash enable-backups.sh "$TARGET"`.
6. **If the IP changed**, ask the instructor to change the record of the domain in Cloudflare, and in QA check the origin of CloudFront. Ask early: this wait counts in the 4 hours, and it does not depend on us.
7. In QA, Jhon sets the Stripe, Sentry and docs properties again ([list](../../infra/beanstalk/README.md#payments-monitoring-and-api-docs-in-qa-gpw-170)). Then [check that it works](#c-check-that-it-works).

## C. Check that it works

Anyone can run this. It only reads, so it is safe in PROD.

```bash
SITE=https://grupo2qa.programacionwebuce.net    # PROD: https://grupo2prod.programacionwebuce.net
curl -fsS "$SITE/health/api"                    # {"status":"UP"}: the API and its database
curl -fsS "$SITE/api/auctions" | cut -c 1-300    # the auctions, not [] and not a web page
```

- `/health/api` shows a **web page**: that version is older than this address (PROD 1.1.0 is). Trust `/api/auctions`.
- Open the site, find an auction that you know, and sign in with your account. In QA, also place a bid.
- Write in the Jira task what happened, the version, the age of the copy, and the start and end times.
