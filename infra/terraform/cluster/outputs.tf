output "node_ids" {
  description = "노드 이름 → 인스턴스 ID"
  value       = module.k8s_cluster.node_ids
}

output "node_role_name" {
  description = "노드 역할 이름(운영 terraform 이 이 이름으로 백업 쓰기 정책을 붙임)"
  value       = module.k8s_cluster.node_role_name
}
