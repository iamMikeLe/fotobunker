import { DrizzleQueryError } from "drizzle-orm/errors";
import { describe, expect, it } from "vitest";
import type { Job } from "../database/types.js";
import { describeJobFailure } from "./job-failure.js";

const job: Job = {
  id: "job-1",
  type: "photo-derivatives",
  payload: { mediaId: "media-1" },
  status: "running",
  attempts: 2,
  runAfter: new Date(0),
  error: null,
};

describe("describeJobFailure", () => {
  it("replaces paths in a plain error message", () => {
    const logged = describeJobFailure(
      job,
      new Error("ENOENT: no such file or directory, open '/data/library/path-marker/a.jpg'"),
    );
    expect(logged.message).toContain("<path>");
    expect(JSON.stringify(logged)).not.toContain("path-marker");
    expect(logged).toMatchObject({ jobType: "photo-derivatives", mediaId: "media-1", attempts: 2 });
  });

  it("replaces paths in what a tool wrote, and keeps only its last line", () => {
    const failure = Object.assign(new Error("Command failed: ffmpeg -i /data/path-marker.mp4"), {
      cmd: "ffmpeg -i /data/path-marker.mp4",
      code: 1,
      stderr: "first line\n/data/path-marker.mp4: Invalid data found\n",
    });
    const logged = describeJobFailure(job, failure);
    expect(logged).toMatchObject({ message: "ffmpeg failed", code: "1" });
    expect(logged.detail).toBe("<path>: Invalid data found");
    expect(JSON.stringify(logged)).not.toContain("path-marker");
  });

  it("shows the database error under a failed query, not the query", () => {
    const failure = new DrizzleQueryError("update jobs set x", ["param-marker"], new Error("busy"));
    const logged = describeJobFailure(job, failure);
    expect(logged.message).toBe("busy");
    expect(JSON.stringify(logged)).not.toContain("marker");
    expect(JSON.stringify(logged)).not.toContain("update jobs");
  });
});
