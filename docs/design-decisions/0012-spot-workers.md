# 설계 결정 0012 — 워커 둘을 종류가 다른 스팟으로 둔다

기록 2026-11-30 · 상태 채택

## 일반적인 방식

워커는 온디맨드로 두거나, 스팟을 쓰면 오토스케일링 그룹에 여러 종류를 섞고 온디맨드 몇 대를 바닥으로 둔다. 회수 예고를 받으면
노드를 비우는 처리기를 함께 띄운다.

![워커 — 일반적인 방식과 이 프로젝트](images/0012-spot-workers.svg)

## 이 프로젝트

워커 두 대가 모두 스팟이다. 오토스케일링 그룹 없이 인스턴스 하나씩이다.

| 워커 | 종류 | CPU |
|---|---|---|
| worker-a | r5a.large(2 vCPU · 16GiB) | AMD |
| worker-b | r5.large(2 vCPU · 16GiB) | Intel |

- 유지 요청(persistent) + 회수 때 멈춤(stop)이다. 회수되면 멈췄다가 용량이 돌아오면 같은 인스턴스로 다시 뜬다
- 인스턴스 ID · 노드 이름 · 루트 디스크가 그대로라 평일 스케줄이 노드마다 켜고 끄고, kubeadm join 은 처음 한 번이다
- 상태 없는 앱은 레플리카 둘을 워커마다 하나씩 둔다. 한 대만 남아도 지금 실사용이 들어가는 크기다
- 노드 켜짐 · 꺼짐 · 회수 2분 전 예고를 노드 이름과 함께 슬랙에 보낸다

## 이유

비용이다. 11-25 서울 2c 에서 두 대 합이 시간당 $0.0926 였다. 종류를 AMD · Intel 로 섞은 것은 한 종류의 용량이 모자랄 때 둘이 같이
회수되지 않게 하려는 것이다. 오토스케일링 그룹은 회수 뒤 새 인스턴스를 만들어 매번 join 해야 하고, 평일 스케줄 · 노드 이름 · 알림이
인스턴스 ID 를 따라가지 못한다.

## 트레이드오프

- 회수가 잦다. 11-26 하루에 worker-a 가 세 번 멈췄다
- 켤 때 용량이 없으면 그 워커는 켜지지 않는다. 노드마다 스케줄이 따로라 나머지는 켜진다
- 한 대짜리 StatefulSet(Kafka · ZooKeeper · Prometheus · Alertmanager)은 회수된 워커에 있었으면 그 워커가 돌아올 때까지 멈춘다. 응답 없는
  노드의 파드가 지워진 것으로 확인되지 않아 새로 만들지 않는다. Redis 같은 한 대짜리 Deployment 는 1분 뒤 남은 워커에서 다시 뜬다
- 멈춘 워커에 있던 레플리카는 그 워커가 돌아올 때까지 기다린다. 그동안 남은 워커의 레플리카 하나가 받는다
- 회수 예고는 슬랙 알림뿐이고 노드를 미리 비우지 않는다. 꺼지기 시작하면 kubelet 이 파드를 60초 안에 정리한다

## 온디맨드로 바꾸지 않은 것(2026-12)

워커 하나를 온디맨드로 두고 Kafka · ZooKeeper · Prometheus · Alertmanager · Redis 를 그 노드에 묶는 안을 비용 때문에 닫았다.
r5 계열 온디맨드 한 대가 지금 스팟 두 대 합(시간당 $0.0926)보다 비싸고, 평일 주간만 켜는 학습용 서비스라 회수로 몇 분 멈추는 것을 감수한다.
아래 기준에 걸리면 다시 연다.

## 일반적인 방식으로 바꿀 때

- 회수가 하루 여러 번이거나 두 대가 같이 멈출 때 — 여러 종류를 섞는 스팟 요청(EC2 Fleet · 오토스케일링 그룹, capacity-optimized)이나
  온디맨드 한 대
- 한 대짜리 상태 있는 것을 둘 이상으로 늘릴 때 — 그 몫이 멈추지 않게 온디맨드 바닥을 둔다

## 코드

- 워커: [main.tf](../../infra/terraform/cluster/modules/k8s-cluster/main.tf)(`instance_market_options`) ·
  [variables.tf](../../infra/terraform/cluster/modules/k8s-cluster/variables.tf)(`workers`)
- 분산 규칙: [values.yaml](../../infra/k8s/charts/ggeolmuse/values.yaml)(`topologySpread`) · [_helpers.tpl](../../infra/k8s/charts/ggeolmuse/templates/_helpers.tpl)
- 평일 스케줄: [scheduler.tf](../../infra/terraform/ops/scheduler.tf)
- 꺼질 때 파드 정리: [kubeadm-config.yaml](../../infra/k8s/bootstrap/kubeadm-config.yaml)(`shutdownGracePeriod`)
- 켜짐 · 꺼짐 · 회수 예고 알림: [ec2-stop-alert.tf](../../infra/terraform/ops/ec2-stop-alert.tf)
