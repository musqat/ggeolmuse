#!/usr/bin/env bash
# 클러스터 부품 설치(버전은 versions.env, 다시 돌려도 같은 결과, 사용: addons.sh aws|kind)
set -euo pipefail

profile="${1:-}"
case "$profile" in
  aws|kind) ;;
  *) echo "사용: $0 aws|kind" >&2; exit 2 ;;
esac

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
set -a; . "$here/../versions.env"; set +a

# 이름이 생길 때까지 대기(사용: wait_for <초> <kubectl get 인자...>)
wait_for() {
  local limit="$1"; shift
  local waited=0
  until kubectl get "$@" >/dev/null 2>&1; do
    [ "$waited" -ge "$limit" ] && { echo "시간 초과: $*" >&2; return 1; }
    sleep 5; waited=$((waited + 5))
  done
}

if [ "$profile" = kind ]; then
  helm repo add metrics-server https://kubernetes-sigs.github.io/metrics-server/ --force-update
else
  helm repo add aws-ebs-csi-driver https://kubernetes-sigs.github.io/aws-ebs-csi-driver --force-update
  helm repo add external-secrets https://charts.external-secrets.io --force-update
  helm repo add argo https://argoproj.github.io/argo-helm --force-update
fi
helm repo update

echo "Calico ${CALICO_VERSION}"
calico="https://raw.githubusercontent.com/projectcalico/calico/${CALICO_VERSION}/manifests"
# 파일로 받은 뒤 적용(429 · 5xx 면 다시, 최대 5번)
manifests="$(mktemp -d)"
trap 'rm -rf "$manifests"' EXIT
for name in operator-crds tigera-operator; do
  curl -fsSL --retry 5 -o "$manifests/$name.yaml" "$calico/$name.yaml"
done
kubectl apply --server-side --force-conflicts -f "$manifests/operator-crds.yaml"
kubectl apply --server-side --force-conflicts -f "$manifests/tigera-operator.yaml"
# 오퍼레이터는 컨트롤 플레인에만(모든 테인트를 견뎌 꺼지는 워커에도 다시 배치됨)
kubectl -n tigera-operator patch deployment tigera-operator --type=strategic \
  -p '{"spec":{"template":{"spec":{"nodeSelector":{"node-role.kubernetes.io/control-plane":""}}}}}'
wait_for 300 crd installations.operator.tigera.io
kubectl apply -f "$root/infra/k8s/addons/calico.yaml"
wait_for 600 tigerastatus calico
kubectl wait --for=condition=Available tigerastatus/calico --timeout=10m
kubectl apply -f "$root/infra/k8s/addons/imds-deny.yaml"
kubectl wait --for=condition=Ready nodes --all --timeout=10m

# kind 는 ArgoCD 없이 metrics-server 를 직접 깔고 Envoy Gateway 로 들어옴(AWS 는 ArgoCD 가 metrics-server 를, 앱 차트의 cloudflared 가 Cloudflare Tunnel 을)
if [ "$profile" = kind ]; then
  echo "metrics-server ${METRICS_SERVER_CHART}"
  # kubelet 서빙 인증서가 자체 서명
  helm upgrade --install metrics-server metrics-server/metrics-server --version "$METRICS_SERVER_CHART" \
    -n kube-system --set 'args={--kubelet-insecure-tls}' --wait

  echo "Envoy Gateway ${ENVOY_GATEWAY_VERSION}"
  # Gateway API CRD 를 같이 깖, Envoy 파드 · 노드 포트는 앱 차트의 Gateway 가 정함
  helm upgrade --install eg oci://docker.io/envoyproxy/gateway-helm --version "$ENVOY_GATEWAY_VERSION" \
    -n envoy-gateway-system --create-namespace -f "$here/envoy-gateway-values.yaml" --wait
  kubectl apply -f "$root/infra/k8s/addons/gatewayclass.yaml"
  exit 0
fi

echo "EBS CSI ${AWS_EBS_CSI_CHART}"
helm upgrade --install aws-ebs-csi-driver aws-ebs-csi-driver/aws-ebs-csi-driver --version "$AWS_EBS_CSI_CHART" \
  -n kube-system --wait
kubectl apply -f "$root/infra/k8s/addons/storageclass-gp3.yaml"

echo "External Secrets ${EXTERNAL_SECRETS_CHART}"
helm upgrade --install external-secrets external-secrets/external-secrets --version "$EXTERNAL_SECRETS_CHART" \
  -n external-secrets --create-namespace --wait

echo "ArgoCD ${ARGOCD_CHART}"
helm upgrade --install argocd argo/argo-cd --version "$ARGOCD_CHART" \
  -n argocd --create-namespace -f "$root/infra/k8s/argocd/values-argocd.yaml" --wait

# 앱 차트의 Grafana Ingress 가 들어갈 네임스페이스(모니터링 동기화 전), name 레이블은 NetworkPolicy 선택용
kubectl create namespace monitoring --dry-run=client -o yaml | kubectl apply -f -
kubectl label namespace monitoring name=monitoring --overwrite

# Grafana 관리자 계정(없을 때만 무작위 비밀번호로, 값은 출력하지 않음)
if ! kubectl -n monitoring get secret grafana-admin >/dev/null 2>&1; then
  kubectl -n monitoring create secret generic grafana-admin --from-literal=admin-user=admin \
    --from-literal=admin-password="$(head -c 24 /dev/urandom | base64 | tr -d "/+=")"
fi

# 이후 부품 · 앱 · 모니터링은 ArgoCD 가 infra/k8s/argocd/apps 를 따라 맞춤
kubectl apply -f "$root/infra/k8s/argocd/root.yaml"
