import { EventEmitter } from "node:events";
import { describe, expect, it, vi } from "vitest";
import { handleShutdownSignals } from "./shutdown.js";

function setup(close: () => Promise<void>, timeoutMs = 1000) {
  const signals = new EventEmitter();
  const exit = vi.fn<(code: number) => void>();
  const log = { info: vi.fn(), error: vi.fn() };
  handleShutdownSignals({ signals, close, exit, timeoutMs, log });
  return { signals, exit, log };
}

describe("handleShutdownSignals", () => {
  it("closes once on SIGTERM and SIGINT and exits 0", async () => {
    const close = vi.fn(() => Promise.resolve());
    const { signals, exit } = setup(close);
    signals.emit("SIGTERM");
    signals.emit("SIGINT");
    await vi.waitFor(() => {
      expect(exit).toHaveBeenCalledWith(0);
    });
    expect(close).toHaveBeenCalledTimes(1);
    expect(exit).toHaveBeenCalledTimes(1);
  });

  it("exits 1 when closing fails", async () => {
    const { signals, exit, log } = setup(() => Promise.reject(new Error("disk gone")));
    signals.emit("SIGINT");
    await vi.waitFor(() => {
      expect(exit).toHaveBeenCalledWith(1);
    });
    expect(log.error).toHaveBeenCalled();
  });

  it("exits 1 when closing takes longer than the time limit", async () => {
    const { signals, exit } = setup(() => new Promise<void>(() => undefined), 20);
    signals.emit("SIGTERM");
    await vi.waitFor(() => {
      expect(exit).toHaveBeenCalledWith(1);
    });
  });
});
