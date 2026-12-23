#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

echo 'EKS 노드 그룹 스케일 다운 중...'
./scripts/eks-scale-nodegroup-down.sh
echo '===================='

echo '관리자 EC2 인스턴스 중지 중...'
./scripts/admin-ec2-stop.sh
echo '===================='

echo 'VPN 허브 EC2 인스턴스 중지 중...'
./scripts/vpn-hub-ec2-stop.sh
echo '===================='

echo 'NAT 삭제 중...'
./scripts/nat-delete.sh
echo '===================='

echo 'DB 인스턴스 중지 중...'
./scripts/db-stop.sh
echo '===================='

echo 'EKS 노드 그룹의 노드가 남아있을 수 있습니다. 필요 시 eks-terminate-all-nodes-in-nodegroup.sh 스크립트를 실행하여 강제 종료할 수 있습니다.'
