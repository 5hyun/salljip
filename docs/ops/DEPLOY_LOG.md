# 배포 로그
- 2026-12-04 14:10 KST: 미니PC에 k3d/kubectl/helm 설치(~/bin), 클러스터 mompyeon + 레지스트리(5050) 생성. 18800/18801 LAN 포트.
- 14:14 bare repo ~/git/mompyeon.git + post-receive 훅, gitd, Secret(8키), ArgoCD 7.7.11 설치, Application 등록.
- 14:16~14:32 첫 빌드 실패 2번: 훅 GIT_DIR 누수 → unset; legacy builder 가 `ADD --chmod` 미지원 → wget. 임시 커밋에 경로가 빠진 문제 수정.
- 14:33 관측 스택 설치(prometheus/loki/tempo/alloy/grafana). alloy 설정 문법 오류 1번 수정.
- 14:43 gitd safe.directory(--system) 수정 후 ArgoCD Synced. 14:45 PostGIS 시드(pg_dump 40.8MB → 11s 복원). 14:48 첫 배포 정상(web/api 200).
- 14:50 k6 기준 측정(캐시 전). HPA 2→3 확장 확인.
