#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

hub_ec2_id="$(terraform -chdir=environments/prod/hybrid output -raw hub_instance_id)"

aws ec2 start-instances \
  --no-cli-pager \
  --instance-ids "$hub_ec2_id"

aws ec2 wait instance-running --instance-ids "$hub_ec2_id"

aws ec2 describe-instances --no-cli-pager --instance-ids "$hub_ec2_id" --query "Reservations[0].Instances[0].[InstanceId, Tags[?Key=='Name'], State]"
