#!/bin/sh
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

# The build stage's Maven build (Dockerfile): the reactor's install, with healdan-web's Node build, the web apps, run
# beside the other modules instead of in its turn. In one Maven run it waits for every module before healdan-web, though
# it needs none of them. With no GWT compile (since the Classic Interface's removal), those modules took 1:45 to 1:53
# and the Node build about a minute, and the build stage's Maven step took 2:54 to 3:05 as one Maven and 2:03 to 2:12
# as below, on a 12-core Mac giving Docker 16 GB (December 2026), with the build stage run afresh
# (--no-cache-filter build) while the Mac was busy; on the same Mac quiet, with only the source changed, the step took
# about a minute. So this runs three Mavens, in the one step, which holds the cache mount's lock throughout:
#   1. in the background, healdan-web's three frontend-maven-plugin executions alone, as its POM configures them
#      (Node's download, npm ci and npm run build), which write web/apps/*/dist/;
#   2. meanwhile, every module but healdan-web and logicaldoc-webapp, whose WAR takes healdan-web's plugin zip;
#   3. once both have passed, healdan-web with -Dhealdan.web.skip=true, whose jar takes the apps from dist/ as in a
#      single run, then the WAR.
# The first two share the local repository, so all three take Maven Resolver's file locks, which keep two processes
# from writing one artifact at once. The Node build's output goes to a file, not mixed into the rest, and is printed
# once the other modules have built (following it, if the Node build is still running), or when they fail. A failed
# Node build is noticed only then, as sh can't wait for whichever of two ends first. The script exits with the status
# of the Maven that failed, so an OOM kill shows as 137.
# The Node build is the three executions by their ids, so the script first checks healdan-web's POM has exactly those:
# one added or renamed there fails the build, rather than being left out of the image.
# The Dockerfile bind-mounts this file into the step, so a change to it runs Maven again, as a change to the sources does.
# Usage: maven-build.sh <Maven's options...>
set -eu

expected="install-node-and-npm npm-ci npm-run-build"
found=$(sed -n '/<artifactId>frontend-maven-plugin<\/artifactId>/,/<\/plugin>/p' healdan-web/pom.xml \
  | sed -n 's|.*<id>\(.*\)</id>.*|\1|p' | tr '\n' ' ' | sed 's/ $//')
if [ "$found" != "$expected" ]; then
  echo "healdan-web/pom.xml's frontend-maven-plugin executions are \"$found\", but docker/maven-build.sh runs" \
    "\"$expected\": change both together" >&2
  exit 1
fi

locks="-Daether.syncContext.named.factory=file-lock -Daether.syncContext.named.nameMapper=file-gav"
locks="$locks -Daether.syncContext.named.time=120"

node_build() {
  # shellcheck disable=SC2086 # $locks holds three options
  mvn "$@" $locks -pl healdan-web \
    com.github.eirslett:frontend-maven-plugin:install-node-and-npm@install-node-and-npm \
    com.github.eirslett:frontend-maven-plugin:npm@npm-ci \
    com.github.eirslett:frontend-maven-plugin:npm@npm-run-build
}

modules() {
  # shellcheck disable=SC2086 # as above
  mvn "$@" $locks -pl '!healdan-web,!logicaldoc-webapp' install
}

status=0
web_log=$(mktemp)
node_build "$@" >"$web_log" 2>&1 &
web=$!

modules "$@" || status=$?
if [ "$status" -ne 0 ]; then
  kill "$web" 2>/dev/null || true
  echo "== healdan-web's Node build, stopped as the modules above failed"
  cat "$web_log"
  exit "$status"
fi

echo "== healdan-web's Node build, which ran beside the modules above"
# Follows the file while the Node build runs, and ends once it has ended.
tail -n +1 -f --pid="$web" "$web_log" &
follow=$!
wait "$web" || status=$?
wait "$follow" || true
rm -f "$web_log"
if [ "$status" -ne 0 ]; then
  echo "healdan-web's Node build failed" >&2
  exit "$status"
fi

# shellcheck disable=SC2086 # as above
mvn "$@" $locks -pl healdan-web,logicaldoc-webapp -Dhealdan.web.skip=true install
