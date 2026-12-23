#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

admin_ec2_id="$(terraform -chdir=environments/prod/eks output -raw admin_instance_id)"

aws ec2 start-instances \
  --no-cli-pager \
  --instance-ids "$admin_ec2_id"

aws ec2 wait instance-running --instance-ids "$admin_ec2_id"

aws ec2 describe-instances --no-cli-pager --instance-ids "$admin_ec2_id" --query "Reservations[0].Instances[0].[InstanceId, Tags[?Key=='Name'], State]"
