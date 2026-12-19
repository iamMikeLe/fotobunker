import sharp, { type Sharp } from "sharp";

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
export const maxInputPixels = 268_402_689;

/**
 * Makes the thumbnail and the screen-size preview of a JPEG, PNG or WebP image (WebP, long side at most 400 and
 * 2048 px, never enlarged). EXIF orientation is applied to the pixels, and the metadata is dropped.
 * `input` is the image bytes or the path of a file; a file is read from disk. The thumbnail is cut from the preview, which is cheaper than decoding a large original twice.
 */
export async function makeDerivatives(
  input: Buffer | string,
): Promise<{ thumbnail: Buffer; preview: Buffer }> {
  const preview = await resizeToWebp(
    sharp(input, { failOn: "error", limitInputPixels: maxInputPixels }).rotate(),
    previewLongSide,
  );
  const thumbnail = await resizeToWebp(sharp(preview), thumbnailLongSide);
  return { thumbnail, preview };
}

function resizeToWebp(image: Sharp, longSide: number): Promise<Buffer> {
  return image
    .resize(longSide, longSide, { fit: "inside", withoutEnlargement: true })
    .webp({ quality })
    .toBuffer();
}
