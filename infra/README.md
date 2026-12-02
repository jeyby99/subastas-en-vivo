# infra

Containers and deployment definitions (Docker, AWS).

| Path | Purpose |
|---|---|
| `deploy/deploy-web.sh` | Runs on the EC2 server over SSH: deploys a web image, checks `/health` and rolls back on failure. Called by the CI/CD pipeline ([docs/ci-cd](../docs/ci-cd/README.md)). |

The web image is built from [`apps/web/Dockerfile`](../apps/web/Dockerfile). The Docker Compose stack, load balancer and API Gateway come with `apps/api`.
