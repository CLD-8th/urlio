# Urlio App

Urlio는 긴 URL을 짧은 링크로 바꾸는 Spring Boot 애플리케이션입니다. 비회원 링크 생성부터 회원 가입·로그인, 내 링크 관리, 클릭 통계까지 구현되어 있습니다. 같은 이미지가 EKS와 온프레미스 두 클러스터에 배포됩니다.

## 로컬 실행

요구 환경은 Java 21입니다. 아래 예시는 OpenSSL로 이번 실행에만 쓸 JWT 키를 생성합니다.

```bash
JWT_SECRET="$(openssl rand -hex 32)" ./gradlew bootRun --args='--spring.profiles.active=local'
```

브라우저에서 `http://localhost:8080`을 엽니다. 로컬 프로필은 H2 인메모리 DB를 사용하고, Flyway가 `short_links`, `users` 테이블을 생성합니다. `JWT_SECRET`에는 기본값이 없으며, 직접 설정할 때는 32바이트 이상이어야 합니다.

## 현재 제공 API

- `POST /api/links` — `{ "url": "https://example.com" }`을 보내 비회원 단축 링크를 생성합니다. 성공 응답에는 `code`, `shortUrl`, `originalUrl`, `expiresAt`, `status`가 포함됩니다.
- `GET /{code}` — 활성 단축 링크면 이동 전 확인 페이지(`/confirm-link?code=`)로 보내고, 사용자가 이동을 누르면 원래 주소로 이동합니다. 없는 링크와 만료된 링크는 `/not-found`로 이동합니다.
- 비회원 링크는 생성 후 7일 동안 유효합니다. URL에는 `http` 또는 `https`를 사용해야 합니다.

## Redis 리다이렉트 캐시

활성 링크 조회는 `short:{code}` 키에 링크 ID, 원본 URL, 만료 시각을 저장하는 캐시 우선 방식으로 동작합니다. 캐시 TTL은 기본 7일이며, 비회원 링크는 실제 만료 시각보다 오래 캐시하지 않습니다. 캐시 조회 때 TTL을 갱신하고, 링크 생성은 DB 트랜잭션 커밋 후 캐시에 반영합니다.

Redis를 사용할 수 없거나 캐시 값이 손상된 경우 RDS 조회로 리다이렉트를 이어갑니다. Redis 쓰기·삭제 실패는 DB 결과를 되돌리지 않으므로, Redis 장애 중 링크 삭제나 상태 변경이 있으면 캐시에 남은 항목이 TTL 만료 전 잠시 사용될 수 있습니다. 링크 삭제·수정 기능을 추가할 때는 캐시 무효화도 함께 연결해야 합니다.

## DynamoDB 클릭 집계

확인 페이지에서 사용자가 이동을 누르면(`POST /api/links/{code}/click`) DynamoDB에 일자별 클릭 수를 비동기로 기록합니다. 키는 `PK=LINK#{linkId}`, `SK=DATE#{UTC 날짜}`이며, `clicks`를 원자적으로 1 증가시킵니다. 클릭 기록 요청은 리다이렉트 응답을 기다리게 하지 않으며, 기록 실패가 링크 이동을 막지 않는 best-effort 집계입니다. 로컬 프로필에는 DynamoDB 클라이언트가 없어 클릭 집계가 비활성화됩니다.

프로덕션에서는 `${DYNAMODB_CLICK_STATS_TABLE}`(기본값 `urlio-click-stats`) 테이블이 미리 생성되어 있어야 합니다. 파티션 키는 문자열 `PK`, 정렬 키는 문자열 `SK`입니다. 애플리케이션 실행 IAM 역할에는 해당 테이블 ARN에 대한 `dynamodb:UpdateItem` 권한이 필요합니다. 리전은 `AWS_REGION`(기본값 `ap-northeast-2`)을 사용합니다.

회원 링크 클릭 통계는 `GET /api/users/me/links/stats`가 같은 테이블을 `Query`로 읽어 보여줍니다. 실행 역할에는 `dynamodb:Query` 권한도 필요합니다.

## 프로덕션 환경변수

`prod` 프로필을 사용할 때 다음 값을 설정합니다.

- `SPRING_PROFILES_ACTIVE=prod`
- `DB_URL` — MySQL JDBC URL
- `DB_USERNAME`
- `DB_PASSWORD`
- `REDIS_HOST`
- `REDIS_PORT` (기본값 `6379`)
- `AWS_REGION` (기본값 `ap-northeast-2`)
- `DYNAMODB_CLICK_STATS_TABLE` (기본값 `urlio-click-stats`)
- `JWT_SECRET` — JWT 서명 키 (32바이트 이상, local 프로필에서도 필요)
- `URLIO_SELF_DOMAINS` — 단축 URL 서비스 자체의 실제 호스트명. 여러 개면 쉼표로 구분합니다. 공개 사본의 기본값인 `urlio.<base_domain>`은 배포 전에 교체합니다.
- `URLIO_EXPIRE_LINKS_TOKEN` — `/internal/expire-links` 호출 토큰. 비어 있으면 호출이 모두 거부됩니다
- `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` — 선택. 온프레미스는 RDS 연결 수 때문에 3으로 줄입니다

Flyway가 DB 스키마를 적용하고 Hibernate는 매핑을 검증합니다. 자격 증명은 저장소에 커밋하지 마세요.

## GitHub Actions → ECR

`.github/workflows/ci-cd.yml`은 팀 self-hosted runner(`[self-hosted, linux, team01]`)에서 돕니다. PR에서는 테스트와 Trivy 이미지 검사(CRITICAL 발견 시 실패)를 실행합니다. `main`에 병합된 커밋은 테스트·스캔 성공 후 GitHub OIDC로 AWS에 인증하고 ECR에 `${GITHUB_SHA}` 태그 멀티아키(`linux/amd64`, `linux/arm64`) 이미지를 게시합니다. 게시 성공 뒤 manifests 저장소의 `apps/urlio/base/kustomization.yaml`에 실제 ECR 주소와 이미지 태그를 반영하고 `apps/urlio/overlays/eks` · `apps/urlio/overlays/onprem` kustomize 빌드를 검증한 뒤 푸시합니다. 수동 실행은 테스트와 이미지 취약점 재검사만 하고 이미지 게시·태그 갱신은 하지 않습니다.

`project3-team01-urlio-app` 저장소의 **Settings → Secrets and variables → Actions → Variables**에 다음 변수를 등록합니다.

- `AWS_REGION` — `ap-northeast-2`
- `AWS_ECR_PUSH_ROLE_ARN` — 인프라 Terraform의 `ecr_push_role_arn` 출력
- `ECR_REPOSITORY_URI` — 인프라 Terraform의 `ecr_repository_url` 출력 (예: `<aws_account>.dkr.ecr.ap-northeast-2.amazonaws.com/<ecr_repository>`)

**Secrets**에는 `MANIFESTS_DEPLOY_KEY`를 등록합니다. 이는 manifests 저장소 `main`에 쓰기 권한이 있는 배포 키의 private key입니다. AWS IAM OIDC 신뢰 정책은 `<github_org>/project3-team01-urlio-app`의 `main` 브랜치에서 발급된 토큰을 허용해야 합니다.

## 기능 요약

| 구분 | 기능 |
|---|---|
| 비회원 | 회원 가입, 로그인, 단축 링크 생성(7일 뒤 만료) |
| 회원 | 단축 링크 생성(만료 없음), 내 링크 목록, 링크별 일자별 클릭 통계, 링크 삭제, 로그아웃 |
| 공통 | 단축 링크 접속 시 확인 페이지를 거쳐 원본 URL로 이동, 없거나 만료된 링크는 전용 오류 페이지 |

비회원 링크 만료 처리는 클러스터의 CronJob이 10분마다 `/internal/expire-links`를 호출해서 합니다.

## 화면

| 경로 | 화면 |
|---|---|
| `/` | 링크 생성 |
| `/signup`, `/login` | 회원 가입, 로그인 |
| `/mypage` | 내 링크 목록과 클릭 통계 |
| `/confirm-link?code=` | 이동 전 확인 페이지 |
| `/not-found` | 없거나 만료된 링크 |

## 전체 API

| 메서드 | 경로 | 인증 | 설명 |
|---|---|---|---|
| POST | `/api/users` | - | 회원 가입 (`loginId`, `password`, `passwordConfirm`) |
| POST | `/api/users/login` | - | 로그인, Access·Refresh Token 발급 |
| POST | `/api/users/logout` | 필요 | 로그아웃 (`refreshToken`) |
| POST | `/api/links` | 선택 | 단축 링크 생성 (`url`). 로그인 상태면 회원 링크 |
| GET | `/api/users/me/links` | 필요 | 내 활성 링크 목록 |
| GET | `/api/users/me/links/stats?days=7` | 필요 | 링크별 일자별 클릭 수 (1~90일) |
| DELETE | `/api/links/{code}` | 필요 | 내 링크 삭제 (캐시도 함께 삭제) |
| GET | `/{code}` | - | 확인 페이지 또는 `/not-found`로 이동 |
| GET | `/api/links/{code}/destination` | - | 확인 페이지에 보여줄 원본 URL |
| POST | `/api/links/{code}/click` | - | 이동 확정 시 클릭 기록 후 원본 URL 반환 |
| POST | `/internal/expire-links` | 토큰 헤더 | 비회원 링크 만료 처리. 클러스터 내부 CronJob 전용 |

- 인증은 `Authorization: Bearer {accessToken}` 헤더를 씁니다. Access Token 1시간, Refresh Token 14일이 기본값이며 Refresh Token은 Redis(`refresh:{userId}`)에 저장합니다.
- 헬스체크는 `/actuator/health/liveness`, `/actuator/health/readiness`, 지표는 `/actuator/prometheus`입니다. ALB 대상 그룹은 readiness를 봅니다.
- ALB 리스너 최상단 규칙이 `/internal/*`, `/actuator`, `/actuator/*`를 404로 막아 외부에서는 호출할 수 없습니다. 클러스터 안(Prometheus, CronJob)과 ALB 헬스체크만 닿습니다.

## 테스트

Java 21 환경에서 실행합니다.

```bash
./gradlew test
```
