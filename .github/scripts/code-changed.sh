#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

# Writes three step outputs so the CI workflows can skip their build steps and still report the checks master's ruleset
# requires.
#   code=false    when a pull request changes only docs (docs/, the docs site in site/, and Markdown files outside
#                 src/) or the desktop clients (clients/helper/, clients/libreoffice/ and clients/icons/), none of
#                 which the Java build or the Docker image covers. clients/office/ is the exception: healdan-api
#                 packages the Office add-in's pages and manifest into its jar, so a change there builds the server too.
#   clients=true  when a pull request changes anything under clients/, the clients workflow itself, the API
#                 contract (healdan-api's openapi.yaml), which the helper's contract tests read, or the web apps'
#                 tokens (@healdan/ui's tokens.css), which the helper's TokensTests read.
#   web=true      when a pull request changes anything under healdan-web/ (the web apps' workspace and its module) but
#                 Markdown outside src/ (healdan-web/CLAUDE.md), the web workflow itself, or either API contract
#                 (openapi.yaml, or openapi-admin.yaml, the admin API's, which doesn't set clients), whose types the apps
#                 generate, or the server's kinds of file (healdan-core's FileKinds.java and HealdanConstants.java), which
#                 @healdan/ui's kindIcons.test.ts and scripts/file-kinds.test.mjs read.
# Pushes, and pull requests that change anything else, get code=true; pushes always get clients=true and web=true. The docs site's
# own checks run in docs-site.yml, and the clients' in clients.yml.
#
# Needs a checkout with fetch-depth 2: on pull_request, HEAD is the merge commit and HEAD^1 the base it merges into.
set -euo pipefail

code=true
clients=true
web=true
if [ "$GITHUB_EVENT_NAME" = pull_request ]; then
  # --no-renames lists a renamed file's old path too, so moving code into docs/, site/ or to a .md name counts as code.
  changed=$(git diff --name-only --no-renames HEAD^1 HEAD)
  echo "Files this pull request changes:"
  echo "$changed"
  clients=false
  if grep -qE '^clients/|^\.github/workflows/clients\.yml$|^healdan-api/src/main/resources/healdan/api/openapi\.yaml$|^healdan-web/web/packages/ui/src/tokens\.css$' <<<"$changed"; then
    clients=true
  fi
  # The first grep -v finds a line that isn't docs or a client (clients/office/ isn't one: see above); an empty diff has
  # one empty line, so it counts as code too. The second finds Markdown under a src/ directory outside clients/, which
  # can be a test fixture (FormatConverterTest reads one).
  if ! grep -qvE '^docs/|^site/|\.md$|^clients/(helper|libreoffice|icons)/' <<<"$changed" && ! grep -qE '(^|/)src/' <<<"$(grep -v '^clients/' <<<"$changed" || true)"; then
    code=false
    echo "Only docs and clients changed, so the Java build steps are skipped."
  fi
  web=false
  # Markdown outside a src/ directory is docs here too, so a CLAUDE.md beside the apps doesn't run their tests.
  if awk '!/\.md$/ || /(^|\/)src\//' <<<"$changed" | grep -qE '^healdan-web/|^\.github/workflows/web\.yml$|^healdan-api/src/main/resources/healdan/api/openapi(-admin)?\.yaml$|^healdan-core/src/main/java/com/logicaldoc/healdan/(listing/FileKinds|HealdanConstants)\.java$'; then
    web=true
  fi
  if [ "$clients" = false ]; then
    echo "No client changed, so the client builds are skipped."
  fi
fi
echo "code=$code" >> "$GITHUB_OUTPUT"
echo "clients=$clients" >> "$GITHUB_OUTPUT"
echo "web=$web" >> "$GITHUB_OUTPUT"
