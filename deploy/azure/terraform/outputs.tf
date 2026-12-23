output "resource_group_name" {
  description = "Resource group holding the development AKS and ACR resources."
  value       = azurerm_resource_group.main.name
}

output "subscription_id" {
  description = "Azure subscription Terraform is configured to use."
  value       = var.subscription_id
}

output "aks_cluster_name" {
  description = "AKS cluster name for az aks get-credentials."
  value       = azurerm_kubernetes_cluster.main.name
}

output "aks_location" {
  description = "Azure region selected for the cluster."
  value       = azurerm_kubernetes_cluster.main.location
}

output "acr_name" {
  description = "Azure Container Registry name."
  value       = azurerm_container_registry.main.name
}

output "acr_login_server" {
  description = "ACR endpoint for image tags and pushes."
  value       = azurerm_container_registry.main.login_server
}
