#!/usr/bin/env bash
# Retry only the confirmed Maven Central HTTP 429 dependency-resolution failure.
# Preserve the Gradle command, its output, and its nonzero exit status.
set -uo pipefail
if (( $# == 0 )); then
    echo "Usage: $0 gradle-command [args...]" >&2
    exit 2
fi

log=$(mktemp) || exit 1
trap 'rm -f -- "$log"' EXIT

# Match Gradle's actual transport diagnostic, not an arbitrary mention of 429.
# Keep the host and Maven path explicit; never retry an unrelated server.
maven429() {
    local file=$1
    local request="Could not (GET|HEAD) "
    local response="Could not (GET|HEAD) 'https://(repo[.]maven[.]apache[.]org|repo1[.]maven[.]org)/maven2/[^']+'[.] Received status code 429 from server: Too Many Requests"
    # A single dependency-resolution failure, not a mixed/ordinary build failure.
    grep -Fq 'FAILURE: Build failed with an exception.' "$file" || return 1
    grep -Eq 'Could not resolve all (artifacts|files|dependencies)' "$file" || return 1
    grep -Eq "$response" "$file" || return 1
    if grep -E "$request" "$file" | grep -Ev "$response" >/dev/null; then
        return 1
    fi
    if grep -Ei '(^|[[:space:]])(e:|error:|fatal:)[[:space:]]|Compilation error|There were failing tests|Lint found (fatal )?errors|Build completed with [0-9]+ failures|Multiple build failures|Could not parse (POM|module metadata)|No matching variant|Connection timed out|UnknownHostException|PKIX path building failed|Could not find [^ ]+:[^ ]+:' "$file" >/dev/null; then
        return 1
    fi
    [[ $(grep -Fc '* What went wrong:' "$file") == 1 ]]
}

delays=(60 180 600)
for attempt in 0 1 2 3; do
    "$@" 2>&1 | tee "$log"
    statuses=("${PIPESTATUS[@]}")
    result=${statuses[0]}
    # Failed capture means we cannot reliably classify the error.
    if (( statuses[1] != 0 )); then
        (( result != 0 )) && exit "$result"
        exit "${statuses[1]}"
    fi
    (( result == 0 )) && exit 0
    if (( attempt == 3 )) || ! maven429 "$log"; then
        exit "$result"
    fi
    delay=${delays[$attempt]}
    echo "Maven Central returned HTTP 429; retrying Gradle in ${delay}s (attempt $((attempt + 2))/4)." >&2
    sleep "$delay" || exit "$result"
done
