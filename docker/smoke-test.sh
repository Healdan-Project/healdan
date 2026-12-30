#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

# End-to-end acceptance test for the compose stack (spec §10). Runs as its own compose project with its own
# env file and removes everything it created on exit. Usage: docker/smoke-test.sh
# SMOKE_BUILD=0 docker/smoke-test.sh tests the image an earlier run of the same project built, <project>:local,
# instead of building one, and SMOKE_BUILD=0 LOGICALDOC_IMAGE=<image> another image (CI builds it beforehand with
# Buildx).
# Two can run on one machine at once, each with a project name and host ports of its own, for example:
#   SMOKE_PROJECT=smoke-b SMOKE_PORT=28080 SMOKE_KEYCLOAK_PORT=28180 SMOKE_GARAGE_PORT=23900 docker/smoke-test.sh
# A run that fails prints what it can of the stack's logs, then removes the stack. SMOKE_RESULTS=<folder>, empty or not
# yet there (in a folder that is, and that Docker can mount), also keeps what can't be printed: under logs/ the
# server's logs folder whole (Tomcat's access log, dms.log and each log of its own a task writes), the app's output in
# app-output.log, and under e2e-results/ each failed browser test's trace and screenshot (docker/tests/test-web.sh's
# WEB_RESULTS). A run that passes leaves no folder. CI sets it, and uploads the folder when the job fails.
# SMOKE_BROWSERS=chromium or SMOKE_BROWSERS=webkit runs step 9's browser tests in that browser alone (test-web.sh's
# WEB_BROWSERS); both is the default. CI names one on each architecture for a pull request. SMOKE_SKIP_A11Y=1 leaves
# out step 9's accessibility specs (test-web.sh's WEB_SKIP_A11Y), which a pull request's WebKit job does.
set -euo pipefail
# Before the cd, so a relative folder is the caller's
RESULTS=${SMOKE_RESULTS:-}
case $RESULTS in '' | /*) ;; *) RESULTS=$PWD/$RESULTS ;; esac
cd "$(dirname "$0")/.."
. docker/tests/lib.sh
. docker/tests/lib/api-session.sh

# The Compose project, which names the stack's containers, volumes and network. CI keeps the default.
PROJECT=${SMOKE_PROJECT:-logicaldoc-smoke}
# Lowercase letters and digits joined by - or _, which is both a Compose project name and an image name.
if ! [[ $PROJECT =~ ^[a-z0-9]+([-_][a-z0-9]+)*$ ]]; then
  echo "SMOKE_PROJECT '$PROJECT' isn't a project name this script takes: lowercase letters and digits, joined by - or _"
  exit 1
fi
# The image the app runs, which the build tags. The project names it: a second run's build would otherwise retag it,
# and step 8 would start this run's app again on the other run's image.
IMAGE=${LOGICALDOC_IMAGE:-$PROJECT:local}
PORT=${SMOKE_PORT:-18080}
BASE="http://127.0.0.1:$PORT"
# The stand-in sign-in provider's host port (docker/tests/compose.signin.yaml), on 127.0.0.1 only.
KEYCLOAK_PORT=${SMOKE_KEYCLOAK_PORT:-18180}
# The stand-in S3 server's host port (docker/tests/compose.storage.yaml), on 127.0.0.1 only.
GARAGE_PORT=${SMOKE_GARAGE_PORT:-13900}
# The browsers step 9 runs the specs in: chromium, webkit or both, the default. And whether it leaves out the
# accessibility specs: 1 does, 0 (the default) runs them.
BROWSERS=${SMOKE_BROWSERS:-chromium webkit}
SKIP_A11Y=${SMOKE_SKIP_A11Y:-0}

# The refusals below come before this run claims anything, and it shows them all before it stops.
refused=0
# A run claims its project with a container (see the trap below). A claimed project is another run's, which may still
# be building, or was left by one stopped before it could remove its stack. A project with containers or volumes and no
# claim is another stack, such as a development stack, which this script never offers to remove.
CLAIM=$PROJECT-claim
if [ -n "$(docker ps -aq --filter "label=healdan.smoke-claim=$PROJECT")" ]; then
  echo "Another smoke test is using Compose project $PROJECT, or one stopped before it could remove its stack. Set"
  echo "SMOKE_PROJECT to another name, or, once no run is using it, remove it:"
  echo "  docker rm -f $CLAIM && (cd / && docker compose -p $PROJECT down -v --remove-orphans)"
  refused=1
elif [ -n "$(docker ps -aq --filter "label=com.docker.compose.project=$PROJECT"
  docker volume ls -q --filter "label=com.docker.compose.project=$PROJECT")" ]; then
  echo "Compose project $PROJECT has containers or volumes that no smoke test claimed: it's another stack, which this"
  echo "script leaves alone. Set SMOKE_PROJECT to another name."
  refused=1
fi
# usable_port <setting> <port>: refuses one that isn't a port number, and one something already answers on, such as
# another run's stack or the claim that holds its ports while it builds.
usable_port() {
  if ! [[ $2 =~ ^[0-9]{1,5}$ ]] || [ "$2" -lt 1 ] || [ "$2" -gt 65535 ]; then
    echo "$1 '$2' isn't a port number: set it to one from 1 to 65535"
    refused=1
  elif (exec 3<>"/dev/tcp/127.0.0.1/$2") 2>/dev/null; then
    echo "Port $2 on 127.0.0.1 is in use, by another smoke test or something else: set $1 to a free one"
    refused=1
  fi
}
usable_port SMOKE_PORT "$PORT"
usable_port SMOKE_KEYCLOAK_PORT "$KEYCLOAK_PORT"
usable_port SMOKE_GARAGE_PORT "$GARAGE_PORT"
# Before the build, so a browser misspelt fails now and not at step 9
web_browsers SMOKE_BROWSERS "$BROWSERS" || refused=1
web_skip_a11y SMOKE_SKIP_A11Y "$SKIP_A11Y" || refused=1
# Without LOGICALDOC_IMAGE, SMOKE_BUILD=0 tests the image an earlier run of this project built, not the one docker
# compose build tags (logicaldoc-community:local), so step 1 says when it was built.
if [ "${SMOKE_BUILD:-1}" = 0 ] && [ -z "${LOGICALDOC_IMAGE:-}" ] && ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
  echo "SMOKE_BUILD=0 tests $IMAGE, which a run of project $PROJECT builds, and there's none. Run without SMOKE_BUILD=0,"
  echo "or name the image with LOGICALDOC_IMAGE, such as logicaldoc-community:local, which docker compose build tags."
  refused=1
fi
# What a failed run keeps goes into a folder with nothing of another run's in it (docker/tests/lib.sh's results_folder)
if [ -n "$RESULTS" ]; then results_folder SMOKE_RESULTS "$RESULTS" || refused=1; fi
# HEALDAN_BUILD_CA names a file of CA certificates the build and step 9's npm ci trust, for a machine whose HTTPS a
# proxy re-signs (docker/tests/lib.sh)
build_ca_usable || refused=1
[ "$refused" = 0 ] || exit 1

WORK=$(mktemp -d)
ENV_FILE=$WORK/smoke.env
# The web sessions' cookie jars (docker/tests/lib/api-session.sh) go in WORK, which cleanup removes
API_SESSION_DIR=$WORK
# Awkward on purpose: exercises .env quoting, context.properties escaping and the JDBC login.
PW='sm0ke,p=a\ss $x #1 é:! '

# The stack logs in UTC, as do the FAIL lines (docker/tests/lib.sh), even when the shell sets another zone.
export TZ=UTC

# docker/tests/compose.smoke.yaml makes Healdan seed a Store, template, client and matter to upload into.
# docker/tests/compose.signin.yaml adds a stand-in sign-in provider, Keycloak, and makes Healdan seed its setup.
# docker/tests/compose.storage.yaml adds a stand-in S3 server, Garage, and makes Healdan seed a backend and a Store
# on it.
# docker/tests/compose.accesslog.yaml gives Tomcat an access log, for a failed run to read (smoke_server_xml below).
compose() {
  docker compose -p "$PROJECT" --env-file "$ENV_FILE" -f compose.yaml -f docker/tests/compose.smoke.yaml \
    -f docker/tests/compose.signin.yaml -f docker/tests/compose.storage.yaml -f docker/tests/compose.accesslog.yaml "$@"
}
# The smoke stack's server.xml: the one in the image under test, with one valve added to its Host, Tomcat's access log.
# It's made from the image's own file, so the stack still runs what the image ships, and docker/server.xml, which has no
# access log, can't drift from it. The log goes beside dms.log in the repository volume, which step 8's restart keeps,
# so it covers the whole run. A line is the request's start and end, the client's port (one connection's requests share
# it), the thread that served it, the method, the path with its query, or with Tomcat's - for none, the status, the
# bytes sent and the time taken in microseconds:
#   2026-11-20 07:15:02.123 07:15:02.180 rp=51234 http-nio-8080-exec-7 GET /api/v1/me- 200 412 57012us
# Tomcat writes the line when the answer ends, unbuffered, so a failed run reads every request answered so far. A
# second valve logs a request Tomcat has been serving for 10 seconds while it still runs, with its thread's stack, in
# the app's output, so a request with no line is one Tomcat never had, or one it was still serving and said so.
# The file is in the checkout, one a project, as a Docker engine in a VM may not see WORK (Colima shares only the home
# folder) but sees the checkout, which the stack mounts other files from. docker/tests/.gitignore leaves it out.
SERVER_XML=$PWD/docker/tests/.smoke-$PROJECT.server.xml
ACCESS_LOG=/opt/logicaldoc/repository/logs/access.log
smoke_server_xml() {
  local target
  local access='<Valve className="org.apache.catalina.valves.AccessLogValve" directory="/opt/logicaldoc/repository/logs"'
  access+=' prefix="access" suffix=".log" rotatable="false" buffered="false" encoding="UTF-8"'
  access+=' pattern="%{begin:yyyy-MM-dd HH:mm:ss.SSS}t %{end:HH:mm:ss.SSS}t rp=%{remote}p %I %m %U%q %s %b %Dus" />'
  local stuck='<Valve className="org.apache.catalina.valves.StuckThreadDetectionValve" threshold="10" />'
  # Where compose.accesslog.yaml mounts it, which has to be the file the image's Tomcat reads
  target=$(compose config --format json | jq -r --arg source "$SERVER_XML" \
    '.services.app.volumes[] | select(.type == "bind" and .source == $source) | .target')
  docker run --rm --entrypoint sh "$IMAGE" -c 'if [ "$1" != "$CATALINA_HOME/conf/server.xml" ]; then
      echo "  Tomcat reads $CATALINA_HOME/conf/server.xml in the image, and docker/tests/compose.accesslog.yaml mounts the file at $1" >&2
      exit 1
    fi
    cat "$1"' sh "$target" > "$WORK/server.image.xml" || { echo "  couldn't read the image's server.xml"; return 1; }
  awk -v access="$access" -v stuck="$stuck" \
    '/<\/Host>/ { print "        " access; print "        " stuck; added++ } { print } END { exit added == 1 ? 0 : 1 }' \
    "$WORK/server.image.xml" > "$SERVER_XML" \
    || { echo "  the image's server.xml hasn't one </Host> to add the valves before"; return 1; }
  # Tomcat reads it as the image's user, whatever this shell's umask made of it
  chmod 644 "$SERVER_XML"
}
# The access log's first line, which is the first request Tomcat answered
access_log_first() { compose exec -T app head -n 1 "$ACCESS_LOG" 2>/dev/null; }
# The time step 9 began, as the access log writes times, once its browser tests have failed and no step before them
# had: a failed run then shows that step's slow requests, and otherwise the whole run's
WEB_FROM=
# db_query <SQL>: the app's database, as the app's role over TCP, as the app connects; rows tab-separated, no headers
db_query() {
  compose exec -T db sh -c 'PGPASSWORD="$HEALDAN_DB_PASSWORD" psql -X -q -At -F "$(printf "\t")" -h 127.0.0.1 -U "$HEALDAN_DB_USER" -d "$HEALDAN_DB_NAME" -c "$1"' sh "$1"
}
# PostgreSQL's own log (PostgreSQL spec section 10.1): a statement PostgreSQL refuses is an ERROR line there, whatever
# the Java around it swallowed. docker/tests/db-log-expected.txt lists those a run is expected to have, one extended
# regular expression a line, each with its reason above it. A line it doesn't expect is printed and fails the run: it's
# a finding, not a pattern to add. Until 2026-11-20 it printed and passed, while the list held for five consecutive
# runs of CI on each architecture, each run's "PostgreSQL's log" lines reporting 0 unexpected (the plan's Task 23,
# Step 6, and its Decision Log 54).
# A log that can't be read, or isn't PostgreSQL's, fails too: a clean log has to be one that was read.
DB_LOG_SERVICE=db
DB_LOG_EXPECTED=docker/tests/db-log-expected.txt
# db_log_errors <log file>: each line of the log that holds ERROR:, with the first line of the statement PostgreSQL
# logged after it for the same process, if it did, appended as " STATEMENT:  <statement>". Its DETAIL, which can quote
# a row's values, is left out.
db_log_errors() {
  awk '
    function pid(line) { return match(line, /\[[0-9]+\]/) ? substr(line, RSTART, RLENGTH) : "" }
    function flush() { if (entry != "") print entry; entry = "" }
    index($0, "ERROR:") { flush(); entry = $0; owner = pid($0); next }
    entry != "" && pid($0) == owner && index($0, " STATEMENT:  ") { print entry substr($0, index($0, " STATEMENT:  ")); entry = ""; next }
    entry != "" && pid($0) == owner && $0 ~ / (DETAIL|HINT|CONTEXT|QUERY|LOCATION):  / { next }
    # A line without a time, such as the second line of a statement, belongs to the entry before it
    /^[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9] / { flush() }
    END { flush() }' "$1"
}
# check_db_log <the steps the db container's log covers>: reads the db service's whole log, and fails when it can't, when
# it's empty or isn't PostgreSQL's (no "database system is ready to accept connections"), and when the list of
# expected lines can't be read. Then it prints the lines read, the ERROR lines' count, expected and unexpected, how many
# each pattern matched, and the unexpected lines, the first 50, and fails when there's one.
check_db_log() {
  local log=$WORK/db-log lines=$WORK/db-log-errors patterns=$WORK/db-log-patterns status=0 read_lines total unexpected pattern
  compose logs --no-log-prefix "$DB_LOG_SERVICE" > "$log" 2> "$log.err" || status=$?
  if [ "$status" != 0 ]; then
    echo "  couldn't read the $DB_LOG_SERVICE service's log (exit status $status): $(tail -n 3 "$log.err")"
    return 1
  fi
  read_lines=$(wc -l < "$log" | tr -d ' ')
  if [ "$read_lines" = 0 ]; then
    echo "  the $DB_LOG_SERVICE service's log is empty"
    return 1
  fi
  if ! grep -qF 'database system is ready to accept connections' "$log"; then
    echo "  the $read_lines lines of the $DB_LOG_SERVICE service's log have no 'database system is ready to accept" \
      "connections': they aren't PostgreSQL's log"
    return 1
  fi
  if ! [ -f "$DB_LOG_EXPECTED" ] || ! [ -r "$DB_LOG_EXPECTED" ]; then
    echo "  there's no readable list of the expected lines at '$DB_LOG_EXPECTED'"
    return 1
  fi
  # grep's 1 is a list with no pattern; 2 is a list it couldn't read
  status=0
  grep -vE '^[[:space:]]*(#|$)' "$DB_LOG_EXPECTED" > "$patterns" || status=$?
  if [ "$status" -gt 1 ]; then
    echo "  couldn't read the list of the expected lines at '$DB_LOG_EXPECTED'"
    return 1
  fi
  db_log_errors "$log" > "$lines"
  total=$(wc -l < "$lines" | tr -d ' ')
  # With no pattern, grep -f matches nothing, so every line is unexpected
  unexpected=$(grep -cvEf "$patterns" "$lines" || true)
  # A pattern grep can't read leaves no count: then every line counts as unexpected
  unexpected=${unexpected:-$total}
  echo "PostgreSQL's log, $1: $read_lines lines read, $total ERROR lines, $((total - unexpected)) expected and $unexpected unexpected"
  while IFS= read -r pattern; do
    echo "  $(grep -cE -- "$pattern" "$lines" || true)  $pattern" | cut -c 1-160
  done < "$patterns"
  if [ "$unexpected" != 0 ]; then
    echo "  unexpected, which fail the run:"
    grep -vEf "$patterns" "$lines" | head -n 50 | cut -c 1-400 | sed 's/^/    /'
  fi
  [ "$unexpected" = 0 ]
}
# The app writes its warnings to dms.log in the repository volume, not to stdout, and step 8 replaces the container
# but keeps the volume, so the log covers the whole run. docker cp reads it from a stopped container too.
# Tomcat's access log is beside it (smoke_server_xml above). With SMOKE_RESULTS the whole folder goes there, as some
# loggers write only to a file of their own (the Indexer's to indexertask.log), and so does the app's whole output,
# where Tomcat's own warnings go, a request it has been serving for 10 seconds among them.
show_server_log() {
  local cid dir=$WORK/logs
  cid=$(compose ps -aq app 2>/dev/null | head -1)
  if [ -z "$cid" ] || ! docker cp "$cid:/opt/logicaldoc/repository/logs/." "$dir" >/dev/null 2>&1; then
    echo "== no dms.log or access.log to show"
    return 0
  fi
  # Before the lines below add their own files to the folder
  if [ -n "$RESULTS" ] && mkdir -p "$RESULTS"; then
    cp -R "$dir" "$RESULTS/logs"
    compose logs --no-log-prefix app > "$RESULTS/app-output.log" 2>&1
  fi
  if [ -f "$dir/dms.log" ]; then show_dms_log "$dir"; else echo "== no dms.log to show"; fi
  if [ -f "$dir/access.log" ]; then show_slow_requests "$dir/access.log"; else echo "== no access.log to show"; fi
}
# show_slow_requests <access log>: the requests Tomcat took 2 seconds or more to answer, the last 40 of them. When
# step 9 was the first step to fail, those since it began: a browser test that waited on a request finds it here, or
# learns that the server answered it at once or not at all. Otherwise the whole run's, which has slow requests of its
# own (a start's first pages, the previews, step 5f's outage).
show_slow_requests() {
  local slow=$WORK/slow-requests of="the run's"
  [ -z "$WEB_FROM" ] || of="those since step 9 began, at ${WEB_FROM#* },"
  awk -v from="$WEB_FROM" '{ us = $NF; sub(/us$/, "", us) } us + 0 >= 2000000 && ($1 " " $2) >= from' "$1" > "$slow"
  echo "== access.log: $(wc -l < "$1" | tr -d ' ') requests; of $of $(wc -l < "$slow" | tr -d ' ') took 2 s or more" \
    "(start, end, client's port, thread, request, status, bytes, time taken; times in UTC)"
  tail -n 40 "$slow" | cut -c 1-300
}
show_dms_log() {
  local dir=$1 f last
  # It rolls over at 5 MB into dms.log.1, .2, …, the higher the newer.
  for f in "$dir"/dms.log.[0-9] "$dir/dms.log"; do [ -f "$f" ] && cat "$f"; done > "$dir/run.log"
  # An entry starts "dd.MM.yyyy HH:mm:ss,SSS LEVEL". A warning or error keeps its exception's messages and "Caused
  # by" lines, without the stack frames.
  awk '/^[0-9][0-9]\.[0-9][0-9]\.[0-9][0-9][0-9][0-9] / { keep = $3 ~ /^(WARN|ERROR|FATAL)$/ }
       keep && !/^[[:space:]]+(at |\.\.\. [0-9]+ more)/' "$dir/run.log" > "$dir/problems.log"
  echo "== dms.log: the last 200 lines of the run's $(grep -cE '^[0-9.]{10} [0-9:,]{12} (WARN|ERROR|FATAL)' \
    "$dir/run.log") warnings and errors (times in UTC)"
  tail -n 200 "$dir/problems.log" | cut -c 1-400
  # A request that failed with a 500 keeps its frames, which say where: the last three, 80 lines each at most. A
  # client that went away (Tomcat's ClientAbortException as the exception or one of its causes, as ProblemMapper
  # checks, not one suppressed) isn't one, though a server from before ProblemMapper knew it logged it as one.
  awk 'function flush() { if (keep && !gone) printf "%s", entry; entry = "" }
       /^[0-9][0-9]\.[0-9][0-9]\.[0-9][0-9][0-9][0-9] / { flush(); n++; keep = /API request failed/; gone = 0; lines = 0 }
       keep && /^(Caused by: )?org\.apache\.catalina\.connector\.ClientAbortException/ { gone = 1 }
       keep && lines++ < 80 { entry = entry n "\t" $0 "\n" }
       END { flush() }' "$dir/run.log" > "$dir/failed.log"
  if [ -s "$dir/failed.log" ]; then
    echo "== dms.log: the last three requests that failed, with their frames"
    last=$(cut -f1 "$dir/failed.log" | uniq | tail -n 3 | head -1)
    awk -F'\t' -v from="$last" '$1 >= from { sub(/^[^\t]*\t/, ""); print }' "$dir/failed.log" | cut -c 1-300
  fi
  echo "== dms.log: its last 40 lines"
  tail -n 40 "$dir/run.log" | cut -c 1-400
}
cleanup() {
  local status=$?
  # Nothing here may stop the stack's removal.
  set +e
  if [ "$status" != 0 ]; then
    echo "== the app container's last 150 lines of output"
    compose logs --no-log-prefix --tail 150 app
    echo "== Keycloak's last 40 lines of output"
    compose logs --no-log-prefix --tail 40 keycloak
    echo "== Garage's last 40 lines of output, and its setup's"
    compose logs --no-log-prefix --tail 40 garage
    compose logs --no-log-prefix --tail 20 garage-setup
    echo "== PostgreSQL's last 100 lines"
    compose logs --no-log-prefix --tail 100 db
    show_server_log
  fi
  # A browser container that test-web.sh left on the stack's network (a run stopped in step 9) would keep Compose from
  # removing the network
  local network left
  for network in $(docker network ls -q --filter "label=com.docker.compose.project=$PROJECT"); do
    left=$(docker ps -aq --filter label=healdan.web-browsers --filter "network=$network")
    [ -z "$left" ] || docker rm -f $left >/dev/null 2>&1
  done
  compose down -v --remove-orphans >/dev/null 2>&1
  docker rm -f "$CLAIM" >/dev/null 2>&1
  rm -rf "$WORK"
  rm -f "$SERVER_XML"
  # SMOKE_RESULTS: a run that kept nothing leaves no folder it made, and one that kept something says where
  [ -z "$RESULTS" ] || results_finish "$RESULTS"
}
# The claim: a container named for the project, which Docker makes only once, so of two runs started together one
# gets it. Running, it holds the three ports through the build, where another run's check above finds them in use,
# until step 1 stops it just before the stack takes them. Stopped, it still claims the project until cleanup removes
# it. The trap is set only once this run has it, so cleanup only ever removes the stack this run made. Its image is the
# one compose.storage.yaml's garage-setup runs.
if ! docker create --name "$CLAIM" --label "healdan.smoke-claim=$PROJECT" -p "127.0.0.1:$PORT:80" \
  -p "127.0.0.1:$KEYCLOAK_PORT:80" -p "127.0.0.1:$GARAGE_PORT:80" busybox:1.37 sleep 86400 >/dev/null; then
  echo "Couldn't claim Compose project $PROJECT with a container named $CLAIM (Docker's message above): another run"
  echo "may have claimed it just now. Set SMOKE_PROJECT to another name."
  rm -rf "$WORK"
  exit 1
fi
if ! docker start "$CLAIM" >/dev/null; then
  docker rm -f "$CLAIM" >/dev/null
  echo "Docker couldn't publish this run's ports (its message above names the one in use): set SMOKE_PORT,"
  echo "SMOKE_KEYCLOAK_PORT or SMOKE_GARAGE_PORT, whichever it is, to a free one"
  rm -rf "$WORK"
  exit 1
fi
trap cleanup EXIT

printf "DB_PASSWORD='%s'\nLOGICALDOC_IMAGE=%s\nLOGICALDOC_PORT=%s\nSMOKE_KEYCLOAK_PORT=%s\nSMOKE_GARAGE_PORT=%s\n" \
  "$PW" "$IMAGE" "$PORT" "$KEYCLOAK_PORT" "$GARAGE_PORT" > "$ENV_FILE"
printf "SMOKE_SERVER_XML='%s'\n" "$SERVER_XML" >> "$ENV_FILE"

# Fixtures: a 16x16 PNG, a one-page PDF with a correct xref table and a one-paragraph .docx.
python3 - "$WORK" <<'PY'
import pathlib, struct, sys, zipfile, zlib
out = pathlib.Path(sys.argv[1])
def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
raw = b"".join(b"\x00" + b"\xff\x00\x00" * 16 for _ in range(16))
out.joinpath("smoke.png").write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 2, 0, 0, 0))
                                      + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
content = b"BT /F1 24 Tf 30 100 Td (smoke test) Tj ET"
objects = [
    b"<< /Type /Catalog /Pages 2 0 R >>",
    b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
    b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 200] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
    b"<< /Length %d >>\nstream\n" % len(content) + content + b"\nendstream",
    b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
]
pdf = bytearray(b"%PDF-1.4\n")
offsets = []
for number, body in enumerate(objects, 1):
    offsets.append(len(pdf))
    pdf += b"%d 0 obj\n" % number + body + b"\nendobj\n"
xref = len(pdf)
pdf += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objects) + 1)
for offset in offsets:
    pdf += b"%010d 00000 n \n" % offset
pdf += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objects) + 1, xref)
out.joinpath("smoke.pdf").write_bytes(bytes(pdf))
with zipfile.ZipFile(out / "smoke.docx", "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("[Content_Types].xml",
               '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
               '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
               '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
               '<Default Extension="xml" ContentType="application/xml"/>'
               '<Override PartName="/word/document.xml" '
               'ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>'
               '</Types>')
    z.writestr("_rels/.rels",
               '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
               '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
               '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" '
               'Target="word/document.xml"/></Relationships>')
    z.writestr("word/document.xml",
               '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
               '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>'
               '<w:p><w:r><w:t>smoke test</w:t></w:r></w:p></w:body></w:document>')
PY

# Not grep -q: it exits at the first match and, under pipefail, the SIGPIPE'd compose logs fails the check.
app_logs_have() { compose logs app 2>&1 | grep -- "$1" >/dev/null; }
# dms_log_count <fixed text>: how many lines of dms.log hold it, with the files it rolled over into at 5 MB (dms.log.1
# to .5), so a rollover between two counts doesn't lower the second
dms_log_count() {
  compose exec -T app sh -c 'cd /opt/logicaldoc/repository/logs &&
    cat dms.log.[0-9] dms.log 2>/dev/null | grep -acF -- "$1" || true' sh "$1"
}
# log_events <level> <what>: how many lines of dms.log's say it at that level
log_events() {
  compose exec -T app sh -c 'cat /opt/logicaldoc/repository/logs/dms.log* | grep -acE -- "^[0-9.]+ [0-9:,]+ $1 .*($2)" || true' sh "$1" "$2"
}
is_png() { [ "$(od -An -tx1 -N4 "$1" | tr -d ' \n')" = 89504e47 ]; }
# header <url> <name>: that header's whole value on a successful GET, empty for an error. Byte by byte (LC_ALL=C), as
# macOS's tr refuses a byte that isn't UTF-8, such as a non-breaking space in Latin-1.
header() {
  curl -fsS -o /dev/null -D - "$1" | LC_ALL=C tr -d '\r' | LC_ALL=C awk -v name="$2" \
    'tolower(substr($0, 1, length(name) + 1)) == tolower(name) ":" { sub(/^[^:]*: */, ""); print }'
}
# The address whose Content-Security-Policy steps 2 and 8 read: /login.jsp, whose redirect to /signin/ carries LogicalDOC's
# security.csp, which Spring Security sends. Healdan's own pages, /signin/ and the apps, send fixed policies of their own.
CSP_PAGE=$BASE/login.jsp
# csp_directives <url>: the Content-Security-Policy of a successful GET, one directive a line, trimmed of plain spaces
# only, so a non-breaking space stays in its directive as browsers see it.
csp_directives() {
  header "$1" content-security-policy | LC_ALL=C awk '{ n = split($0, d, ";")
    for (i = 1; i <= n; i++) { gsub(/^ +| +$/, "", d[i]); if (d[i] != "") print d[i] } }'
}

echo "== 1. build and start"
if [ "${SMOKE_BUILD:-1}" = 0 ]; then
  built=$(docker image inspect -f '{{.Created}}' "$IMAGE" 2>/dev/null || true)
  echo "Testing $IMAGE${built:+, built $built}"
else
  # shellcheck disable=SC2046 # the overlay's -f and file, or nothing
  compose $(build_ca_overlay) build
fi
check "the image's server.xml with an access log and a stuck-request warning added, for this stack" smoke_server_xml
[ "$FAILED" = 0 ] || exit 1
# The claim has held the ports through the build. Stopped, it keeps the project claimed, and the stack takes them.
docker kill "$CLAIM" >/dev/null 2>&1 || true
compose up -d --no-build
check "app healthy" wait_healthy "$(compose ps -q app)" 900
# Keycloak starts beside the app and takes far less time, so this rarely waits.
check "Keycloak healthy" wait_healthy "$(compose ps -q keycloak)" 300
# Not head: under pipefail, the SIGPIPE'd compose logs would fail the line.
kc_started=$(compose logs --no-log-prefix keycloak 2>&1 | sed -n 's/.* started in \([0-9.]*\)s\..*/\1/p' || true)
echo "Keycloak started in ${kc_started%%$'\n'*} s"
# The app starts only once Garage's setup has finished (docker/tests/garage/setup.sh), which times itself.
garage_started=$(compose logs --no-log-prefix garage-setup 2>&1 \
  | sed -n 's/^Garage started and set up in \([0-9]*\) s$/\1/p' || true)
echo "Garage started and set up in ${garage_started%%$'\n'*} s"
[ "$FAILED" = 0 ] || exit 1

echo "== 2. sign-in page and the API"
# Every way in goes to Healdan's own page: LogicalDOC's page redirects to it, and the old page's own services are gone
# (the sign-in page spec §7). curl follows no redirect here, so it's the answer to /login.jsp itself that is read.
login_jsp_redirect() {
  local answer
  answer=$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' "$BASE/login.jsp")
  [[ $answer = "302 "*/signin/ ]]
}
check "GET /login.jsp is 302 to /signin/" login_jsp_redirect
check "GET /signin/ is 200" test "$(http_code "$BASE/signin/")" = 200
check "GET /pswrecovery is 404" test "$(http_code "$BASE/pswrecovery")" = 404
# The search engine's start: Solr's HTTP clients check certificates and names (setenv.sh), so Jetty's SslContextFactory
# logs neither of its warnings that they don't
check "the search engine started" test "$(dms_log_count 'The full-text search engine has been initialized')" -gt 0
check "... and Solr's HTTP clients trust no certificate blindly" \
  test "$(dms_log_count 'Trusting all certificates configured for')" = 0
check "... and check the server's name" \
  test "$(dms_log_count 'No Client EndPointIdentificationAlgorithm configured for')" = 0
# The image's health check runs every 30 seconds. One that started an HTTP session would leave 60 open, and LogicalDOC
# logs a warning as each ends.
health_path=$(docker inspect -f '{{json .Config.Healthcheck.Test}}' "$(compose ps -q app)" \
  | sed -n 's|.*http://localhost:8080\(/[^ "]*\).*|\1|p')
# In the container, as the health check's address answers nobody else
health_headers=$(compose exec -T app curl -s --max-time 30 -o /dev/null -D - "http://localhost:8080$health_path" \
  </dev/null | tr -d '\r' || true)
check "the health check's address, $health_path, is 200" grep -qE '^HTTP/[0-9.]+ 200' <<<"$health_headers"
check "... and from outside the container, 404" test "$(http_code "$BASE$health_path")" = 404
check "... and starts no HTTP session" test "$(grep -ciE '^set-cookie: *JSESSIONID' <<<"$health_headers")" = 0
# A failed run reads Tomcat's access log, so it has to be there, in the form show_slow_requests reads
access_first=$(access_log_first || true)
check "Tomcat writes its access log, a request a line with its times" grep -Eq \
  '^[0-9-]{10} [0-9:.]{12} [0-9:.]{12} rp=[0-9]+ [^ ]+ [A-Z]+ /[^ ]* [0-9]{3} [^ ]+ [0-9]+us$' <<<"$access_first"
# A fresh stack's first start asks for no restart: DockerInit installs LogicalDOC's plugins before Tomcat starts (Docker
# spec §15). Healdan's sign-in page puts the restart notice above its form when GET /api/v1/server, which it asks first,
# says restartNeeded, so a server that says it doesn't need one shows no alert. The log's phrase is checked below.
restart_not_needed() { test "$(curl -fsS "$BASE/api/v1/server" | jq -r .restartNeeded)" = false; }
check "the sign-in page shows no alert, such as the restart notice" restart_not_needed
check "the first start asks for no restart" lacks 'The application has to be restarted' "$(compose logs app 2>&1)"
# The healdan-api plugin is in the WAR and /api reaches its servlet, past CE's security chain.
api_product() { curl -fsS "$BASE/api/v1/server" | jq -er .product; }
check "GET /api/v1/server answers JSON naming Healdan" test "$(api_product)" = Healdan
# The Office add-in's manifest, made from healdan-api's jar, names the address it was fetched at: no public address is
# set here, so it takes the request's, and http is fine for 127.0.0.1.
check "GET /api/addin/manifest.xml names this server" grep -q "$BASE/api/addin/commands.html" <(curl -fsS "$BASE/api/addin/manifest.xml")
# Upstream's security.csp had a non-breaking space after object-src, which browsers dropped as unrecognised (Docker spec
# §14). Step 8 puts it back in the conf volume and checks the start-up tool makes it plain again.
check "the Content-Security-Policy has object-src 'none'" grep -qx "object-src 'none'" <(csp_directives "$CSP_PAGE")

echo "== 2b. forwarded addresses (docker/tests/test-proxies.sh)"
# Fails three sign-ins with made-up X-Forwarded-For headers and checks which address the throttle counted; its
# output carries its own PASS/FAIL lines
check "Tomcat believes forwarded addresses only from the Docker networks" env BASE="$BASE" \
  APP_CONTAINER="$(compose ps -q app)" DB_CONTAINER="$(compose ps -q db)" bash docker/tests/test-proxies.sh

echo "== 3. admin's web session, LogicalDOC's Default workspace and the Smoke Matter"
# Signed in as Healdan's sign-in page signs in (POST /api/v1/session), the session in a cookie jar that steps 3 to 7
# share, through Healdan's API and LogicalDOC's own servlets (docker/tests/lib/api-session.sh)
jar=$(api_sign_in "$BASE" admin admin || true)
check "admin signs in through POST /api/v1/session" test -n "$jar"
# The Default workspace, which the API never shows: its id from the database
ws_id=$(db_query "select ld_id from ld_folder where ld_parentid = 5 and ld_id <> 5 and ld_name = 'Default' and ld_deleted = 0")
check "default workspace resolved" grep -Eq '^[0-9]+$' <<<"$ws_id"
# Healdan files documents only inside a matter: Smoke Store > "1.1 - Smoke Matter" > Documents (see SmokeFixtureSeed),
# found through the API: the Stores (an administrator's list), the Store's matters, and the matter's folders
store_id=$(api_get "$jar" /api/v1/stores | jq -r '[.items[] | select(.name == "Smoke")][0].id // empty' || true)
matter_id=$(api_get "$jar" "/api/v1/stores/${store_id:-0}/matters" \
  | jq -r '[.items[] | select(.display | startswith("1.1 "))][0].folderId // empty' || true)
doc_folder=$(api_get "$jar" "/api/v1/folders/${matter_id:-0}/children?type=folder" \
  | jq -r '[.items[] | select(.name == "Documents")][0].id // empty' || true)
check "Smoke Matter's Documents folder resolved" grep -Eq '^[0-9]+$' <<<"$doc_folder"
[ "$FAILED" = 0 ] || exit 1

echo "== 4. upload a PDF, a PNG and a .docx into the matter; their thumbnails are generated"
# Filed through POST /api/v1/documents
doc_ids=""
for f in smoke.pdf smoke.png; do
  doc_number=$(api_upload "$jar" "$doc_folder" "$WORK/$f" || true)
  check "$f uploaded" grep -Eq '^[0-9]+$' <<<"$doc_number"
  doc_ids="$doc_ids $doc_number"
done
# The API serves only a thumbnail already made, and Healdan's background worker (PreviewWorker) makes them: a PDF's
# with Poppler's pdftoppm, which renders its first page, and ImageMagick's convert, which scales it, a picture's with
# convert alone, and an Office file's from the PDF LibreOffice makes of it. allowed-commands.txt must list each
# program. Uploaded after the two above, whose doc #s step 5 checks are 1 and 2.
docx_number=$(api_upload "$jar" "$doc_folder" "$WORK/smoke.docx" || true)
check "smoke.docx uploaded" grep -Eq '^[0-9]+$' <<<"$docx_number"
thumbnail_made() { # <doc #> <file>: waits up to 120 s for GET /api/v1/documents/{n}/thumbnail to answer 200 with a PNG
  local code=000 until=$((SECONDS + 120))
  # No doc #, as the upload failed: nothing to wait for
  [[ $1 =~ ^[1-9][0-9]*$ ]] || { echo "  no doc # for $2"; return 1; }
  while :; do
    code=$(api_curl "$jar" GET "/api/v1/documents/$1/thumbnail" -o "$WORK/$2.thumb" -w '%{http_code}') \
      || code=000
    [ "$code" = 200 ] && is_png "$WORK/$2.thumb" && return 0
    [ "$SECONDS" -lt "$until" ] || break
    sleep 2
  done
  echo "  after 120 s, HTTP $code: $(head -c 300 "$WORK/$2.thumb" 2>/dev/null)"
  return 1
}
check "Office thumbnail generated (LibreOffice, Poppler and ImageMagick via allowed-commands.txt)" \
  thumbnail_made "$docx_number" smoke.docx
read -r pdf_number png_number <<<"$doc_ids"
check "PDF thumbnail generated (Poppler and ImageMagick)" thumbnail_made "${pdf_number:-}" smoke.pdf
check "PNG thumbnail generated (ImageMagick)" thumbnail_made "${png_number:-}" smoke.png
# A PNG has no parser of its own, so its pages were counted, and its text is read, through its PDF conversion: a normal
# event, logged as info. Checked here, as step 8's restart comes after enough logging to roll this line out of dms.log
check "dms.log has smoke.png's want of a parser of its own as info" \
  test "$(log_events INFO 'Unable to find a specific parser for extension png')" -gt 0
check "Poppler renders the PDF inside the container" compose exec -T app sh -c \
  'cat > /tmp/smoke.pdf && pdftoppm -png -r 50 -f 1 -l 1 /tmp/smoke.pdf /tmp/smoke-render && test -s /tmp/smoke-render-1.png' \
  < "$WORK/smoke.pdf"

echo "== 5. Healdan schema, seeds, the settings it fixes, doc #s, the filing rule, the text Healdan keeps and a user's edit"
check "hd_schema_history has version 1, successful" test \
  "$(db_query "select count(*) from hd_schema_history where version = '1' and success")" = 1
# The start-up tool gives the app's role this lock_timeout in its database, which each of its connections takes
# (PostgreSQL spec section 7.4): MariaDB's lock wait, so a lock cycle still ends by failing one of its statements
check "the app's role waits 50s for a lock" test "$(db_query 'show lock_timeout')" = 50s
check "seed.profile and seed.everyone recorded" test \
  "$(db_query "select count(*) from hd_setting where name in ('seed.profile', 'seed.everyone')")" = 2
check "smoke-fixture seed recorded" test \
  "$(db_query "select count(*) from hd_setting where name = 'seed.smoke-fixture'")" = 1
check "smoke-signin seed recorded" test \
  "$(db_query "select count(*) from hd_setting where name = 'seed.smoke-signin'")" = 1
check "smoke-storage seed recorded" test \
  "$(db_query "select count(*) from hd_setting where name = 'seed.smoke-storage'")" = 1
# The image sets store= to HealdanStorage on every start (ConfigPlan.HEALDAN_KEYS), and healdan-storage's seeds run
# only when it's CE's store. storage-record-original writes Original's marker, into an empty folder on a fresh stack.
storage_seeds="'seed.storage-settings', 'seed.storage-record-original', 'seed.storage-hide-stores',
  'seed.storage-alert-backends-page'"
check "the storage seeds recorded, so HealdanStorage is CE's store" test \
  "$(db_query "select count(*) from hd_setting where name in ($storage_seeds)")" = 4
# storage-alert-backends-page put a body naming the Admin app's Backends in place of the one storage-settings wrote
alert_names_backends() {
  local body
  body=$(db_query "select ld_body from ld_messagetemplate where ld_name = 'storage.alert' and ld_language = 'en'") \
    || return 1
  grep -qF 'Open Backends, under Storage in the Admin app' <<<"$body" && lacks 'Storage tab' "$body"
}
check "the storage alert's email sends the admin to Backends, not the Storage tab" alert_names_backends
check "Original's marker in its folder" compose exec -T app test -s /opt/logicaldoc/repository/docs/.healdan-backend
# The settings Healdan fixes at every start (healdan-core's FixedSettings, Admin app Stage 2 spec section 9.3): the
# plugins' installs switch the web services on again, so the first start sets them, says so once in dms.log and writes
# the conf volume's context.properties (ISO-8859-1, so grep -a; a CR at a line's end dropped first). Step 8's restart
# then finds nothing to change, and says nothing.
FIXED_LINE='Set the settings Healdan fixes:'
conf_has() { # <key=value>: the conf volume's context.properties has that line, exactly
  [ "$(compose exec -T app sh -c "tr -d '\\r' < /opt/logicaldoc/conf/context.properties | grep -acxF -- \"\$1\"" \
    sh "$1")" = 1 ]
}
check "dms.log has the settings Healdan fixes, set once at the first start" test "$(dms_log_count "$FIXED_LINE")" = 1
check "... and the conf volume holds webservice.enabled=false" conf_has webservice.enabled=false
# doc_ids is "<pdf's doc #> <png's doc #>", uploaded in that order: doc #s 1 and 2, in the database too
n=1
for number in $doc_ids; do
  check "the document filed as doc # $number is doc # $n" test "$number" = "$n"
  check "... and the database has it as doc # $n" \
    test "$(db_query "select count(*) from ld_document where ld_customid = '$n' and ld_deleted = 0")" = 1
  n=$((n + 1))
done
# The filing rule: no document at the top of a matter's workspace or in a Store. The API answers 409 filing-rule with
# the rule's own words (healdan-core's FilingRules).
refused_with() { # <folder id> <status> <code> <message>
  local code
  code=$(api_curl "$jar" POST /api/v1/documents -o "$WORK/refused.json" -w '%{http_code}' \
    -F "document={\"folderId\": $1};type=application/json" -F "file=@$WORK/smoke.png;filename=smoke.png") || code=000
  [ "$code" = "$2" ] && [ "$(jq -r '.code // empty' "$WORK/refused.json" 2>/dev/null)" = "$3" ] \
    && [ "$(jq -r '.detail // empty' "$WORK/refused.json")" = "$4" ] && return 0
  echo "  HTTP $code: $(head -c 300 "$WORK/refused.json")"
  return 1
}
check "upload to the matter's top level is refused by the filing rule" refused_with "$matter_id" 409 filing-rule \
  "Documents can't be saved at the top level of a matter. Choose one of its folders."
check "upload to the Store is refused by the filing rule" refused_with "$store_id" 409 filing-rule \
  "Documents must be filed in a folder inside a matter."
# LogicalDOC's Default workspace, which the API doesn't show, is a folder it doesn't know
check "upload to the Default workspace is 404, as the API doesn't show it" refused_with "$ws_id" 404 not-found \
  "No folder #$ws_id"
# Text beyond the Basic Multilingual Plane, such as an emoji, is kept as typed: PostgreSQL's UTF-8 database stores it,
# where MariaDB's utf8 tables couldn't (PostgreSQL spec section 7.5). What it can't store is NUL, which is refused.
EMOJI=$'\xf0\x9f\x8e\x89' # U+1F389, four bytes in UTF-8
# An email with the emoji in its Subject and From (RFC 2047). Uploaded after the doc # checks above, which expect the
# first two uploads to be 1 and 2.
printf '%s\r\n' 'From: =?UTF-8?B?QW5uIPCfjok=?= <ann@example.com>' 'To: bob@example.com' \
  'Subject: =?UTF-8?B?UmU6IPCfjokgU2FsZQ==?=' 'Date: Tue, 14 Oct 2025 09:29:00 +0200' 'MIME-Version: 1.0' \
  'Content-Type: text/plain; charset=UTF-8' '' 'Party.' > "$WORK/emoji.eml"
email_number=$(api_upload "$jar" "$doc_folder" "$WORK/emoji.eml" || true)
check "email with an emoji in its headers uploaded" grep -Eq '^[0-9]+$' <<<"$email_number"
email_id=$(db_query "select ld_id from ld_document where ld_customid = '${email_number:-0}' and ld_deleted = 0" || true)
check "email named after its subject, with its emoji" \
  test "$(api_get "$jar" "/api/v1/documents/${email_number:-0}" | jq -r '.name // empty' || true)" = "Re_ $EMOJI Sale.eml"
# The Subject property, which the API doesn't give, as the database keeps it
check "email's subject field stored with its emoji" \
  test "$(db_query "select ld_stringvalue from ld_document_ext where ld_docid = ${email_id:-0} and ld_name = 'emailsubject'")" \
  = "Re: $EMOJI Sale"
check "email's file name in the database has its emoji" \
  test "$(db_query "select ld_filename from ld_document where ld_id = ${email_id:-0}")" = "Re_ $EMOJI Sale.eml"

# A device token for admin, for the JSON API's reads and filing below, signed out at the end of this step
api_token=$(jq -n '{username: "admin", password: "admin", name: "smoke step 5", device: {id: "smoke-step-5"}}' \
  | curl -fsS -H 'Content-Type: application/json' -d @- "$BASE/api/v1/auth/tokens" | jq -r '.token // empty' || true)
check "a device token for admin" grep -Eq '^hd_' <<<"$api_token"
bearer() { curl -fsS -H "Authorization: Bearer $api_token" "$@"; }

# A matter named with the emoji, through New Matter's route, POST /api/v1/admin/matters, on admin's web session (step
# 3's cookie jar), as the Admin app's New Matter makes one: matter 1.1's client's next number (1.1 is the smoke
# fixture's, 1.2 and 1.3 the storage overlay's, 1.4 Second Matter) in the Store Smoke, with matter 1.1's template and
# owner.
MATTER_NAME="Smoke $EMOJI Matter"
read -r client_id client_number template_id owner_id <<<"$(db_query "select m.hd_clientid, c.hd_number, m.hd_templateid,
  m.hd_ownerid from hd_matter m join hd_client c on c.ld_id = m.hd_clientid where m.hd_folderid = $matter_id")"
MATTER_NUMBER=$(db_query "select coalesce(max(hd_number), 0) + 1 from hd_matter where hd_clientid = ${client_id:-0}")
create_matter() {
  local body
  body=$(jq -n --argjson client "${client_id:-0}" --argjson number "${MATTER_NUMBER:-0}" --arg name "$MATTER_NAME" \
    --argjson store "${store_id:-0}" --argjson owner "${owner_id:-0}" --argjson template "${template_id:-0}" \
    '{clientId: $client, number: $number, name: $name, storeId: $store, ownerId: $owner, templateId: $template}') \
    || return 1
  api_post_json "$jar" /api/v1/admin/matters "$body" >/dev/null
}
check "matter $client_number.$MATTER_NUMBER, '$MATTER_NAME', created through the admin API" create_matter
new_matter=$(db_query "select ld_id from hd_matter where hd_clientid = ${client_id:-0} and hd_number = ${MATTER_NUMBER:-0}")
new_matter_json=$(bearer "$BASE/api/v1/matters/${new_matter:-0}" || true)
check "the API reads its name back with the emoji" test "$(jq -r '.name // empty' <<<"$new_matter_json")" = "$MATTER_NAME"
check "and its workspace's name" test "$(bearer \
  "$BASE/api/v1/folders/$(jq -r '.folderId // 0' <<<"$new_matter_json")" | jq -r '.name // empty' \
  || true)" = "$client_number.$MATTER_NUMBER "$'\xe2\x80\x93'" $MATTER_NAME"

# A document filed through the JSON API under a name with the emoji
printf 'Notes.\n' > "$WORK/notes.txt"
jq -n --argjson folder "$doc_folder" --arg name "Notes $EMOJI.txt" '{folderId: $folder, name: $name, checkOut: false}' \
  > "$WORK/notes.json"
notes=$(bearer -F "document=<$WORK/notes.json;type=application/json" -F "file=@$WORK/notes.txt;filename=notes.txt" \
  "$BASE/api/v1/documents" | jq -r '.docNumber // empty' || true)
check "a document filed as 'Notes $EMOJI.txt'" grep -Eq '^[0-9]+$' <<<"$notes"
check "keeps its name" test "$(bearer "$BASE/api/v1/documents/${notes:-0}" | jq -r '.name // empty' || true)" \
  = "Notes $EMOJI.txt"

# A NUL in a query parameter is 400 before any statement is run: PostgreSQL would fail the statement, a 500
nul_refused() {
  local code
  code=$(curl -s -o "$WORK/nul.json" -w '%{http_code}' -H "Authorization: Bearer $api_token" \
    "$BASE/api/v1/search?author=a%00b")
  [ "$code" = 400 ] && [ "$(jq -r '.code // empty' "$WORK/nul.json" 2>/dev/null)" = bad-request ] && return 0
  echo "  HTTP $code: $(head -c 300 "$WORK/nul.json")"
  return 1
}
check "GET /api/v1/search?author=a%00b is 400 bad-request" nul_refused

# An edit of an existing user is kept (PostgreSQL spec section 7.2): CE's user save reads ld_enabled, an int, as a Long,
# which pgjdbc refuses, and without Healdan's typed reads the refusal rolled the save back with no error. The Admin
# app's Disable and Enable, POST /api/v1/admin/users/{id}/disable and /enable on admin's web session, store through
# CE's user save, on apiuser, whose sign-ins step 5c needs: enabled again before it. Disabling revokes apiuser's device
# tokens and closes its sessions; it has none yet, as step 5c signs it in afresh.
api_user=$(db_query "select ld_id from ld_user where ld_username = 'apiuser'")
change_status() { # <disable or enable>
  api_call "$jar" POST "/api/v1/admin/users/${api_user:-0}/$1" >/dev/null
}
# active <username>: 0 when GET /v1/users, which finds the people who are active, lists the username, 1 when it doesn't,
# and 2 when the API couldn't be asked
active() {
  local listed
  listed=$(bearer "$BASE/api/v1/users?q=$1" | jq -r --arg u "$1" '[.items[].username] | index($u) != null') || return 2
  [ "$listed" = true ]
}
inactive() { local status=0; active "$1" || status=$?; [ "$status" = 1 ]; }
check "apiuser disabled through the admin API" change_status disable
check "the database keeps the edit" test "$(db_query "select ld_enabled from ld_user where ld_id = ${api_user:-0}")" = 0
check "and the API no longer finds apiuser among the active" inactive apiuser
check "apiuser enabled again" change_status enable
check "the database keeps that edit too" test "$(db_query "select ld_enabled from ld_user where ld_id = ${api_user:-0}")" = 1
check "and the API finds apiuser again" active apiuser
check "admin's device token signed out" test "$(curl -s -o /dev/null -w '%{http_code}' -X DELETE \
  -H "Authorization: Bearer $api_token" "$BASE/api/v1/auth/tokens/current")" = 204

echo "== 5a. full text in Office and email files (spec §9)"
# Uploads a .docx and an .eml into the Smoke Matter and searches for a token in each; their output carries its own PASS/FAIL lines
check "full-text tokens found in the .docx and the .eml" env BASE="$BASE" FOLDER_ID="$doc_folder" bash docker/tests/test-fulltext.sh

echo "== 5b. Office previews (M1.5 spec §11.1)"
# Uploads Office files and a Draw drawing into the Smoke Matter and checks their PDFs, thumbnails and the
# conversion's hardening; its output carries its own PASS/FAIL lines
check "Office and drawing previews, markup and hardening" env BASE="$BASE" FOLDER_ID="$doc_folder" \
  APP_CONTAINER="$(compose ps -q app)" DB_CONTAINER="$(compose ps -q db)" bash docker/tests/test-previews.sh

echo "== 5c. the add-in flow through the JSON API (M2 spec §14.1)"
# Signs in as a new non-admin user and files, checks out and saves a .docx in the Smoke Matter through /api/v1 with a
# Bearer token, through CE's real filter chain; its output carries its own PASS/FAIL lines
api_started=$SECONDS
check "the add-in flow through the API" env BASE="$BASE" bash docker/tests/test-api.sh
echo "step 5c took $((SECONDS - api_started)) s"

echo "== 5d. the helper's stack tests (clients/helper: StackCycleTests, StackProviderSignInTests)"
# StackCycleTests signs in through /api/v1 as admin with a device id, files a document in the Smoke Matter, and opens
# it, saves it twice and closes it through the helper's cycle with a fake LibreOffice. StackProviderSignInTests signs
# in through the stand-in Keycloak as sso-helper2, as the helper does, with a fake browser that sends Keycloak's name to
# its host port, and checks /me names sso-helper2. It runs after 5c, whose wrong passwords block only other usernames
# and leave this address well under the throttle's limit, and before 5e, which disables sso-helper, not sso-helper2.
# Needs the .NET SDK clients/helper/global.json names, so it runs only with SMOKE_HELPER_TEST=1, which CI sets.
# dotnet test passes when no test ran, so its summaries must add up to two passed and none skipped: a Stack test added
# here changes the two.
HELPER_STACK_TESTS=2
helper_stack_test() {
  local out passed skipped
  out=$(HEALDAN_STACK_URL="$BASE" HEALDAN_STACK_SIGNIN_PROVIDER=smoke HEALDAN_STACK_SIGNIN_USER=sso-helper2 \
    HEALDAN_STACK_SIGNIN_PASSWORD='Smoke-Sso-Pw-42!x' HEALDAN_STACK_KEYCLOAK="127.0.0.1:$KEYCLOAK_PORT" \
    dotnet test clients/helper/Healdan.Helper.sln --filter Category=Stack 2>&1) \
    || { tail -40 <<<"$out"; return 1; }
  grep -E 'Passed!|Failed!|Skipped!' <<<"$out" || true
  passed=$(sed -nE 's/.*Passed: +([0-9]+),.*/\1/p' <<<"$out" | awk '{ n += $1 } END { print n + 0 }')
  skipped=$(sed -nE 's/.*Skipped: +([0-9]+),.*/\1/p' <<<"$out" | awk '{ n += $1 } END { print n + 0 }')
  [ "$passed" = "$HELPER_STACK_TESTS" ] && [ "$skipped" = 0 ] && return 0
  echo "  $passed passed and $skipped skipped, not $HELPER_STACK_TESTS passed and none skipped"
  return 1
}
if [ "${SMOKE_HELPER_TEST:-0}" = 1 ]; then
  helper_started=$SECONDS
  check "the helper's cycle and provider sign-in against the stack" helper_stack_test
  echo "step 5d took $((SECONDS - helper_started)) s"
else
  echo "skipped: set SMOKE_HELPER_TEST=1 to run it"
fi

echo "== 5e. provider sign-in through the stand-in Keycloak (M4 spec section 16.1)"
# Signs in through Keycloak as the web page does and as the helper does, with curl and a cookie jar, and checks linking
# by email, the gate, and a person disabled at Keycloak losing their device token; its output carries its own PASS/FAIL
# lines. Its one wrong password is sso-user's, and leaves this address well under the throttle's limit.
signin_started=$SECONDS
check "provider sign-in through the stand-in" env BASE="$BASE" KEYCLOAK="127.0.0.1:$KEYCLOAK_PORT" \
  bash docker/tests/test-signin.sh
echo "step 5e took $((SECONDS - signin_started)) s"

echo "== 5f. storage backends against the stand-in Garage (S3 spec section 16.1)"
# Files text files into the seeded Smoke Cloud, whose encrypted backend is on Garage, and into Smoke, and checks that
# they reach Garage encrypted, move up and home with their matter, read back from Garage and from the read cache, and
# that an outage, with Garage stopped, keeps saves in staging and answers 503 for the files that aren't cached; its
# output carries its own PASS/FAIL lines. It stops and starts Garage itself, and step 8 runs it again after the restart,
# with what it kept in $WORK/storage.state.
storage_test() { # [after-restart]
  env BASE="$BASE" S3="http://127.0.0.1:$GARAGE_PORT" GARAGE_CONTAINER="$(compose ps -q garage)" \
    APP_CONTAINER="$(compose ps -q app)" DB_CONTAINER="$(compose ps -q db)" STATE="$WORK/storage.state" \
    bash docker/tests/test-storage.sh "$@"
}
storage_started=$SECONDS
check "storage backends against the stand-in" storage_test
echo "step 5f took $((SECONDS - storage_started)) s"

echo "== 6. LogicalDOC's web services plugin isn't installed"
# The build leaves it out of the WAR (Healdan-Project/healdan#385), so a fresh database gets no table of its own
check "ld_document exists" test "$(db_query "select to_regclass('ld_document') is not null")" = t
check "ld_webservicecall doesn't" test "$(db_query "select to_regclass('ld_webservicecall') is null")" = t

echo "== 7. setup wizard gone"
check "GET /setup is 404" test "$(http_code "$BASE/setup")" = 404
# Before step 8's down, which removes the db container and its log
check "PostgreSQL's log, steps 1 to 7, has no ERROR line but those $DB_LOG_EXPECTED expects" \
  check_db_log "steps 1 to 7"

echo "== 8. data survives down/up, and an earlier image's default is replaced"
# As a conf volume written before 2026-10-30 holds it: cachecontrol without the loaders' rule (Docker spec §13).
compose exec -T -u logicaldoc app sed -i 's/\*\.nocache\.js:no-cache;//' /opt/logicaldoc/conf/context.properties
check "the conf volume holds the old cachecontrol" \
  test "$(compose exec -T app grep -c 'nocache\.js:' /opt/logicaldoc/conf/context.properties)" = 0
# As one written before 2026-11-06 holds it, or an admin's policy begun from it: security.csp with a non-breaking
# space (0xA0) after object-src (§14).
compose exec -T -u logicaldoc -e LC_ALL=C app \
  sed -i "s/object-src 'none'/object-src\\xa0'none'/" /opt/logicaldoc/conf/context.properties
check "the conf volume holds the old security.csp" test "$(compose exec -T -e LC_ALL=C app \
  grep -c "^security\.csp=.*object-src[^ ]'none'" /opt/logicaldoc/conf/context.properties)" = 1
# As one written before 2026-12-03 holds it: log.xml without the loggers that let the sign-in lines through.
compose exec -T -u logicaldoc app sed -i '/name="com\.logicaldoc\.core\.security\.[^"]*" level="info"/d' /opt/logicaldoc/conf/log.xml
check "the conf volume holds the old log.xml" \
  test "$(compose exec -T app grep -c 'com\.logicaldoc\.core\.security\.' /opt/logicaldoc/conf/log.xml)" = 0
# The first container's shutdown, after the routes steps 1 to 7 use (not step 9's User app and Admin app, which come
# later): as the web app stops, Tomcat warns of each thread it left running (clearReferencesThreads) and each
# ThreadLocal it left on a thread that lives on (checkThreadLocalMapForLeaks). Its last line comes after both checks,
# so a shutdown cut short can't pass. The down below removes the container, so the lines are printed here.
compose stop app >/dev/null 2>&1 || echo "compose stop app failed"
stop_output=$(compose logs app 2>&1)
check "the first container's Tomcat stopped to its end" grep -q 'Destroying ProtocolHandler' <<<"$stop_output"
check "... leaving no thread of the web app's running" lacks 'clearReferencesThreads' "$stop_output"
check "... and no ThreadLocal of its" lacks 'checkThreadLocalMapForLeaks' "$stop_output"
grep -E -A1 'clearReferencesThreads|checkThreadLocalMapForLeaks' <<<"$stop_output" || true
compose down
compose up -d
check "app healthy again" wait_healthy "$(compose ps -q app)" 900
# The repository volume kept it, and the new container's Tomcat adds to it, so it covers the whole run
access_log_kept() { [ -n "$access_first" ] && [ "$(access_log_first)" = "$access_first" ]; }
check "the access log still begins with the first start's first request" access_log_kept
# Step 3's session ended with the first container: a new one, through the API
jar=$(api_sign_in "$BASE" admin admin || true)
check "admin signs in again" test -n "$jar"
names=$(api_get "$jar" "/api/v1/folders/$doc_folder/children?limit=200" \
  | jq -r '.items[] | select(.type == "document") | .name' || true)
check "smoke.pdf still listed" grep -qx smoke.pdf <<<"$names"
check "smoke.png still listed" grep -qx smoke.png <<<"$names"
check "no re-initialization" app_logs_have 'schema present, skipping'
check "LogicalDOC's tables have what the scripts create" app_logs_have "LogicalDOC's tables have every table and column"
# Nothing the restarted app said after the first container's shutdown line sets them again. Counted from that line,
# the files in time order as the sign-in check below reads them, and not as a total since step 5, as the first start's
# line can roll out of dms.log and its five rolled files by now. "1 0": the shutdown line found, then no such line.
fixed_since_restart() {
  compose exec -T app sh -c 'cd /opt/logicaldoc/repository/logs && cat $(ls -tr dms.log dms.log.[0-9]* 2>/dev/null) \
    | awk -v fixed="$1" "/Shutting down the application/ { seen = 1; n = 0; next } \
      index(\$0, fixed) { n++ } END { print seen + 0, n + 0 }"' sh "$FIXED_LINE"
}
check "the restart found none of the settings Healdan fixes to set" test "$(fixed_since_restart)" = "1 0"
check "the old cachecontrol replaced" app_logs_have "replaced an earlier image's default with this image's: cachecontrol"
check "security.csp's non-breaking space made plain" \
  app_logs_have "replaced non-breaking spaces with plain ones in: security\.csp"
check "the sign-in loggers added to the old log.xml" test "$(compose exec -T app \
  grep -cE 'com\.logicaldoc\.core\.security\.(SessionManager|Session|authentication\.AuthenticationChain)" level="info"' \
  /opt/logicaldoc/conf/log.xml)" = 3
# A normal event is info: the sign-in above was under the new log.xml, and the first container stopped
normal_events='Shutting down the application|Application stopped|Closing the indexer|Driver .* unregistered'
normal_events+='|Created new session|Killed session|Session .* expired|Added authenticator|Authentication chain initialized'
# smoke.png, uploaded in step 4, has no parser of its own (step 4 checks its line is info)
normal_events+='|Unable to find a specific parser for extension'
check "dms.log has the shutdown as info" test "$(log_events INFO 'Shutting down the application')" -gt 0
# The rolled files too, oldest first, as dms.log rolls at 5 MB
check "... and a sign-in since the restart" test "$(compose exec -T app sh -c 'cd /opt/logicaldoc/repository/logs \
  && cat $(ls -tr dms.log dms.log.[0-9]* 2>/dev/null) | grep -a "Application started and ready\|Created new session" \
  | tail -n 1' | grep -c 'INFO .*Created new session')" = 1
check "... and no normal event as a warning" test "$(log_events 'WARN ' "$normal_events")" = 0
# setenv.sh quiets two libraries' notices that call for nothing: Java's warning of the search library's call to
# sun.misc.Unsafe, as the restart opened the index it made, and ESAPI's lines as it loaded. So first, that the restarted
# Tomcat has both options, and that its search engine started (the last of these lines, rolled files too, is its own)
tomcat_cmdline=$(compose exec -T app sh -c 'for d in /proc/[0-9]*; do
    c=$(tr "\0" " " 2>/dev/null <"$d/cmdline")
    case $c in *catalina[.]startup[.]Bootstrap*) echo "$c"; exit 0 ;; esac
  done' || true)
check "the restarted Tomcat runs with --sun-misc-unsafe-memory-access=allow" \
  grep -qF -- '--sun-misc-unsafe-memory-access=allow' <<<"$tomcat_cmdline"
check "... and with -Dorg.owasp.esapi.logSpecial.discard=true" \
  grep -qF -- '-Dorg.owasp.esapi.logSpecial.discard=true' <<<"$tomcat_cmdline"
check "... and its search engine started" test "$(compose exec -T app sh -c 'cd /opt/logicaldoc/repository/logs \
  && cat $(ls -tr dms.log dms.log.[0-9]* 2>/dev/null) \
  | grep -a "Shutting down the application\|The full-text search engine has been initialized" | tail -n 1' \
  | grep -c 'The full-text search engine has been initialized')" = 1
app_output=$(compose logs app 2>&1)
check "the start has no warning of sun.misc.Unsafe" lacks 'sun\.misc\.Unsafe' "$app_output"
check "... and no lines of ESAPI's" lacks 'ESAPI: ' "$app_output"
check "the Content-Security-Policy has object-src 'none' again" \
  grep -qx "object-src 'none'" <(csp_directives "$CSP_PAGE")
# The containers are new, so storage_test looks them up again
check "storage backends after the restart" storage_test after-restart

echo "== 9. the User app in the browser (M6 spec §15.1)"
# Last, because it makes the Indexer run every 5 seconds: CE's Indexer reads new documents into the search index every 30
# minutes, which no browser test can wait for. The new setting stays in the conf volume and the app restarts to read it,
# so anything after this step would run with a fast Indexer, which reads storage document C through Garage and fills the
# read cache that step 8 checks it never did. Only the last checks, which read the logs and the Classic Interface's old
# addresses and no stored file, run after it.
fast_indexer() {
  compose exec -T app sed -i -e 's/^schedule\.delay\.IndexerTask=.*/schedule.delay.IndexerTask=5000/' \
    -e 's/^schedule\.interval\.IndexerTask=.*/schedule.interval.IndexerTask=5000/' /opt/logicaldoc/conf/context.properties \
    && test "$(compose exec -T app grep -c '^schedule\.\(delay\|interval\)\.IndexerTask=5000$' /opt/logicaldoc/conf/context.properties)" = 2 \
    && compose restart app >/dev/null && wait_healthy "$(compose ps -q app)" 900
}
check "the Indexer runs every 5 seconds for the browser's searches" fast_indexer
# Signs in as webuser, which the smoke overlay's SmokeWebUserSeed makes, and runs every spec in healdan-web/web/e2e/ in
# Chromium and WebKit, or the one SMOKE_BROWSERS names, in Playwright's Docker image (signing in and links into the
# app, finding, working, filing, organising, the keyboard walk and the accessibility scans, which SMOKE_SKIP_A11Y=1
# leaves out); then curl checks the web session's forgery refusals. Its output carries its own PASS/FAIL lines.
web_started=$SECONDS
web_began=$(date -u '+%Y-%m-%d %H:%M:%S')
web_began_log=$(date -u '+%Y%m%d %H:%M:%S') # as step9_events compares dms.log's times
# With SMOKE_RESULTS, each failed browser test's trace and screenshot are kept under it, in a folder made here, as
# test-web.sh makes only the one it's given
[ -z "$RESULTS" ] || mkdir -p "$RESULTS"
# A failed run shows step 9's slow requests only when no step before it had failed: one that had may have broken the
# stack for step 9 too, and its own slow requests are earlier
web_test() {
  env BASE="$BASE" HEALDAN_INDEXER_FAST=1 WEB_BROWSERS="$BROWSERS" WEB_SKIP_A11Y="$SKIP_A11Y" WEB_KEYCLOAK_PORT="$KEYCLOAK_PORT" \
    WEB_RESULTS="${RESULTS:+$RESULTS/e2e-results}" bash docker/tests/test-web.sh \
    || { [ "$FAILED" != 0 ] || WEB_FROM=$web_began; return 1; }
}
failed_before_web=$FAILED
check "the User app in the browser" web_test
echo "step 9 took $((SECONDS - web_started)) s"
# The Trash's specs delete folders, whose tree deletes are normal events too. Only when the specs passed, as one that
# stopped early may have deleted none; and only step 9's lines, those dated from its start (dms.log's dd.MM.yyyy
# HH:mm:ss, in the container's time zone, UTC)
step9_events() { # <level> <what>
  compose exec -T app sh -c 'cat /opt/logicaldoc/repository/logs/dms.log* | grep -aE -- "^[0-9.]+ [0-9:,]+ $1 .*($2)" \
    | awk -v from="$3" "{ split(\$1, d, \".\"); if (d[3] d[2] d[1] \" \" substr(\$2, 1, 8) >= from) n++ } END { print n + 0 }"' \
    sh "$1" "$2" "$web_began_log"
}
tree_deletes='Deleted [0-9]+ (folders|folder aliases|documents) in tree'
if [ "$FAILED" = "$failed_before_web" ]; then
  check "dms.log has step 9's folder deletes as info" test "$(step9_events INFO "$tree_deletes")" -gt 0
  check "... and none as a warning" test "$(step9_events 'WARN ' "$tree_deletes")" = 0
else
  echo "the browser tests failed, so their folder deletes' log lines aren't checked"
fi

echo "== the Classic Interface is gone (its removal's spec, sections 5.1 and 8.1)"
# After every other step, so the logs hold every route the run used. The app's output since step 8's start, and dms.log
# and the files it rolled over into, which cover the first container too. A missing class is written with dots in a
# ClassNotFoundException and with slashes in a NoClassDefFoundError, and grep -E reads the |, where lacks' grep doesn't.
# Each read must hold a line every start writes (Tomcat's "Server startup in", the search engine's start in dms.log), so
# a log that couldn't be read fails rather than passing as empty.
gui_app_log=$(compose logs app 2>&1 || true)
gui_dms_log=$(compose exec -T app sh -c 'cat /opt/logicaldoc/repository/logs/dms.log*' 2>&1 || true)
check "the app's output was read: it has Tomcat's start" grep -qF 'Server startup in' <<<"$gui_app_log"
check "... and dms.log was read: it has the search engine's start" \
  grep -qF 'The full-text search engine has been initialized' <<<"$gui_dms_log"
gui_class_missing() {
  printf '%s\n%s\n' "$gui_app_log" "$gui_dms_log" \
    | grep -aE '(NoClassDefFoundError|ClassNotFoundException).*com[./](logicaldoc[./]gui|google[./]gwt|smartgwt)' || true
}
check "the server log names no missing GUI or GWT class" test -z "$(gui_class_missing)"
# redirect_of <url>: the status and the redirect's target, not followed. final_url <url>: where the redirects end.
redirect_of() { curl -s -o /dev/null --max-time 30 -w '%{http_code} %{redirect_url}' "$1"; }
final_url() { curl -s -L --max-redirs 10 --max-time 30 -o /dev/null -w '%{url_effective}' "$1"; }
check "GET /frontend.jsp is 302 to /app/" test "$(redirect_of "$BASE/frontend.jsp")" = "302 $BASE/app/"
check "GET /frontend/info is 404" test "$(http_code "$BASE/frontend/info")" = 404
# Step 9's restart ended step 8's session: admin's own, as an administrator was the one the Classic Interface served
jar=$(api_sign_in "$BASE" admin admin || true)
check "admin signs in once more" test -n "$jar"
check "GET /data/folders.xml is 404, signed in" \
  test "$(curl -s -o /dev/null -w '%{http_code}' -b "$jar" "$BASE/data/folders.xml")" = 404
check "... and the session is still signed in after it" test "$(api_curl "$jar" GET /api/v1/me -o /dev/null \
  -w '%{http_code}' || true)" = 200
check "GET /favicon.ico is 200" test "$(http_code "$BASE/favicon.ico")" = 200
check "GET / ends at /signin/" test "$(final_url "$BASE/")" = "$BASE/signin/"
# The db container step 8 made: its log holds steps 8 and 9
check "PostgreSQL's log, steps 8 and 9, has no ERROR line but those $DB_LOG_EXPECTED expects" \
  check_db_log "steps 8 and 9"

echo "The smoke test took $SECONDS s"
finish
