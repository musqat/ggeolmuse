#!/usr/bin/env bash
# versions.env 의 마이너 버전에 맞는 쿠버네티스 dnf 저장소(노드 준비 · 올리기가 같이 씀)
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
set -a; . "$here/../versions.env"; set +a
minor="${KUBERNETES_VERSION%.*}"

cat > /etc/yum.repos.d/kubernetes.repo <<CONF
[kubernetes]
name=Kubernetes
baseurl=https://pkgs.k8s.io/core:/stable:/v${minor}/rpm/
enabled=1
gpgcheck=1
gpgkey=https://pkgs.k8s.io/core:/stable:/v${minor}/rpm/repodata/repomd.xml.key
exclude=kubelet kubeadm kubectl cri-tools kubernetes-cni
CONF
