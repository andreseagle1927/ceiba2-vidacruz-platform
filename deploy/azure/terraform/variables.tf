variable "subscription_id" {
  description = "Azure subscription ID. Set this only after az login and az account set select the intended subscription."
  type        = string

  validation {
    condition     = can(regex("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$", var.subscription_id))
    error_message = "subscription_id must be a UUID for the intended Azure subscription."
  }
}

variable "location" {
  description = "Azure region for the resource group, ACR, and AKS. Check subscription eligibility and VM quota in this region before apply."
  type        = string
  default     = "eastus2"
}

variable "name_suffix" {
  description = "Globally unique lowercase alphanumeric suffix used in the ACR name and project resource names."
  type        = string

  validation {
    condition     = can(regex("^[a-z0-9]{5,12}$", var.name_suffix))
    error_message = "name_suffix must contain 5 to 12 lowercase letters or digits."
  }
}

variable "kubernetes_version" {
  description = "AKS Kubernetes version. Confirm this version is supported in the selected region before apply."
  type        = string
  default     = "1.36"
}

variable "node_vm_size" {
  description = "Single-node development size. Size and quota availability vary by subscription and region."
  type        = string
  default     = "Standard_D2s_v5"
}

variable "api_server_authorized_ip_ranges" {
  description = "Public IPv4 CIDRs allowed to reach the AKS API. Use the operator egress address with /32; do not use 0.0.0.0/0."
  type        = list(string)

  validation {
    condition     = length(var.api_server_authorized_ip_ranges) > 0 && alltrue([for cidr in var.api_server_authorized_ip_ranges : can(regex("^([0-9]{1,3}\\.){3}[0-9]{1,3}/32$", cidr)) && can(cidrhost(cidr, 0))])
    error_message = "Provide one or more valid single-IPv4-address /32 CIDRs for the public AKS API."
  }
}

variable "kubernetes_admin_group_object_ids" {
  description = "Microsoft Entra security group object IDs that need AKS cluster-admin permissions. Add the intended operator to this group."
  type        = list(string)

  validation {
    condition     = length(var.kubernetes_admin_group_object_ids) > 0 && alltrue([for object_id in var.kubernetes_admin_group_object_ids : can(regex("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$", object_id))])
    error_message = "Provide at least one valid Microsoft Entra group object ID for AKS administration."
  }
}

variable "ssh_public_key" {
  description = "Public SSH key used for Linux AKS nodes. Never supply a private key."
  type        = string

  validation {
    condition     = can(regex("^(ssh-ed25519|ssh-rsa|ecdsa-sha2-nistp(256|384|521)) [A-Za-z0-9+/]+={0,3}( .*)?$", trimspace(var.ssh_public_key)))
    error_message = "ssh_public_key must be an OpenSSH public key (ssh-ed25519, ssh-rsa, or ecdsa-sha2-nistp*)."
  }
}

variable "tags" {
  description = "Additional Azure resource tags for ownership and cost tracking."
  type        = map(string)
  default     = {}
}
