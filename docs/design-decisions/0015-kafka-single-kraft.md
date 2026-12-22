# 설계 결정 0015 — Kafka 는 브로커와 컨트롤러를 한 대가 맡는다

기록 2026-12-22 · 상태 채택

## 일반적인 방식

KRaft 모드에서 컨트롤러 셋을 따로 두고 브로커를 셋 이상 띄운다. ZooKeeper 를 쓰던 클러스터는 Kafka 3.9 까지 올린 뒤 두 방식을 함께 띄워
메타데이터를 옮기고, 메시지와 소비 위치를 그대로 가져간다.

![Kafka — 일반적인 방식과 이 프로젝트](images/0015-kafka-single-kraft.svg)

## 이 프로젝트

공식 이미지 `apache/kafka` 파드 하나가 브로커와 컨트롤러를 함께 맡는다. ZooKeeper 는 없다.

- 옮길 때 메타데이터를 가져오지 않고 새 클러스터로 시작했다. 토픽 · 계정 · ACL 은 값 파일에서 다시 만든다
- 데이터는 같은 볼륨의 새 폴더(`kraft`)에 둔다. 옛 폴더가 남아 있어 되돌리면 전 상태로 뜬다
- 컨트롤러 리스너는 파드 안(127.0.0.1)에서만 열고 admin 계정으로 인증한다. 이름 없는 접속에는 권한이 없다
- 계정은 데이터 폴더를 포맷할 때 모두 넣는다. 서비스가 토픽 작업보다 먼저 붙어도 인증된다. 바뀐 비밀번호는 동기화마다 토픽 작업이 다시 넣는다

## 이유

ZooKeeper 는 Kafka 4.0 에서 빠져 3.9 가 마지막 줄이다. 쓰던 이미지(7.6.0) 둘에서 이미지 검사 알림이 457건 나왔고, 두 이미지를 새 판으로 올려도
ZooKeeper 몫은 남는다.

새로 시작한 것은 Kafka 에 처리 중인 이벤트만 두기로 했어서다([설계 결정 0010](0010-rebuild-control-plane.md)). 체결 이벤트는 보냈는지를
DB 에 적고, 소비 위치가 없으면 처음부터 읽는다.

## 트레이드오프

- 파드가 멈추면 이벤트가 멈춘다. ZooKeeper 가 있을 때도 브로커는 한 대였다
- 옮기는 순간 Kafka 에 남아 있던 메시지는 새 클러스터로 오지 않는다. 옮기기 전에 소비자 랙 · DLT · 발행 안 된 체결을 0 으로 비운다
- admin 비밀번호는 시크릿만 바꾸면 안 된다. 토픽 작업이 새 비밀번호로 붙는데 브로커는 옛 값을 갖고 있다. 옛 비밀번호로 새 값을 먼저 넣고 시크릿을 바꾼다

## 일반적인 방식으로 바꿀 때

- 파드 하나가 멈춘 몇 분의 지연을 받아들일 수 없을 때 — 컨트롤러 셋 · 브로커 셋과 복제 3
- 워커가 셋 이상이 될 때 — 컨트롤러를 노드마다 하나씩

## 코드

- 브로커: [kafka.yaml](../../infra/k8s/charts/ggeolmuse/templates/infrastructure/kafka.yaml)
- 토픽 · 계정 · ACL: [kafka-topics.yaml](../../infra/k8s/charts/ggeolmuse/templates/infrastructure/kafka-topics.yaml) ·
  [values.yaml](../../infra/k8s/charts/ggeolmuse/values.yaml)(`infrastructure.kafka`)
- 구성 대조: [kafka_kraft_test.go](../../tools/repocheck/kafka_kraft_test.go) · [kafka_acl_test.go](../../tools/repocheck/kafka_acl_test.go)
- 인증 · ACL 확인: [check.sh](../../infra/k8s/kind/check.sh)
