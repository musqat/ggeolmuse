# 클러스터 작업 순서

클러스터를 다시 만들기 · 쿠버네티스 올리기 · DB 되살리기 · 인증서 갱신 · 워커 바꾸기. 되돌리지 않고 새로 만드는 이유는
[설계 결정 0010](../../../docs/design-decisions/0010-rebuild-control-plane.md) 에 있다.

- PC — 저장소 폴더의 셸(terraform · aws · kubectl)
- 노드 — `aws ssm start-session --target <인스턴스 ID>` 로 연 셸, 저장소는 `/opt/ggeolmuse`
- 하는 때 — 평일 낮, 작업 동안 사이트가 멈추는 것은 다시 만들기뿐

<br>

## 클러스터 다시 만들기

컨트롤 플레인을 잃었을 때. 새 CA 라 워커도 같이 바꾼다. RDS · Secrets Manager 는 그대로 쓰고, Kafka 의 처리 중 이벤트와 지표 · 로그
이력은 잃는다.

1. PC — 노드 셋을 새로 만든다. plan 의 `must be replaced` 가 노드 셋뿐인지 보고 적용한다

   ```bash
   cd infra/terraform/cluster
   terraform plan -out rebuild.tfplan \
     -replace='module.k8s_cluster.aws_instance.nodes["control-plane"]' \
     -replace='module.k8s_cluster.aws_instance.nodes["worker-a"]' \
     -replace='module.k8s_cluster.aws_instance.nodes["worker-b"]'
   terraform apply rebuild.tfplan
   ```

2. 노드 셋 — 준비가 끝났는지 본다. `status: done` 이 아니면 `/var/log/cloud-init-output.log`

   ```bash
   cloud-init status --long
   ```

3. 컨트롤 플레인 — 클러스터를 세운다. 워커 join 을 기다리는 동안 화면에 나온 `kubeadm join` 줄을 워커마다 `sudo` 로 실행한다

   ```bash
   sudo bash /opt/ggeolmuse/infra/k8s/bootstrap/rebuild.sh 2
   ```

   세션이 끊기거나 중간에 실패하면 같은 명령을 다시 돌린다. 끝난 단계는 건너뛰고, 단계마다 걸린 시간은
   `/var/log/ggeolmuse-rebuild.log` 에 남는다.

4. 클러스터 밖에서 옛 클러스터를 가리키는 것을 바꾼다

   | 무엇 | 바꾸는 법 | 안 바꾸면 |
   |---|---|---|
   | PC 의 kubeconfig | 컨트롤 플레인의 `/etc/kubernetes/admin.conf` 로 새로, 서버 주소는 포트 포워딩 주소 | kubectl 인증 실패 |
   | 운영 terraform 의 `scheduled_instances` | 새 인스턴스 ID 로(변수와 저장소 시크릿 `TERRAFORM_TFVARS` 둘 다), plan · apply | 아침에 켜지지 않고 저녁에 꺼지지 않음 |
   | GitHub 환경 `release` 의 `ARGOCD_TOKEN` | 새 ArgoCD 에서 `argocd account generate-token --account rollout-check` | 릴리스 끝의 반영 확인이 401 |
   | Grafana 관리자 비밀번호 | 새 무작위 값(`monitoring` 의 `grafana-admin` Secret) | 옛 비밀번호로 로그인 실패 |

5. PC — 확인한다

   - `kubectl get nodes` 셋 Ready, `kubectl get pods -A` 에 Pending · CrashLoopBackOff 없음
   - 첫 화면 · 로그인 · 주문 한 건 · 백테스트
   - 워커 하나에 앱이 몰렸으면 `kubectl rollout restart deploy -n default`
   - 아침 자동 확인 워크플로를 손으로 한 번

6. PC — 남은 것을 지운다. 옛 클러스터의 볼륨은 삭제되지 않고 남아 요금이 나간다

   ```bash
   aws ec2 describe-volumes --filters Name=status,Values=available \
     --query 'Volumes[].{id:VolumeId,gb:Size,made:CreateTime,pvc:Tags[?Key==`kubernetes.io/created-for/pvc/name`]|[0].Value}' --output table
   aws ec2 describe-spot-instance-requests --filters Name=state,Values=open,active --output table
   ```

   볼륨은 표의 만든 날짜와 PVC 이름으로 옛것인지 보고 하나씩 지운다. 스팟 요청은 지금 워커 둘만 남아 있어야 한다.

<br>

## 쿠버네티스 올리기

패치는 바로, 마이너는 하나씩. 마이너 하나의 지원 기간은 약 14개월이다. 올리면 컨트롤 플레인 인증서도 1년으로 갱신된다.

1. 마이너면 먼저 본다 — 없어지는 API(릴리스 노트의 Deprecation), Calico · EBS CSI · ArgoCD 가 지원하는 쿠버네티스 버전
2. PR — `versions.env` 의 `KUBERNETES_VERSION` 과 `KIND_NODE_IMAGE` 를 같이. kind 3노드 CI 가 새 버전에서 통과하면 머지한다
3. 노드 셋 — 새 버전 값을 받는다

   ```bash
   sudo git -C /opt/ggeolmuse pull
   ```

4. 컨트롤 플레인 — 3 ~ 5분 걸린다. 떠 있는 앱은 멈추지 않고, API 서버가 그 사이 몇 번 끊긴다

   ```bash
   sudo bash /opt/ggeolmuse/infra/k8s/bootstrap/upgrade.sh control-plane
   ```

5. PC — 워커들이 API 서버에 다시 붙었는지 본다. 끊긴 직후 1분쯤은 워커가 파드 종료 · 생성을 받지 못해 비우기가 멈춘다

   ```bash
   kubectl -n kube-system rollout status ds/kube-proxy --timeout=5m
   ```

6. 워커 한 대씩 — PC 에서 비우고, 워커에서 올리고, PC 에서 다시 받는다. 비우기가 시간 안에 안 끝나면 올리지 않고 남은 파드부터 본다

   ```bash
   kubectl drain <노드> --ignore-daemonsets --delete-emptydir-data --timeout=10m
   ```

   ```bash
   sudo bash /opt/ggeolmuse/infra/k8s/bootstrap/upgrade.sh worker
   ```

   ```bash
   kubectl uncordon <노드>
   kubectl get pods -n default -o wide
   ```

   앱이 모두 준비된 뒤 다음 워커로 간다. Kafka · Redis 가 있던 워커를 비우는 동안은 주문 · 로그인이 잠깐 실패한다.

7. PC — `kubectl rollout restart deploy -n default` 로 두 워커에 다시 나눈다

내리기는 하지 않는다. 컨트롤 플레인 올리기가 실패하면 `kubeadm` 이 매니페스트를 되돌리니 오류를 고치고 다시 돌린다.

<br>

## DB 되살리기

RDS 자동 백업으로 새 인스턴스를 만들거나(2), 월간 덤프를 DB 하나에 넣는다(3). 둘 다 앱을 멈추고 시작한다. 운영에서 해 본 적은 없는 순서다.

1. PC — 앱이 쓰지 않게 ArgoCD 자동 동기화를 끄고 자바 서비스 · chat · Keycloak 을 0 으로 줄인다

   ```bash
   kubectl patch application ggeolmuse-apps ggeolmuse -n argocd --type merge -p '{"spec":{"syncPolicy":{"automated":null}}}'
   kubectl scale deploy -n default --replicas=0 user-service trade-service market-data-service backtest-service chat-service keycloak
   ```

2. 시점 복원 — 원하는 시각의 새 인스턴스를 만든다. 서브넷 그룹 · 보안 그룹 · 파라미터 그룹은 옛 인스턴스와 같게

   ```bash
   aws rds restore-db-instance-to-point-in-time --source-db-instance-identifier <옛 이름> \
     --target-db-instance-identifier <새 이름> --restore-time <UTC 시각> \
     --db-subnet-group-name <서브넷 그룹> --vpc-security-group-ids <보안 그룹> --db-parameter-group-name <파라미터 그룹>
   ```

   뜨면 옛 인스턴스 이름을 바꾸고 새 인스턴스를 옛 이름으로 바꾼다. 주소가 같아져 시크릿은 그대로 둔다

3. 덤프 복원 — S3 에서 받은 덤프를 먼저 로컬에서 확인하고(`tools` 의 `db-check -restore`), 빈 DB 를 만들어 그 서비스 계정으로 넣는다.
   RDS 는 클러스터 안에서만 열려 컨트롤 플레인을 거친 SSM 포트 포워딩으로 붙는다.
   덤프에 소유자 · 권한이 없어 넣은 계정이 테이블 주인이 된다

   ```bash
   pg_restore --no-owner --no-privileges --exit-on-error -h <RDS 주소> -U <서비스 계정> -d <새 DB> <덤프 파일>
   ```

   옛 DB 와 이름을 바꾼다(`ALTER DATABASE ... RENAME TO ...`). 옛 DB 는 확인이 끝날 때까지 지우지 않는다

   거래 DB 만 되돌렸으면 새 체결이 이미 정산된 번호를 다시 쓰지 않게 체결 번호를 올린다. 정산된 번호로 들어온 체결은 잔액에 반영되지 않는다

   ```sql
   -- 사용자 DB
   SELECT max(trade_id) FROM trade_settlements;
   -- 거래 DB, 위에서 나온 값을 넣음
   SELECT setval(pg_get_serial_sequence('trades', 'id'), GREATEST((SELECT max(id) FROM trades), <사용자 DB 의 최대 번호>));
   ```

4. PC — 자동 동기화를 되돌리고(`kubectl apply -f infra/k8s/argocd/root.yaml`) 파드가 다 뜨면 로그인 · 계좌 잔액 · 거래 내역 · 백테스트 기록을 본다

<br>

## 인증서

| 인증서 | 기간 | 갱신 |
|---|---|---|
| API 서버 · etcd · `admin.conf` 등 | 1년(2027-11-22 까지) | 쿠버네티스를 올릴 때 저절로, 1년 안에 안 올리면 아래로 |
| kubelet 클라이언트 | 1년 | kubelet 이 저절로 |
| CA | 10년 | 클러스터를 다시 만들 때 |

컨트롤 플레인에서 남은 날을 보고 갱신한다. 갱신하면 API 서버가 1분 안팎 끊기고 앱은 그대로 돈다. 워커는 그 뒤 1분 안에 다시 붙는다.

```bash
sudo bash /opt/ggeolmuse/infra/k8s/bootstrap/certs.sh check
sudo bash /opt/ggeolmuse/infra/k8s/bootstrap/certs.sh renew
```

PC 의 kubeconfig 도 새 `admin.conf` 로 바꾼다. 옛 파일은 원래 만료일까지만 된다.

<br>

## 워커 바꾸기

종류를 바꾸거나 고장 난 워커를 새로 만들 때. 스팟은 제자리에서 종류를 못 바꿔 새 노드로 바꾼다.

1. PC — `kubectl drain <노드> --ignore-daemonsets --delete-emptydir-data` 뒤 `kubectl delete node <노드>`
2. PC — `infra/terraform/cluster` 에서 그 워커만 `-replace` 로 plan · apply
3. 컨트롤 플레인 — `sudo kubeadm token create --ttl 30m --print-join-command`, 나온 줄을 새 워커에서 `sudo` 로
4. PC — 새 노드가 Ready 되면 `kubectl rollout restart deploy -n default`
5. PC — 운영 terraform 의 `scheduled_instances` 와 `TERRAFORM_TFVARS` 를 새 인스턴스 ID 로
