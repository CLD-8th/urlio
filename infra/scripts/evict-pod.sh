#!/usr/bin/env bash

set -o errexit
set -o nounset
set -o pipefail

namespace="$1"
pod="$2"

kubectl create --raw /api/v1/namespaces/${namespace}/pods/${pod}/eviction -f - <<EOF
{
  "apiVersion": "policy/v1",
  "kind": "Eviction",
  "metadata": {
    "name": "${pod}",
    "namespace": "${namespace}"
  }
}
EOF
