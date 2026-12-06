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
# from writing one artifact at once. The Node build's output goes to a file, not mixed into the rest, and is printed
# once the other modules have built (following it, if the Node build is still running), or when they fail. A failed
# Node build is noticed only then, as sh can't wait for whichever of two ends first. The script exits with the status
# of the Maven that failed, so an OOM kill shows as 137.
# Beside the GWT compile (a compiler and two workers of up to 2 GB each) the Node build needs memory too, so on a
# machine with less than 12 GB (MemTotal, or the container's cgroup limit if lower) it runs first, on its own, as in a
# single Maven run.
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

memory_kib=$(awk '/^MemTotal:/ { print $2 }' /proc/meminfo)
limit=$(cat /sys/fs/cgroup/memory.max 2>/dev/null || echo max)
case $limit in
  '' | *[!0-9]*) ;;
  *) if [ $((limit / 1024)) -lt "$memory_kib" ]; then memory_kib=$((limit / 1024)); fi ;;
esac

status=0
if [ "$memory_kib" -lt $((12 * 1024 * 1024)) ]; then
  echo "== $((memory_kib / 1024 / 1024)) GB of memory, so healdan-web's Node build runs first, on its own"
  node_build "$@" || exit $?
  modules "$@" || exit $?
else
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
fi

# shellcheck disable=SC2086 # as above
mvn "$@" $locks -pl healdan-web,logicaldoc-webapp -Dhealdan.web.skip=true install
