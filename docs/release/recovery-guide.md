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
> Case B needs a backup and the restore command. On 2026-12-29:
> - **QA** has the command since `1.2.0-qa.750`. Its backups start when Jhon runs `enable-backups.sh`, a task that is still open in the [spec](../specs/GPW-92-database-backups.md). Until then, losing the server means **losing all its data**.
> - **PROD** runs 1.1.0, which has neither of them. It cannot follow case B until its next release.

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

   On 2026-12-29 QA runs `sha-263fdc1-run52430056338-1`, and the one before is `sha-7f252ef-run52152198788-1`. CI tested that step back over the new payment tables ([run](https://github.com/jeyby99/subastas-en-vivo/actions/runs/52219450533)). That older version has no restore command.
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

If the environment exists but its server was lost, Beanstalk should start a new one alone, with the same version and an **empty** database: skip steps 3 and 4. All of this case is **[NEVER RUN IN AWS]**, except where it says [CI].

1. Get the scripts and test the newest copy **[CI]**. It prints the name of the copy and its rows.

   ```bash
   for f in restore-backup create-environment enable-backups; do
     curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/beanstalk/$f.sh
   done
   bash restore-backup.sh "$TARGET"
   BUCKET=live-auctions-backups-$(aws sts get-caller-identity --query Account --output text)
   aws s3 ls "s3://$BUCKET/$TARGET/"
   COPY=2026-...dump    # the newest copy that has your data
   ```

   **Look at the rows.** A new server with an empty database also makes a copy at 03:00, and that one is the newest. If the rows are 0, use the copy before it.
2. Let the servers receive commands, **before** step 3: a server that starts without this permission can take an hour to see it. QA and PROD share the role, so step 7 removes it.

   ```bash
   ROLE=aws-elasticbeanstalk-ec2-role
   aws iam put-role-policy --role-name $ROLE --policy-name recovery-remote-commands --policy-document '{
     "Version": "2012-10-17", "Statement": [{"Effect": "Allow", "Resource": "*", "Action": [
       "ssm:UpdateInstanceInformation", "ssmmessages:CreateControlChannel", "ssmmessages:CreateDataChannel",
       "ssmmessages:OpenControlChannel", "ssmmessages:OpenDataChannel"]}]}'
   ```

3. Create the environment, 5 to 10 minutes: `bash create-environment.sh "$TARGET"`. It makes a new database password and a new JWT key, so everybody signs in again.
4. Deploy the last good version, found as in case A. The first version of a new environment does not have the restore command. In QA the API does not start with the docs on and no docs password, so this also turns them off:

   ```bash
   VERSION=sha-...
   aws elasticbeanstalk update-environment --environment-name "$ENV_NAME" --version-label "$VERSION" --option-settings \
     Namespace=aws:elasticbeanstalk:application:environment,OptionName=APP_DOCS_ENABLED,Value=false > /dev/null
   aws elasticbeanstalk wait environment-updated --environment-names "$ENV_NAME"
   ```

5. Make an address for the copy, valid for 10 minutes. It opens personal data: do not share it. Then enter the server. If it says that the server is not connected, try again: it can take up to an hour.

   ```bash
   aws s3 presign "s3://$BUCKET/$TARGET/$COPY" --expires-in 600
   aws ssm start-session --target "$(aws elasticbeanstalk describe-environment-resources \
     --environment-name "$ENV_NAME" --query 'EnvironmentResources.Instances[0].Id' --output text)"
   ```

6. On the server, stop the API, restore and start it. `restore-database` **[CI]** changes nothing if it fails, and prints the rows: compare them with step 1. If it says that the database already has data, stop and ask why before you use `--replace`, which deletes that data.

   ```bash
   sudo -i
   api=$(docker ps -aq --filter label=com.docker.compose.service=api)
   docker stop $api
   curl -fsS '<address of step 5>' | restore-database
   docker start $api; exit
   ```

7. Remove the permission, and turn the backups on again: `aws iam delete-role-policy --role-name $ROLE --policy-name recovery-remote-commands`, then `bash enable-backups.sh "$TARGET"`.
8. **If the IP changed**, ask the instructor to change the record of the domain in Cloudflare, and in QA check the origin of CloudFront. Ask early: this wait counts in the 4 hours, and it does not depend on us.
9. In QA, Jhon sets the Stripe, Sentry and docs properties again ([list](../../infra/beanstalk/README.md#payments-monitoring-and-api-docs-in-qa-gpw-170)). Then [check that it works](#c-check-that-it-works).

## C. Check that it works

Anyone can run this. It only reads, so it is safe in PROD.

```bash
SITE=https://grupo2qa.programacionwebuce.net    # PROD: https://grupo2prod.programacionwebuce.net
curl -fsS "$SITE/health/api"                    # {"status":"UP"}: the API and its database
curl -fsS "$SITE/api/auctions" | cut -c 1-300    # the auctions, not a web page
```

- `/health/api` shows a **web page**: that version is older than this address (PROD 1.1.0 is). Trust `/api/auctions`.
- `/api/auctions` shows `[]`: there are no auctions. In QA the data is missing. In PROD it was normal on 2026-12-29, so compare it with what you saw before the problem.
- Open the site, find an auction that you know, and sign in with your account. In QA, also place a bid.
- Write in the Jira task what happened, the version, the age of the copy, and the start and end times.

## D. Drill in QA: the times of criterion 3

It loses the QA server on purpose, to measure the goals. **[NEVER RUN IN AWS]** Beanstalk should start a new server with the same IP and properties, so nobody has to change the domain. **Never do it in PROD.**

**Start only if** `bash restore-backup.sh qa` passes that day with the rows you expect, nobody needs QA for the next 4 hours, and the team agrees. What was written in QA after that copy is lost.

| Step | Who | Write down |
|---|---|---|
| 1. Tell the team: nobody merges into `test` | Joel | Version, IP and number of auctions of QA |
| 2. Test the copy: `bash restore-backup.sh qa` | Jhon | Name, time and rows of the copy |
| 3. Delete the server, with the command below | Jhon | **T0**, the time of the command |
| 4. Wait until QA is `Ready` and `/api/auctions` shows `[]` | Jhon | **T1**, and if the IP is the same |
| 5. Restore the data: case B, without the steps that create the environment | Jhon | **T2**, and the rows |
| 6. Do [section C](#c-check-that-it-works) | A teammate, not Jhon | **T3**, when everything works |
| 7. The next day, test the new copy: `bash restore-backup.sh qa` | Jhon | Its name and rows |
| 8. Put the results in Jira and at the top of this guide | Joel | **T3 - T0** (goal: 4 hours) and **T0 - time of the copy** (goal: 24 hours) |

```bash
aws ec2 terminate-instances --instance-ids "$(aws elasticbeanstalk describe-environment-resources \
  --environment-name live-auctions-api-qa --query 'EnvironmentResources.Instances[0].Id' --output text)"
```

**Stop and call the team if** there is no new server after 30 minutes, the restore fails twice, or the rows are not the ones of step 2. Delete no copy and do not use `--replace`. After 4 hours the goal is missed: write it down, and continue until QA works.
