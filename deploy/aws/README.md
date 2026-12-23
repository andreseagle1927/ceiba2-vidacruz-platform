# Temporary AWS EKS deployment

This directory prepares an optional AWS alternative for the existing Kubernetes deployment. **Nothing here has created AWS resources.** The source brief names Azure, while the project owner reports that the evaluator accepts other hosting providers. The currently verified public endpoint remains the Hetzner deployment, so this AWS path is not needed for the submission.

For AWS API workflow checks without a cloud cluster, see the [local AWS Emulator guide](emulator/README.md). The local emulator is installed and running on the development machine.

## Cost and account boundary

The browser session showed an AWS Free plan with USD 100 in credits and 183 days remaining. AWS says the Free plan closes when credits are exhausted or the six-month period ends, whichever comes first. The account is not upgraded to the Paid plan by this setup.

EKS standard control-plane pricing is USD 0.10 per cluster-hour, about USD 73 for 730 hours, before EC2 worker, EBS storage, public IPv4, data transfer, or a future load balancer. A full-time EKS cluster therefore consumes the current credit balance quickly. Check the current account credit balance and create an estimate in the [AWS Pricing Calculator](https://calculator.aws/) immediately before applying. Pricing details: [EKS pricing](https://aws.amazon.com/eks/pricing/) and [AWS Free plan rules](https://docs.aws.amazon.com/us_en/awsaccountbilling/latest/aboutv2/free-tier-plans.html).

The Terraform stack uses one `m7i-flex.large` worker (2 vCPU, 8 GiB), two public subnets, no NAT Gateway, encrypted gp3 storage, and three immutable ECR repositories. The EKS public API is restricted to one operator CIDR. The application services stay `ClusterIP` only. This avoids exposing the shared API key over an unencrypted public endpoint; use port-forwarding for AWS smoke checks. A public AWS endpoint needs a separately reviewed TLS ingress and DNS setup.

## What Terraform creates

- A VPC, two public subnets, internet gateway, route table, and EKS network tags.
- An EKS 1.36 cluster with public API access restricted by `admin_cidr` and private endpoint access enabled. Kubernetes administrator access is granted through a dedicated operator IAM role; the account root principal is not bootstrapped as a cluster administrator.
- One on-demand managed worker with encrypted 30 GiB gp3 root storage and IMDSv2 required.
- EKS VPC CNI, CoreDNS, kube-proxy, Pod Identity Agent, and EBS CSI add-ons. EBS CSI receives a dedicated pod identity role; it is not attached to the node role.
- Three ECR repositories with scan-on-push, immutable tags, and a ten-build lifecycle policy.
- A Terraform provider account guard fixed to the 12-digit account ID visible in the checked AWS console session.
- A dedicated cluster-operator role. The root principal creates AWS infrastructure but is not added as a Kubernetes cluster administrator; `kubectl` uses short-lived role assumption with no static access keys.

It does not create a load balancer, public API ingress, DNS record, certificate, or paid-plan upgrade. ECR repositories are intentionally not force-deleted by Terraform if images remain.

## Prepare from the repository

The current AWS browser session is root. Do not create static root access keys. AWS CloudShell is already available in the console and has AWS CLI authentication for that session. It supports Docker builds and pushing images to ECR. Use the browser CloudShell only for this temporary deployment workflow.

1. From the repository checkout, make an archive that excludes `.env` and build outputs:

   ```sh
   ./deploy/aws/package-cloudshell.sh
   ```

2. In AWS Console > CloudShell, upload `vidacruz-aws-source.tar.gz`, extract it in the CloudShell home directory, and enter the extracted repository. Upload `.env` separately only if needed; set it to mode `600`. Never include `.env` in the source archive or commit it.

3. Before installing, confirm that the AWS console still shows the Free plan, check its remaining credits, and review the EKS estimate. The deployment uses EKS and EC2 credits while it runs. Do not choose an AWS Paid plan as part of this runbook.

4. Copy the sample Terraform variables and replace the documentation-only CIDR with the current CloudShell egress address plus `/32`:

   ```sh
   cp deploy/aws/terraform.tfvars.example deploy/aws/terraform/terraform.tfvars
   curl -fsS https://checkip.amazonaws.com
   ```

   Edit `admin_cidr` to `<address>/32`. Never use `0.0.0.0/0`. If CloudShell's egress changes, update this value and reapply before using the Kubernetes API.

5. Install the pinned Terraform release from HashiCorp's official distribution, with SHA-256 verification, then review a plan. This step is read-only with respect to AWS resources:

   ```sh
   ./deploy/aws/install-terraform.sh
   ./deploy/aws/plan.sh
   ```

6. `apply.sh` is the only script that creates the EKS infrastructure. It requires the exact phrase `CREATE-VIDACRUZ-EKS` after a saved plan exists. This is intentionally separate from the plan step.

7. Upload `.env` separately, then build and publish the application images and install the manifests:

   ```sh
   ./deploy/aws/deploy-apps.sh
   ```

   The script uses the already existing Kubernetes manifests, an encrypted EBS default StorageClass, immutable ECR image tags, and the existing Secret name. It waits for all six deployments/stateful workloads and lists PVCs.

## Smoke check

The APIs remain private to the cluster. In separate terminals, forward a local port:

```sh
kubectl -n vidacruz port-forward service/triage 18080:8080
kubectl -n vidacruz port-forward service/assistant 18081:8081
```

Use the existing authenticated test requests in the root README. Keep data synthetic. Public routes still use the app's shared `X-API-Key`; do not send real patient data through this challenge deployment.

## Cleanup

Persistent EBS volumes are created for PostgreSQL, Kafka, and Redis. `destroy.sh` first requires `DELETE-VIDACRUZ-DATA`, then lists PVCs and asks for `REMOVE-PERSISTENT-DATA`, deletes application data and the ECR image repositories, and finally runs Terraform destroy. Make any needed backup before using it. No cleanup command has been run.

If Terraform destroy is interrupted, check EKS clusters, EC2 instances, EBS volumes, ECR repositories, and load balancers in the AWS console. This stack does not create load balancers, but Kubernetes resources added manually later can leave separately billed AWS resources behind.

## Readiness limits

- The application is prepared for private cluster validation. There is no AWS public application URL or TLS ingress yet.
- A Free plan may run out of credits long before its 183 days expire; existing AWS resources are suspended when the Free plan ends. This is a temporary demo path, not a persistent hosting guarantee.
- This single-node cluster has no node-loss availability. PostgreSQL, Kafka, and Redis use single-replica EBS PVCs. Preserve the already verified Hetzner endpoint for continuity.
- AWS EKS would not satisfy the source brief's literal Azure requirement by itself. The evaluator's provider exception was relayed separately by the project owner.
