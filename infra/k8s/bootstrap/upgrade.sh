#!/usr/bin/env bash
# 노드 하나를 versions.env 의 쿠버네티스 버전으로 올림(컨트롤 플레인 먼저, 워커는 비운 뒤 한 대씩, 사용: sudo upgrade.sh control-plane|worker)
set -euo pipefail

role="${1:-}"
case "$role" in
  control-plane|worker) ;;
  *) echo "사용: $0 control-plane|worker" >&2; exit 2 ;;
esac

here="$(cd "$(dirname "$0")" && pwd)"
set -a; . "$here/../versions.env"; set +a
target="$KUBERNETES_VERSION"

number() { awk -F. '{ printf "%d%03d%03d", $1, $2, $3 }' <<<"${1#v}"; }
minor() { cut -d. -f2 <<<"$1"; }

now="$(kubelet --version | awk '{print $2}')"
now="${now#v}"
# API 서버 버전(노드 자격으로 읽음)
server="$(kubectl --kubeconfig /etc/kubernetes/kubelet.conf version -o yaml | awk '/^serverVersion:/ { s = 1 } s && $1 == "gitVersion:" { print $2 }')"
server="${server#v}"
[ -n "$server" ] || { echo "API 서버 버전을 못 읽음" >&2; exit 1; }
echo "kubelet $now · API 서버 $server → $target"

if [ "$(number "$target")" -lt "$(number "$now")" ]; then
  echo "내리기는 하지 않음" >&2; exit 1
fi
if [ $(($(minor "$target") - $(minor "$server"))) -gt 1 ]; then
  echo "마이너는 한 번에 하나씩" >&2; exit 1
fi
if [ "$role" = worker ] && [ "$(number "$server")" -lt "$(number "$target")" ]; then
  echo "컨트롤 플레인을 먼저 올림" >&2; exit 1
fi
if [ "$now" = "$target" ] && [ "$server" = "$target" ]; then
  echo "이미 $target"; exit 0
fi

bash "$here/kube-repo.sh"
dnf install -y "kubeadm-$target" --disableexcludes=kubernetes
if [ "$role" = control-plane ]; then
  # 인증서도 이때 1년으로 갱신됨
  kubeadm upgrade apply "v$target" --yes
  bash "$here/certs.sh" kubeconfig
else
  kubeadm upgrade node
fi
dnf install -y "kubelet-$target" "kubectl-$target" --disableexcludes=kubernetes
systemctl daemon-reload
systemctl restart kubelet
echo "올림 끝: $(kubelet --version)"
