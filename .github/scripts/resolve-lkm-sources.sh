#!/bin/sh
set -eu

sources=
for branch in kow xx next official resuki; do
    commit=$(git log -1 --format='%H,%ct,%cd %s' --date=format:%z "origin/$branch~1")
    if [ "${commit#* }" != extra ]; then
        echo "origin/$branch~1 is not the extra commit" >&2
        exit 1
    fi
    sources="${sources:+$sources }$branch=${commit%% *}"
done
printf 'lkm_sources=%s\n' "$sources" >> "$GITHUB_OUTPUT"
