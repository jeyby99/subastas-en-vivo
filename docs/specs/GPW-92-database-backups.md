# GPW-92 — Daily database backups and tested restores

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Joel Paredes |
| Reviewer | Steven Morales |
| Approved by (Product Owner) and date | Julián Guevara, 2026-12-24 (#211) |
| Jira | GPW-92 (story US-34) |
| Requirements | NFR-039, NFR-040, NFR-041 |

## Context

QA and PROD keep PostgreSQL in a Docker volume of their only server. If the server is lost, all the data is lost, and today there is no copy. The high availability plan (GPW-199, pull request 183) also needs a checked backup before every change of an environment.

## Domain model (DDD)

Not applicable: infrastructure only. **New terms:** *backup* (one `pg_dump` file of a whole database) and *restore check* (restoring the newest backup into a temporary database and counting its rows).

## Acceptance criteria

1. **Given** each day, **then** one `pg_dump` backup of the environment is stored outside its server, and the backups of the last 7 days are kept.
2. **Given** each sprint, **then** the newest backup of QA is restored successfully in a restore check, and the result is written in the Jira task.
3. **Given** a lost server, **then** at most 24 hours of data are lost and the service is back within 4 hours. A drill in QA measures it.
4. **Given** an environment without the property `BACKUP_TARGET`, **then** nothing changes in it.
5. **Given** a newest backup older than 25 hours, **then** the restore check fails and says so.

## Contract

| Interface | Change |
|---|---|
| Environment property `BACKUP_TARGET` | New, `s3://<bucket>/<qa or prod>`. Not secret. Empty: no backups |
| `infra/beanstalk/enable-backups.sh qa\|prod` | New. The account owner runs it once: bucket, permission and property |
| `infra/beanstalk/restore-backup.sh qa\|prod` | New. The restore check |
| Beanstalk bundle | Also carries `.platform`, with the script and its timer |

## Plan

- **On the server, not in a container:** a Beanstalk hook installs a systemd timer. The server already has Docker, the AWS CLI and its own permissions, so there is no new image, no new password and no more memory in use.
- **S3, not the disk of the server:** a copy on the same disk is lost with it. The bucket is private. A copy stops being available after 7 days, and its old version is deleted up to 7 days later, so the data is stored for up to 14 days. The servers can only add copies, so a server under attack cannot read or delete them. QA and PROD share the role of the servers, so QA could add a file to the PROD folder; the versions of the bucket keep the original.
- **Alternative, Amazon RDS:** it makes its own backups, but it costs about USD 14 a month per environment and depends on GPW-200. This works now, and it is the backup that the migration to RDS needs. An environment on RDS has no `db` container, so there `BACKUP_TARGET` stays empty and the automatic backups of RDS take over (GPW-200).
- **Risk:** a hook that fails stops the deployment. The hook only copies one file and turns on one timer, and QA gets it before PROD.

## Tasks

- [x] Backup script, timer, scripts of the account owner and check in CI
- [x] Jhon runs `enable-backups.sh` in QA (2027-01-01)
- [ ] Jhon runs it in PROD, after its next deployment
- [ ] Restore check of QA, with its result in Jira
- [ ] Drill of criterion 3 in QA, and the recovery guide with the measured time (second pull request)

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1, 4, 5 | `scripts/check-database-backup.sh`: the real scripts with a temporary PostgreSQL and a folder in place of S3 | Integration, in CI |
| 1 | The bucket has one new file per day and never more than 8 | Manual, in AWS |
| 2 | `restore-backup.sh qa` in CloudShell | Manual, each sprint |
| 3 | Drill in QA | Manual, second pull request |

## Out of scope

- An automatic alert when a backup fails: it belongs to GPW-91 and GPW-151. Until then, the restore check finds it.
- Copies in another region or account.

## Answer of the Product Owner (2026-12-24)

- A restore into a temporary database is enough for criterion 2: it proves the same and does not stop QA. Criterion 3 needs its own drill, so GPW-92 stays open until its result is in Jira.
