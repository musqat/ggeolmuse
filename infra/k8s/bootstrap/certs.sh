#!/usr/bin/env bash
# 컨트롤 플레인 인증서 남은 날 보기 · 갱신 · ec2-user 의 kubeconfig 다시 복사(사용: sudo certs.sh check|renew|kubeconfig)
set -euo pipefail

kube=/etc/kubernetes

# ec2-user 의 kubectl 설정(admin.conf 가 새로 만들어진 뒤)
copy_kubeconfig() {
  if id ec2-user >/dev/null 2>&1; then
    install -d -o ec2-user -g ec2-user /home/ec2-user/.kube
    install -m 600 -o ec2-user -g ec2-user "$kube/admin.conf" /home/ec2-user/.kube/config
  fi
}

# 떠 있는 컨트롤 플레인 컨테이너 수
running() { crictl ps -q --label io.kubernetes.pod.namespace=kube-system --name '^(etcd|kube-apiserver|kube-controller-manager|kube-scheduler)$' | wc -l; }

wait_running() {
  local want="$1"
  for _ in $(seq 1 60); do
    [ "$(running)" -eq "$want" ] && return 0
    sleep 2
  done
  echo "컨트롤 플레인 컨테이너 $(running)개($want개여야 함)" >&2
  return 1
}

# 매니페스트를 되돌림(중간에 실패해도 컨트롤 플레인이 다시 뜸)
restore() { mv "$held"/*.yaml "$kube/manifests/" 2>/dev/null || true; rmdir "$held" 2>/dev/null || true; }

case "${1:-}" in
  check)
    kubeadm certs check-expiration
    ;;
  renew)
    backup="/root/kube-certs-$(date +%Y%m%d%H%M%S)"
    install -d -m 700 "$backup"
    cp -a "$kube/pki" "$kube"/*.conf "$backup/"
    echo "이전 인증서: $backup"
    kubeadm certs renew all
    # 정적 파드가 새 인증서를 읽게 매니페스트를 뺐다가 되돌림
    held="$(mktemp -d "$kube/manifests-held.XXXXXX")"
    trap restore EXIT
    mv "$kube"/manifests/*.yaml "$held/"
    wait_running 0
    restore
    trap - EXIT
    wait_running 4
    copy_kubeconfig
    kubeadm certs check-expiration
    ;;
  kubeconfig)
    copy_kubeconfig
    ;;
  *)
    echo "사용: $0 check|renew|kubeconfig" >&2
    exit 2
    ;;
esac
