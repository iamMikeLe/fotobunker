# Sample media

Shared test input for the server and the Android app. Every file is synthetic: a generated test
pattern with noise (so it is detailed enough that re-encoding really makes it smaller), a generated
tone, and made-up metadata. There are no real photos, people or places. Released under CC0.

| File | Use it to test |
|---|---|
| `photo-sdr.jpg` | 4080 x 3060 (12 MP) JPEG, about 5 MB. EXIF: make "Fotobunker Sample", model "Sample Camera 1", orientation 1, capture date 2024-06-15 10:30:00, GPS 0, 0. Photo shrinking to WebP at 4000 px, EXIF handling and thumbnails. |
| `video-4k60-hdr.mp4` | 3840 x 2160, 60 fps, 10-bit HEVC, HLG (BT.2020), 3 s, about 60 Mbps, AAC audio, creation time 2024-06-15 10:31:00 UTC, about 22 MB. HDR detection and re-encoding to 1440p. |
| `video-portrait.mp4` | 1920 x 1080 H.264 SDR, 30 fps, 3 s, AAC audio, with 90 degree rotation metadata so it plays as portrait (1080 x 1920). Rotation handling, poster frames and thumbnails. |

The files are stored with Git LFS (see `.gitattributes`). After cloning, run `git lfs pull` to get them.
CI checkouts do not fetch LFS files, so jobs that need them must say so explicitly.

The Ultra HDR photo is not a file here: the on-device test creates it at test time.

## Regenerate

Needs `ffmpeg` (with libx265 and 10-bit support) and `exiftool`:

```sh
scripts/make-samples.sh
```

Noise seeds are fixed, but encoder threading means a rerun can differ by a few bytes; the properties
above stay the same. Keep all samples together under 40 MB.
