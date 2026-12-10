#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

# Full-text check for Office and email files (M1 spec §9). Uploads a .docx and an .eml, each holding a nonsense
# token, into a folder inside a matter, asks the server to index them (a reindex of the two) and searches for the
# tokens, all through Healdan's API on admin's web session. CE doesn't extract text from these formats, so on a stack
# without Healdan's parsers both checks FAIL; they pass once the Healdan parsers are in.
# Usage: BASE=http://127.0.0.1:8080 FOLDER_ID=<id> docker/tests/test-fulltext.sh   (needs curl, jq, python3)
set -euo pipefail
cd "$(dirname "$0")/../.."
. docker/tests/lib.sh
. docker/tests/lib/api-session.sh

BASE=${BASE:-http://127.0.0.1:8080}
: "${FOLDER_ID:?a folder inside a matter, as the filing rule refuses any other}"
TIMEOUT=${FULLTEXT_TIMEOUT:-600}
INTERVAL=15
DOCX_TOKEN=zqxhealdandocx
EML_TOKEN=zqxhealdaneml
RUN=$$
WORK=$(mktemp -d)
API_SESSION_DIR=$WORK
JAR=
# A sign-out that fails (a stack already gone) neither skips the rm nor, under set -e, turns the run's status into 1
trap '[ -z "$JAR" ] || api_sign_out "$JAR" >/dev/null 2>&1 || true; rm -rf "$WORK"' EXIT

python3 - "$WORK" "$DOCX_TOKEN" "$EML_TOKEN" <<'PY'
import pathlib, sys, zipfile
out, docx_token, eml_token = pathlib.Path(sys.argv[1]), sys.argv[2], sys.argv[3]
with zipfile.ZipFile(out / "fulltext.docx", "w", zipfile.ZIP_DEFLATED) as z:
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
               '<w:p><w:r><w:t>Healdan full-text fixture %s</w:t></w:r></w:p></w:body></w:document>' % docx_token)
(out / "fulltext.eml").write_text(
    "From: sender@example.com\r\nTo: recipient@example.com\r\nSubject: Healdan full-text fixture\r\n"
    "Date: Sat, 17 Oct 2026 10:00:00 +0000\r\nMessage-ID: <fulltext@example.com>\r\nMIME-Version: 1.0\r\n"
    "Content-Type: text/plain; charset=UTF-8\r\n\r\nHealdan full-text fixture %s\r\n" % eml_token)
PY

echo "target: $BASE, folder $FOLDER_ID"

# The admin's web session, for the filing, the reindex (an admin route) and the searches
JAR=$(api_sign_in "$BASE" admin admin || true)
check "admin signs in through POST /api/v1/session" test -n "$JAR"
[ "$FAILED" = 0 ] || exit 1

# reindex_state: the reindex's state and its counts, as "<state> <done> <failed> <skipped>"
REINDEX=
reindex_state() {
  api_get "$JAR" "/api/v1/admin/reindex/$REINDEX" | jq -r '"\(.state) \(.done) \(.failed) \(.skipped)"'
}

# found <token> <doc #>: polls the search (scope all, documents and emails) until the token finds the document or the
# timeout ends. Reports "reindexed but token not found" separately from "not indexed yet", so a miss is unambiguous: a
# document whose reindex has ended and that one more poll still doesn't find is a real miss, so it stops early.
found() {
  local token=$1 number=$2 deadline=$((SECONDS + TIMEOUT)) state hits ended=0
  while :; do
    hits=$(api_search "$JAR" "$token" || true)
    if grep -qx "$number" <<<"$hits"; then return 0; fi
    state=$(reindex_state || echo '? ? ? ?')
    case $state in done* | cancelled*) ended=$((ended + 1)) ;; *) ended=0 ;; esac
    if [ "$SECONDS" -ge "$deadline" ] || [ "$ended" -ge 2 ]; then
      local skipped=${state##* }
      case $state in
        # Skipped: not tried at its turn (no longer live, set to Skip, archived, busy, or its storage unreachable),
        # so the miss says nothing about extraction
        done*) if [ "$skipped" != 0 ] && [ "$skipped" != '?' ]; then
            echo "  doc # $number: the reindex ended (state, done, failed, skipped: $state) having skipped $skipped," \
              "and a search for '$token' finds nothing: the document may not have been read at all"
          else
            echo "  doc # $number: the reindex ended (state, done, failed, skipped: $state) but a search for" \
              "'$token' finds nothing: no text was extracted"
          fi ;;
        *) echo "  doc # $number: the reindex is '$state' after ${TIMEOUT}s; the result says nothing about extraction" ;;
      esac
      return 1
    fi
    sleep "$INTERVAL"
  done
}

docx_number=$(api_upload "$JAR" "$FOLDER_ID" "$WORK/fulltext.docx" "fulltext-$RUN.docx" || true)
eml_number=$(api_upload "$JAR" "$FOLDER_ID" "$WORK/fulltext.eml" "fulltext-$RUN.eml" || true)
check ".docx uploaded" grep -Eq '^[0-9]+$' <<<"$docx_number"
check ".eml uploaded" grep -Eq '^[0-9]+$' <<<"$eml_number"
[ "$FAILED" = 0 ] || exit 1

# Ask for indexing now rather than waiting for the scheduled task: a reindex of the two, which runs on the server
REINDEX=$(api_post_json "$JAR" /api/v1/admin/reindex \
  "$(jq -n --argjson a "$docx_number" --argjson b "$eml_number" '{kind: "documents", docNumbers: [$a, $b]}')" \
  | jq -r '.id // empty' || true)
check "a reindex of the two started" grep -Eq '^[0-9]+$' <<<"$REINDEX"
[ "$FAILED" = 0 ] || exit 1

check "$DOCX_TOKEN found" found "$DOCX_TOKEN" "$docx_number"
check "$EML_TOKEN found" found "$EML_TOKEN" "$eml_number"

finish
