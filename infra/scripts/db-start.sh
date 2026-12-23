#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

db_instance_id="$(terraform -chdir=environments/prod/data output -raw rds_db_identifier)"

aws rds start-db-instance \
  --no-cli-pager \
  --db-instance-identifier "$db_instance_id"

aws rds wait db-instance-available --db-instance-identifier "$db_instance_id"

aws rds describe-db-instances --no-cli-pager --db-instance-identifier "$db_instance_id" --query 'DBInstances[0].[DBInstanceIdentifier, DBInstanceStatus]'
