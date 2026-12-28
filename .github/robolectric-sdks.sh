#!/usr/bin/env bash
# Usage: robolectric-sdks.sh fetch|check
#   fetch  Download the files listed in robolectric-sdks.txt to where Robolectric looks for them.
#   check  Fail if the tests downloaded a file that isn't in the list, and so isn't cached.
set -euo pipefail

list="$(dirname "$0")/robolectric-sdks.txt"
group=org/robolectric/android-all-instrumented
repo="$HOME/.m2/repository/$group"
# Maven Central, then Google's mirror of it.
hosts=(
  https://repo1.maven.org/maven2
  https://maven-central.storage-download.googleapis.com/maven2
)

versions() { grep -vE '^[[:space:]]*(#|$)' "$list"; }

# Robolectric trusts any jar it finds, so only a complete, verified one may reach $repo.
download() {
  local version=$1 host=$2 staging=$3
  local jar="android-all-instrumented-$version.jar" file
  for file in "$jar.sha512" "$jar"; do
    curl -fsSL --retry 4 --retry-all-errors --retry-max-time 60 --connect-timeout 20 --max-time 300 \
      -o "$staging/$file" "$host/$group/$version/$file" || return 1
  done
  echo "$(head -c 128 "$staging/$jar.sha512")  $staging/$jar" | sha512sum --check --quiet || return 1
  mkdir -p "$repo/$version"
  mv "$staging/$jar" "$repo/$version/$jar"
}

fetch() {
  local version host staging
  staging=$(mktemp -d)
  trap "rm -rf '$staging'" EXIT
  for version in $(versions); do
    if [[ -f "$repo/$version/android-all-instrumented-$version.jar" ]]; then
      echo "Already have $version"
      continue
    fi
    for host in "${hosts[@]}"; do
      echo "Downloading $version from $host"
      download "$version" "$host" "$staging" && continue 2
    done
    echo "::error::Could not download the Android files for Robolectric ($version)"
    exit 1
  done
}

check() {
  local jar version missing=0
  for jar in "$repo"/*/*.jar; do
    [[ -e "$jar" ]] || continue
    version=$(basename "$(dirname "$jar")")
    if ! grep -qxF "$version" <(versions); then
      echo "::error file=.github/robolectric-sdks.txt::The tests downloaded $version. Add it to .github/robolectric-sdks.txt so it is cached."
      missing=1
    fi
  done
  [[ $missing == 0 ]] && echo "The tests used only the listed Android files."
  return $missing
}

case "${1:-}" in
  fetch) fetch ;;
  check) check ;;
  *) echo "Usage: $0 fetch|check" >&2; exit 2 ;;
esac
