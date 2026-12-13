#!/usr/bin/env bash
set -euo pipefail

EVIDENCE_DIR="${1:?Uso: merge-screen-recordings.sh <diretorio-de-evidencias> [saida.mp4]}"
OUTPUT_FILE="${2:-$EVIDENCE_DIR/full-journey.mp4}"
CONCAT_LIST="$(mktemp)"
TEMP_OUTPUT="${OUTPUT_FILE%.mp4}.tmp.mp4"
trap 'rm -f "$CONCAT_LIST" "$TEMP_OUTPUT"' EXIT

command -v ffmpeg >/dev/null 2>&1 || {
  echo "::error::FFmpeg é obrigatório para consolidar a gravação da jornada."
  exit 1
}
command -v ffprobe >/dev/null 2>&1 || {
  echo "::error::ffprobe é obrigatório para validar o MP4 consolidado."
  exit 1
}

mapfile -t CANDIDATE_SEGMENTS < <(
  find "$EVIDENCE_DIR" -maxdepth 1 -type f -name 'segment-*.mp4' -size +0c -print | sort -V
)
VALID_SEGMENTS=()
for segment in "${CANDIDATE_SEGMENTS[@]}"; do
  duration="$(ffprobe -v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 "$segment" 2>/dev/null || true)"
  frames="$(ffprobe -v error -select_streams v:0 -count_frames -show_entries stream=nb_read_frames -of csv=p=0 "$segment" 2>/dev/null || true)"
  if ! awk -v value="$duration" 'BEGIN { exit !(value ~ /^[0-9]+([.][0-9]+)?$/ && value > 0.05) }' ||
    ! awk -v value="$frames" 'BEGIN { exit !(value ~ /^[0-9]+$/ && value > 1) }'; then
    echo "::warning::Segmento descartado por duração/frames inválidos: $(basename "$segment") (duration=$duration frames=$frames)." >&2
    continue
  fi
  VALID_SEGMENTS+=("$segment")
done

if [ "${#VALID_SEGMENTS[@]}" -eq 0 ]; then
  echo "::error::Nenhum segmento MP4 válido foi capturado em $EVIDENCE_DIR."
  exit 1
fi

: >"$CONCAT_LIST"
for segment in "${VALID_SEGMENTS[@]}"; do
  printf "file '%s'\\n" "$(realpath "$segment")" >>"$CONCAT_LIST"
done

mkdir -p "$(dirname "$OUTPUT_FILE")"
rm -f "$TEMP_OUTPUT" "$OUTPUT_FILE"
if ! ffmpeg -y -hide_banner -loglevel error \
  -f concat -safe 0 -i "$CONCAT_LIST" -c copy -movflags +faststart "$TEMP_OUTPUT"; then
  rm -f "$TEMP_OUTPUT"
  ffmpeg -y -hide_banner -loglevel error \
    -f concat -safe 0 -i "$CONCAT_LIST" \
    -c:v libx264 -preset veryfast -crf 23 -pix_fmt yuv420p -an \
    -movflags +faststart "$TEMP_OUTPUT"
fi

test -s "$TEMP_OUTPUT"
duration="$(ffprobe -v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 "$TEMP_OUTPUT")"
codec="$(ffprobe -v error -select_streams v:0 -show_entries stream=codec_name -of csv=p=0 "$TEMP_OUTPUT")"
test -n "$duration"
test -n "$codec"
awk -v value="$duration" 'BEGIN { exit !(value ~ /^[0-9]+([.][0-9]+)?$/ && value > 0) }'
mv -f "$TEMP_OUTPUT" "$OUTPUT_FILE"
file "$OUTPUT_FILE" | grep -Eqi 'ISO Media|MP4'
test "$(stat -c '%s' "$OUTPUT_FILE")" -gt 1024

{
  echo "format=MP4"
  echo "output=$(basename "$OUTPUT_FILE")"
  echo "duration_seconds=$duration"
  echo "video_codec=$codec"
  echo "segment_count=${#VALID_SEGMENTS[@]}"
  for segment in "${VALID_SEGMENTS[@]}"; do
    printf 'segment=%s bytes=%s\n' "$(basename "$segment")" "$(stat -c '%s' "$segment")"
  done
  echo "output_bytes=$(stat -c '%s' "$OUTPUT_FILE")"
} >"$EVIDENCE_DIR/recording-index.txt"

echo "Gravação consolidada: $OUTPUT_FILE ($duration s, $codec, ${#VALID_SEGMENTS[@]} segmentos)."
