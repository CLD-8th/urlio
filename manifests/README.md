# urlio-manifests

이 디렉터리는 Urlio를 EKS와 온프레미스(kubeadm) 두 클러스터에 배포하는 GitOps 저장소의 포트폴리오용 사본입니다. 아래 배포·CI 설명은 원본 기준이며, 각 클러스터의 Argo CD는 원본 저장소의 `main`을 읽어 동기화합니다.

## 디렉터리 구조

| 경로 | 내용 |
|---|---|
| `clusters/eks/` | EKS Argo CD Application 목록 (root App of Apps, urlio, ALB Controller, ESO, 모니터링 스택) |
| `clusters/onprem/` | 온프레미스 Argo CD Application 목록 (root, urlio, ESO, metrics-server, local-path-provisioner, 모니터링 스택) |
| `apps/urlio/base/` | 공통 Deployment, Service, PDB, ConfigMap, 이미지 태그 |
| `apps/urlio/overlays/eks/` | EKS 전용 설정 |
| `apps/urlio/overlays/onprem/` | 온프레미스 전용 설정 |
| `apps/urlio/monitoring/` | ServiceMonitor, PrometheusRule, AlertmanagerConfig, Grafana 대시보드 (두 overlay 공통) |
| `platform/eks/`, `platform/onprem/` | 모니터링 스택 values, ExternalSecret, StorageClass |
| `k6/` | 부하·알람·SLO 측정 스크립트 |

각 클러스터의 `root.yaml`은 같은 폴더의 다른 Application을 모두 읽습니다. root만 처음에 한 번 수동으로 적용하고, 나머지는 Argo CD가 자동 동기화합니다(prune, selfHeal).

## 배포 흐름

1. app 저장소 main에 머지되면 CI가 이미지를 ECR에 올립니다.
2. CI가 `apps/urlio/base/kustomization.yaml`의 `newTag`를 커밋 SHA로 바꿔 이 저장소에 커밋합니다.
3. 두 클러스터의 Argo CD가 같은 커밋을 가져가 각자 동기화합니다. 이미지 태그는 base 한 곳에서만 관리합니다.

`newTag`는 CI가 수정하므로 손으로 바꾸지 않습니다. 롤백할 때만 이전 SHA로 되돌리는 커밋을 올립니다.

## overlay 차이

| 항목 | EKS | 온프레미스 |
|---|---|---|
| 트래픽 진입 | TargetGroupBinding으로 ALB 대상 그룹(tg-eks)에 Pod 등록 | NodePort 30080, `externalTrafficPolicy: Local`로 ALB 대상 그룹(tg-onprem)에 노드 등록 |
| AWS 권한 | Pod Identity (ServiceAccount `urlio`) | ExternalSecret으로 받은 자격 증명 |
| 이미지 받기 | 노드 역할 | `ecr-pull` 시크릿 (cron이 6시간마다 토큰 갱신) |
| 시크릿 | `platform/eks/external-secrets/` | `platform/onprem/external-secrets/` |
| DB 연결 풀 | 기본값 | 3 (RDS 연결 수 제한) |
| 비회원 링크 만료 | CronJob이 10분마다 `/internal/expire-links` 호출 | 없음 (같은 DB를 써서 EKS에서만 실행) |
| Pod 분산 | 가용 영역 기준 | 노드 기준 |
| 네트워크 정책 | NetworkPolicy, ClusterNetworkPolicy | NetworkPolicy |

공통: HPA는 CPU 50% 기준 2~5개, ConfigMap은 base 값에 overlay `.env`를 합칩니다(`behavior: merge`). 설정이 바뀌면 이름 뒤 해시가 바뀌어 자동으로 롤아웃됩니다. Pod 종료 시 preStop 15초 후 graceful shutdown으로 502를 막습니다.

## 로컬 확인

```bash
kubectl kustomize apps/urlio/overlays/eks > /dev/null
kubectl kustomize apps/urlio/overlays/onprem > /dev/null
```

## CI

`.github/workflows/validate.yml`이 PR에서 팀 self-hosted runner로 돕니다.

- 두 overlay를 `kubectl kustomize`로 만든 뒤 kubeconform으로 스키마를 검사합니다. CRD는 CRDs-catalog 스키마를 씁니다.
- `clusters/`, `platform/` 매니페스트도 kubeconform으로 검사합니다.
- Trivy로 설정을 검사해 CRITICAL·HIGH가 있으면 실패합니다. 검토한 예외는 `.trivyignore.yaml`에 사유와 함께 적습니다.

## 지킬 것

- 비밀번호, 토큰, 키, Slack Webhook URL은 이 저장소에 넣지 않고 AWS Secrets Manager에 두고 ExternalSecret으로 받습니다.
- 원본 배포 저장소는 비공개로 유지합니다. 원본 ConfigMap에는 실제 인프라 엔드포인트가 있습니다. 이 포트폴리오 사본은 환경 식별자를 자리표시자로 바꾼 별도 사본이며 실제 배포에 사용하지 않습니다.
- k6 부하 측정은 실제 링크와 클릭 기록을 만들므로 팀과 공유한 뒤 실행합니다. 자세한 내용은 `k6/slo/README.md`를 봅니다.
