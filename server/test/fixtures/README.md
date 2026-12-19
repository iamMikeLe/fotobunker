# Test fixtures

Two small HEIC files, made with macOS `sips` from a picture of four flat quadrants (red top left, green top
right, blue bottom left, yellow bottom right). They contain no photo of a person or place.

- `quadrants-grid.heic`: 1101 x 517, a grid of 3 x 2 tiles of 512 px, as phones store large photos. The last
  column and row of tiles are not full.
- `quadrants-single.heic`: 301 x 201, one picture.

```sh
ffmpeg -f lavfi -i color=c=red:s=550x258 -f lavfi -i color=c=lime:s=551x258 \
  -f lavfi -i color=c=blue:s=550x259 -f lavfi -i color=c=yellow:s=551x259 \
  -filter_complex "[0][1]hstack[t];[2][3]hstack[b];[t][b]vstack" -frames:v 1 quadrants-grid.png
sips -s format heic -s formatOptions 60 quadrants-grid.png --out quadrants-grid.heic
```

The single picture is made the same way at 301 x 201 (widths 150 and 151, heights 100 and 101). The
tests change bytes of these files (the `irot` box, the colour box, the grid size) to get other
orientations, an HDR transfer function and damaged files.
