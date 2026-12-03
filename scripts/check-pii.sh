#!/usr/bin/env bash
set -euo pipefail

# 检查待追踪源码、测试夹具与文档中是否误包含敏感文件或真实个人身份信息
if git ls-files --error-unmatch app/keystore.properties >/dev/null 2>&1; then
  echo "ERROR: app/keystore.properties must not be tracked by git." >&2
  exit 1
fi

if git ls-files 'app/keystore/*' | grep -q .; then
  echo "ERROR: keystore binaries must not be tracked by git." >&2
  exit 1
fi

if git ls-files --error-unmatch local.properties >/dev/null 2>&1; then
  echo "ERROR: local.properties must not be tracked by git." >&2
  exit 1
fi

PATTERN='刘豫森|202613103032|2fa44874e8ff4ac8a73c1f1771e9cfc7|C:\\Users\\ACGURL'

if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  MATCHES="$(git grep -n -E "$PATTERN" -- ':!scripts/check-pii.sh' || true)"
else
  MATCHES="$(grep -rnE --exclude-dir=.git --exclude-dir=.gradle --exclude-dir=build --exclude-dir=.idea --exclude-dir=.kotlin --exclude-dir=.temp --exclude=check-pii.sh "$PATTERN" . || true)"
fi

if [ -n "$MATCHES" ]; then
  echo "ERROR: potential PII or local path found:" >&2
  echo "$MATCHES" >&2
  exit 1
fi

echo "PII & sensitive file check passed."
