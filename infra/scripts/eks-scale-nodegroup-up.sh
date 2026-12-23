#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

cluster_name="$(terraform -chdir=environments/prod/eks output -raw cluster_name)"
nodegroup_name="$(terraform -chdir=environments/prod/eks output -raw node_group_name)"
desired_size=3

aws eks update-nodegroup-config \
	--no-cli-pager \
	--cluster-name "$cluster_name" \
	--nodegroup-name "$nodegroup_name" \
	--scaling-config "minSize=0,desiredSize=${desired_size},maxSize=5"

# 노드 그룹과 연관된 ASG 내의 EC2 목록 나열
asg_name="$( \
	aws eks describe-nodegroup \
	  --cluster-name "$cluster_name" \
	  --nodegroup-name "$nodegroup_name" \
	  --query "nodegroup.resources.autoScalingGroups[0].name" \
	  --output text \
)"

aws eks wait nodegroup-active \
	--cluster-name "$cluster_name" \
	--nodegroup-name "$nodegroup_name"

for ((attempt = 1; attempt <= 40; attempt++)); do
	in_service_count="$( \
		aws autoscaling describe-auto-scaling-groups \
			--auto-scaling-group-names "$asg_name" \
			--query "length(AutoScalingGroups[0].Instances[?LifecycleState=='InService' && HealthStatus=='Healthy'])" \
			--output text \
	)"

	if [[ "$in_service_count" == "$desired_size" ]]; then
		break
	fi

	if ((attempt == 40)); then
		printf '시간 초과: 노드 그룹의 정상 노드 수가 %s개가 되지 않았습니다 (현재 %s개).\n' \
			"$desired_size" "$in_service_count" >&2
		exit 1
	fi

	sleep 15
done
