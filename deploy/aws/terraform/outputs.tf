output "cluster_name" {
  description = "EKS cluster name for aws eks update-kubeconfig."
  value       = aws_eks_cluster.main.name
}

output "cluster_admin_role_arn" {
  description = "Short-lived assume-role target for kubectl; no persistent access keys are created."
  value       = aws_iam_role.cluster_admin.arn
}

output "aws_region" {
  description = "AWS region containing the temporary cluster."
  value       = var.aws_region
}

output "aws_account_id" {
  description = "Account identity fixed by the provider guard."
  value       = var.aws_account_id
}

output "cluster_endpoint" {
  description = "Private/public EKS control-plane endpoint, restricted to admin_cidr."
  value       = aws_eks_cluster.main.endpoint
}

output "ecr_repository_urls" {
  description = "Immutable ECR repositories for the three application images."
  value       = { for name, repository in aws_ecr_repository.applications : name => repository.repository_url }
}

output "estimated_monthly_control_plane_floor_usd" {
  description = "EKS control-plane standard support alone at $0.10/hour and 730 hours/month; compute and storage are extra."
  value       = 73
}
