# infra

Containers and deployment definitions (Docker, AWS).

| Path | Purpose |
|---|---|
| `deploy/deploy-web.sh` | Runs on the EC2 server over SSH: deploys a web image, checks `/health` and rolls back on failure. Called by the CI/CD pipeline ([docs/ci-cd](../docs/ci-cd/README.md)). |

The web image is built from [`apps/web/Dockerfile`](../apps/web/Dockerfile). The Docker Compose stack, load balancer and API Gateway come with `apps/api`.

## Roll back

**Automatic.** A failed deployment leaves the previous version running. `deploy-web.sh` remembers the image that was running, starts the new one and checks `/health` for 30 seconds. If the new container does not start or never becomes healthy, the script starts the previous image again and the pipeline run fails, so the team sees it in red while users keep the last good version.

**By hand.** Every image pushed to Docker Hub keeps its commit tag (`sha-<7 characters>`), so any earlier release can come back. Choose one of these:

- **From GitHub (preferred).** Open the last good run of the `CI/CD` workflow on `test` (QA) or `main` (PROD) in the Actions tab and choose *Re-run all jobs*. The pipeline builds and deploys that commit again.
- **On the server.** Find the tag of the last good release, either in Docker Hub or in the GitHub release `qa-<commit>` or `prod-<commit>`. Then connect to the server and run the script with that tag:

  ```bash
  # QA (port 8091)
  bash deploy-web.sh <dockerhub-user>/live-auctions-web:sha-1a2b3c4 live-auctions-web-qa 8091
  # PROD (port 8092)
  bash deploy-web.sh <dockerhub-user>/live-auctions-web:sha-1a2b3c4 live-auctions-web-prod 8092
  ```

After a rollback, fix the problem in a `hotfix/GPW-<n>-<short-name>` branch, following [CONTRIBUTING.md](../CONTRIBUTING.md#hotfixes), and run the [release checklist](../docs/release/checklist.md) again.

The Android and Windows apps of each release stay attached to their GitHub release, so testers can also go back to the matching APK or `.exe`.
