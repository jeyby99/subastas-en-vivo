# AWS environments (GPW-113)

One CloudFormation stack per environment creates everything the environment needs. The AWS console can run it, so no AWS CLI is needed.

| File | Purpose |
|---|---|
| [`live-auctions-environment.yaml`](live-auctions-environment.yaml) | CloudFormation template: security groups, EC2 server, Application Load Balancer with its target groups, HTTP API in Amazon API Gateway with throttling |
| [`bootstrap-al2023.sh`](bootstrap-al2023.sh) | Runs on the server at first boot: installs Docker and the Docker Compose plugin, adds a swap file and starts [`../compose.qa.yml`](../compose.qa.yml) or [`../compose.prod.yml`](../compose.prod.yml) |
| [`manage-environment.sh`](manage-environment.sh) | Creates or deletes the stack around a server that already exists, from the **AWS environment** workflow (see [Create and delete with GitHub Actions](#create-and-delete-with-github-actions)) |

## Architecture

```mermaid
flowchart LR
    M[Android and desktop apps] -->|HTTPS /qa/api/*| G[API Gateway<br/>HTTP API, stage qa or prod<br/>throttling]
    B[Browser] -->|HTTP /| L
    G -->|HTTP /api/*| L[Application Load Balancer<br/>port 80]
    L -->|default rule: web| W[web :8091 / :8092]
    L -->|/api/*, /ws, /actuator/health| A1[api<br/>:8181 / :8281]
    subgraph EC2[EC2 server, Docker Compose]
        W
        A1
        D[(PostgreSQL 16)]
    end
    A1 --> D
```

| Resource | QA (`live-auctions-qa`) | PROD (`live-auctions-prod`) |
|---|---|---|
| EC2 server | Amazon Linux 2023, `t3.medium`, 20 GiB gp3 (encrypted), Elastic IP | same |
| Web target group | port 8091, health check `/health` | port 8092 |
| API target group (1 replica) | port 8181, health check `/actuator/health` | port 8281 |
| Load balancer rules | `/api/*`, `/ws`, `/ws/*` and `/actuator/health` to the API, everything else to the web app | same |
| API Gateway HTTP API | `live-auctions-qa`, stage `qa`: `ANY /api/{proxy+}` and `GET /actuator/health` | `live-auctions-prod`, stage `prod` |
| Throttling (stage) | 50 requests/s, burst 100 | same (parameters) |

Each environment has its own HTTP API with one stage named after it (`qa`, `prod`). Keeping QA and PROD in separate stacks means either one can be created, updated or deleted without touching the other, which also keeps the lab budget under control.

### Security groups

| Group | Inbound | From |
|---|---|---|
| `live-auctions-<env>-alb` | TCP 80 | anywhere (browsers and API Gateway) |
| `live-auctions-<env>-server` | web port and the API port | only the load balancer's security group |
| `live-auctions-<env>-server` | TCP 22 (SSH) | only the team IPs given in `SshCidr1` to `SshCidr4` |

PostgreSQL is not published on the host. The containers cannot be reached from the internet without going through the load balancer.

### Secrets

- No AWS credential is needed by the stack or stored in the repository. Create the stacks from the console with your lab session, or with the **AWS environment** workflow.
- The database password and the key that signs the sign-in tokens (`APP_JWT_SECRET`, 48 random bytes in Base64) are generated on the server by `bootstrap-al2023.sh` and stay in `/opt/live-auctions/<env>.env` (mode 600). They are not stack parameters, so they do not appear in CloudFormation, in the user data or in Git. Running the script again keeps both; on a server set up before the key existed, it adds the key once.
- The **AWS environment** workflow reads the lab keys from the secrets `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` and `AWS_SESSION_TOKEN` of the GitHub environment (`qa` or `production`). They are never written to the repository, and they stop working when the lab session ends.

## Create and delete with GitHub Actions

The **AWS environment** workflow ([`.github/workflows/aws-environment.yml`](../../.github/workflows/aws-environment.yml)) does the steps of [Use a server that already exists](#use-a-server-that-already-exists) for you, so the load balancer and API Gateway exist only while they are needed. It runs [`manage-environment.sh`](manage-environment.sh), which also works from a computer with the AWS CLI.

| Action | What it does |
|---|---|
| `create` | Finds the server from the `EC2_HOST` secret (or the `AWS_INSTANCE_ID` variable), creates or updates the stack `live-auctions-<env>` with `ExistingInstanceId` and two public subnets of the server's VPC, adds the stack's security group to the server next to the groups it already has, runs `bootstrap-al2023.sh` on it over SSH with the `CorsOrigins` output, and waits until the web app answers through the load balancer and the API through API Gateway. The run summary shows `ApiGatewayUrl` and `LoadBalancerUrl`. Running it again only applies changes |
| `delete` | Takes the stack's security group off the server and deletes the stack (load balancer, API Gateway, target groups, its security groups), then checks that nothing named `live-auctions-<env>` is left. The server and its containers keep running |

The server's other security groups are never changed, and the bootstrap script keeps the Docker Compose version the server already has, so other containers on the same server are not affected.

**Each lab session** (AWS Academy credentials expire when the session ends):

1. Start the lab and open **AWS Details > AWS CLI: Show**.
2. In GitHub, **Settings > Environments > `qa`** (or `production`), update the secrets `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` and `AWS_SESSION_TOKEN` with those values. Only a repository admin enters them, and only in GitHub.
3. **Actions > AWS environment > Run workflow**. Choose the branch `test` for `qa` or `main` for `prod` (the environments accept only those branches; `production` also waits for a reviewer), then the action.

The same environment also needs `EC2_HOST`, `EC2_USER` and `EC2_SSH_KEY` (already there for the deployment) and the repository variable `DOCKERHUB_USERNAME`. Optional variables: `AWS_REGION` (default `us-east-1`) and `AWS_INSTANCE_ID`.

Delete the environment when the demo or test is over: the load balancer and its public IPs keep costing while the lab is stopped. A scheduled deletion from GitHub would fail once the lab credentials expire, so it is not automatic yet.

## Create an environment in the console

Do it once for QA (`live-auctions-qa`) and once for PROD (`live-auctions-prod`). Each stack takes about 5 minutes, and the server needs about 5 more to install Docker and start the containers.

**Before you start**

- Start the lab and open the AWS console. Use the lab region (`us-east-1` in AWS Academy).
- Know your Docker Hub user (the `DOCKERHUB_USERNAME` variable of the repository).
- Get the public IP of each team member who needs SSH (for example from https://checkip.amazonaws.com), written as `x.x.x.x/32`.
- In **VPC > Subnets**, note two subnets of the default VPC in different Availability Zones (for example `us-east-1a` and `us-east-1b`).

**Steps**

1. Open **CloudFormation > Stacks > Create stack > With new resources (standard)**.
2. Choose **Upload a template file**, select `infra/aws/live-auctions-environment.yaml` and choose **Next**.
3. Stack name: `live-auctions-qa` (or `live-auctions-prod`). Parameters:

   | Parameter | Value |
   |---|---|
   | `EnvironmentName` | `qa` or `prod` |
   | `DockerHubUsername` | your Docker Hub user |
   | `ExtraCorsOrigins` | keep `https://localhost,app://web` (Android and desktop apps) |
   | `VpcId` | the default VPC |
   | `SubnetIds` | the two subnets you noted |
   | `SshCidr1` ... `SshCidr4` | the team IPs, one per field (`x.x.x.x/32`); leave the rest empty |
   | `ExistingInstanceId` | empty (see [Use a server that already exists](#use-a-server-that-already-exists)) |
   | `InstanceType` | `t3.medium` |
   | `KeyName` | `vockey` in AWS Academy, or your key pair |
   | `InstanceProfileName` | `LabInstanceProfile` in AWS Academy (enables Session Manager), otherwise empty |
   | `AllocateElasticIp` | `true` |
   | `GitRef` | `dev` (or the branch to take the bootstrap script and Compose file from) |
   | Throttling | keep 50 and 100 |

4. Choose **Next** twice, then **Submit**. Wait for `CREATE_COMPLETE`.
5. Open the **Outputs** tab and copy `ApiGatewayUrl`, `LoadBalancerUrl` and `InstancePublicIp` into the table of [`../README.md`](../README.md#aws-urls).
6. Wait about 5 minutes, then check the environment (next section).

If the stack fails, the **Events** tab shows the first error, and CloudFormation deletes what it created. Fix the parameter and create the stack again.

## Check an environment

```bash
ALB=http://<LoadBalancerDnsName>
GW=https://<api-id>.execute-api.us-east-1.amazonaws.com/qa

curl -i $ALB/health                 # web app through the load balancer: 200 {"status":"UP"}
curl -i $ALB/actuator/health        # API through the load balancer: 200 {"status":"UP"}
curl -i $GW/actuator/health         # API through API Gateway (HTTPS)
curl -i $GW/api/auctions            # API endpoint through API Gateway
```

In **EC2 > Target groups**, `live-auctions-<env>-web` must show 1 healthy target and `live-auctions-<env>-api` 2 healthy targets.

`503 Service Unavailable` on the API means the API target group has no healthy target. The usual reason is that the API image of that environment is not on Docker Hub yet: the pipeline pushes `live-auctions-api:qa` when `dev` is promoted to `test`, and `:prod` when `test` reaches `main`. Until then the server runs the web app alone. After the image exists, connect to the server and start the stack again:

```bash
sudo bash /root/bootstrap-al2023.sh --env qa     # or: cd /opt/live-auctions && docker compose -f compose.qa.yml --env-file qa.env up -d
```

On the server, the first boot log is `/var/log/live-auctions-bootstrap.log`, and `docker compose -f /opt/live-auctions/compose.qa.yml --env-file /opt/live-auctions/qa.env ps` shows the containers. Connect with SSH (`ssh -i labsuser.pem ec2-user@<InstancePublicIp>`) or, with `LabInstanceProfile`, with **EC2 > Connect > Session Manager**.

## Use a server that already exists

To keep the current QA server (the one the pipeline deploys to today), set `ExistingInstanceId` to its instance ID. The stack then creates everything except the server and the Elastic IP, and two steps stay manual (the **AWS environment** workflow does both):

1. **EC2 > Instances > the server > Actions > Security > Change security groups**: add the `InstanceSecurityGroup` output (`live-auctions-qa-server`). Then remove the old rules that open the web port to the internet, so only the load balancer reaches the containers.
2. Connect to the server and run the bootstrap script with the `CorsOrigins` output:

   ```bash
   curl -fsSLO https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/infra/aws/bootstrap-al2023.sh
   sudo bash bootstrap-al2023.sh --env qa --dockerhub-user <user> --cors-origins "<CorsOrigins output>"
   ```

   The script replaces the single web container `live-auctions-web-qa` of the first pipeline with the Compose stack, on the same port. A server with less than 4 GiB of memory gets a 2 GiB swap file.

## Connect the pipeline

The CD pipeline ([docs/ci-cd](../../docs/ci-cd/README.md)) reaches the server over SSH. After creating a new server, a repository admin updates the GitHub environment (`qa` or `production`): secret `EC2_HOST` = `InstancePublicIp` output, variable `PUBLIC_URL` = `LoadBalancerUrl` output. `APP_PORT` stays 8091 (QA) or 8092 (PROD).

GitHub-hosted runners do not have fixed IPs, so SSH limited to the team IPs blocks the deploy job. Until the pipeline deploys another way (for example by opening port 22 to the runner's IP for the duration of the job with the AWS keys in GitHub secrets, or with Systems Manager), add a temporary SSH rule in the server's security group before a deployment and remove it afterwards.

Once the server runs the Compose stack, `deploy-web.sh` deploys through it: it sets `IMAGE_TAG` in `/opt/live-auctions/<env>.env` to the new `sha-<commit>` tag, so the web app and the API move to the same release, checks `/health` and `/api/auctions`, and goes back to the previous tag if the check fails. On a server without the stack it still runs the web image alone.

## Cost and teardown

AWS Academy stops the EC2 server when the lab session ends, but the load balancer and the public IPv4 address keep running and use the lab budget.

| Resource | Approximate cost while it exists |
|---|---|
| EC2 `t3.medium` (only while running) | USD 0.042 per hour |
| Application Load Balancer | USD 0.023 per hour + traffic |
| Public IPv4 / Elastic IP | USD 0.005 per hour |
| EBS gp3 20 GiB | USD 1.60 per month |
| API Gateway HTTP API | USD 1.00 per million requests |

That is about USD 0.07 per hour, or USD 1.70 per day, for each environment.

**Pause** (keeps everything, stops the biggest cost): **EC2 > Instances > Stop instance**. Starting it again brings the stack back: Docker starts at boot and the containers use `restart: unless-stopped`. The Elastic IP keeps the same address.

**Tear down** (deletes everything, including the database):

1. If the data matters, back it up first:
   `docker compose -f /opt/live-auctions/compose.qa.yml --env-file /opt/live-auctions/qa.env exec db pg_dump -U live_auctions_qa live_auctions_qa > qa-backup.sql`
2. **CloudFormation > Stacks > `live-auctions-qa` > Delete**, or the **AWS environment** workflow with the action `delete`. CloudFormation removes the API Gateway API, the load balancer, the target groups, the server with its disk (only when the stack created it), the Elastic IP and the security groups.
3. With `ExistingInstanceId`, first remove the `live-auctions-qa-server` security group from that server, or the stack cannot delete it.
4. Check **EC2 > Load balancers**, **EC2 > Elastic IPs** and **API Gateway** for anything left behind.

Re-creating the stack gives new URLs: update [`../README.md`](../README.md#aws-urls), the GitHub environment and the app builds that use them.

## Notes for GPW-121 (HTTPS)

- The API Gateway URL already uses HTTPS with an AWS certificate, at no extra cost. The Android app needs it, because Capacitor blocks plain `http` calls (`allowMixedContent: false`), so the mobile and desktop builds must use `ApiGatewayUrl` as the API base URL.
- The load balancer listens on HTTP only. HTTPS on it needs a domain name and an ACM certificate, or a CloudFront distribution in front of it.
- GPW-138 adds that CloudFront distribution for the web app: HTTPS and `wss://` at `https://d3c4b42o70et93.cloudfront.net`, with the files on S3 and `/api` and `/ws` sent to this server. See [cloudfront/README.md](cloudfront/README.md).
- An HTTP API does not proxy WebSocket connections. STOMP over `/ws` works through the load balancer (`ws://`), but a page or app served over HTTPS can only open `wss://`. Options: HTTPS on the load balancer, an API Gateway WebSocket API, or polling over the HTTPS API as a fallback.
- The API runs **one replica** per environment. Each replica keeps its STOMP broker in memory, so with two a bid accepted by one replica would never reach the screens connected to the other, and sticky sessions would not fix that. A second replica waits for a shared broker (relay) in Sprint 3 (GPW-98).

## The API on Elastic Beanstalk (GPW-139)

Besides this IaaS server, the QA API also runs on AWS Elastic Beanstalk (PaaS) in Jhon's own account,
so the CloudFront web app keeps an API when the lab stops. Creation, deployment, cost and how to
terminate it after the review: [`../beanstalk/README.md`](../beanstalk/README.md).
