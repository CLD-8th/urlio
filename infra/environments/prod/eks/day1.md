# Day-1 구성 정리

이 문서는 Argo CD 자체를 최초 설치하는 부트스트랩 절차를 기록합니다. 이후 애플리케이션과 컨트롤러 워크로드는 매니페스트 저장소에서 선언적으로 관리하고 Argo CD로 동기화해야 하며, `kubectl`은 부트스트랩과 상태 점검에만 사용합니다.

VPC CNI, Pod Identity Agent, CoreDNS, kube-proxy, Metrics Server, EBS CSI는 클러스터 생성 시 애드온으로 설치되는 구성 요소이므로 별도로 설치할 필요가 없습니다.

이 문서로 직접 설치하는 것은 Argo CD 하나입니다. AWS Load Balancer Controller, External Secrets Operator, 모니터링 스택, 앱은 루트 App of Apps(`clusters/eks/root.yaml`)를 적용하면 Argo CD가 매니페스트 저장소에서 설치합니다.

## 관리 인스턴스

관리용 EC2 인스턴스와 EKS 클러스터 정보는 `environments/prod/eks` 루트의 Terraform 출력값으로 확인합니다.

```sh
$ admin_instance_id="$(terraform output -raw admin_instance_id)"
$ aws ssm start-session --target "$admin_instance_id"
```

이미 클러스터에 접근할 수 있는 상태이나, 접근이 되지 않는다면 다음 명령어를 실행하여 kubeconfig를 업데이트해야 합니다.

```sh
$ cluster_name="$(terraform output -raw cluster_name)"
$ aws eks update-kubeconfig --name "$cluster_name"
```

클러스터 노드 확인

```sh
$ kubectl get node
NAME                                               STATUS   ROLES    AGE    VERSION
ip-10-211-11-xxx.ap-northeast-2.compute.internal   Ready    <none>   6m2s   v1.36.5-eks-8418f54
ip-10-211-12-xxx.ap-northeast-2.compute.internal   Ready    <none>   6m3s   v1.36.5-eks-8418f54
```

## Argo CD

### 설치

```sh
# 현재 컨텍스트 확인
$ kubectl config current-context

# Argo CD 설치
$ kubectl create namespace argocd
$ kubectl apply -n argocd --server-side --force-conflicts \
  -f https://raw.githubusercontent.com/argoproj/argo-cd/v3.5.6/manifests/install.yaml

# Argo CD 배포 상태 확인
$ kubectl -n argocd rollout status deploy/argocd-server --timeout=300s
$ kubectl -n argocd rollout status deploy/argocd-repo-server --timeout=300s
$ kubectl -n argocd get pods
```

### 관리 UI 접속 (포트 포워딩)

새 Session Manager 세션에서 포트 포워딩 수행

```sh
$ aws ssm start-session --target "$admin_instance_id" --document-name AWS-StartPortForwardingSession --parameters '{"portNumber": ["8080"], "localPortNumber": ["8080"]}'
```

기존 세션에서 포트 포워딩을 통해 Argo CD UI를 접속할 수 있습니다.

```sh
# Argo CD 초기 관리자 비밀번호 확인 (화면 공유·캡처 중에는 실행하지 않음)
$ kubectl -n argocd get secret argocd-initial-admin-secret -o jsonpath='{.data.password}' | base64 -d; echo

# Argo CD 서버에 포트 포워딩
$ kubectl port-forward --namespace argocd service/argocd-server 8080:80
```

브라우저에서 http://localhost:8080 으로 접속합니다. 관리자 계정은 `admin`과 위에서 확인한 비밀번호입니다.

### 매니페스트 저장소 연결

Argo CD는 매니페스트 저장소를 SSH 주소 `git@github.com:<github_org>/project3-team01-urlio-manifests.git`로 읽습니다. 저장소 읽기 전용 Deploy Key를 Argo CD Repository로 등록하고, 키는 저장소나 문서에 기록하지 마세요.

### 루트 App of Apps 적용

저장소 연결 후 루트 Application을 한 번만 적용하면, 이후는 `clusters/eks` 아래 Application들이 자동으로 동기화됩니다.

```sh
$ kubectl apply -f clusters/eks/root.yaml   # 매니페스트 저장소 루트에서 실행
$ kubectl -n argocd get applications
```
