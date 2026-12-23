#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

cluster_name="$(terraform -chdir=environments/prod/eks output -raw cluster_name)"
nodegroup_name="$(terraform -chdir=environments/prod/eks output -raw node_group_name)"

asg_name="$( \
	aws eks describe-nodegroup \
	  --cluster-name "$cluster_name" \
	  --nodegroup-name "$nodegroup_name" \
	  --query "nodegroup.resources.autoScalingGroups[0].name" \
	  --output text \
)"

instance_ids="$( \
	aws autoscaling describe-auto-scaling-groups \
	  --auto-scaling-group-names "$asg_name" \
	  --query "AutoScalingGroups[0].Instances[*].InstanceId" \
	  --output text \
)"

if [[ -z "$instance_ids" || "$instance_ids" == "None" ]]; then
  echo "노드 그룹에 종료할 인스턴스가 없습니다."
  exit 0
fi

read -r -p "정말로 노드 그룹의 모든 노드를 종료하시겠습니까? (y/N) " confirm
if [[ "$confirm" != "y" && "$confirm" != "Y" ]]; then
  echo "노드 종료를 취소했습니다."
  exit 0
fi

read -r -a instance_id_array <<< "$instance_ids"
aws ec2 terminate-instances --no-cli-pager --instance-ids "${instance_id_array[@]}"
