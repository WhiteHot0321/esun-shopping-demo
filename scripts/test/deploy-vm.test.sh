#!/usr/bin/env bash
# Stub-based tests for scripts/deploy-vm.sh and scripts/esun-deploy-entry (docs/tasks/075).
#
#   bash scripts/test/deploy-vm.test.sh
#
# `docker`, `curl` and `flock` are replaced by stubs on PATH; git is real (a throw-away bare remote plus clone). The docker stub
# models just enough state to make the gate honest: `up` records which backend image is "running", and that container only
# reports healthy (and curl only returns 200) when the image digest is not the deliberately bad one. So a failing gate and the
# rollback that follows are produced by the script's own control flow, not by a flag that skips the check.
#
# Not covered here (needs a real host): real Docker/Compose behaviour, real GHCR pulls, Caddy certificates, sshd forced
# commands. The flock stub always succeeds, except in case 12, which removes it and uses the real flock.
set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEPLOY="$SCRIPT_DIR/../deploy-vm.sh"
ENTRY="$SCRIPT_DIR/../esun-deploy-entry"
BASE=ghcr.io/whitehot0321/esun-shopping-demo
GOOD1="sha256:$(printf '1%.0s' $(seq 64))"
GOOD2="sha256:$(printf '2%.0s' $(seq 64))"
GOOD3="sha256:$(printf '5%.0s' $(seq 64))"
FE1="sha256:$(printf '3%.0s' $(seq 64))"
FE2="sha256:$(printf '4%.0s' $(seq 64))"
BAD="sha256:$(printf 'b%.0s' $(seq 64))"

# deploy-vm.sh refuses secret files that are not mode 600, which Git Bash on Windows cannot represent: fail loudly instead of
# reporting a misleading result there. Run this under Linux or WSL (CI does).
probe="$(mktemp)"; chmod 600 "$probe"
if [ "$(stat -c '%a' "$probe")" != 600 ]; then rm -f "$probe"; echo "this filesystem has no POSIX file modes; run the test under Linux/WSL" >&2; exit 2; fi
rm -f "$probe"

pass=0; fail=0
ok() { pass=$((pass + 1)); echo "  ok   $1"; }
bad() { fail=$((fail + 1)); echo "  FAIL $1"; }
assert_eq() { if [ "$2" = "$3" ]; then ok "$1"; else bad "$1 (expected '$3', got '$2')"; fi; }
assert_out() { if grep -qE -- "$2" <<<"$OUT"; then ok "$1"; else bad "$1 (output lacks /$2/)"; fi; }
assert_log() { if grep -qE -- "$2" "$T/stub/log" 2>/dev/null; then ok "$1"; else bad "$1 (log lacks /$2/)"; fi; }
assert_no_log() { if grep -qE -- "$2" "$T/stub/log" 2>/dev/null; then bad "$1 (log has /$2/)"; else ok "$1"; fi; }
count_log() { grep -cE -- "$1" "$T/stub/log" 2>/dev/null || true; }
line_of() { grep -nE -- "$1" "$T/stub/log" | head -1 | cut -d: -f1; }
state_val() { grep -E "^$1=" "$T/state/state" 2>/dev/null | cut -d= -f2-; }
head_sha() { git -C "$T/repo" rev-parse HEAD; }

make_fixture() {
  T="$(mktemp -d)"
  mkdir -p "$T/stub" "$T/stubbin" "$T/state"
  : > "$T/stub/log"

  cat > "$T/stubbin/docker" <<'EOF'
#!/usr/bin/env bash
echo "docker $*" >> "$STUB_LOG"
running="$(cat "$STUB_DIR/running_backend" 2>/dev/null || true)"
case "$1" in
  compose)
    sub=""
    for a in "$@"; do case "$a" in config|pull|up|ps|run) sub="$a"; break ;; esac; done
    # What real Compose prints when it cannot parse the env file (observed with v5.5.1): the offending value, on every subcommand.
    if [ "${STUB_ENV_UNPARSABLE:-0}" = 1 ]; then echo 'failed to read .env.prod: line 2: unterminated quoted value "FAKE-LEAKED-VALUE' >&2; exit 1; fi
    case "$sub" in
      config) exit 0 ;;
      pull) [ "${STUB_PULL_FAIL:-0}" = 1 ] && exit 1; exit 0 ;;
      up)
        n=0; while [ -e "$STUB_DIR/hold_up" ] && [ "$n" -lt 300 ]; do sleep 0.1; n=$((n + 1)); done
        printf '%s' "$BACKEND_IMAGE" > "$STUB_DIR/running_backend"
        echo "UP flags=[$*] BACKEND_IMAGE=$BACKEND_IMAGE FRONTEND_IMAGE=$FRONTEND_IMAGE" >> "$STUB_LOG"
        exit 0 ;;
      run)
        echo "RUN flags=[$*] running=$running" >> "$STUB_LOG"
        # As the real one: the cause is printed once, every later attempt only reports that a failed migration exists.
        if [ "${STUB_MIGRATE_FAIL:-0}" = 1 ] && [ -e "$STUB_DIR/migrate_failed" ]; then echo "ERROR: Detected failed migration"; exit 1; fi
        if [ "${STUB_MIGRATE_FAIL:-0}" = 1 ]; then touch "$STUB_DIR/migrate_failed"; echo "ERROR: Duplicate entry 'LEAKED-ROW-VALUE' for key 'x'"; exit 1; fi
        exit 0 ;;
      ps) echo "cid-${*: -1}"; exit 0 ;;
    esac ;;
  inspect)
    case "$*" in
      *Health.Status*) if [[ "$running" == *bbbbbbbb* ]]; then echo unhealthy; else echo healthy; fi ;;
      *.Config.Image*) echo "$running" ;;
      *.Name*) echo /esun-mysql-1 ;;
    esac ;;
  volume) [ -f "$STUB_DIR/has_volume" ]; exit $? ;;
  image) case "${*: -1}" in */backend@*) echo "${STUB_REVISION_BACKEND:-${STUB_REVISION:-}}" ;; */frontend@*) echo "${STUB_REVISION_FRONTEND:-${STUB_REVISION:-}}" ;; esac ;;
esac
EOF
  cat > "$T/stubbin/curl" <<'EOF'
#!/usr/bin/env bash
echo "curl $*" >> "$STUB_LOG"
if [[ "$(cat "$STUB_DIR/running_backend" 2>/dev/null)" == *bbbbbbbb* ]]; then printf 503; else printf 200; fi
EOF
  printf '#!/usr/bin/env bash\nexit 0\n' > "$T/stubbin/flock"
  # Only the final rename of the state file can be made to fail; every other mv is the real one.
  cat > "$T/stubbin/mv" <<'EOF'
#!/usr/bin/env bash
if [ "${STUB_STATE_FAIL:-0}" = 1 ] && [[ "${*: -1}" == */state ]]; then echo "mv: No space left on device" >&2; exit 1; fi
PATH=/usr/bin:/bin exec mv "$@"
EOF
  chmod +x "$T/stubbin/"*

  git init -q --bare "$T/remote.git"
  git clone -q "$T/remote.git" "$T/repo" 2>/dev/null
  (
    cd "$T/repo" || exit 1
    git config user.email t@example.com; git config user.name t; git config core.autocrlf false
    git checkout -q -b advanced-v2
    mkdir -p scripts
    printf 'services:\n  backend:\n    environment:\n      SPRING_PROFILES_ACTIVE: prod\n' > docker-compose.prod.yml
    # shellcheck disable=SC2016 # the stub script must expand these when it runs, not now
    printf '#!/usr/bin/env bash\necho "backup MYSQL_CONTAINER=$MYSQL_CONTAINER cmd=$1" >> "$STUB_LOG"\n' > scripts/mysql-backup.sh
    chmod +x scripts/mysql-backup.sh
    printf '.env.prod\n.backup-passphrase\nbackups/\n' > .gitignore
    git add -A && git commit -q -m c1
    echo two > f.txt && git add -A && git commit -q -m c2
    echo three > f.txt && git add -A && git commit -q -m c3
    git push -q origin advanced-v2 2>/dev/null
  )
  SHA1="$(git -C "$T/repo" rev-parse HEAD~2)"; SHA2="$(git -C "$T/repo" rev-parse HEAD~1)"; SHA3="$(git -C "$T/repo" rev-parse HEAD)"
  git -C "$T/repo" checkout -q --detach "$SHA1"   # like a fresh bootstrap clone: not at any deployed version
  printf 'DB_NAME=esun\nDOMAIN=shop.example.com   # real hostname\n' > "$T/repo/.env.prod"
  chmod 600 "$T/repo/.env.prod"
}

# run_deploy <script args...> (extra env via the STUB_* variables exported by the caller)
run_deploy() {
  OUT="$(env REPO_DIR="$T/repo" ENV_FILE="$T/repo/.env.prod" STATE_DIR="$T/state" HEALTH_TIMEOUT=1 FIRST_DEPLOY_HEALTH_TIMEOUT=1 \
        HEALTH_INTERVAL=0.2 BACKUP_PASSPHRASE_FILE="$T/repo/.backup-passphrase" BACKUP_DIR="$T/repo/backups" \
        STUB_DIR="$T/stub" STUB_LOG="$T/stub/log" PATH="$T/stubbin:$PATH" bash "$DEPLOY" "$@" 2>&1)"
  RC=$?
}

# Same, but nobody is reading the output any more: `true` exits at once, as a dropped SSH session does.
run_deploy_disconnected() {
  env REPO_DIR="$T/repo" ENV_FILE="$T/repo/.env.prod" STATE_DIR="$T/state" HEALTH_TIMEOUT=1 FIRST_DEPLOY_HEALTH_TIMEOUT=1       HEALTH_INTERVAL=0.2 BACKUP_PASSPHRASE_FILE="$T/repo/.backup-passphrase" BACKUP_DIR="$T/repo/backups"       STUB_DIR="$T/stub" STUB_LOG="$T/stub/log" PATH="$T/stubbin:$PATH" bash "$DEPLOY" "$@" 2>&1 | true
  RC="${PIPESTATUS[0]}"; OUT=""
}

echo "== 1. first deploy succeeds (no mysql volume yet)"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
assert_eq "exit 0" "$RC" 0
assert_out "first deploy says the backup is skipped" "FIRST DEPLOY.*backup skipped"
assert_no_log "no backup was attempted" "^backup "
assert_log "backend started by digest" "BACKEND_IMAGE=$BASE/backend@$GOOD1"
assert_log "frontend started by digest" "FRONTEND_IMAGE=$BASE/frontend@$FE1"
assert_log "only backend and caddy are pulled" "compose .*pull backend caddy$"
assert_no_log "no separate migration step without a database" "^RUN "
assert_eq "no whole-stack pull" "$(grep -cE 'compose .* pull$' "$T/stub/log")" 0
assert_log "gate resolves the real hostname to this host over https" "curl .*--resolve shop.example.com:443:127.0.0.1 .*https://shop.example.com/api/products/available"
assert_no_log "certificate verification is never disabled" "curl (.* )?(-k|--insecure)( |$)"
assert_eq "checkout is at the deployed sha" "$(head_sha)" "$SHA2"
assert_eq "state records the version" "$(state_val CURRENT_SHA)" "$SHA2"
assert_eq "no previous version yet" "$(state_val PREVIOUS_SHA)" ""

echo "== 2. second deploy: backup first, state shifts"
touch "$T/stub/has_volume"; : > "$T/stub/log"
STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
assert_eq "exit 0" "$RC" 0
assert_log "backup runs against the running mysql container" "^backup MYSQL_CONTAINER=esun-mysql-1 cmd=backup"
b="$(line_of '^backup ')"; u="$(line_of '^UP ')"; m="$(line_of '^RUN ')"
if [ -n "$b" ] && [ -n "$m" ] && [ -n "$u" ] && [ "$b" -lt "$m" ] && [ "$m" -lt "$u" ]; then ok "migration runs after the backup and before up"; else bad "migration runs after the backup and before up (backup=$b, run=$m, up=$u)"; fi
assert_log "migration runs alone, while the old backend is still the running one" "^RUN flags=\[.* run --rm --no-deps -T migrate\] running=$BASE/backend@$GOOD1$"
if [ -n "$b" ] && [ -n "$u" ] && [ "$b" -lt "$u" ]; then ok "backup happens before up"; else bad "backup happens before up (backup line=$b, up line=$u)"; fi
assert_eq "current is the new version" "$(state_val CURRENT_SHA)" "$SHA3"
assert_eq "previous is the old version" "$(state_val PREVIOUS_SHA)" "$SHA2"
assert_eq "previous backend digest kept" "$(state_val PREVIOUS_BACKEND)" "$GOOD1"
assert_eq "checkout at the new sha" "$(head_sha)" "$SHA3"

echo "== 3. gate fails -> automatic rollback to the last good version"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
touch "$T/stub/has_volume"; : > "$T/stub/log"; before="$(cat "$T/state/state")"
STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$BAD" "$FE2"
assert_eq "exit 10 (failed, rolled back, healthy)" "$RC" 10
assert_out "says it rolled back" "rolled back to $SHA2"
assert_eq "exactly one rollback up, with --no-deps" "$(count_log '^UP flags=\[.*--no-deps.*backend caddy')" 1
assert_log "rollback uses the previous good backend digest" "^UP flags=\[.*--no-deps.* BACKEND_IMAGE=$BASE/backend@$GOOD1"
assert_eq "migrate is not rerun: only the failed attempt did a full up" "$(count_log '^UP ' )" 2
assert_eq "checkout moved back" "$(head_sha)" "$SHA2"
assert_eq "state still points at the last good version" "$(cat "$T/state/state")" "$before"
assert_no_log "no compose logs are dumped" "compose .* logs"

echo "== 4. first deploy fails the gate -> nothing to roll back to"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$BAD" "$FE1"
assert_eq "exit 12" "$RC" 12
assert_out "explains there is no previous version" "no previous version to roll back to"
assert_eq "no rollback up was attempted" "$(count_log '--no-deps')" 0
assert_eq "no state recorded as good" "$(state_val CURRENT_SHA)" ""

echo "== 5. refused: downgrade, and a commit that is not on advanced-v2"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
: > "$T/stub/log"
STUB_REVISION="$SHA1" run_deploy deploy "$SHA1" "$GOOD2" "$FE2"
assert_eq "downgrade refused (exit 1)" "$RC" 1
assert_out "says why" "not a descendant"
assert_eq "nothing pulled or started" "$(count_log '^UP |pull')" 0
assert_eq "checkout unchanged" "$(head_sha)" "$SHA2"
git -C "$T/repo" checkout -q --detach "$SHA3" && git -C "$T/repo" commit -q --allow-empty -m local-only
LOCAL="$(git -C "$T/repo" rev-parse HEAD)"; git -C "$T/repo" checkout -q --detach "$SHA2"
STUB_REVISION="$LOCAL" run_deploy deploy "$LOCAL" "$GOOD2" "$FE2"
assert_eq "unpushed commit refused" "$RC" 1
assert_out "says it is not on the branch" "is not on advanced-v2"
assert_eq "still nothing started" "$(count_log '^UP |pull')" 0

echo "== 6. refused: image revision label does not match the sha"
make_fixture
STUB_REVISION="$SHA1" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
assert_eq "exit 1" "$RC" 1
assert_out "names the label" "revision label does not match"
assert_eq "nothing started" "$(count_log '^UP ')" 0
assert_eq "checkout restored" "$(head_sha)" "$SHA1"
assert_eq "no state written" "$(state_val CURRENT_SHA)" ""
STUB_REVISION_BACKEND="$SHA2" STUB_REVISION_FRONTEND="$SHA1" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
assert_eq "frontend label mismatch alone is refused" "$RC" 1
assert_out "names the label (frontend)" "frontend image revision label"
STUB_REVISION_BACKEND="$SHA1" STUB_REVISION_FRONTEND="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
assert_eq "backend label mismatch alone is refused" "$RC" 1
assert_out "names the label (backend)" "backend image revision label"
assert_eq "still nothing started" "$(count_log '^UP ')" 0

echo "== 7. refused: loose secret-file permissions, localhost domain, bad arguments"
make_fixture
chmod 644 "$T/repo/.env.prod"
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
assert_eq ".env.prod mode 644 refused" "$RC" 1
assert_out "says mode 600 is required" "must be mode 600"
assert_eq "docker never called" "$(count_log '^docker ')" 0
chmod 600 "$T/repo/.env.prod"; printf 'x' > "$T/repo/.backup-passphrase"; chmod 644 "$T/repo/.backup-passphrase"
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
assert_eq ".backup-passphrase mode 644 refused" "$RC" 1
chmod 600 "$T/repo/.backup-passphrase"
printf 'DOMAIN=localhost\n' > "$T/repo/.env.prod"
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
assert_eq "DOMAIN=localhost refused" "$RC" 1
printf 'DOMAIN=shop.example.com\n' > "$T/repo/.env.prod"
run_deploy deploy "${SHA2:0:39}" "$GOOD1" "$FE1";   assert_eq "short sha refused" "$RC" 1
run_deploy deploy "$SHA2" "sha256:zz" "$FE1";        assert_eq "malformed backend digest refused" "$RC" 1
run_deploy deploy "$SHA2" "$GOOD1";                  assert_eq "missing argument refused" "$RC" 1
run_deploy frobnicate;                               assert_eq "unknown command refused" "$RC" 1

echo "== 8. manual rollback goes to the previous version once"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
touch "$T/stub/has_volume"
STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
: > "$T/stub/log"
run_deploy rollback
assert_eq "exit 0" "$RC" 0
assert_log "rollback up has --no-deps and the previous digest" "^UP flags=\[.*--no-deps.* BACKEND_IMAGE=$BASE/backend@$GOOD1"
assert_eq "checkout at the previous sha" "$(head_sha)" "$SHA2"
assert_eq "current is now the rolled-back version" "$(state_val CURRENT_SHA)" "$SHA2"
assert_eq "no previous left" "$(state_val PREVIOUS_SHA)" ""
run_deploy rollback
assert_eq "second rollback refused" "$RC" 1
assert_out "says nothing to roll back to" "nothing to roll back to"

echo "== 9. forced-command entry point"
make_fixture
sed "s#^readonly DEPLOY_SCRIPT=.*#readonly DEPLOY_SCRIPT=$T/fake-deploy#" "$ENTRY" > "$T/entry"
printf '#!/usr/bin/env bash\necho "called $*" > "%s/entry-called"\nprintenv | grep -E "^(HEALTH_TIMEOUT|BACKEND_IMAGE|STATE_DIR)=" >> "%s/entry-called" || true\n' "$T" "$T" > "$T/fake-deploy"
chmod +x "$T/fake-deploy"
entry() { rm -f "$T/entry-called"; OUT="$(env SSH_ORIGINAL_COMMAND="$1" HEALTH_TIMEOUT=999 BACKEND_IMAGE=evil STATE_DIR=/evil bash "$T/entry" 2>&1)"; RC=$?; }
entry "deploy $SHA2 $GOOD1 $FE1"
assert_eq "valid deploy accepted" "$RC" 0
assert_eq "arguments passed through" "$(head -1 "$T/entry-called")" "called deploy $SHA2 $GOOD1 $FE1"
assert_eq "caller environment is not passed on" "$(tail -n +2 "$T/entry-called" | wc -l | tr -d ' ')" 0
entry "rollback"
assert_eq "rollback accepted" "$RC" 0
assert_eq "rollback arguments" "$(head -1 "$T/entry-called")" "called rollback"
nl=$'\n'
while IFS= read -r c; do
  entry "$c"
  if [ "$RC" = 2 ] && [ ! -e "$T/entry-called" ]; then ok "rejected: ${c//$nl/\\n}"; else bad "rejected: ${c//$nl/\\n} (rc=$RC)"; fi
done <<EOF
bash
ls -la
 deploy $SHA2 $GOOD1 $FE1
echo hi; deploy $SHA2 $GOOD1 $FE1
deploy $SHA2 $GOOD1 $FE1; id
deploy $SHA2 $GOOD1 $FE1 extra
deploy $SHA2 $GOOD1
deploy ${SHA2^^} $GOOD1 $FE1
deploy ${SHA2:0:39} $GOOD1 $FE1
deploy $SHA2 sha256:zz $FE1
rollback now
rollback; id
EOF
entry "deploy $SHA2 $GOOD1 $FE1${nl}rm -rf /"
if [ "$RC" = 2 ] && [ ! -e "$T/entry-called" ]; then ok "rejected: embedded newline"; else bad "rejected: embedded newline (rc=$RC)"; fi
OUT="$(env -u SSH_ORIGINAL_COMMAND bash "$T/entry" 2>&1)"; RC=$?
if [ "$RC" = 2 ] && [ ! -e "$T/entry-called" ]; then ok "rejected: interactive login (no command)"; else bad "rejected: interactive login (rc=$RC)"; fi

echo "== 10. an unparsable .env.prod is refused without quoting it into the (public) log"
make_fixture
STUB_ENV_UNPARSABLE=1 STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
assert_eq "deploy refused (exit 1)" "$RC" 1
assert_out "says the configuration is invalid" "compose configuration is invalid"
if grep -q "FAKE-LEAKED-VALUE" <<<"$OUT"; then bad "deploy output does not quote the env file"; else ok "deploy output does not quote the env file"; fi
assert_eq "nothing started" "$(count_log '^UP ')" 0
assert_eq "checkout restored" "$(head_sha)" "$SHA1"
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
touch "$T/stub/has_volume"
STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
: > "$T/stub/log"; before="$(cat "$T/state/state")"
STUB_ENV_UNPARSABLE=1 run_deploy rollback
assert_eq "rollback refused (exit 1)" "$RC" 1
if grep -q "FAKE-LEAKED-VALUE" <<<"$OUT"; then bad "rollback output does not quote the env file"; else ok "rollback output does not quote the env file"; fi
assert_eq "rollback started nothing" "$(count_log '^UP ')" 0
assert_eq "rollback left the checkout alone" "$(head_sha)" "$SHA3"
assert_eq "rollback left the state alone" "$(cat "$T/state/state")" "$before"

echo "== 11. the SSH session disappears mid-run: the deploy still finishes, and a failing one still rolls back"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
touch "$T/stub/has_volume"; : > "$T/stub/log"; before="$(cat "$T/state/state")"
STUB_REVISION="$SHA3" run_deploy_disconnected deploy "$SHA3" "$BAD" "$FE2"
assert_eq "bad deploy without a reader: exit 10" "$RC" 10
assert_log "bad deploy without a reader: rolled back to the good digest" "^UP flags=\[.*--no-deps.* BACKEND_IMAGE=$BASE/backend@$GOOD1"
assert_eq "bad deploy without a reader: the good backend is what runs" "$(cat "$T/stub/running_backend")" "$BASE/backend@$GOOD1"
assert_eq "bad deploy without a reader: checkout moved back" "$(head_sha)" "$SHA2"
assert_eq "bad deploy without a reader: state unchanged" "$(cat "$T/state/state")" "$before"
if grep -q "rolled back to $SHA2" "$T/state/deploy.log" 2>/dev/null; then ok "the host keeps the output nobody received"; else bad "the host keeps the output nobody received (no such line in deploy.log)"; fi
STUB_REVISION="$SHA3" run_deploy_disconnected deploy "$SHA3" "$GOOD2" "$FE2"
assert_eq "good deploy without a reader: exit 0" "$RC" 0
assert_eq "good deploy without a reader: recorded" "$(state_val CURRENT_SHA)" "$SHA3"
assert_eq "good deploy without a reader: the new backend is what runs" "$(cat "$T/stub/running_backend")" "$BASE/backend@$GOOD2"

echo "== 12. two runs at once (real flock): the second is refused and changes nothing"
make_fixture
rm -f "$T/stubbin/flock"
if ! command -v flock >/dev/null 2>&1; then
  bad "real flock is not installed; concurrency was not tested"
else
  touch "$T/stub/hold_up"
  ( STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"; echo "$RC" > "$T/first.rc" ) &
  n=0; while ! grep -qE '^docker compose .* up -d' "$T/stub/log" && [ "$n" -lt 200 ]; do sleep 0.1; n=$((n + 1)); done
  STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
  assert_eq "second deploy refused while the first holds the lock" "$RC" 1
  assert_out "says another run is active" "already running"
  run_deploy rollback
  assert_eq "rollback refused while the first holds the lock" "$RC" 1
  assert_eq "the refused runs did not move the checkout" "$(head_sha)" "$SHA2"
  rm -f "$T/stub/hold_up"; wait
  assert_eq "first deploy finished normally" "$(cat "$T/first.rc" 2>/dev/null)" 0
  assert_eq "only the first deploy started anything" "$(count_log '^UP ')" 1
  assert_eq "state is the first deploy's" "$(state_val CURRENT_SHA)" "$SHA2"
  STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
  assert_eq "the lock is free again afterwards" "$RC" 0
fi

echo "== 13. the SSH session disappears AND the host log cannot be written: the deploy still finishes, and a failing one still rolls back"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
touch "$T/stub/has_volume"; : > "$T/stub/log"; before="$(cat "$T/state/state")"
# tee -p stops once every output has failed. With the reader gone (case 11) and every write to the host log failing (ENOSPC),
# tee would exit and the next write by the script would hit a pipe nobody reads: SIGPIPE, with no rollback.
ln -sf /dev/full "$T/state/deploy.log"
STUB_REVISION="$SHA3" run_deploy_disconnected deploy "$SHA3" "$BAD" "$FE2"
assert_eq "bad deploy without reader or log: exit 10" "$RC" 10
assert_log "bad deploy without reader or log: rolled back to the good digest" "^UP flags=\[.*--no-deps.* BACKEND_IMAGE=$BASE/backend@$GOOD1"
assert_eq "bad deploy without reader or log: the good backend is what runs" "$(cat "$T/stub/running_backend")" "$BASE/backend@$GOOD1"
assert_eq "bad deploy without reader or log: checkout moved back" "$(head_sha)" "$SHA2"
assert_eq "bad deploy without reader or log: state unchanged" "$(cat "$T/state/state")" "$before"
STUB_REVISION="$SHA3" run_deploy_disconnected deploy "$SHA3" "$GOOD2" "$FE2"
assert_eq "good deploy without reader or log: exit 0" "$RC" 0
assert_eq "good deploy without reader or log: recorded" "$(state_val CURRENT_SHA)" "$SHA3"
assert_eq "good deploy without reader or log: the new backend is what runs" "$(cat "$T/stub/running_backend")" "$BASE/backend@$GOOD2"
rm -f "$T/state/deploy.log"

echo "== 14. a failing migration stops the deploy while the running version keeps serving"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
touch "$T/stub/has_volume"; : > "$T/stub/log"; before="$(cat "$T/state/state")"
STUB_MIGRATE_FAIL=1 STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
assert_eq "exit 13" "$RC" 13
assert_log "the backup was taken first" "^backup "
assert_eq "no container was started or replaced" "$(count_log '^UP ')" 0
assert_eq "the old backend is still the running one" "$(cat "$T/stub/running_backend")" "$BASE/backend@$GOOD1"
assert_eq "checkout restored" "$(head_sha)" "$SHA2"
assert_eq "state unchanged" "$(cat "$T/state/state")" "$before"
assert_out "says a manual repair is needed" "manual repair"
if grep -q "LEAKED-ROW-VALUE" <<<"$OUT" || grep -q "LEAKED-ROW-VALUE" "$T/state/deploy.log"; then bad "Flyway's output is not in the public log"; else ok "Flyway's output is not in the public log"; fi
if grep -q "LEAKED-ROW-VALUE" "$T/state/migrate.log"; then ok "Flyway's output is kept on the host"; else bad "Flyway's output is kept on the host"; fi
assert_eq "migrate.log is private" "$(stat -c '%a' "$T/state/migrate.log")" 600
: > "$T/stub/log"
STUB_MIGRATE_FAIL=1 STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
assert_eq "the next deploy is refused the same way" "$RC" 13
assert_eq "and still causes no restart" "$(count_log '^UP ')" 0
assert_eq "the original error is still in the log after the second attempt" "$(grep -cE 'LEAKED-ROW-VALUE|Detected failed' "$T/state/migrate.log")" 2
STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
assert_eq "after the repair the same deploy goes through" "$RC" 0

echo "== 15. the version is live but cannot be recorded: not reported as 'nothing was started'"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
touch "$T/stub/has_volume"; before="$(cat "$T/state/state")"
STUB_STATE_FAIL=1 STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
assert_eq "deploy: exit 14" "$RC" 14
assert_out "says the version is live" "$SHA3 is live and healthy"
assert_eq "the new backend keeps running (no rollback)" "$(cat "$T/stub/running_backend")" "$BASE/backend@$GOOD2"
assert_eq "state still names the last recorded version" "$(cat "$T/state/state")" "$before"
run_deploy rollback
assert_eq "a rollback now goes one step back, to the recorded version" "$RC/$(cat "$T/stub/running_backend")" "0/$BASE/backend@$GOOD1"
assert_eq "checkout and state agree with it" "$(head_sha)/$(cat "$T/state/state")" "$SHA2/$before"
STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
assert_eq "deploying again records it" "$RC/$(state_val CURRENT_SHA)" "0/$SHA3"
STUB_REVISION="$SHA3" STUB_STATE_FAIL=1 run_deploy deploy "$SHA3" "$GOOD3" "$FE2"
run_deploy rollback
assert_eq "with an older version on record too, that one is not used" "$RC/$(cat "$T/stub/running_backend")" "0/$BASE/backend@$GOOD2"
assert_eq "the record is untouched" "$(state_val CURRENT_BACKEND)/$(state_val PREVIOUS_BACKEND)" "$GOOD2/$GOOD1"
STUB_STATE_FAIL=1 run_deploy rollback
assert_eq "rollback: exit 14" "$RC" 14

echo "== 16. deploying the recorded commit again keeps the real rollback target"
make_fixture
STUB_REVISION="$SHA2" run_deploy deploy "$SHA2" "$GOOD1" "$FE1"
touch "$T/stub/has_volume"
STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD2" "$FE2"
STUB_REVISION="$SHA3" run_deploy deploy "$SHA3" "$GOOD3" "$FE2"
assert_eq "the new build is recorded" "$RC/$(state_val CURRENT_BACKEND)" "0/$GOOD3"
assert_eq "previous is still the older commit" "$(state_val PREVIOUS_SHA)/$(state_val PREVIOUS_BACKEND)" "$SHA2/$GOOD1"
run_deploy rollback
assert_eq "a rollback really changes the version" "$RC/$(cat "$T/stub/running_backend")" "0/$BASE/backend@$GOOD1"

echo
echo "passed: $pass, failed: $fail"
[ "$fail" -eq 0 ]
