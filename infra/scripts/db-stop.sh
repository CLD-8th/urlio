#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

db_instance_id="$(terraform -chdir=environments/prod/data output -raw rds_db_identifier)"
db_status="$(aws rds describe-db-instances --no-cli-pager --db-instance-identifier "$db_instance_id" --query 'DBInstances[0].DBInstanceStatus' --output text)"

if [[ "$db_status" != 'stopping' && "$db_status" != 'stopped' ]]; then
  aws rds stop-db-instance --no-cli-pager --db-instance-identifier "$db_instance_id"
fi

for ((attempt = 1; attempt <= 60; attempt++)); do
  db_status="$(aws rds describe-db-instances --no-cli-pager --db-instance-identifier "$db_instance_id" --query 'DBInstances[0].DBInstanceStatus' --output text)"

  if [[ "$db_status" == 'stopped' ]]; then
    break
  fi

  if ((attempt == 60)); then
    printf '시간 초과: DB 인스턴스 %s가 중지되지 않았습니다 (현재 상태: %s).\n' "$db_instance_id" "$db_status" >&2
    exit 1
  fi

  sleep 30
done

aws rds describe-db-instances --no-cli-pager --db-instance-identifier "$db_instance_id" --query 'DBInstances[0].[DBInstanceIdentifier, DBInstanceStatus]'
