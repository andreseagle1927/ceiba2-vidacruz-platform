path "secret/data/triage-service" {
  capabilities = ["read"]
}
path "secret/data/triage-service/*" {
  capabilities = ["read"]
}
path "secret/data/application" {
  capabilities = ["read"]
}
path "secret/data/application/*" {
  capabilities = ["read"]
}
