# 운영 런북 · 맘편한 우리집 (미니PC k3d)

## 구성
- 미니PC `<user>@<서버>` (N100 4코어 / 16GB / 98GB). sudo 없음 → 네이티브 k3s 대신 **k3d**(Docker 안의 k3s v1.31) 클러스터 `mompyeon` 1노드.
- 바이너리: `~/bin/{k3d,kubectl,helm}` (`export PATH=$HOME/bin:$PATH`). kube API 는 127.0.0.1:6550 (미니PC 안에서만).
- 포트(LAN 전용, 공유기 포워딩 없음):
  - 3000 → Traefik Ingress: `/` web, `/api` api (LAN에 여는 포트는 이것 하나, 2026-12-06 13000 → 3000)
  - Grafana·레지스트리(5050)·kube API(6550)는 미니PC 안(127.0.0.1)에서만. Grafana 는 `ssh -L 3001:localhost:3001 <user>@<서버> 'kubectl -n observability port-forward svc/grafana 3001:80'` 후 http://localhost:3001
  - 5050 → k3d 로컬 이미지 레지스트리 `k3d-mompyeon-registry.localhost:5050`
- 영구 데이터: `~/k3d-data` (local-path PVC: PostGIS 10Gi, Prometheus 5Gi, Loki 5Gi, Tempo 5Gi). 클러스터를 지워도 남는다.
- 기존 서비스(job-radar-*, salljip-* docker-compose)는 별개. 건드리지 않는다.

| 네임스페이스 | 내용 |
|---|---|
| mompyeon | web×2, api×2~3(HPA CPU 70%), worker×1(APP_ROLE=worker), postgis(StatefulSet), redis(64MB LRU) |
| argocd | ArgoCD(비HA, dex·notifications·appset 끔) |
| gitops | gitd: `~/git` 를 읽기 전용으로 내보내는 git daemon |
| observability | prometheus(7d), loki(7d), tempo(7d), alloy(로그·OTLP), grafana |

## 배포 (GitOps)
```
Mac: bash deploy/k8s/push-minipc.sh [커밋]   # 기본 HEAD
 → 미니PC ~/git/mompyeon.git (main 브랜치) post-receive 훅
 → ~/git/bin/build-deploy.sh: docker build api·web → localhost:5050 push → deploy 브랜치에 values-minipc.yaml 태그 커밋
 → ArgoCD(Application mompyeon, git://gitd…/mompyeon.git @deploy) 60초 안에 감지 → 롤링 배포(maxUnavailable 0)
```
- 빌드 로그: `ls -t ~/git/build-logs/ | head`. 빌드는 flock 으로 한 번에 하나.
- 커밋에 `deploy/k8s` 가 없으면 push-minipc.sh 가 작업 트리의 인프라 파일을 얹은 임시 커밋을 보낸다.
- GitHub 쪽 정식 흐름은 `.github/workflows/ci.yml` (테스트 → GHCR → deploy 브랜치). GitHub 로그인 후 쓰려면 values-minipc.yaml 의 `image.registry` 를 `ghcr.io/5hyun` 으로 바꾸고 ArgoCD repoURL 을 GitHub 로 바꾼다.

## 상태 보기
```
ssh … 'export PATH=$HOME/bin:$PATH; kubectl -n mompyeon get pods; kubectl -n argocd get app mompyeon'
ssh … 'export PATH=$HOME/bin:$PATH; kubectl -n mompyeon top pods; free -m'
```
- ArgoCD 화면: `ssh -L 8080:localhost:8080 …` 후 미니PC에서 `kubectl -n argocd port-forward svc/argocd-server 8080:80` → http://localhost:8080 (admin / `kubectl -n argocd get secret argocd-initial-admin-secret -o jsonpath={.data.password}|base64 -d`)
- Grafana: (위 port-forward) http://localhost:3001 (admin / `kubectl -n observability get secret grafana-admin -o jsonpath={.data.admin-password}|base64 -d`). 대시보드 "맘편한 우리집 · API". 로그는 Explore → Loki `{namespace="mompyeon"}`, 트레이스는 Tempo(서비스 mompyeon-api/worker, 20% 샘플).

## 롤백
- 이전 커밋을 다시 보내면 된다: `bash deploy/k8s/push-minipc.sh <이전커밋>` (이미지가 레지스트리에 남아 있으면 빌드는 캐시로 빠름).
- 급할 때(빌드 없이): 미니PC에서 `cd ~/git/work && git checkout deploy && git reset --hard HEAD~1 && git push -f origin deploy` → ArgoCD 가 이전 태그로 되돌림.

## 비밀값
- Secret `mompyeon/mompyeon-secrets` 는 `deploy/k8s/bootstrap/secrets.sh` 로만 만든다. 값은 레포에 없음.
  - 출처: `~/apps/salljip/.env`(읽기만: MOLIT, VWORLD, SEOUL_OPEN_DATA, NAVER MAP ID), `~/k3d-secrets/extra.env`(600, Mac 에서 받은 REB_API_KEY 등), 생성값(POSTGRES_PASSWORD, ADMIN_TOKEN, SESSION_SECRET — 이미 있으면 유지).
- 키 추가·교체: 미니PC `~/k3d-secrets/extra.env` 에 `ECOS_API_KEY=…` 처럼 넣고 `bash ~/k3d-bootstrap/k8s/bootstrap/secrets.sh` → `kubectl -n mompyeon rollout restart deploy/mompyeon-api deploy/mompyeon-worker`.
- POSTGRES_PASSWORD 는 DB 초기화 때 박히므로 바꾸려면 DB 안에서 `ALTER USER` 도 같이 해야 한다.

## 클러스터 다시 만들기
```
k3d cluster delete mompyeon        # ~/k3d-data, ~/git 은 남는다
k3d cluster create mompyeon --servers 1 --agents 0 --api-port 127.0.0.1:6550 \
  -p "3000:80@loadbalancer" \
  --volume "$HOME/k3d-data:/var/lib/rancher/k3s/storage@server:0" --volume "$HOME/git:/git@server:0" \
  --registry-use k3d-mompyeon-registry.localhost:5050 --k3s-arg "--kubelet-arg=eviction-hard=memory.available<300Mi@server:0"
bash ~/k3d-bootstrap/k8s/bootstrap/install.sh && bash ~/k3d-bootstrap/k8s/bootstrap/observability.sh
```
- PVC 는 새 이름으로 생기므로 예전 `~/k3d-data/pvc-*` 의 데이터를 쓰려면 PV 를 수동으로 다시 묶어야 한다(또는 pg_dump 복원). 부트스트랩 스크립트는 `~/k3d-bootstrap/k8s` 에 복사돼 있다.

## DB
- 처음 데이터는 기존 `salljip-db-1` 에서 `pg_dump -Fc`(읽기만) → PVC 안 파일 → 파드 안 `pg_restore` 로 넣었다(173,972 거래, Flyway V9).
- 백업: `kubectl -n mompyeon exec mompyeon-postgis-0 -- pg_dump -U housing_lab -d housing_lab -Fc > ~/backups/mompyeon-$(date +%F).dump`
- 긴 데이터를 kubectl exec 표준입력으로 흘리면 API 스트림이 끊긴다(실제로 겪음). 큰 파일은 PVC 경로(`~/k3d-data/*postgis-0/`)에 두고 파드 안에서 처리.

## 알려진 함정
- 미니PC Docker 는 legacy builder(buildx 없음): Dockerfile 에 `ADD --chmod` 등 BuildKit 문법 쓰지 말 것.
- 훅 안에서는 GIT_DIR 이 잡혀 있어 build-deploy.sh 첫 줄에서 unset 한다.
- git daemon 은 nobody 로 돌므로 safe.directory 는 `--system` 에 둔다.
- HPA 가 붙은 api 를 0 으로 scale 하면 HPA 가 멈춘다. 다시 `kubectl scale --replicas=2`.


## 2026-12-06 포트 정리
- 사용자 지정: LAN 포트는 13000 하나. serverlb 를 13000:80 + 127.0.0.1:6550 으로 다시 만들고, 레지스트리는 127.0.0.1:5050 으로 다시 만듦(이미지 볼륨 그대로). 예전 컨테이너는 *-old 로 멈춰 둠.

## 2026-12-06 포트 13000 → 3000
- 사용자 지정: 서비스 포트를 3000 으로. 미니PC nginx 의 다른 사이트(3000)는 사용자가 sites-enabled 에서 뺌(설정 파일은 sites-available 에 남음).
- `k3d cluster edit --port-add` 는 안 됨: k3d 가 멈춰 둔 `k3d-mompyeon-serverlb-old` 를 로드밸런서로 잡고 다시 켜다 6550 충돌로 실패한다(지금 쓰는 serverlb 는 그대로라 피해 없음).
- 대신 손으로 다시 만듦: 지금 serverlb 를 `docker commit` → `k3d-mompyeon-serverlb:port3000` 이미지, 옛 컨테이너는 `k3d-mompyeon-serverlb-13000` 으로 이름 바꿔 멈춰 둠, 같은 네트워크·IP(172.21.0.4)·볼륨·재시작 정책으로 `-p 3000:80 -p 127.0.0.1:6550:6443` 새로 띄움.
  - 되돌리기: `docker rm -f k3d-mompyeon-serverlb && docker rename k3d-mompyeon-serverlb-13000 k3d-mompyeon-serverlb && docker start k3d-mompyeon-serverlb`
- 공개 주소도 3000 으로: `~/k3d-secrets/build.env`(PUBLIC_SITE_URL, 웹 빌드에 박힘), `~/k3d-secrets/extra.env`(PUBLIC_BASE_URL) 수정(원본 `*.bak-13000`) → secrets.sh → api·worker 재시작 → 웹은 다시 빌드·배포.

## 브랜치 (2026-12-06~)
- `develop`: 평소 작업. GitHub push 하면 CI 테스트만.
- `main`: 배포용. develop 을 main 에 합친 뒤 `bash deploy/k8s/push-minipc.sh`(기본 main) → 미니PC 빌드·롤링. GitHub push 하면 CI 테스트 + GHCR 이미지.
- 미니PC bare repo 의 `deploy` 브랜치는 빌드 훅이 만드는 내부용(ArgoCD 가 봄). GitHub 에는 없다.
