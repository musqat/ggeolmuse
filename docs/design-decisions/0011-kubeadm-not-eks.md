# 설계 결정 0011 — 컨트롤 플레인을 EKS 대신 kubeadm 으로 직접 둔다

기록 2026-11-30 · 상태 채택

## 일반적인 방식

AWS 에서 쿠버네티스를 쓰면 EKS 를 둔다. 컨트롤 플레인(API 서버 · etcd)은 AWS 가 여러 AZ 에 두고, 올리기 · 인증서 · etcd 백업도
AWS 가 맡는다. 클러스터가 있는 동안 시간당 요금이 붙는다.

![컨트롤 플레인 — 일반적인 방식과 이 프로젝트](images/0011-kubeadm-not-eks.svg)

## 이 프로젝트

EC2 세 대에 kubeadm 으로 클러스터를 직접 만든다.

| 노드 | 종류 | 구매 |
|---|---|---|
| 컨트롤 플레인 | t3a.medium(4GiB) | 온디맨드 |
| worker-a | r5a.large(16GiB) | 스팟([설계 결정 0012](0012-spot-workers.md)) |
| worker-b | r5.large(16GiB) | 스팟 |

- 노드 준비 · kubeadm 시작은 리포의 스크립트, 클러스터 부품(Calico · EBS CSI · External Secrets · ArgoCD)은 `addons.sh` 가
  `versions.env` 의 버전으로 깐다. metrics-server 는 ArgoCD 가 맞춘다
- 컨트롤 플레인에는 앱을 올리지 않는다
- 노드 셋은 평일 07 ~ 19시에만 켠다([설계 결정 0008](0008-weekday-hours.md))

## 이유

비용이다. EKS 컨트롤 플레인 요금은 시간당 $0.10 이고 클러스터를 꺼 둘 수 없어 한 달 약 $73 이다. kubeadm 컨트롤 플레인은 켜 둔
시간만 내서 평일 가동(한 달 264시간) 기준 $12 안팎이다. 꺼 두는 밤 · 주말에는 컨트롤 플레인 몫이 들지 않는다.

## 트레이드오프

- 컨트롤 플레인이 한 대다. 멈추면 떠 있는 파드는 계속 돌지만 배포 · 스케줄링 · 자동 복구가 멈춘다
- 쿠버네티스 올리기와 인증서 갱신을 직접 한다. kubeadm 인증서는 1년짜리라 그 안에 올리거나 갱신한다
- etcd 를 백업하지 않는다. 컨트롤 플레인을 잃으면 새로 만든다([설계 결정 0010](0010-rebuild-control-plane.md))
- 부품 버전을 직접 고르고 올린다. EKS 애드온이 맡는 몫이다

## 일반적인 방식으로 바꿀 때

- 운영자 말고 실제 사용자가 생겨 24시간 운영할 때 — 꺼 두는 시간이 없으면 요금 차이가 줄고, 컨트롤 플레인 중단이 비용이 된다
- 쿠버네티스 올리기를 제때 하기 어려울 때 — EKS 로 넘기고 부품은 EKS 애드온으로

## 코드

- 노드: [main.tf](../../infra/terraform/cluster/modules/k8s-cluster/main.tf) · [variables.tf](../../infra/terraform/cluster/modules/k8s-cluster/variables.tf)
- kubeadm: [kubeadm-config.yaml](../../infra/k8s/bootstrap/kubeadm-config.yaml) · [control-plane.sh](../../infra/k8s/bootstrap/control-plane.sh) ·
  [node-prep.sh](../../infra/k8s/bootstrap/node-prep.sh)
- 클러스터 부품: [addons.sh](../../infra/k8s/bootstrap/addons.sh) · [versions.env](../../infra/k8s/versions.env)
