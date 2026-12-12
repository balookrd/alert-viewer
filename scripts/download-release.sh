#!/usr/bin/env bash
# Download release binaries (backend JAR + frontend dist) from GitHub Releases
# into ./release/ for use with docker-compose.release.yml.
#
# Usage:
#   ./scripts/download-release.sh            # latest stable release, falls back to nightly
#   ./scripts/download-release.sh nightly    # rolling nightly pre-release
#   ./scripts/download-release.sh v26.12.0   # specific release tag
set -euo pipefail

requested_tag="${1:-}"

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "${script_dir}/.." && pwd)"
release_dir="${repo_root}/release"

repo="${ALERT_VIEWER_REPO:-}"
if [[ -z "$repo" ]]; then
  origin="$(git -C "$repo_root" remote get-url origin 2>/dev/null || true)"
  if [[ -n "$origin" ]]; then
    repo="$(printf '%s' "$origin" | sed -E 's#^.*[:/]([^/]+/[^/]+)$#\1#; s#\.git$##')"
  fi
fi
repo="${repo:-balookrd/alert_viewer}"

if [[ -z "$requested_tag" ]]; then
  # Resolve /releases/latest redirect without hitting GitHub API rate limits.
  latest_url="$(curl -fsSLI -o /dev/null -w '%{url_effective}' "https://github.com/${repo}/releases/latest" 2>/dev/null || true)"
  if [[ "$latest_url" == */releases/tag/* ]]; then
    tag="${latest_url##*/}"
  else
    echo "No stable release found, falling back to 'nightly'..."
    tag="nightly"
  fi
else
  tag="$requested_tag"
fi

base_url="https://github.com/${repo}/releases/download/${tag}"
tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT

echo "Downloading release '${tag}' from ${repo}..."
curl -fsSL --retry 3 --retry-delay 2 "${base_url}/SHA256SUMS.txt" -o "${tmp_dir}/SHA256SUMS.txt"

jar_name="$(awk '{ sub(/^\.\//, "", $2); if ($2 ~ /\.jar$/) { print $2; exit } }' "${tmp_dir}/SHA256SUMS.txt")"
fe_name="$(awk '{ sub(/^\.\//, "", $2); if ($2 ~ /\.tar\.gz$/) { print $2; exit } }' "${tmp_dir}/SHA256SUMS.txt")"

if [[ -z "$jar_name" || -z "$fe_name" ]]; then
  echo "Failed to locate backend JAR or frontend archive in SHA256SUMS.txt" >&2
  exit 1
fi

curl -fsSL --retry 3 --retry-delay 2 "${base_url}/${jar_name}" -o "${tmp_dir}/${jar_name}"
curl -fsSL --retry 3 --retry-delay 2 "${base_url}/${fe_name}" -o "${tmp_dir}/${fe_name}"

if command -v sha256sum >/dev/null 2>&1; then
  (cd "$tmp_dir" && sha256sum -c SHA256SUMS.txt)
elif command -v shasum >/dev/null 2>&1; then
  (cd "$tmp_dir" && shasum -a 256 -c SHA256SUMS.txt)
else
  echo "Warning: neither sha256sum nor shasum found, skipping checksum verification." >&2
fi

mkdir -p "${release_dir}/frontend"
rm -rf "${release_dir}/frontend"/*
cp "${tmp_dir}/${jar_name}" "${release_dir}/app.jar"
tar -xzf "${tmp_dir}/${fe_name}" -C "${release_dir}/frontend"
cp "${tmp_dir}/SHA256SUMS.txt" "${release_dir}/SHA256SUMS.txt"

echo "Installed '${tag}':"
echo "  Backend : ${release_dir}/app.jar (${jar_name})"
echo "  Frontend: ${release_dir}/frontend/ (${fe_name})"
echo ""
echo "Start with:"
echo "  docker compose -f docker-compose.release.yml up -d"
