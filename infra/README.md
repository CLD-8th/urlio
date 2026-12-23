# urlio-infra

Urlio 서비스의 AWS 인프라를 관리하는 Terraform 저장소입니다. 루트를 역할별로 나누고, 각 루트는 S3 원격 state를 따로 씁니다. 앞 루트의 값은 `terraform_remote_state`로 읽습니다.

## 디렉터리 구조

| 경로 | 만드는 것 |
|---|---|
| `bootstrap/` | Terraform state용 S3 버킷 (버전 관리, 암호화, 퍼블릭 차단) |
| `environments/shared/ci/` | ECR 저장소, GitHub OIDC 역할 2개 (app 이미지 push, infra PR plan 읽기 전용) |
| `environments/prod/network/` | VPC, 서브넷, NAT, 보안 그룹(admin·db·cache), DynamoDB 게이트웨이 엔드포인트 |
| `environments/prod/data/` | RDS MySQL, ElastiCache Valkey, 클릭 집계용 DynamoDB 테이블 |
| `environments/prod/eks/` | EKS 클러스터, 관리용 EC2, Pod Identity 역할(앱·ALB Controller·ESO·EBS CSI), Secrets Manager 시크릿, ECR 인터페이스 엔드포인트 |
| `environments/prod/hybrid/` | 내부 ALB와 대상 그룹 2개(EKS·온프레미스), CloudFront VPC 오리진, WireGuard 허브 EC2, 온프레미스 라우팅, CloudWatch 알람, 전환·Slack·사이트 확인 Lambda |
| `environments/prod/edge/` | ACM 인증서, CloudFront 배포, Route 53 레코드 |
| `environments/prod/observability/` | CloudWatch 서비스 대시보드 |
| `modules/` | `network`, `security`, `rds-mysql`, `elasticache-valkey`, `admin-ec2` 재사용 모듈 |
| `scripts/` | 하루 시작·종료와 개별 자원 켜기·끄기, 장애 시연용 스크립트 |

## apply 순서

state 의존 관계 때문에 아래 순서로 적용합니다.

```text
bootstrap → shared/ci → network → data → eks → hybrid → edge → observability
```

- `eks`는 `network`, `data`를 읽습니다. 실행한 사람이 클러스터 관리자로 등록되므로 정해진 팀원 계정으로 apply합니다.
- `hybrid`는 `network`를 읽고, `edge`는 `hybrid`를 읽습니다.
- `observability`는 `data`, `eks`, `hybrid`, `edge`를 모두 읽습니다.

각 루트에서 다음처럼 실행합니다. 변수는 `terraform.tfvars.example`을 복사해 `terraform.tfvars`로 채웁니다.

```bash
cd environments/prod/network
terraform init
terraform plan -out=tfplan
terraform apply tfplan
```

## 알람과 자동 전환

| 알람 | 조건 | 동작 |
|---|---|---|
| `eks-down` | EKS 대상 그룹 정상 대상 1개 미만, 1분씩 2번 연속 (지표 없음도 장애) | 전환 Lambda가 ALB 가중치를 온프레미스 100으로 바꾸고 Slack 알림. 복귀는 수동 |
| `alb-5xx` | ALB 5xx 1분 5건 이상 | Slack 알림 |
| `target-5xx` | 대상 5xx 1분 5건 이상 | Slack 알림 |
| `site-down` | 1분마다 도는 외부 사이트 확인 Lambda가 2번 연속 실패 (CloudFront → ALB → 앱) | Slack 알림 |
| `alb-failover-test` | 수동 지표 입력 | 전환 동작 시험용 |

ALB 리스너 최상단 규칙이 `/internal/*`, `/actuator`, `/actuator/*` 외부 요청을 404로 막습니다.

## 스크립트

저장소 루트에서 실행합니다. 각 스크립트는 Terraform 출력값으로 자원 ID를 찾습니다.

| 스크립트 | 내용 |
|---|---|
| `day-start.sh` | DB 시작 → NAT 생성 → EKS 노드 그룹 확장 → 관리용 EC2 시작 → VPN 허브 시작 |
| `day-end.sh` | EKS 노드 그룹 축소 → 관리용 EC2 중지 → VPN 허브 중지 → NAT 삭제 |
| `db-start.sh`, `db-stop.sh` | RDS 시작·중지 |
| `nat-create.sh`, `nat-delete.sh` | NAT 게이트웨이 생성·삭제 |
| `admin-ec2-start.sh`, `admin-ec2-stop.sh` | 관리용 EC2 시작·중지 |
| `vpn-hub-ec2-start.sh`, `vpn-hub-ec2-stop.sh` | WireGuard 허브 EC2 시작·중지 |
| `eks-scale-nodegroup-up.sh`, `eks-scale-nodegroup-down.sh` | EKS 노드 그룹 확장·축소 |
| `eks-terminate-all-nodes-in-nodegroup.sh` | 노드 그룹의 노드를 모두 종료 (전환 시연용) |
| `evict-pod.sh` | Eviction API로 Pod 축출 (PDB 동작 확인용) |

## CI

`.github/workflows/terraform-plan.yml`이 main으로 가는 PR에서 팀 self-hosted runner로 돕니다.

- **plan**: 루트마다 `fmt` 검사, `init`, `validate`, `plan`을 실행하고 결과 요약만 PR 댓글로 남깁니다. 읽기 전용 OIDC 역할을 쓰고, 상세 출력과 민감한 값은 남기지 않습니다.
- **trivy-config**: Terraform 설정을 검사해 CRITICAL·HIGH가 있으면 실패합니다. 검토한 예외는 `.trivyignore.yaml`에 사유와 함께 적습니다.

apply는 CI에서 하지 않습니다. 승인된 PR을 머지한 뒤 같은 계획으로 직접 적용합니다.

## 지킬 것

- `terraform.tfvars`, state 파일, `tfplan`, `plan.txt`, 키 파일은 커밋하지 않습니다.
- `.terraform.lock.hcl` 변경은 의도한 경우에만 커밋합니다.
- 화면 공유 중 옵션 없는 `terraform output`을 실행하지 않고, apply 출력값을 캡처하지 않습니다.
- 계정 ID, ARN, 엔드포인트, 공인 IP는 문서·캡처·PR 댓글에 남기지 않습니다.
