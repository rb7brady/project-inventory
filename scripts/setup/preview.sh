#!/usr/bin/env bash
# Shows what changing the live app's setup would do, without doing it. It stops if the change would
# touch the back end's code or what "live" points at, because only releases may change those.
#
#   ./scripts/setup/preview.sh                     for a change to infra/app.yaml
#   ./scripts/setup/preview.sh storage us-east-2   for another part, with its region
#
# It keeps every value typed in at the first setup. Needs an AWS sign-in that may change the setup.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
part="${1:-app}"
region="${2:-us-east-2}"
stack="disc-inventory-$part"
change="preview-$(date +%Y%m%d%H%M%S)"

parameters=()
for name in $(aws cloudformation describe-stacks --region "$region" --stack-name "$stack" \
  --query 'Stacks[0].Parameters[].ParameterKey' --output text); do
  if [ "$name" != "None" ]; then
    parameters+=("ParameterKey=$name,UsePreviousValue=true")
  fi
done

aws cloudformation create-change-set --region "$region" --stack-name "$stack" \
  --change-set-name "$change" --change-set-type UPDATE \
  --template-body "file://$root/infra/$part.yaml" --capabilities CAPABILITY_IAM \
  ${parameters[@]+--parameters "${parameters[@]}"} --output text >/dev/null

remove_preview() {
  aws cloudformation delete-change-set --region "$region" --stack-name "$stack" \
    --change-set-name "$change"
}

if ! aws cloudformation wait change-set-create-complete --region "$region" \
  --stack-name "$stack" --change-set-name "$change"; then
  echo "AWS could not prepare this change, or there is nothing to change:" >&2
  aws cloudformation describe-change-set --region "$region" --stack-name "$stack" \
    --change-set-name "$change" --query StatusReason --output text >&2
  remove_preview
  exit 1
fi

# One line for each change: what is done, to what, whether it is replaced, and which properties.
changes="$(aws cloudformation describe-change-set --region "$region" --stack-name "$stack" \
  --change-set-name "$change" --output text \
  --query 'Changes[].ResourceChange.[Action,LogicalResourceId,Replacement||`-`,join(`,`,Details[?Target.Name].Target.Name)||`-`]')"

forbidden=""
while IFS=$'\t' read -r action name replaced properties; do
  [ -n "$action" ] || continue
  printf '%-8s %-28s replaced: %-12s %s\n' "$action" "$name" "$replaced" "$properties"
  case "$name" in
    FirstVersion | Live | BackEndAddress) forbidden+=" $name" ;;
    BackEnd)
      if [ "$action" != "Modify" ] || [ "$replaced" != "False" ]; then
        forbidden+=" $name"
      fi
      case ",$properties," in
        *,Code,* | *,-,*) forbidden+=" the-back-end's-code" ;;
      esac
      ;;
  esac
done <<<"$changes"

if [ -n "$forbidden" ]; then
  echo >&2
  echo "Stopped. This would touch what only releases may change:$forbidden" >&2
  remove_preview
  exit 1
fi

echo
echo "Nothing has changed yet. To make these changes, run:"
echo "  aws cloudformation execute-change-set --region $region --stack-name $stack --change-set-name $change"
echo "A change to the back end's own settings reaches the live app with the next release."
