#!/usr/bin/env bash
set -euo pipefail

branch=$(git branch --show-current)
if [[ -z "$branch" || "$branch" = "main" ]]; then
  printf '%s\n' 'Switch to the task branch before syncing to GitHub.' >&2
  exit 1
fi

github_config="$HOME/ojtime-github"
if [[ ! -r "$github_config/known_hosts" || ! -r "$github_config/deploy_ed25519" ]]; then
  printf '%s\n' 'The OJTime GitHub SSH configuration is unavailable on this server account.' >&2
  exit 1
fi

export GIT_SSH_COMMAND="ssh -o BatchMode=yes -o StrictHostKeyChecking=yes -o UserKnownHostsFile='$github_config/known_hosts' -o IdentitiesOnly=yes -i '$github_config/deploy_ed25519' -o ConnectTimeout=10"
git push git@github.com:LDerzH/ojtime.git "refs/heads/$branch:refs/heads/$branch"
