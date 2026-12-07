# 운영 관측 스택

앱·JVM 지표는 Spring Boot, 서버 자원은 node_exporter, 컨테이너 자원은 cAdvisor가 제공한다. Prometheus는 이를 15초마다 수집하고 30일 보관한다. Alloy는 로그를 가린 뒤 Loki로 보내며, Grafana는 두 저장소를 조회한다.

## 자원 수집

| 수집기 | 제공 지표 | 제한 |
|---|---|---|
| node_exporter v1.13.1 | 서버 CPU·메모리·디스크·네트워크 | 128MiB, CPU 0.25 |
| cAdvisor v0.61.1 | 컨테이너 CPU·메모리와 식별 정보 | 256MiB, CPU 0.25 |

- 운영 대상은 Linux ARM64, Docker 29, cgroup v2다. Windows Docker Desktop에서 실행해도 Windows 전체 자원을 측정하는 것은 아니다.
- node_exporter는 실제 호스트 NIC를 읽기 위해 호스트 네트워크를 사용한다. 수집 주소는 기존 앱 네트워크의 게이트웨이 `172.28.0.1:9100`에만 바인딩한다.
- Prometheus는 이미 앱 네트워크에 연결돼 있다. 이 네트워크의 서브넷·게이트웨이가 바뀌면 Compose의 바인딩 주소와 Prometheus target도 함께 변경해야 한다.
- cAdvisor는 Docker 29의 컨테이너를 식별하기 위해 Docker·containerd 소켓을 사용한다. 소켓의 `:ro` 마운트는 API 호출을 읽기 전용으로 제한하지 않는다.
- cAdvisor는 `container-metrics` 내부 네트워크에만 연결하고 Prometheus만 그 네트워크에 참여한다. 기본 HTTP API는 전체 Docker 라벨을 반환할 수 있으므로 Grafana·Alloy·Loki에서 직접 접근하지 못하게 분리한다. Prometheus와 호스트 자체는 신뢰해야 한다.
- 두 수집기는 추가 capability와 privileged 권한 없이 실행한다. cAdvisor의 OOM 이벤트·프로세스·디스크별 지표는 이번 범위가 아니다.
- 컨테이너 환경변수는 수집하지 않고, 사용자 정의 라벨은 `com.docker.compose.service`만 허용한다. Prometheus에는 이름이 있는 컨테이너의 필요한 지표만 보관한다.

## 운영 실행

운영 서버 `/opt/steam-recommend/observability/production.env`는 권한 600으로 관리한다. 기존 Grafana 비밀번호를 보존하며 로컬용 `local.env`로 덮어쓰지 않는다.

```bash
cd /opt/steam-recommend
docker compose --env-file observability/production.env \
  -f docker-compose.observability.yml config -q
docker compose --env-file observability/production.env \
  -f docker-compose.observability.yml up -d --no-deps node-exporter cadvisor
```

설정 파일 단위 bind mount는 파일 교체 방식에 따라 이전 inode를 계속 읽을 수 있다. Prometheus 설정을 갱신할 때 같은 파일에 내용을 쓰거나 해당 컨테이너를 다시 생성해야 한다. 이번 배포는 내용을 제자리에서 갱신한 뒤 아래 명령으로 재시작 없이 반영했다.

```bash
docker exec sgr-prometheus promtool check config /etc/prometheus/prometheus.yml
docker kill --signal HUP sgr-prometheus
```

Grafana 대시보드 JSON은 디렉터리로 마운트돼 자동으로 다시 읽힌다.

## 서버 방화벽

운영 서버 INPUT 체인은 기본 허용 포트 외 요청을 거절하므로, Docker에서 호스트로 보내는 수집 요청에 별도 허용이 필요하다. 인터넷에 9100번 포트를 개방하지 않는다.

```bash
BRIDGE="br-$(docker network inspect steam-recommend_appnet --format '{{.Id}}' | cut -c1-12)"
sudo iptables -I INPUT 1 -i "$BRIDGE" \
  -s 172.28.0.0/16 -d 172.28.0.1/32 -p tcp --dport 9100 \
  -m comment --comment sgr-node-exporter -j ACCEPT
```

같은 규칙이 있으면 중복 추가하지 않는다. 영구 설정 `/etc/iptables/rules.v4`에도 INPUT의 REJECT보다 앞에 같은 허용 규칙을 넣었다. Docker가 동적으로 만든 체인 전체를 덮어 저장하지 않는다.

- Docker 앱 네트워크를 삭제하고 다시 만들면 브리지 이름이 달라질 수 있다. 실제 브리지 이름과 실행 중·영구 규칙을 함께 갱신한다.
- 규칙 영구 파일의 문법은 검사했지만 운영 서버 재부팅 시험은 하지 않았다.
- 이미 존재하는 공개 8080번 규칙은 이번 변경에 포함하지 않았다. cAdvisor에는 호스트 포트 매핑이 없어 그 규칙으로 cAdvisor가 공개되지는 않는다.

## 확인

Grafana의 `서버·컨테이너 자원` 대시보드(`/d/host-containers`)를 사용한다.

- 수집 대상 상태는 `playalike-node`, `playalike-containers` 모두 1이어야 한다. UP만으로 충분하지 않으므로 실제 CPU·메모리 시계열도 확인한다.
- 컨테이너 CPU 1.0은 코어 하나를 계속 사용하는 양이며, 서버 전체 대비 100%를 뜻하지 않는다.
- 서버 메모리는 `MemAvailable` 기준이고 컨테이너 메모리는 working set이다. JVM 힙과는 다른 수치다.
- 삭제된 GNN을 보려면 실행했던 시간 범위를 선택한다. 컨테이너 선택 목록도 그 구간에 존재했던 시계열에서 만든다.
- 컨테이너 이름의 특수문자는 Prometheus 데이터 소스의 기본 변수 치환으로 처리한다. 일반 `:regex` 포맷으로 덮어쓰면 PromQL 문자열 이스케이프가 달라질 수 있다.
- 같은 이름의 컨테이너를 교체한 직후에는 CPU rate 구간에 이전 ID와 새 ID가 함께 포함돼 잠시 합산될 수 있다.
- 처음 수집을 시작하기 전 지표는 복원되지 않는다. 15초 안에 시작·종료한 짧은 작업은 수집되지 않을 수 있다.
- 파일시스템 가용량은 일반 사용자 기준이므로 `df`의 예약 블록·반올림 방식에 따라 사용률 표시가 조금 다를 수 있다.

## 테스트

추가 Python 패키지 없이 Docker Compose CLI로 실제 설정을 해석한다. 테스트는 컨테이너를 실행하거나 서버 설정을 바꾸지 않는다.

```bash
# backend 폴더에서 실행
python -m unittest discover -s observability -p 'test_*.py' -v
```

## 복구

2026-12-07 운영 반영 전 백업: `/opt/steam-recommend/observability/backups/resources-20261207T035205Z`.

1. 새 수집기 `node-exporter`, `cadvisor`만 중지한다. 앱·DB·Caddy는 내리지 않는다.
2. 백업한 Prometheus 설정을 제자리에서 복원하고 promtool 검사 후 HUP을 보낸다.
3. 새 대시보드와 관측 Compose를 이전 상태로 복원한다. Grafana의 `disableDeletion: true` 때문에 대시보드 파일 삭제만으로 기존 화면이 지워지지는 않는다.
4. 이번에 추가한 INPUT 허용 규칙만 실행 중·영구 설정에서 제거한다. 전체 방화벽을 과거 상태로 일괄 복원하지 않는다.
5. 관측 데이터 볼륨은 삭제하지 않는다. 특히 `down -v`를 사용하지 않는다.
