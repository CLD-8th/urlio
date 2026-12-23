# Urlio

Urlio는 긴 URL을 단축하고 클릭 통계를 제공하는 하이브리드 클라우드 프로젝트입니다.

## 구조

![아키텍처 다이어그램](./docs/아키텍처%20다이어그램.drawio.png)

```mermaid
flowchart LR
    User[사용자] --> CF[Amazon CloudFront]
    CF -->|VPC Origin| ALB[내부 Application Load Balancer]
    ALB --> OnPrem[온프레미스 애플리케이션]
    ALB --> EKS[Amazon EKS 애플리케이션]
    OnPrem --> Data[데이터 계층]
    EKS --> Data
```

[CloudFront](infra/environments/prod/edge/main.tf)는 VPC Origin을 통해 내부 ALB로 요청을 전달합니다. [Terraform의 ALB 구성](infra/environments/prod/hybrid/alb.tf)은 두 환경을 별도 대상 그룹으로 등록합니다. [Lambda 전환 로직](infra/environments/prod/hybrid/lambda/failover.py)은 사용자 요청 경로와 별도로 ALB의 라우팅을 제어합니다.

## 저장소 구성

별도로 관리하던 애플리케이션, 인프라, 배포 매니페스트를 이 저장소에 모았습니다.

| 경로 | 내용 |
| --- | --- |
| [app/](app/) | URL 단축과 클릭 통계를 제공하는 Spring Boot 애플리케이션 |
| [infra/](infra/) | AWS와 하이브리드 환경의 Terraform 구성 |
| [manifests/](manifests/) | EKS·온프레미스 Kubernetes 배포 구성과 k6 시나리오 |
| [docs/](docs/) | 기여 증빙 모음 |

## 측정 결과

12월 18일 전환 점검에 정리한 EKS → 온프레미스 결과입니다. 전환 시간은 장애 발생부터 정상 HTTP 응답이 돌아오기까지 걸린 시간입니다. 별도 부하 없이 점검했으며, Pod 축소와 노드 강제 중지 3회차에서는 1초 간격으로 HTTP 요청을 보냈습니다.

| 항목 | 조건 | 횟수 | 결과 | 목표 |
| --- | --- | --- | --- | --- |
| EKS → 온프레미스 전환 | EKS 애플리케이션 Pod를 0개로 축소 | 1회 | 3분 58초 | 5분 이내 (1/1 충족) |
| EKS → 온프레미스 전환 | EKS 노드 강제 중지 | 3회 | 3분 14초, 5분 15초, 4분 42초 (평균 약 4분 24초) | 5분 이내 (2/3 충족) |

EKS 복원과 ALB 헬스 체크 성공 후에는 수동으로 EKS에 복귀했습니다. 점검 기록에는 복귀가 즉시 이루어졌고 복귀 중 실패 요청은 없었다고 기록돼 있습니다.

## 주요 판단

| 판단 | 고른 것 | 이유 | 감수한 것 |
| --- | --- | --- | --- |
| 하이브리드 요청 경로 | ALB에 온프레미스와 EKS의 대상 그룹을 따로 구성 | 같은 진입점에서 두 환경을 독립적으로 라우팅 | 두 환경의 대상 상태와 라우팅 정책을 함께 운영 |
| 애플리케이션 배포 | [EKS](manifests/clusters/eks/urlio.yaml)와 [온프레미스](manifests/clusters/onprem/urlio.yaml)의 배포 선언 분리 | 환경별 구성을 분리해 관리 | 공통 변경 시 두 환경을 모두 확인 |

## 알려진 한계

노드 강제 중지 2회차는 목표를 15초 초과했습니다. 장애 유형에 따른 경보 감지 시간 차이는 원인을 확인하지 못했습니다. 점검 횟수가 적고 별도 부하를 가하지 않았으므로, 이 결과를 운영 부하에서의 복구 시간으로 일반화할 수 없습니다.

링크를 삭제하거나 만료 처리할 때 DB 커밋 후 Redis 캐시를 무효화합니다. 무효화가 실패하면 이전 캐시 항목이 한동안 사용될 수 있습니다. 조회에 성공할 때 캐시 TTL을 갱신하므로, 만료일이 없는 링크는 반복 조회로 이전 항목이 계속 남을 수 있습니다. 만료일이 있는 링크는 조회 시 만료일을 확인하고 TTL도 남은 유효 시간보다 길게 설정하지 않습니다.

## 맡은 일

세 원본의 [비병합 커밋 목록](docs/commits/)과 [PR·커밋 캡처](docs/)를 바탕으로 정리했습니다. 자동 배포 봇 기록은 개인 기여에서 제외했으며, 공동 작업은 확인할 수 있는 담당 범위를 각각 적었습니다.

| 이름 (GitHub 계정) | 맡은 부분 | 대표 작업 |
| --- | --- | --- |
| 이유찬 (`lasuillard`, 커밋 이름 `Yuchan Lee`) | AWS 인프라 구축, 하이브리드 연결, 관측 | EKS·데이터 계층 구성, CloudFront 진입점, 전환 알림과 SLO 관측 |
| 홍정민 (`Hoooooong36`) | 하이브리드 트래픽 전환, CI/CD, 배포 검증 | ALB 대상 그룹·장애 감지, DR 장애 시나리오 실측, Readiness Gate·배포 검증 자동화 |
| 방지은 (`zero6v6`) | 회원 기능·링크 이용 흐름, 클러스터 정책, Grafana 연동 | JWT 인증과 회원 링크 관리, 리다이렉트 확인 화면, 두 환경의 네트워크 정책과 Grafana 관리자 시크릿 |
| 이정길 (`JG-127`) | 단축 링크·클릭 집계·비회원 링크 만료 | 비회원 링크 생성, Redis 리다이렉트 캐시, DynamoDB 클릭 기록·집계, 만료 API와 CronJob |

PR 작성자와 실제 담당자가 다른 경우에는 작성 PR 건수에 합산하지 않고 담당 기여로 구분합니다.

## 참고한 자료

| 참고한 것 | 쓴 곳 |
| --- | --- |
| 주⋅보조 강사 실습 코드·문서 | Terraform 인프라 코드의 디렉터리 구조와 모듈 구성 및 구현을 참고했습니다. |
| Claude, Antigravity, GitHub Copilot, Codex 등 | 팀원들이 프로젝트 전반에서 여러 도구를 병행해 사용했습니다. |

## 안내

이 저장소는 세 비공개 원본의 이력을 가져오지 않은 포트폴리오용 사본입니다. `<aws_account>` 등은 원래 환경의 값 대신 사용하는 자리표시자입니다. 원본 기여 내역은 위 역할 표, [PR·커밋 캡처](docs/), [전체 커밋 목록](docs/commits/)에서 확인할 수 있습니다.

실행 기록은 [앱](docs/actions-app.png), [인프라](docs/actions-infra.png), [매니페스트](docs/actions-manifests.png)의 Actions 캡처에, 리뷰 예시는 [앱 PR 리뷰](docs/pr-review-app.png)에 담았습니다.
