#!/usr/bin/env bash
# 노드 스크립트 테스트(컨트롤 플레인 설정 렌더 · 노드 준비 · 부품 설치의 고정 값, 노드 밖에서 돎)
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
fail=0
check() { if eval "$2"; then echo "ok    $1"; else echo "FAIL  $1"; fail=1; fi; }

# 컨트롤 플레인 설정 렌더(주석 안의 자리표시자 설명은 남아도 됨, out 은 check 의 eval 이 읽음)
# shellcheck disable=SC2034
if ! out="$(bash "$here/control-plane.sh" --render 10.0.0.1)"; then echo "FAIL  렌더 실패"; fail=1; fi
check "렌더가 남은 자리표시자 없이 끝남" '! grep -v "^[[:space:]]*#" <<<"$out" | grep -q "\${"'
check "API 서버 주소가 들어감" 'grep -q "10.0.0.1" <<<"$out"'
check "파드 대역이 versions.env 값" 'grep -q "10.42.0.0/16" <<<"$out"'
check "노드가 꺼질 때 kubelet 이 파드를 60초 안에 정리(중요 파드 몫 20초)" \
  'grep -q "^shutdownGracePeriod: 60s$" <<<"$out" && grep -q "^shutdownGracePeriodCriticalPods: 20s$" <<<"$out"'
check "끝난 파드는 10개를 넘으면 오래된 것부터 지움" \
  'grep -A1 "name: terminated-pod-gc-threshold" <<<"$out" | grep -q "value: \"10\""'

# 노드 준비 · 부품 설치
check "helm 버전 고정" 'grep -q "^HELM_VERSION=v" "$here/../versions.env" && grep -q "HELM_VERSION" "$here/node-prep.sh"'
check "helm 받은 파일의 체크섬 확인" 'grep -q "sha256sum -c" "$here/node-prep.sh"'
check "sudo kubectl 줄임말 k" 'grep -q "/usr/local/bin/k" "$here/control-plane.sh"'
check "grafana-admin 은 없을 때만 만듦" 'grep -q "get secret grafana-admin" "$here/addons.sh"'
check "kind 의 Envoy Gateway 컨트롤러는 둘을 워커마다 하나씩, 비울 때 하나는 남김" \
  'grep -q "envoy-gateway-values.yaml" "$here/addons.sh" &&
   grep -q "^  replicas: 2" "$here/envoy-gateway-values.yaml" &&
   grep -q "minAvailable: 1" "$here/envoy-gateway-values.yaml" &&
   grep -q "topologyKey: kubernetes.io/hostname" "$here/envoy-gateway-values.yaml"'
check "EC2 이름표로 노드 레이블" 'grep -q "node-labels=ggeolmuse.io/node=" "$here/node-prep.sh"'

# 인스턴스 메타데이터(노드 역할 자격) 차단은 클러스터 전체, External Secrets · kube-system(EBS CSI) · db-backup 만 예외(imds 는 check 의 eval 이 읽음)
# shellcheck disable=SC2034
imds="$here/../addons/imds-deny.yaml"
check "IMDS 차단 정책이 앞 tier 에서 169.254.169.254 를 막고 나머지는 다음 tier 로" \
  'grep -q "^  name: security$" "$imds" && grep -q "169.254.169.254/32" "$imds" && grep -q "action: Pass" "$imds"'
check "IMDS 예외 네임스페이스는 external-secrets · kube-system 둘뿐" \
  'grep -q "namespaceSelector: projectcalico.org/name not in {\"external-secrets\", \"kube-system\"}$" "$imds"'
check "앱의 db-backup(노드 역할로 S3 에 올림)만 IMDS 차단에서 빠짐" \
  'grep -q "^  selector: app != .db-backup.$" "$imds"'
check "Calico 가 준비된 뒤 IMDS 차단을 적용" \
  'awk "/tigerastatus\/calico/{c=NR} /imds-deny.yaml/{i=NR} END{exit !(c && i > c)}" "$here/addons.sh"'
check "Calico 오퍼레이터는 매니페스트 적용 뒤 컨트롤 플레인 노드에만" \
  'awk "/tigera-operator.yaml/{o=NR} /patch deployment tigera-operator/{p=NR} END{exit !(o && p > o)}" "$here/addons.sh" &&
   grep -q "\"nodeSelector\":{\"node-role.kubernetes.io/control-plane\":\"\"}" "$here/addons.sh"'

# 클러스터 다시 만들기 · 올리기 · 인증서(가짜 kubectl 등으로, 사본에서)
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/k8s/bootstrap" "$work/bin" "$work/etc"
cp "$here"/*.sh "$work/k8s/bootstrap/"
echo 'KUBERNETES_VERSION=1.36.2' > "$work/k8s/versions.env"
fake() { printf '#!/usr/bin/env bash\n%s\n' "$2" > "$1"; chmod +x "$1"; }
fake "$work/k8s/bootstrap/control-plane.sh" 'echo init >> "$WORK/calls"'
fake "$work/k8s/bootstrap/addons.sh" 'echo "addons $1" >> "$WORK/calls"'
fake "$work/bin/kubeadm" 'echo "kubeadm $*" >> "$WORK/calls"'
fake "$work/bin/dnf" 'echo "dnf $*" >> "$WORK/calls"'
fake "$work/bin/systemctl" 'echo "systemctl $*" >> "$WORK/calls"'
fake "$work/bin/kubelet" 'echo "Kubernetes v$KUBELET"'
# 노드는 두 번째 물음에, 앱은 세 번째 물음에 다 갖춰짐
fake "$work/bin/kubectl" 'case "$*" in
  *"get nodes --no-headers"*) echo n >> "$WORK/n"; echo cp; echo a; [ "$(wc -l < "$WORK/n")" -lt 2 ] || echo b ;;
  *"get applications"*) echo a >> "$WORK/a"; case "$(wc -l < "$WORK/a")" in
    1) echo "loki Synced Healthy" ;;
    2) echo "loki Synced Healthy"; echo "ggeolmuse Synced Progressing" ;;
    *) echo "loki Synced Healthy"; echo "ggeolmuse Synced Healthy" ;; esac ;;
  *readyz*) [ -z "${API_DOWN:-}" ] ;;
  *version*) printf "clientVersion:\n  gitVersion: v9.9.9\nserverVersion:\n  gitVersion: v%s\n" "$SERVER" ;;
esac'
fake "$work/k8s/bootstrap/kube-repo.sh" 'echo repo >> "$WORK/calls"'
fake "$work/k8s/bootstrap/certs.sh" 'echo "certs $1" >> "$WORK/calls"'
run() { : > "$work/calls"; env WORK="$work" PATH="$work/bin:$PATH" "$@" > "$work/out" 2>&1; }
calls() { paste -sd'|' "$work/calls"; }
refuse() { if run "${@:2}"; then echo "FAIL  $1"; fail=1; else check "$1" '[ ! -s "$work/calls" ]'; fi; }

run ADMIN_CONF="$work/etc/admin.conf" REBUILD_LOG="$work/log" POLL_SECONDS=0 bash "$work/k8s/bootstrap/rebuild.sh" 2
check "다시 만들기는 init → 워커 둘 → 부품 → 앱 순서로 끝나고 단계마다 시간을 남김" \
  '[ "$(calls)" = "init|addons aws" ] && [ "$(wc -l < "$work/n")" = 2 ] && [ "$(wc -l < "$work/a")" = 3 ] && [ "$(wc -l < "$work/log")" = 4 ]'
touch "$work/etc/admin.conf"
run ADMIN_CONF="$work/etc/admin.conf" REBUILD_LOG="$work/log" POLL_SECONDS=0 bash "$work/k8s/bootstrap/rebuild.sh" 2
check "이미 init 된 컨트롤 플레인은 다시 init 하지 않고 join 명령만" \
  '[ "$(calls)" = "kubeadm token create --ttl 1h --print-join-command|addons aws" ]'
refuse "API 서버가 답하지 않는 중간 실패는 아무것도 하지 않고 멈춤" \
  API_DOWN=1 ADMIN_CONF="$work/etc/admin.conf" REBUILD_LOG="$work/log" POLL_SECONDS=0 bash "$work/k8s/bootstrap/rebuild.sh" 2
check "중간 실패는 되돌리는 명령을 보임" 'grep -q "kubeadm reset -f" "$work/out"'

up="$work/k8s/bootstrap/upgrade.sh"
run KUBELET=1.35.8 SERVER=1.35.8 bash "$up" control-plane
check "컨트롤 플레인 올리기는 kubeadm → apply → kubelet 순서" \
  '[ "$(calls)" = "repo|dnf install -y kubeadm-1.36.2 --disableexcludes=kubernetes|kubeadm upgrade apply v1.36.2 --yes|certs kubeconfig|dnf install -y kubelet-1.36.2 kubectl-1.36.2 --disableexcludes=kubernetes|systemctl daemon-reload|systemctl restart kubelet" ]'
run KUBELET=1.35.8 SERVER=1.36.2 bash "$up" worker
check "워커 올리기는 upgrade node 로" 'grep -q "^kubeadm upgrade node$" "$work/calls" && ! grep -q apply "$work/calls"'
refuse "컨트롤 플레인보다 워커를 먼저 올리지 않음" KUBELET=1.35.8 SERVER=1.35.8 bash "$up" worker
refuse "마이너를 건너뛰지 않음" KUBELET=1.34.1 SERVER=1.34.1 bash "$up" control-plane
refuse "낮은 버전으로 내리지 않음" KUBELET=1.36.3 SERVER=1.36.3 bash "$up" control-plane
run KUBELET=1.36.2 SERVER=1.36.2 bash "$up" worker
check "이미 그 버전이면 아무것도 하지 않음" '[ ! -s "$work/calls" ]'

exit "$fail"
