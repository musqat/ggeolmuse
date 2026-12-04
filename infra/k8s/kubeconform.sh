#!/usr/bin/env bash
# 렌더한 매니페스트를 쿠버네티스 스키마 · CRD 스키마로 검사(사용: bash infra/k8s/kubeconform.sh <매니페스트 파일...>, Go 필요)
# 스키마 저장소는 커밋 고정, 쿠버네티스 버전은 versions.env
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
. "$here/versions.env"

[ $# -gt 0 ] || { echo "사용: $0 <매니페스트 파일...>" >&2; exit 2; }
files=()
for f in "$@"; do
  files+=("$(cd "$(dirname "$f")" && pwd)/$(basename "$f")")
done

k8s_schemas=2bfaff3898a7a4fa4e4760da3d2656211c9b4c71
crd_schemas=89c736bdde38b5fecd0f8436ec5f3aa3679a3b86

cd "$root/tools"
# Calico 의 crd.projectcalico.org 자원은 스키마 저장소에 없어 건너뜀(addons/imds-deny.yaml 은 bootstrap_test.sh 가 봄)
go tool kubeconform -strict -summary -output text \
  -kubernetes-version "$KUBERNETES_VERSION" \
  -skip crd.projectcalico.org/v1/Tier,crd.projectcalico.org/v1/GlobalNetworkPolicy \
  -schema-location "https://raw.githubusercontent.com/yannh/kubernetes-json-schema/$k8s_schemas/{{.NormalizedKubernetesVersion}}-standalone{{.StrictSuffix}}/{{.ResourceKind}}{{.KindSuffix}}.json" \
  -schema-location "https://raw.githubusercontent.com/datreeio/CRDs-catalog/$crd_schemas/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}.json" \
  "${files[@]}"
