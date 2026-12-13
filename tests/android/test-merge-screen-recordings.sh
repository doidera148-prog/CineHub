#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
MERGE_SCRIPT="$ROOT/tests/android/merge-screen-recordings.sh"
TEMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TEMP_DIR"' EXIT

command -v ffmpeg >/dev/null 2>&1
command -v ffprobe >/dev/null 2>&1
INPUT_DIR="$TEMP_DIR/segments"
OUTPUT_FILE="$TEMP_DIR/output/full-journey.mp4"
mkdir -p "$INPUT_DIR"

for segment in 001 002; do
  ffmpeg -y -hide_banner -loglevel error \
    -f lavfi -i "testsrc=size=160x90:rate=10" \
    -t 1 -an -c:v libx264 -preset ultrafast -pix_fmt yuv420p \
    "$INPUT_DIR/segment-$segment.mp4"
done

# Um MP4 parcial de um único frame não deve contaminar a jornada consolidada.
ffmpeg -y -hide_banner -loglevel error \
  -f lavfi -i "color=c=black:size=160x90:rate=1" \
  -frames:v 1 -an -c:v libx264 -preset ultrafast -pix_fmt yuv420p \
  "$INPUT_DIR/segment-003.mp4"

bash "$MERGE_SCRIPT" "$INPUT_DIR" "$OUTPUT_FILE" 2>&1 | tee "$TEMP_DIR/merge-output.log"

test -s "$OUTPUT_FILE"
codec="$(ffprobe -v error -select_streams v:0 -show_entries stream=codec_name -of csv=p=0 "$OUTPUT_FILE")"
duration="$(ffprobe -v error -show_entries format=duration -of default=noprint_wrappers=1:nokey=1 "$OUTPUT_FILE")"
[ "$codec" = "h264" ]
awk -v value="$duration" 'BEGIN { exit !(value >= 1.9 && value <= 2.1) }'
grep -Fq "segment_count=2" "$INPUT_DIR/recording-index.txt"
grep -Fq "Segmento descartado" "$TEMP_DIR/merge-output.log"
grep -Fq "video_codec=h264" "$INPUT_DIR/recording-index.txt"
grep -Fq "output=full-journey.mp4" "$INPUT_DIR/recording-index.txt"

echo "Teste de consolidação MP4 aprovado: dois segmentos, H.264 e duração validada."
