import { createHash, randomUUID } from "node:crypto";
import { createReadStream } from "node:fs";
import { open, stat } from "node:fs/promises";
import { pipeline } from "node:stream/promises";
import type { Upload } from "@tus/utils";
import { HttpError } from "../api/errors.js";
import type { LibraryStore } from "../media/library-store.js";
import type { MediaStore } from "../media/store.js";
import { purgeItem, retainedSince } from "../media/trash.js";
import { StoragePathError, buildMediaPath } from "../storage/paths.js";
import type { Storage } from "../storage/storage.js";
import { canAct } from "../users/removal.js";
import type { UserStore } from "../users/store.js";
import { detectFileType, fileTypeHeaderBytes } from "./file-type.js";
import { photoLimitBytes as defaultPhotoLimitBytes } from "./limits.js";
import { parseUploadMetadata } from "./metadata.js";
import { UploadRejection } from "./rejection.js";

export interface CompletionDependencies {
  userStore: UserStore;
  mediaStore: MediaStore;
  library: LibraryStore;
  storage: Storage;
  /** Queues the thumbnail job for the saved media. */
  queueDerivatives: (target: {
    mediaId: string;
    sourceKey: string;
    kind: "photo" | "video";
  }) => Promise<unknown>;
  /** Where tus keeps the bytes of the upload with this id. */
  uploadPath: (id: string) => string;
  /** Removes the bytes tus holds for the upload. */
  discard: (id: string) => Promise<void>;
  /** The largest photo to file, in bytes; the built-in limit when left out. */
  photoLimitBytes?: number;
}

/** Ids of the uploads being completed or removed right now, so a second request for one is refused. */
const claimed = new Set<string>();

/**
 * Claims an upload for the work that follows: completing it, or removing it when it is stale.
 * Returns the function that gives it back, or undefined when someone else holds it.
 */
export function claimUpload(id: string): (() => void) | undefined {
  if (claimed.has(id)) return undefined;
  claimed.add(id);
  return () => {
    claimed.delete(id);
  };
}

async function sha256Of(path: string): Promise<string> {
  const hash = createHash("sha256");
  await pipeline(createReadStream(path), hash);
  return hash.digest("hex");
}

async function readHeader(path: string): Promise<Buffer> {
  const handle = await open(path, "r");
  try {
    const buffer = Buffer.alloc(fileTypeHeaderBytes);
    const { bytesRead } = await handle.read(buffer, 0, fileTypeHeaderBytes, 0);
    return buffer.subarray(0, bytesRead);
  } finally {
    await handle.close();
  }
}

/**
 * Checks a finished upload and files it: size, real type and checksum, then the move into the
 * library, the row and the thumbnail job. Whatever fails, no file or row is left behind.
 * Resolves to the id of the media, which is the existing item when the user already had the file.
 */
export async function completeUpload(
  dependencies: CompletionDependencies,
  upload: Upload,
): Promise<string> {
  const release = claimUpload(upload.id);
  if (release === undefined) {
    throw new UploadRejection(409, "conflict", "This upload is already being completed");
  }
  try {
    const mediaId = await fileUpload(dependencies, upload);
    await dependencies.discard(upload.id).catch(() => undefined);
    return mediaId;
  } catch (error) {
    // Only a definite refusal drops the bytes; after any other failure the client can retry.
    if (error instanceof UploadRejection) {
      await dependencies.discard(upload.id).catch(() => undefined);
    }
    throw error;
  } finally {
    release();
  }
}

async function fileUpload(dependencies: CompletionDependencies, upload: Upload): Promise<string> {
  const { userStore, mediaStore, library, storage } = dependencies;
  try {
    const raw = upload.metadata ?? {};
    const user = await userStore.findUserById(raw["user_id"] ?? "");
    if (user === undefined || !canAct(user)) {
      throw new UploadRejection(403, "forbidden", "This account cannot upload");
    }
    const metadata = parseUploadMetadata(raw);
    const path = dependencies.uploadPath(upload.id);
    const { size } = await stat(path);
    if (size !== upload.size) {
      throw new UploadRejection(422, "size_mismatch", "The file is not the size that was declared");
    }
    const detected = detectFileType(await readHeader(path));
    if (detected?.kind !== metadata.kind) {
      throw new UploadRejection(
        415,
        "unsupported_media_type",
        "The file is not the photo or video it was declared to be",
      );
    }
    if (
      detected.kind === "photo" &&
      size > (dependencies.photoLimitBytes ?? defaultPhotoLimitBytes)
    ) {
      throw new UploadRejection(
        413,
        "payload_too_large",
        "The photo is larger than the server accepts",
      );
    }
    if ((await sha256Of(path)) !== metadata.sha256) {
      throw new UploadRejection(422, "checksum_mismatch", "The file does not match its SHA-256");
    }

    const mediaId = randomUUID();
    const key = buildMediaPath({
      username: user.username,
      mediaId,
      extension: detected.extension,
      takenAt: metadata.takenAt,
      timezone: metadata.timezone,
    });
    await storage.write(key, createReadStream(path));
    try {
      const row = {
        id: mediaId,
        userId: user.id,
        kind: detected.kind,
        path: key,
        sha256: metadata.sha256,
        originalSha256: metadata.originalSha256,
        bytes: size,
        width: metadata.width,
        height: metadata.height,
        durationMs: metadata.durationMs,
        takenAt: metadata.takenAt,
        timezone: metadata.timezone,
        mime: detected.mime,
        hdr: metadata.hdr,
        preset: metadata.preset,
        originalBytes: metadata.originalBytes,
        gps: metadata.gps,
        createdAt: new Date(),
      };
      let result = await mediaStore.insertWithinQuota(row);
      if (result.status === "trash_expired") {
        // Past its retention time the old copy cannot be restored, so no sweep can race this: remove it now.
        try {
          await purgeItem({ library, storage }, result.item, retainedSince(new Date()));
        } catch (error) {
          throw new Error("The same file is in the trash and could not be removed yet", {
            cause: error,
          });
        }
        result = await mediaStore.insertWithinQuota(row);
      }
      if (result.status === "duplicate") {
        await storage.delete(key);
        return result.mediaId;
      }
      if (result.status === "trash_expired") {
        throw new Error("The same file is in the trash and could not be removed yet");
      }
      if (result.status === "quota_exceeded") {
        throw new UploadRejection(413, "payload_too_large", "The file does not fit in the quota");
      }
    } catch (error) {
      await storage.delete(key);
      throw error;
    }
    try {
      await dependencies.queueDerivatives({ mediaId, sourceKey: key, kind: detected.kind });
    } catch (error) {
      await mediaStore.remove(mediaId);
      await storage.delete(key);
      throw error;
    }
    return mediaId;
  } catch (error) {
    if (error instanceof HttpError) {
      throw new UploadRejection(error.statusCode, "validation_failed", error.message);
    }
    if (error instanceof StoragePathError) {
      throw new UploadRejection(400, "bad_request", "The photo was taken at an unsupported time");
    }
    throw error;
  }
}
