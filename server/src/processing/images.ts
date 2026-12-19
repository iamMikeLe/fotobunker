import sharp, { type Metadata, type Sharp } from "sharp";

const thumbnailLongSide = 400;
export const previewLongSide = 2048;

const quality = 80;

// Only JPEG, PNG and WebP are decoded (photos, and the poster frames ffmpeg writes as PNG).
sharp.block({ operation: ["VipsForeignLoad"] });
sharp.unblock({
  operation: [
    "VipsForeignLoadJpegFile",
    "VipsForeignLoadJpegBuffer",
    "VipsForeignLoadPngFile",
    "VipsForeignLoadPngBuffer",
    "VipsForeignLoadWebpFile",
    "VipsForeignLoadWebpBuffer",
  ],
});

/** 268 MP, enough for a 200 MP phone photo; sharp refuses an image that claims more pixels. */
const maxInputPixels = 268_402_689;
const inputOptions = { failOn: "error", limitInputPixels: maxInputPixels } as const;

/**
 * What a picture that is decoded as a whole may need in memory: 512 MiB. Interlaced PNGs and progressive JPEGs
 * can't be read row by row, so they are held entirely. Baseline JPEGs, PNGs that are not interlaced and WebP are
 * read row by row and need far less, so only the total pixel limit applies to them. Held whole, a picture at this
 * size makes the process peak at about 1.2 GB, as much as the largest WebP.
 */
const maxWholePictureBytes = 512 * 1024 * 1024;

const bytesPerSample: Record<string, number> = {
  uchar: 1,
  char: 1,
  ushort: 2,
  short: 2,
  uint: 4,
  int: 4,
  float: 4,
  double: 8,
};

/**
 * The bytes a picture needs when it is held whole, from its header: decoded bytes for a PNG, the 16-bit
 * coefficients for a JPEG, where 4:2:0 colour planes hold a quarter of the samples.
 */
function wholePictureBytes(metadata: Metadata): number {
  const { width, height, channels, depth, format, chromaSubsampling } = metadata;
  const samples = format === "jpeg" && chromaSubsampling === "4:2:0" ? channels / 2 : channels;
  const bytes = format === "jpeg" ? 2 : (bytesPerSample[depth] ?? 8);
  return width * height * samples * bytes;
}

/**
 * Makes the thumbnail and the screen-size preview of a JPEG, PNG or WebP image (WebP, long side at most 400 and
 * 2048 px, never enlarged). EXIF orientation is applied to the pixels, and the metadata is dropped.
 * `input` is the image bytes or the path of a file; a file is read from disk. A progressive JPEG or an interlaced
 * PNG whose decoded size is over `wholePictureLimit` bytes is refused. The thumbnail is cut from the preview, which is cheaper than decoding a large original twice.
 */
export async function makeDerivatives(
  input: Buffer | string,
  wholePictureLimit = maxWholePictureBytes,
): Promise<{ thumbnail: Buffer; preview: Buffer }> {
  const metadata = await sharp(input, inputOptions).metadata();
  if (metadata.isProgressive && wholePictureBytes(metadata) > wholePictureLimit) {
    throw new Error("Input image needs too much memory to decode");
  }
  const preview = await resizeToWebp(sharp(input, inputOptions).rotate(), previewLongSide);
  const thumbnail = await resizeToWebp(sharp(preview), thumbnailLongSide);
  return { thumbnail, preview };
}

function resizeToWebp(image: Sharp, longSide: number): Promise<Buffer> {
  return image
    .resize(longSide, longSide, { fit: "inside", withoutEnlargement: true })
    .webp({ quality })
    .toBuffer();
}
