#!/usr/bin/env bash
# Regenerates the synthetic sample media in samples/ (needs ffmpeg with libx265, and exiftool).
# Everything is made up: generated patterns, a generated tone, invented metadata. Fixed noise seeds
# keep reruns close to identical (the encoders may differ slightly between ffmpeg versions).
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
out="$root/samples"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

for tool in ffmpeg exiftool; do
  command -v "$tool" >/dev/null || { echo "missing: $tool" >&2; exit 1; }
done
mkdir -p "$out"

# Detailed, moving content so that re-encoding to a smaller size is a fair test:
# a test pattern with fine lines and text, plus fixed-seed noise on every frame.
detail() { # width height rate
  echo "testsrc2=size=$1x$2:rate=$3,noise=alls=${4:-18}:allf=t+u:all_seed=2024,format=yuv420p"
}

# Photo: 4080 x 3060 (12 MP) JPEG, made-up EXIF.
ffmpeg -v error -y -f lavfi -i "$(detail 4080 3060 1 22)" -frames:v 1 -q:v 2 "$work/photo.jpg"
cp "$work/photo.jpg" "$out/photo-sdr.jpg"
exiftool -q -overwrite_original \
  -Make="Fotobunker Sample" -Model="Sample Camera 1" -Orientation#=1 \
  -DateTimeOriginal="2024-06-15 10:30:00" -CreateDate="2024-06-15 10:30:00" \
  -GPSLatitude=0 -GPSLatitudeRef=N -GPSLongitude=0 -GPSLongitudeRef=E \
  "$out/photo-sdr.jpg"

# Tone for the audio tracks.
audio=(-f lavfi -i "sine=frequency=440:sample_rate=48000:duration=3")

# 4K 60 fps, 10-bit HEVC, HLG (BT.2020), about 60 Mbps, 3 seconds.
ffmpeg -v error -y -f lavfi -i "$(detail 3840 2160 60 20),format=yuv420p10le" -t 3 "${audio[@]}" \
  -c:v libx265 -preset fast -b:v 60M -maxrate 70M -bufsize 120M -tag:v hvc1 \
  -x265-params "log-level=error:colorprim=bt2020:transfer=arib-std-b67:colormatrix=bt2020nc:range=limited" \
  -pix_fmt yuv420p10le -color_primaries bt2020 -color_trc arib-std-b67 -colorspace bt2020nc \
  -c:a aac -b:a 128k -shortest -metadata creation_time="2024-06-15T10:31:00Z" \
  -movflags +faststart "$out/video-4k60-hdr.mp4"

# Landscape 1920 x 1080, 30 fps, SDR. The 90 degree clockwise rotation (as a phone writes it) is metadata only: it is added by
# remuxing without re-encoding, so the pixels stay landscape and the file plays as portrait.
ffmpeg -v error -y -f lavfi -i "$(detail 1920 1080 30 10)" -t 3 "${audio[@]}" \
  -c:v libx264 -preset medium -crf 24 -pix_fmt yuv420p \
  -x264-params "colorprim=bt709:transfer=bt709:colormatrix=bt709" \
  -color_primaries bt709 -color_trc bt709 -colorspace bt709 \
  -c:a aac -b:a 128k -shortest "$work/landscape.mp4"
ffmpeg -v error -y -display_rotation 270 -i "$work/landscape.mp4" -c copy \
  -metadata creation_time="2024-06-15T10:32:00Z" -movflags +faststart "$out/video-portrait.mp4"

echo "Done:"; ls -l "$out"
