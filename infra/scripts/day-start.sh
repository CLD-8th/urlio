#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

echo 'DB 인스턴스 시작 중...'
./scripts/db-start.sh
echo '===================='

echo 'NAT 생성 중...'
./scripts/nat-create.sh
echo '===================='

echo 'EKS 노드 그룹 스케일 업 중...'
./scripts/eks-scale-nodegroup-up.sh
echo '===================='

echo '관리자 EC2 인스턴스 시작 중...'
./scripts/admin-ec2-start.sh
echo '===================='

echo 'VPN 허브 EC2 인스턴스 시작 중...'
./scripts/vpn-hub-ec2-start.sh
echo '===================='
