#!/bin/sh
# Clone missing components beside this launcher checkout; never reset existing work.
set -eu
workspace=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
for component in toolkit core agenda browser chat email memo mines freecell sheet ssh system word server; do
  repository="pocket-office-$component"
  if [ -e "$workspace/$repository" ]; then
    printf 'Keeping existing %s\n' "$repository"
  else
    git clone -- "https://github.com/tader/$repository.git" "$workspace/$repository"
  fi
done
