#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
사용법: scripts/codex/run.sh <업무 또는 추론 수준> ["첫 요청"]
        scripts/codex/run.sh --show <업무 또는 추론 수준>

low / inspect / verify / document / deploy-preflight   GPT-6 Luna, Low
medium / develop / troubleshoot / review               GPT-6.2 Sol, Medium
high / design / root-cause / deploy                     GPT-6.2 Astra, High
xhigh                                                  GPT-6.2 Astra, Extra High

업무 이름으로 모델과 추론 수준을 선택하고 Codex를 시작합니다.
--show는 선택된 모델과 추론 수준을 표시합니다.
deploy는 Codex 세션을 시작하며 운영 배포에는 별도 승인이 필요합니다.
EOF
}

if [[ ${1:-} == --help || ${1:-} == -h ]]; then
  usage
  exit 0
fi
show_selection=false
if [[ ${1:-} == --show ]]; then
  show_selection=true
  shift
fi
if (( $# < 1 || $# > 2 )); then
  usage >&2
  exit 2
fi

case "$1" in
  low|inspect|verify|document|deploy-preflight)
    model=gpt-6-luna
    effort=low
    ;;
  medium|develop|troubleshoot|review)
    model=gpt-6.2-sol
    effort=medium
    ;;
  high|design|root-cause|deploy)
    model=gpt-6.2-astra
    effort=high
    ;;
  xhigh)
    model=gpt-6.2-astra
    effort=xhigh
    ;;
  *)
    usage >&2
    exit 2
    ;;
esac
shift

if [[ $show_selection == true ]]; then
  if (( $# != 0 )); then
    usage >&2
    exit 2
  fi
  printf 'model=%s\nmodel_reasoning_effort=%s\n' "$model" "$effort"
  exit 0
fi

repo_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
exec codex --cd "$repo_root" --model "$model" --config "model_reasoning_effort=\"$effort\"" -- "$@"
