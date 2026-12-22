#!/usr/bin/env bash
set -euo pipefail

# Idempotently creates and populates a GitHub Projects V2 Kanban board for NexusPay.
#
# Prerequisites:
#   gh auth refresh -s project
#   jq (or python3) installed
#
# Usage:
#   ./scripts/setup-github-project.sh [OWNER] [REPO] [PROJECT_TITLE]

OWNER="${1:-neolia-monu}"
REPO="${2:-spring-boot-tech}"
PROJECT_TITLE="${3:-NexusPay Roadmap & Delivery}"
FULL_REPO="${OWNER}/${REPO}"

if ! command -v gh >/dev/null 2>&1; then
  echo "Error: GitHub CLI (gh) is required." >&2
  exit 1
fi

if ! command -v jq >/dev/null 2>&1; then
  echo "Error: jq is required (brew install jq / apt-get install jq)." >&2
  exit 1
fi

echo "Checking GitHub CLI authentication scopes..."
AUTH_STATUS="$(gh auth status 2>&1 || true)"
if ! printf "%s\n" "${AUTH_STATUS}" | grep -q "project"; then
  echo "Warning: your gh token appears to be missing the 'project' scope." >&2
  echo "Run: gh auth refresh -s project" >&2
  exit 1
fi

echo "Looking for existing project '${PROJECT_TITLE}' owned by '${OWNER}'..."
PROJECT_NUMBER="$(gh project list --owner "${OWNER}" --format json | jq -r --arg title "${PROJECT_TITLE}" '.projects[] | select(.title == $title) | .number' | head -n 1)"

if [ -z "${PROJECT_NUMBER}" ] || [ "${PROJECT_NUMBER}" = "null" ]; then
  echo "Creating project '${PROJECT_TITLE}'..."
  PROJECT_NUMBER="$(gh project create --owner "${OWNER}" --title "${PROJECT_TITLE}" --format json | jq -r '.number')"
  echo "Created project #${PROJECT_NUMBER}"
else
  echo "Found existing project #${PROJECT_NUMBER} — reusing idempotently."
fi

echo "Fetching existing project items..."
EXISTING_URLS="$(gh project item-list "${PROJECT_NUMBER}" --owner "${OWNER}" --limit 200 --format json 2>/dev/null | jq -r '.items[]?.content.url // empty' || true)"

echo "Fetching all issues from ${FULL_REPO}..."
ISSUES_JSON="$(gh issue list --repo "${FULL_REPO}" --state all --limit 200 --json number,title,url)"

ADDED=0
SKIPPED=0
while IFS=$'\t' read -r NUM TITLE URL; do
  [ -z "${URL}" ] && continue
  if printf "%s\n" "${EXISTING_URLS}" | grep -Fxq "${URL}"; then
    echo "  [skip] #${NUM} ${TITLE}"
    SKIPPED=$((SKIPPED + 1))
  else
    if gh project item-add "${PROJECT_NUMBER}" --owner "${OWNER}" --url "${URL}" >/dev/null; then
      echo "  [add ] #${NUM} ${TITLE}"
      ADDED=$((ADDED + 1))
    else
      echo "  [warn] Failed to add #${NUM} (${URL})" >&2
    fi
  fi
done < <(printf "%s\n" "${ISSUES_JSON}" | jq -r 'sort_by(.number)[] | [.number, .title, .url] | @tsv')

echo ""
echo "Done! Added: ${ADDED}, Skipped (already present): ${SKIPPED}."
echo "View board: https://github.com/users/${OWNER}/projects/${PROJECT_NUMBER}"
