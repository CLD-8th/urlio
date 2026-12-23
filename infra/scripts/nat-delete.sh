#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

terraform -chdir=environments/prod/network apply -var enable_nat=false
