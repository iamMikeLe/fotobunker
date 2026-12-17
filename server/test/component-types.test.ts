import { describe, expectTypeOf, it } from "vitest";
import type { Static } from "typebox";
import { MediaPage } from "../src/media/schemas.js";
import { Preset } from "../src/presets/schemas.js";

describe("named components keep their static types", () => {
  it("resolves nested references to real types", () => {
    expectTypeOf<Static<typeof MediaPage>["items"][number]["kind"]>().toEqualTypeOf<
      "photo" | "video"
    >();
    expectTypeOf<Static<typeof Preset>["name"]>().toEqualTypeOf<
      "space_saver" | "balanced" | "high_quality"
    >();
  });
});
