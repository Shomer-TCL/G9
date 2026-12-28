#!/usr/bin/env bash
# Host-only fixture test; no downloads, Gradle or real waiting.
set -euo pipefail
root=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
mkdir -p "$tmp/bin"
export FIXTURE_DIR="$tmp"
export PATH="$tmp/bin:$PATH"

cat > "$tmp/bin/sleep" <<'STUB'
#!/usr/bin/env bash
printf '%s\n' "$1" >> "$FIXTURE_DIR/delays"
STUB
cat > "$tmp/bin/fake-gradle" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
count=0
[[ ! -f "$FIXTURE_DIR/count" ]] || read -r count < "$FIXTURE_DIR/count"
count=$((count + 1))
printf '%s\n' "$count" > "$FIXTURE_DIR/count"
[[ "$*" == "--no-daemon --console=plain :app:assembleRelease" ]] || exit 99
if [[ "$MODE" == recover && "$count" == 4 || "$MODE" == clean ]]; then
    echo 'BUILD SUCCESSFUL'
    exit 0
fi
if [[ "$MODE" == compile ]]; then
    printf '%s\n' 'FAILURE: Build failed with an exception.' '* What went wrong:' 'Compilation error'
    exit 23
fi
host=repo.maven.apache.org
[[ "$MODE" != foreign ]] || host=example.invalid
printf '%s\n' 'FAILURE: Build failed with an exception.' '* What went wrong:' \
    'Could not resolve all artifacts for configuration classpath.' \
    " > Could not GET 'https://$host/maven2/example/artifact/1/artifact-1.pom'. Received status code 429 from server: Too Many Requests"
if [[ "$MODE" == mixed ]]; then
    echo 'Compilation error'
elif [[ "$MODE" == multiple ]]; then
    echo '* What went wrong:'
elif [[ "$MODE" == other_http ]]; then
    echo " > Could not GET 'https://repo.maven.apache.org/maven2/example/other/1/other-1.pom'. Received status code 503 from server: Service Unavailable"
fi
exit $((40 + count))
STUB
chmod +x "$tmp/bin/"*
check_case() {
    export MODE=$1
    local rc=$2 requested_count=$3 expected_delays=$4 actual=0
    rm -f "$tmp/count"
    : > "$tmp/delays"
    bash "$root/retry-maven-429.sh" fake-gradle --no-daemon --console=plain :app:assembleRelease > "$tmp/output" 2>&1 || actual=$?
    [[ "$actual" == "$rc" ]] || { cat "$tmp/output"; echo "Wrong status for $MODE: $actual" >&2; exit 1; }
    [[ $(cat "$tmp/count") == "$requested_count" ]]
    [[ $(tr '\n' ' ' < "$tmp/delays" 2>/dev/null || true) == "$expected_delays" ]]
    echo "PASS $MODE"
}
check_case clean 0 1 ''
check_case recover 0 4 '60 180 600 '
check_case exhaust 44 4 '60 180 600 '
check_case compile 23 1 ''
check_case foreign 41 1 ''
check_case mixed 41 1 ''
check_case other_http 41 1 ''
check_case multiple 41 1 ''
