#!/usr/bin/env bash
# Opens (or refreshes) the pull request of a prepared branch in Brock's repo into dev, with his template filled in,
# an issue to link, and the release steps for him. Usage: launcher_send_pr.sh <branch> <target> <nuvio-tag-or-empty>
# Needs GH_TOKEN (LAUNCHER_PR_TOKEN), the branch pushed to Brock's repo and checked out, Brock's dev at brock/dev.
set -euo pipefail
branch=$1 target=$2 nuvio=${3:-}
brock=Br0ck25/NuvioTVLauncher

title="Launcher $target${nuvio:+ (Nuvio One $nuvio)}"
changes=$(git log --no-merges --format='- %s' brock/dev..HEAD | head -80)
last=$(gh release list -R "$brock" -L 200 --json tagName --jq '.[].tagName' \
  | grep -E "^${target//./\\.}-beta\.[0-9]+$" | sed 's/.*beta\.//' | sort -n | tail -1 || true)
beta="$target-beta.$(( ${last:-0} + 1 ))"
if gh release view "$target" -R "$brock" >/dev/null 2>&1; then
  echo "::warning::$target is already released; the stable steps below will be refused until the version branch moves on."
fi

existing=$(gh pr list -R "$brock" --head "$branch" --base dev --state open --json number,body \
  --jq '.[0] | select(. != null) | "\(.number) \(.body)"' || true)
if [ -n "$existing" ]; then
  pr=${existing%% *}
  issue=$(grep -oE 'Tracking issue: #[0-9]+' <<<"$existing" | grep -oE '[0-9]+$' | head -1)
else
  pr=""
  issue=$(gh issue create -R "$brock" --title "$title" --body "Tracking issue for the pull request of \`$branch\` into \`dev\`.
${nuvio:+
Includes the merge of Nuvio One $nuvio.}

Changes:
$changes" | grep -oE '[0-9]+$')
fi

body="## How to release

The test APK is posted on this PR by **PR Full Debug Build** (installs as a separate \`.debug\` app next to your real one).

- **Beta:** Actions → **Release** → branch \`$branch\` → version \`$beta\` → tick **Pre-release** → Run.
- **Full release:** merge this PR, then Actions → **Release** → branch \`dev\` → version \`$target\` → leave Pre-release unticked → Run.

## Summary

The launcher's \`$target\`${nuvio:+, with Nuvio One $nuvio merged in}. Prepared and checked by the \"Launcher: ship\" workflow.

$changes

## PR type

- [ ] Reproducible bug fix
- [ ] UI glitch/bug fix
- [ ] Behavior bug/regression fix
- [ ] Small maintenance only, with no UI or behavior change
- [ ] Docs accuracy fix
- [ ] Translation/localization only
- [x] Approved larger or directional change

## Why

The next launcher version, as agreed for collaborator version pull requests.

## Issue or approval

Tracking issue: #$issue

## Reproduction steps

No reproduction steps: a version pull request bundling changes already reviewed and tested one by one.

## UI / behavior impact

- [ ] No UI change
- [ ] No behavior change
- [ ] UI changed only to fix a documented glitch/bug
- [ ] Behavior changed only to fix a documented bug/regression
- [x] UI change has explicit maintainer approval
- [x] Behavior change has explicit maintainer approval

## Policy check

- [x] I have read and understood \`CONTRIBUTING.md\`.
- [x] This PR fits an accepted contribution category.
- [x] Any feature, larger change, dependency addition, or architecture change has explicit maintainer approval.
- [x] This PR is focused on one problem or approved request.
- [x] This PR does not bundle unrelated refactors, cleanups, formatting, or drive-by changes.
- [x] This PR includes a linked issue, reproduction steps, and testing notes if it is a bug fix.
- [x] I listed the testing performed below.

## Scope boundaries

Only the changes listed above${nuvio:+ and the Nuvio One $nuvio merge}. Nuvio One code is changed only through the hooks in \`LAUNCHER_TOUCHPOINTS.md\`.

## Testing

Each change was tested on device during development. This branch passed the quick check (code map, touchpoints, Kotlin compile); the full debug build and its APK are on this PR.

## Screenshots / Video

Shown on each change's own pull request or issue.

## Breaking changes

None.

## Linked issues

#$issue"

if [ -n "$pr" ]; then
  gh pr edit "$pr" -R "$brock" --title "$title" --body "$body" >/dev/null
  url="https://github.com/$brock/pull/$pr"
  echo "Updated (the push restarts his debug build): $url" | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
else
  url=$(gh pr create -R "$brock" --head "$branch" --base dev --title "$title" --body "$body")
  echo "Sent to Brock: $url" | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
fi
