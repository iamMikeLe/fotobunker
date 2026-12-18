# Optimisation

The phone makes every photo and video smaller before it uploads, so files take less space on the phone
and on your server. The server never transcodes: it only makes thumbnails, previews and video poster
frames.

Two rules hold for every preset:

- **Files are only ever made smaller.** If the optimised file is not smaller than the original, the app
  uploads the original unchanged.
- **Nothing is lost that you would notice on the phone.** Photos keep their EXIF data. HDR photos stay
  Ultra HDR (Android 14 and newer). Videos keep their frame rate, stay 10-bit when the source is HDR,
  and keep the audio as it was.

The target is a Galaxy S24 Ultra: 3120 x 1440 pixels at its highest setting, 2340 x 1080 as shipped.
Bigger screens may look softer; that is accepted. Keep your originals somewhere else: Fotobunker holds
the phone-quality copies.

## Presets

| Preset | Photos | HDR photos | Videos |
| --- | --- | --- | --- |
| Space saver | 2560 px long side, WebP quality 85 | Ultra HDR JPEG 85 | 1080p HEVC, 6 to 8 Mbps |
| Balanced (default) | 4000 px long side, WebP quality 90 | Ultra HDR JPEG 90 | 1440p HEVC, 12 Mbps at 30 fps, 18 Mbps at 60 fps |
| High quality | Full size, WebP quality 92 | Ultra HDR JPEG 92 | 4K HEVC, 25 to 30 Mbps |

The server lists these through `GET /api/v1/presets`; the values in the table are the ones it returns.

- **Space saver** is sharp at the default 2340 x 1080 screen setting. Choose it for the smallest
  library.
- **Balanced** matches a 3120 x 1440 screen, so nothing looks soft on the target phone. It is the default.
- **High quality** keeps full resolution and 4K video. Use it when you watch on a TV or monitor. It takes
  about twice the space of Balanced.

The admin chooses which preset is the default the app offers; the server returns it with the list.

## Why the phone does the work

Transcoding runs on the phone, with its hardware HEVC encoder. The server needs no GPU and a Raspberry Pi
or a small VPS is enough. The server's job worker makes small WebP thumbnails and previews with `sharp`,
and a poster frame for each video with `ffmpeg`; these sit in `cache/`. The server makes them again whenever one is missing, so `cache/` can be left out of
backups.

## What this means for you

- A video is a large upload even after optimising: set up your proxy for long uploads, see
  [install.md](install.md#3-put-https-in-front).
- Optimising a long 4K video takes time and battery; the app does one item at a time.
