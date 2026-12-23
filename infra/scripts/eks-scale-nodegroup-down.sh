#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

cluster_name="$(terraform -chdir=environments/prod/eks output -raw cluster_name)"
nodegroup_name="$(terraform -chdir=environments/prod/eks output -raw node_group_name)"

aws eks update-nodegroup-config \
	--no-cli-pager \
	--cluster-name "$cluster_name" \
	--nodegroup-name "$nodegroup_name" \
	--scaling-config desiredSize=0

# 노드 그룹과 연관된 ASG 내의 EC2 목록 나열
asg_name="$( \
	aws eks describe-nodegroup \
	  --cluster-name "$cluster_name" \
	  --nodegroup-name "$nodegroup_name" \
	  --query "nodegroup.resources.autoScalingGroups[0].name" \
	  --output text \
)"

# NOTE: 노드 그룹의 마지막 노드가 종료되지 않고 꽤 오랜 시간 남아 있을 수 있어서, 필요 시 이후 종료 스크립트(eks-terminate-all-nodes-in-nodegroup.sh)를 실행하는 편을 권장
aws autoscaling describe-auto-scaling-groups \
  --auto-scaling-group-names "$asg_name" \
  --query "AutoScalingGroups[0].Instances[*].[InstanceId,LifecycleState,HealthStatus]" \
  --output table
