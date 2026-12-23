locals {
  project_name   = "vidacruz-${var.name_suffix}"
  resource_group = "${local.project_name}-rg"
  common_tags = merge(var.tags, {
    Application = "VidaCruz"
    Environment = "development"
    ManagedBy   = "Terraform"
  })
}

resource "azurerm_resource_group" "main" {
  name     = local.resource_group
  location = var.location
  tags     = local.common_tags
}

resource "azurerm_container_registry" "main" {
  name                = "vidacruz${var.name_suffix}"
  resource_group_name = azurerm_resource_group.main.name
  location            = azurerm_resource_group.main.location
  sku                 = "Basic"
  admin_enabled       = false
  tags                = local.common_tags
}

resource "azurerm_kubernetes_cluster" "main" {
  name                = "${local.project_name}-aks"
  location            = azurerm_resource_group.main.location
  resource_group_name = azurerm_resource_group.main.name
  dns_prefix          = "${local.project_name}-dns"
  kubernetes_version  = var.kubernetes_version
  sku_tier            = "Free"

  default_node_pool {
    name                 = "system"
    vm_size              = var.node_vm_size
    node_count           = 1
    type                 = "VirtualMachineScaleSets"
    os_disk_type         = "Managed"
    os_disk_size_gb      = 64
    auto_scaling_enabled = false
    max_pods             = 30
  }

  linux_profile {
    admin_username = "azureuser"

    ssh_key {
      key_data = trimspace(var.ssh_public_key)
    }
  }

  identity {
    type = "SystemAssigned"
  }

  azure_active_directory_role_based_access_control {
    tenant_id              = data.azurerm_client_config.current.tenant_id
    azure_rbac_enabled     = true
    admin_group_object_ids = var.kubernetes_admin_group_object_ids
  }

  local_account_disabled = true

  api_server_access_profile {
    authorized_ip_ranges = var.api_server_authorized_ip_ranges
  }

  network_profile {
    network_plugin      = "azure"
    network_plugin_mode = "overlay"
    load_balancer_sku   = "standard"
    outbound_type       = "loadBalancer"
    service_cidr        = "10.240.0.0/16"
    dns_service_ip      = "10.240.0.10"
    pod_cidr            = "192.168.0.0/16"
  }

  storage_profile {
    disk_driver_enabled         = true
    file_driver_enabled         = true
    snapshot_controller_enabled = true
  }

  oidc_issuer_enabled       = true
  workload_identity_enabled = true

  tags = local.common_tags

}

resource "azurerm_role_assignment" "aks_acr_pull" {
  scope                = azurerm_container_registry.main.id
  role_definition_name = "AcrPull"
  principal_id         = azurerm_kubernetes_cluster.main.kubelet_identity[0].object_id
  principal_type       = "ServicePrincipal"
}
