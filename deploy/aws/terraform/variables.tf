variable "aws_account_id" {
  description = "Expected 12-digit account ID. Terraform refuses to operate against a different AWS account."
  type        = string

  validation {
    condition     = can(regex("^[0-9]{12}$", var.aws_account_id))
    error_message = "aws_account_id must be the expected 12-digit AWS account ID."
  }
}

variable "aws_region" {
  description = "AWS region for the temporary EKS environment."
  type        = string
  default     = "us-east-2"
}

variable "cluster_name" {
  description = "Name used for the EKS cluster and its tagged network resources."
  type        = string
  default     = "vidacruz-eks"
}

variable "kubernetes_version" {
  description = "EKS Kubernetes minor version; confirm availability in the selected region before apply."
  type        = string
  default     = "1.36"
}

variable "admin_cidr" {
  description = "Public IPv4 CIDR allowed to reach the Kubernetes API, normally the operator IP with /32."
  type        = string

  validation {
    condition     = can(regex("^([0-9]{1,3}\\.){3}[0-9]{1,3}/32$", var.admin_cidr)) && can(cidrhost(var.admin_cidr, 0))
    error_message = "Set admin_cidr to one valid public IPv4 address with /32. Do not expose the Kubernetes API to a network range or the entire internet."
  }
}

variable "node_instance_type" {
  description = "Single-node development capacity. m7i-flex.large provides 2 vCPU and 8 GiB RAM."
  type        = string
  default     = "m7i-flex.large"
}

variable "node_disk_gib" {
  description = "Encrypted root EBS volume size for the single EKS worker."
  type        = number
  default     = 30

  validation {
    condition     = var.node_disk_gib >= 20 && var.node_disk_gib <= 100
    error_message = "node_disk_gib must be between 20 and 100 GiB for this development environment."
  }
}

variable "tags" {
  description = "Additional tags for cost and ownership tracking."
  type        = map(string)
  default     = {}
}
