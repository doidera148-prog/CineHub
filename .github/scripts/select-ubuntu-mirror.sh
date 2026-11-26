#!/usr/bin/env bash
# Ubuntu Mirrors V3: detect runner release, probe concurrently, rank latency,
# and keep complete alternatives for APT failover.
set -euo pipefail
sources_dir="${APT_SOURCES_DIR:-/etc/apt}"
mirror_list="${sources_dir}/ubuntu-mirrors.txt"
codename="${UBUNTU_CODENAME:-}"
if [[ -z "$codename" ]]; then
  [[ ! -r /etc/os-release ]] || source /etc/os-release
  codename="${VERSION_CODENAME:-jammy}"
fi
[[ "$codename" =~ ^[a-z][a-z0-9.-]*$ ]] || { echo "::warning::Codename Ubuntu inválido; mantendo espelhos atuais."; exit 0; }

declare -a candidates=()
mirror_index=$(curl --silent --show-error --fail --location --connect-timeout 4 --max-time 8 https://mirrors.ubuntu.com/mirrors.txt 2>/dev/null || true)
while IFS= read -r mirror; do
  mirror="${mirror%/}"
  [[ "$mirror" =~ ^https?://[a-zA-Z0-9.-]+(:[0-9]+)?(/[a-zA-Z0-9._/-]*)?$ ]] || continue
  candidates+=("$mirror")
done <<< "$mirror_index"
fallback_candidates=(
  "https://ubuntu.c3sl.ufpr.br/ubuntu" "https://mirror.ufscar.br/ubuntu"
  "https://br.archive.ubuntu.com/ubuntu" "https://archive.ubuntu.com/ubuntu"
  "https://us.archive.ubuntu.com/ubuntu" "https://ca.archive.ubuntu.com/ubuntu"
  "https://uk.archive.ubuntu.com/ubuntu" "https://de.archive.ubuntu.com/ubuntu"
  "https://fr.archive.ubuntu.com/ubuntu" "https://nl.archive.ubuntu.com/ubuntu"
  "https://jp.archive.ubuntu.com/ubuntu" "https://kr.archive.ubuntu.com/ubuntu"
  "https://au.archive.ubuntu.com/ubuntu" "https://mirror.umd.edu/ubuntu"
  "https://mirrors.ocf.berkeley.edu/ubuntu" "https://mirror.math.princeton.edu/pub/ubuntu"
  "https://ftp.osuosl.org/pub/ubuntu"
)
candidates+=("${fallback_candidates[@]}")
tmp_dir=$(mktemp -d)
trap 'rm -rf "$tmp_dir"' EXIT
candidate_file="$tmp_dir/candidates"
result_file="$tmp_dir/reachable"
: > "$candidate_file"
declare -A seen=()
for mirror in "${candidates[@]}"; do
  [[ -n "$mirror" && -z "${seen[$mirror]+x}" ]] || continue
  seen["$mirror"]=1
  printf '%s\n' "$mirror" >> "$candidate_file"
done

probe_mirror() {
  local mirror="$1" elapsed="0" request_time suite
  for suite in "$codename" "${codename}-updates" "${codename}-security"; do
    request_time=$(curl --silent --show-error --fail --location --connect-timeout 3 --max-time 7 \
      --output /dev/null --write-out '%{time_total}' "${mirror}/dists/${suite}/InRelease" 2>/dev/null) || return 1
    [[ "$request_time" =~ ^[0-9]+([.][0-9]+)?$ ]] || return 1
    elapsed=$(awk -v total="$elapsed" -v current="$request_time" 'BEGIN { printf "%.6f", total + current }')
  done
  printf '%s\t%s\n' "$elapsed" "$mirror" >> "$result_file"
}
export -f probe_mirror
export codename result_file
while IFS= read -r mirror; do
  probe_mirror "$mirror" &
  while (( $(jobs -rp | wc -l) >= 12 )); do wait -n || true; done
done < "$candidate_file"
wait || true

if [[ ! -s "$result_file" ]]; then
  echo "::warning::Nenhum espelho Ubuntu completo respondeu para $codename; mantendo os endereços configurados."
  exit 0
fi
sorted="$tmp_dir/sorted"
sort -n -k1,1 "$result_file" > "$sorted"
best_time=$(head -n1 "$sorted" | cut -f1)
best_mirror=$(head -n1 "$sorted" | cut -f2-)
: > "$mirror_list"
while IFS=$'\t' read -r elapsed mirror; do
  [[ -n "$mirror" ]] || continue
  if [[ "$mirror" == "$best_mirror" ]]; then
    printf '%s\tpriority:1\n' "$mirror" >> "$mirror_list"
  else
    printf '%s\tpriority:2\n' "$mirror" >> "$mirror_list"
  fi
done < "$sorted"
absolute_mirror_list="$(cd "$(dirname "$mirror_list")" && pwd)/$(basename "$mirror_list")"
mirror_uri="mirror+file:$absolute_mirror_list"
count=$(wc -l < "$sorted" | tr -d ' ')
echo "Ubuntu Mirrors V3: $best_mirror (${best_time}s); ${count} espelho(s) completo(s) para $codename, com failover APT."
shopt -s nullglob
files=("$sources_dir"/*.list "$sources_dir"/*.sources)
for file in "${files[@]}"; do
  [[ -f "$file" ]] || continue
  sed -i -E \
    -e "s#https?://([a-z]{2,3}\\.)?archive\\.ubuntu\\.com/ubuntu#${mirror_uri}#g" \
    -e "s#https?://azure\\.archive\\.ubuntu\\.com/ubuntu#${mirror_uri}#g" \
    -e "s#https?://security\\.ubuntu\\.com/ubuntu#${mirror_uri}#g" \
    "$file"
done
