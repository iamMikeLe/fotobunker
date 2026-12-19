# Test fixtures

Three small HEIC files and one AVIF file. The HEIC files were made with macOS `sips` from a picture of four flat quadrants (red top left, green top
right, blue bottom left, yellow bottom right). They contain no photo of a person or place.

- `quadrants-grid.heic`: 1101 x 517, a grid of 3 x 2 tiles of 512 px, as phones store large photos. The last
  column and row of tiles are not full.
- `quadrants-single.heic`: 302 x 202, one picture.
- `quadrants-odd.heic`: 301 x 201, one picture, cropped from 302 x 202 by a clean aperture (`clap`) box.

```sh
ffmpeg -f lavfi -i color=c=red:s=550x258 -f lavfi -i color=c=lime:s=551x258 \
  -f lavfi -i color=c=blue:s=550x259 -f lavfi -i color=c=yellow:s=551x259 \
  -filter_complex "[0][1]hstack[t];[2][3]hstack[b];[t][b]vstack" -frames:v 1 quadrants-grid.png
sips -s format heic -s formatOptions 60 quadrants-grid.png --out quadrants-grid.heic
```

The other two are made the same way at 302 x 202 and 301 x 201 (the left half is `size / 2` wide, the top half `size / 2` high). The
tests change bytes of these files (the `irot` box, the colour box, the grid size) to get other
orientations, an HDR transfer function and damaged files.

`quadrants.avif` (302 x 202) is made from the same kind of picture with ffmpeg:
`ffmpeg -i quadrants-302x202.png -c:v libaom-av1 -crf 40 -cpu-used 8 -frames:v 1 quadrants.avif`.

## More files

- `p3-grid.heic` (1101 x 517, a grid) and `p3-single.avif` (300 x 200): four flat colours, stored as Display P3
  numbers with the Display P3 profile. Made by giving a picture of the colours (230, 120, 60), (60, 180, 90),
  (50, 90, 200) and (200, 180, 40) to `sharp` with `.withIccProfile("p3")`, then `sips -s format heic` for the
  grid and `sharp`'s `.avif()` for the single picture. The tests read them back as those four sRGB colours.
- `hdr-pq.avif` (1400 x 1000, 10 bit): a PQ (HDR10) picture made with ffmpeg and libaom from a test pattern.
- `tiles/`: single pictures of 256 x 256 (and one 128 x 256 and one 512 x 512) of one colour, made with `sips` as
  above. `test/helpers/heif-builder.ts` builds HEIF files from their picture data and decoder settings, with the
  items, references, properties and sizes a test needs (shuffled tiles, overlays, tiles too large, crops).
- `tiles/hdr-pq-256x256.heic` and `tiles/hdr-hlg-256x256.heic`: one 10-bit HEVC picture of one colour whose
  PQ or HLG transfer function is named only in the picture data (VUI), made with ffmpeg and libx265
  (`-x265-params colorprim=9:transfer=16:colormatrix=9:range=limited`, `transfer=18` for HLG) and put in a
  HEIF file with `test/helpers/heif-builder.ts`. The tests build grids and single pictures from them.
