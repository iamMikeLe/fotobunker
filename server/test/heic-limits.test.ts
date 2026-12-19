import { describe, expect, it } from "vitest";
import { buildHeif, clap, gridData, imir, irot, ispe, type Item } from "./helpers/heif-builder.js";
import { derive, tile, useDataDirectory } from "./helpers/heic.js";

useDataDirectory();

const red = tile("red");

/** A hidden 256 px tile of the shared picture data. */
const tileItem = (id: number): Item => ({
  id,
  type: "hvc1",
  data: red.data,
  props: [ispe(256, 256), red.hvcC],
  hidden: true,
});

/** A grid of `count` tiles, in rows of `columns`. */
function gridOf(count: number, columns = count, props: Buffer[] = []): Item[] {
  const rows = count / columns;
  const ids = Array.from({ length: count }, (_, index) => index + 1);
  return [
    ...ids.map(tileItem),
    {
      id: 1000,
      type: "grid",
      data: gridData(rows, columns, columns * 256, rows * 256),
      props: [ispe(columns * 256, rows * 256), ...props],
      refs: { dimg: ids },
    },
  ];
}

const single = (props: Buffer[]): Item[] => [
  { id: 1, type: "hvc1", data: red.data, props: [ispe(256, 256), red.hvcC, ...props] },
];

describe("limits on the layout of a HEIC file", { timeout: 60_000 }, () => {
  it("makes the picture of a grid of many tiles within the limits", async () => {
    const { preview } = await derive(buildHeif({ items: gridOf(40), primary: 1000 }));
    expect(preview.length).toBeGreaterThan(0);
  });

  it.each([
    [
      "a grid with more tiles than the limit",
      () => buildHeif({ items: gridOf(513, 171), primary: 1000 }),
    ],
    [
      "a file with more items than the limit",
      () =>
        buildHeif({
          items: [...single([]), ...Array.from({ length: 700 }, (_, index) => tileItem(index + 2))],
          primary: 1,
        }),
    ],
  ])("fails %s", async (_name, build) => {
    await expect(derive(build())).rejects.toThrow(/too many|not valid/);
  });

  it.each([
    ["two turns", [irot(1), irot(2)]],
    ["two mirrors", [imir(0), imir(1)]],
    ["two crops", [clap(100, 100, 0, 0), clap(50, 50, 0, 0)]],
  ])("fails a picture with %s", async (_name, props) => {
    await expect(derive(buildHeif({ items: single(props), primary: 1 }))).rejects.toThrow(
      /more than one/,
    );
  });

  it("makes the picture with one turn, one mirror and one crop", async () => {
    const props = [clap(200, 100, 0, 0), irot(1), imir(1)];
    const { preview } = await derive(buildHeif({ items: single(props), primary: 1 }));
    expect(preview.length).toBeGreaterThan(0);
  });

  it("fails a list of tiles that is longer than its own box", async () => {
    const file = buildHeif({ items: gridOf(4), primary: 1000 });
    // The list of the grid: item id, count, then the ids. Say there are 3000 where 4 fit
    file.writeUInt16BE(3000, file.indexOf("dimg") + 6);
    await expect(derive(file)).rejects.toThrow(/not valid/);
  });

  it("fails an item with two lists of tiles", async () => {
    const decoy: Item = { ...tileItem(1001), refs: { dimg: [1] } };
    const file = buildHeif({ items: [...gridOf(4), decoy], primary: 1000 });
    // Make the second list belong to the grid as well
    file.writeUInt16BE(1000, file.indexOf("dimg", file.indexOf("dimg") + 4) + 4);
    await expect(derive(file)).rejects.toThrow(/more than one/);
  });

  it("fails a list of properties that claims more entries than its box holds", async () => {
    const file = buildHeif({ items: single([]), primary: 1 });
    file.writeUInt32BE(0x00ffffff, file.indexOf("ipma") + 8);
    await expect(derive(file)).rejects.toThrow(/not valid/);
  });
});
