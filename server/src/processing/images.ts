import sharp, { type Sharp } from "sharp";

export const thumbnailLongSide = 400;
export const previewLongSide = 2048;

const quality = 80;

/**
 * Makes the thumbnail and the screen-size preview of an image (WebP, long side at most 400 and
 * 2048 px, never enlarged). EXIF orientation is applied to the pixels, and the metadata is dropped.
 * The thumbnail is cut from the preview, which is cheaper than decoding a large original twice.
 */
export async function makeDerivatives(
  input: Buffer,
): Promise<{ thumbnail: Buffer; preview: Buffer }> {
  const preview = await resizeToWebp(sharp(input, { failOn: "error" }).rotate(), previewLongSide);
  const thumbnail = await resizeToWebp(sharp(preview), thumbnailLongSide);
  return { thumbnail, preview };
}

function resizeToWebp(image: Sharp, longSide: number): Promise<Buffer> {
  return image
    .resize(longSide, longSide, { fit: "inside", withoutEnlargement: true })
    .webp({ quality })
    .toBuffer();
}
