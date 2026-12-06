#!/bin/sh
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

# The build stage's Maven build (Dockerfile): the reactor's install, with healdan-web's Node build, the web apps, run
# beside the other modules instead of in its turn. In one Maven run it waits for every module before healdan-web, the
# GWT compile's 2 to 3 minutes among them, though it needs none of them, and in CI it took 1 to 1.5 minutes of a build
# of 5 to 7 (December 2026). So this runs three Mavens, in the one step, which holds the cache mount's lock throughout:
#   1. in the background, healdan-web's three frontend-maven-plugin executions alone, as its POM configures them
#      (Node's download, npm ci and npm run build), which write web/apps/*/dist/;
#   2. meanwhile, every module but healdan-web and logicaldoc-webapp, whose WAR takes healdan-web's plugin zip;
#   3. once both have passed, healdan-web with -Dhealdan.web.skip=true, whose jar takes the apps from dist/ as in a
#      single run, then the WAR.
# The first two share the local repository, so all three take Maven Resolver's file locks, which keep two processes
# from writing one artifact at once. The Node build's output is printed once it ends, not mixed into the rest. The
# script stops at the first failure, the Node build's included.
# The Dockerfile bind-mounts this file into the step, so a change to it runs Maven again, as a change to the sources does.
# Usage: maven-build.sh <Maven's options...>
set -eu

locks="-Daether.syncContext.named.factory=file-lock -Daether.syncContext.named.nameMapper=file-gav"
locks="$locks -Daether.syncContext.named.time=120"
web_log=$(mktemp)

# shellcheck disable=SC2086 # $locks holds three options
mvn "$@" $locks -pl healdan-web \
  com.github.eirslett:frontend-maven-plugin:install-node-and-npm@install-node-and-npm \
  com.github.eirslett:frontend-maven-plugin:npm@npm-ci \
  com.github.eirslett:frontend-maven-plugin:npm@npm-run-build >"$web_log" 2>&1 &
web=$!

# shellcheck disable=SC2086 # as above
if ! mvn "$@" $locks -pl '!healdan-web,!logicaldoc-webapp' install; then
  kill "$web" 2>/dev/null || true
  exit 1
fi

echo "== healdan-web's Node build, which ran beside the modules above"
if ! wait "$web"; then
  cat "$web_log"
  echo "healdan-web's Node build failed" >&2
  exit 1
fi
cat "$web_log"
rm -f "$web_log"

# shellcheck disable=SC2086 # as above
mvn "$@" $locks -pl healdan-web,logicaldoc-webapp -Dhealdan.web.skip=true install
