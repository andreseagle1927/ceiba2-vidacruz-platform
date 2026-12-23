# Azure AKS and ACR Terraform

This is the optional Azure infrastructure path. The evaluator guidance relayed by the project owner allows another hosting provider, so the existing public Hetzner deployment remains the selected submission target. Azure Terraform is supplied for reproducibility; it has not been applied and no Azure resource or subscription was created here.

## What happened with Azure sign-in

The Azure signup page returned “We couldn't complete your sign-up.” The follow-up account picker said the newly created `abadiagpt4@gmail.com` account did not exist in the `Microsoft Services` tenant and could not access the Microsoft application because it had not first been added as an external user. That is a tenant/application access mismatch during the signup flow; it does not by itself mean that the email address is invalid. The signup failure left this project without a confirmed Azure subscription ID or subscription context. The AWS account was created separately and is not an Azure subscription.

This Terraform therefore cannot be planned against live Azure or applied until Azure sign-in succeeds and the account has an active subscription, permission to create AKS/ACR resources, and permission to create the ACR role assignment. The operator group must have AKS access, and the Azure identity running `deploy-apps.sh` needs `AcrPush` on the registry. The local Terraform validation does not prove that a subscription is eligible, has quota, or supports the selected VM/Kubernetes versions in the selected region.

## Infrastructure and access

Terraform creates a new resource group, a Basic ACR with its admin account disabled, and a one-node AKS cluster on the Free control-plane tier. AKS has Entra ID authentication, Azure RBAC, local Kubernetes accounts disabled, an API endpoint restricted to explicit operator `/32` ranges, and a system-assigned identity. The AKS kubelet identity receives `AcrPull` on the registry. AKS `1.36` is the current default in the version setting; verify regional availability before apply. AKS versions are regional and change over time.

This is a small development setup, not an HA cluster. The AKS Free tier does not make the VM worker, registry, disks, load balancer, or network usage free. Review the [Azure pricing calculator](https://azure.microsoft.com/pricing/calculator/) and subscription credits before applying.

## Prepare and review

1. Sign in with an account that has an actual Azure subscription and access to the correct Entra tenant. Confirm the subscription and tenant in the Azure portal. The deploy operator also needs `AcrPush` at the ACR scope; the Terraform caller needs permission to create role assignments.
2. Create an Entra security group for cluster operators, add the intended operator, and record the group's object ID. Get your current public egress IP and an OpenSSH public key.
3. Run `az login --tenant <tenant-id>` and `az account set --subscription <subscription-id>`. Confirm the subscription with `az account show`.
4. Copy `terraform.tfvars.example` to `terraform/terraform.tfvars`. Set the subscription UUID, globally unique lowercase `name_suffix`, `/32` operator CIDR, Entra group object ID, and public SSH key. Never put a private key, client secret, or `.env` in these files.
5. From this directory, initialize and validate the infrastructure configuration:

   ```sh
   cp terraform.tfvars.example terraform/terraform.tfvars
   terraform -chdir=terraform init
   terraform -chdir=terraform fmt -check
   terraform -chdir=terraform validate
   terraform -chdir=terraform plan
   ```

   `plan` previews changes; it does not create them. Review the subscription, region, VM size, quota, prices, and all proposed resources before running `terraform apply`.

6. After the cluster and registry exist, run `./deploy/azure/deploy-apps.sh` from the repository root with a private `.env` file. The script verifies that Azure CLI is set to the same subscription, gets AKS credentials, builds and pushes uniquely tagged images to ACR, applies the existing Kubernetes manifests, and waits for six workloads.

## Exposure and cleanup

The deployment script leaves the business Services as `ClusterIP`. This Terraform does **not** create a public application URL, ingress controller, DNS record, or TLS certificate. Hetzner remains the public endpoint at `https://vidacruz.adrenocromo.com`. If Azure is later selected as the public host, add and validate a TLS ingress and DNS configuration before exposing the APIs.

`terraform destroy` removes the Azure resource group resources managed by this configuration, including the AKS cluster, ACR images, and persistent application data. Back up any data first. There is no Azure destroy script because no Azure resources were created by this project.
