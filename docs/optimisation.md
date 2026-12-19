# Optimisation

The phone makes every photo and video smaller before it uploads, so files take less space on the phone
and on your server. The server never transcodes: it only makes thumbnails, previews and video poster
frames.

These rules hold for every preset:

- **Files are only ever made smaller.** If the optimised file is not smaller than the original, the app
  uploads the original unchanged.
- **Nothing is lost that you would notice on the phone.** Photos keep their EXIF data. HDR photos stay
  Ultra HDR (Android 14 and newer). Videos keep their frame rate, stay 10-bit when the source is HDR,
  and keep the audio as it was.
- **Motion photos are uploaded unchanged.** A motion photo is a JPEG, HEIC or AVIF with a short video inside;
  re-encoding would drop the video, and freeing space would then delete the only copy of it. The app finds
  the video from the file's structure: Samsung's trailer directory (read from the end of the file, or from
  the `sefd` box of a HEIC) lists a video block, or a HEIC or AVIF has an `mpvd` or top-level `moov` box (the
  box walk skips the image data). It also reads the XMP: `GCamera:MotionPhoto`, `GCamera:MicroVideo` or
  `Camera:MotionPhoto` set to 1, a `MotionPhoto` container item, or a non-zero `MicroVideoOffset`; a HEIC or AVIF
  has its first megabyte searched for them. A video in the structure, an item or an offset always wins over an
  indicator of 0, which can be left in a file with a video appended. An indicator of 0 with no item, offset or
  embedded video is a still photo and is optimised. A file whose structure cannot be read is uploaded unchanged.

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

Transcoding runs on the phone, with its hardware HEVC encoder. The server needs no GPU. A Raspberry Pi
or a small VPS is enough for videos and ordinary photos; HEIC and AVIF photos need more memory (see
[HEIC and AVIF photos](#heic-and-avif-photos)). The server's job worker makes small WebP thumbnails and previews with `sharp`,
and a poster frame for each video with `ffmpeg`; these sit in `cache/`. The server makes them again whenever one is missing, so `cache/` can be left out of
backups.

The server reads JPEG, PNG and WebP photos of up to 268 million pixels. A progressive JPEG or an interlaced PNG can't be read row by row, so the server holds it whole and allows 512 MiB of decoded data: a progressive JPEG up to about 179 MP (89 MP with full-resolution colour, 4:4:4), an interlaced PNG up to 179 MP at 8 bits per channel without alpha, 134 MP with alpha, and 67 MP at 16 bits with alpha. A bigger one fails and the library shows "No preview"; the original stays stored.

### HEIC and AVIF photos

A photo that is uploaded unchanged can be a HEIC or an AVIF (a motion photo, or one that would not get
smaller). `sharp` is not allowed to decode these, so the server asks `ffmpeg` (version 8, the one in the Docker
image) for the picture and gives it to `sharp` like any other photo, so the thumbnail and preview match the
other formats. The stored file is never changed.

- A photo stored as a grid of tiles, as phones do, is put together whole, each tile in the place the file gives
  it. The rotation, mirroring and crop in the file (`irot`, `imir`, `clap`) are applied once, in the file's
  order; the EXIF orientation is not used for these formats.
- The colour profile of the file is attached, so Display P3 photos get the right colours. When a file only
  names its colours (an `nclx` box), wide gamut ones are converted to sRGB. HDR (PQ or HLG) is tone mapped to
  SDR, as for video posters. A profile that is not valid is ignored; the picture is still made.
- The job is bounded like the others: 120 million pixels at most (the picture, and all its tiles added up),
  checked on what the file states and on what ffmpeg decodes, 2 minutes, one job at a time, one decoder thread
  per tile. `ffmpeg` shrinks the picture to the preview size before the server reads it, and the temporary
  file is removed in every case.
- The server also makes stricter checks on the file's layout: at most 512 tiles in a grid, at most 640 items in
  the file, one crop, one turn and one mirror per picture, and lists whose sizes must fit in the boxes that
  hold them. HEVC tiles use the decoder settings in the file's header, which are checked against the pixel
  limit; settings repeated inside the picture data are ignored.
- Memory is the cost of decoding all tiles at once: measured with 512 px tiles, a 12 MP photo needs about
  0.2 GB, a 50 MP photo 0.7 GB and a 108 MP photo 1.5 GB (ffmpeg reading a file with 640 items needs about
  1 GB, too). Allow 2 GB of free memory for the server if your photos come near the limit; a small server can
  still run it, as one job runs at a time. A larger photo fails and the library shows "No preview".
- When the tiles, the orientation, the crop or the sizes can't be established, or the file is damaged, the job
  fails and the library shows "No preview" rather than a wrong picture.
- AVIF photos are accepted by the server, so the app can upload them unchanged.

## What this means for you

- A video is a large upload even after optimising: set up your proxy for long uploads, see
  [install.md](install.md#3-put-https-in-front).
- Optimising a long 4K video takes time and battery; the app does one item at a time.
