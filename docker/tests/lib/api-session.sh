# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only
# shellcheck shell=bash

# Calls to Healdan's JSON API (/api/v1) on the web session, as the sign-in page and the apps make them, for the Docker
# test scripts (bash 3.2 compatible). Source it; it runs nothing itself. Needs curl and jq.
#
# api_sign_in signs in through POST /api/v1/session, as Healdan's sign-in page does, and prints the path of a cookie jar
# that holds the session (JSESSIONID and the ldoc-sid cookie). The jar is the file `cookies` in a folder of its own,
# which also keeps the server's address in `base`, so the other functions take the jar alone. Every request sends
# Sec-Fetch-Site: same-origin and X-Healdan-Client: web, which the web session asks for (healdan-api's WebSessionRoute;
# the second only on POST, PATCH, PUT and DELETE, and it's harmless on the rest). The jar also opens LogicalDOC's own
# servlets with curl's -b, as the session is the browser's: test-storage.sh reads /download with it, and test-image.sh
# sends the Classic Interface's Restart (GWT-RPC under /frontend). The jar's folder is made in API_SESSION_DIR when it's
# set, such as a script's own temporary folder, which it removes at its end, else in TMPDIR. api_sign_out ends the
# session and removes the jar's folder.
#
# A path is the server's, from its first /, such as /api/v1/me. On an HTTP error the functions print the status and
# the start of the answer on stderr and fail.

# api_sign_in <base> <user> <password>: a web session for the user; the cookie jar's path on stdout
api_sign_in() {
  local dir code body
  dir=$(mktemp -d "${API_SESSION_DIR:-${TMPDIR:-/tmp}}/healdan-session.XXXXXX") || return 1
  printf '%s' "$1" > "$dir/base"
  body=$(jq -n --arg u "$2" --arg p "$3" '{username: $u, password: $p}')
  code=$(curl -sS -c "$dir/cookies" -o "$dir/answer" -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
    -H 'Sec-Fetch-Site: same-origin' -H 'X-Healdan-Client: web' -d "$body" "$1/api/v1/session") || code=000
  if [ "$code" != 200 ] || [ ! -s "$dir/cookies" ]; then
    echo "  POST /api/v1/session as $2: HTTP $code: $(head -c 300 "$dir/answer" 2>/dev/null)" >&2
    rm -rf "$dir"
    return 1
  fi
  rm -f "$dir/answer"
  echo "$dir/cookies"
}

# api_base <jar>: the server's address the session was opened at
api_base() { cat "$(dirname "$1")/base"; }

# api_sid <jar>: the session's LogicalDOC session id, its ldoc-sid cookie. curl writes an HttpOnly cookie's line with
# #HttpOnly_ before its domain, and its fields apart by tabs.
api_sid() { awk -F '\t' '$6 == "ldoc-sid" { sid = $7 } END { if (sid == "") exit 1; print sid }' "$1"; }

# api_curl <jar> <method> <path> [curl args...]: the request on the web session, as curl -sS answers it (no -f), so
# the caller can read the status with -w '%{http_code}' and the body with -o
api_curl() {
  local jar=$1 method=$2 path=$3 base
  shift 3
  base=$(api_base "$jar") || return 1
  curl -sS -b "$jar" -X "$method" -H 'Sec-Fetch-Site: same-origin' -H 'X-Healdan-Client: web' "$@" "$base$path"
}

# api_call <jar> <method> <path> [curl args...]: the answer's body on stdout when it's a 2xx, as text; otherwise the
# status and the body's start on stderr, and fails
api_call() {
  local jar=$1 method=$2 path=$3 answer code
  shift 3
  answer=$(api_curl "$jar" "$method" "$path" -w '\n%{http_code}' "$@") || { echo "  $method $path: no answer" >&2; return 1; }
  code=${answer##*$'\n'}
  answer=${answer%$'\n'*}
  case $code in
    2??) printf '%s\n' "$answer" ;;
    *) echo "  $method $path: HTTP $code: ${answer:0:300}" >&2; return 1 ;;
  esac
}

# api_get <jar> <path> [curl args...]: GET, the body on stdout, as text (a shell variable holds it on the way, so a file
# such as a picture is read with api_curl's -o)
api_get() { local jar=$1 path=$2; shift 2; api_call "$jar" GET "$path" "$@"; }

# api_post_json <jar> <path> <JSON body> [curl args...]: POST with the JSON body, the answer's body on stdout. The
# method can be another with -X after the body, as curl takes the last -X: api_post_json "$jar" <path> <body> -X PUT
api_post_json() {
  local jar=$1 path=$2 json=$3
  shift 3
  api_call "$jar" POST "$path" -H 'Content-Type: application/json' -d "$json" "$@"
}

# api_upload <jar> <folder id> <file> [name]: files the file into the folder as a new document (POST
# /api/v1/documents), named as the file is or as name says; its doc # on stdout. The name goes in the document part's
# JSON, read from a file, so it may hold what curl's -F can't put in a part, such as a ; or a "
api_upload() {
  local document number
  document=$(mktemp "$(dirname "$1")/document.XXXXXX") || return 1
  jq -n --argjson folder "$2" --arg name "${4:-${3##*/}}" '{folderId: $folder, name: $name}' > "$document" \
    || { rm -f "$document"; return 1; }
  number=$(api_call "$1" POST /api/v1/documents -F "document=<$document;type=application/json" \
    -F "file=@$3;filename=upload" | jq -r '.docNumber // empty') || { rm -f "$document"; return 1; }
  rm -f "$document"
  [ -n "$number" ] || { echo "  POST /api/v1/documents ($3): no doc #" >&2; return 1; }
  echo "$number"
}

# api_search <jar> <text> [scope]: the doc #s a search finds, best first, one a line; scope all (documents and emails)
# unless it names another of GET /api/v1/search's: documents or emails. The first 200 hits.
api_search() {
  api_get "$1" /api/v1/search -G --data-urlencode "scope=${3:-all}" --data-urlencode "q=$2" --data-urlencode limit=200 \
    | jq -r '.items[] | select(.type == "document") | .docNumber'
}

# api_sign_out <jar>: ends the session (DELETE /api/v1/session) and removes the jar's folder
api_sign_out() {
  local rc=0
  api_call "$1" DELETE /api/v1/session >/dev/null || rc=1
  rm -rf "$(dirname "$1")"
  return $rc
}
