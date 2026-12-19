// Fills a local server with demo users, generated pictures and an album, through the real API.
// Usage: see docs/seed.md. Everything uploaded is drawn here at run time; no personal files.
import { createHash } from "node:crypto";
import sharp from "sharp";
import { Type } from "typebox";
import { Value } from "typebox/value";

const serverUrl = (process.env["SEED_SERVER_URL"] ?? "http://localhost:3000").replace(/\/+$/, "");
const adminUsername = process.env["SEED_ADMIN_USERNAME"] ?? process.env["ADMIN_USERNAME"];
const adminPassword = process.env["SEED_ADMIN_PASSWORD"] ?? process.env["ADMIN_PASSWORD"];
const allowRemote = process.argv.includes("--allow-remote");
const localHosts = ["localhost", "127.0.0.1", "::1", "[::1]"];
const isLocal = localHosts.includes(new URL(serverUrl).hostname);
// The built-in password is for a local development server only; any other server needs its own.
const demoPassword =
  process.env["SEED_DEMO_PASSWORD"] ?? (isLocal ? "demo-password-1234" : undefined);

const demoUsers = ["ana", "ben"];
const albumName = "Weekend away";
const pictureCount = 18;

interface Scene {
  sky: [string, string];
  hills: [string, string];
  sun: string;
}

const scenes: Scene[] = [
  { sky: ["#f6a35c", "#f9dba0"], hills: ["#3f6b4f", "#2c4d3a"], sun: "#fff3c4" },
  { sky: ["#3a6ea5", "#a8d0ee"], hills: ["#5d8a5a", "#3c6844"], sun: "#ffffff" },
  { sky: ["#232a54", "#7a5c9e"], hills: ["#1b2a3a", "#101a26"], sun: "#f4e9c8" },
  { sky: ["#c8553d", "#f2b880"], hills: ["#6b4a3a", "#43302a"], sun: "#ffe7b0" },
  { sky: ["#6fb1a0", "#d5ebd8"], hills: ["#2f6f6a", "#1f4c4a"], sun: "#fffbe0" },
  { sky: ["#8a7fb8", "#e6c9d8"], hills: ["#4d4a78", "#312f52"], sun: "#fff0e6" },
];

function fail(message: string): never {
  console.error(`seed: ${message}`);
  process.exit(1);
}

/** fetch that turns a network failure into a clear message. */
async function send(url: string, init: RequestInit): Promise<Response> {
  try {
    return await fetch(url, init);
  } catch {
    return fail(`cannot reach ${serverUrl} - is the server running?`);
  }
}

function pictureSvg(index: number, width: number, height: number): string {
  const scene = scenes[index % scenes.length] ?? fail("no scene");
  const sunX = Math.round(width * (0.2 + (((index * 37) % 100) / 100) * 0.6));
  const horizon = Math.round(height * (0.58 + (index % 4) * 0.04));
  const ridge = (offset: number, colour: string) => {
    const points = Array.from({ length: 9 }, (_, step) => {
      const x = Math.round((width / 8) * step);
      const y = horizon + offset + Math.round(Math.sin(step * 1.3 + index) * height * 0.06);
      return `${String(x)},${String(y)}`;
    });
    return `<polygon points="0,${String(height)} ${points.join(" ")} ${String(width)},${String(height)}" fill="${colour}"/>`;
  };
  const size = `width="${String(width)}" height="${String(height)}"`;
  const sun = `cx="${String(sunX)}" cy="${String(Math.round(horizon * 0.55))}" r="${String(Math.round(height * 0.09))}"`;
  return `<svg xmlns="http://www.w3.org/2000/svg" ${size}>
<defs><linearGradient id="sky" x1="0" y1="0" x2="0" y2="1">
<stop offset="0" stop-color="${scene.sky[0]}"/><stop offset="1" stop-color="${scene.sky[1]}"/></linearGradient></defs>
<rect ${size} fill="url(#sky)"/>
<circle ${sun} fill="${scene.sun}"/>
${ridge(-Math.round(height * 0.04), scene.hills[0])}
${ridge(Math.round(height * 0.1), scene.hills[1])}
</svg>`;
}

async function makePicture(index: number) {
  const landscape = index % 3 !== 2;
  const [width, height] = landscape ? [1600, 1200] : [1200, 1600];
  const bytes = await sharp(Buffer.from(pictureSvg(index, width, height)))
    .jpeg({ quality: 82 })
    .toBuffer();
  return { bytes, width, height };
}

async function api(
  path: string,
  options: { method?: string; token?: string; body?: unknown; allow?: number[] } = {},
): Promise<{ status: number; data: unknown }> {
  const response = await send(`${serverUrl}/api/v1${path}`, {
    method: options.method ?? "GET",
    headers: {
      ...(options.token === undefined ? {} : { authorization: `Bearer ${options.token}` }),
      ...(options.body === undefined ? {} : { "content-type": "application/json" }),
    },
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
  });
  const text = await response.text();
  if (!response.ok && !(options.allow ?? []).includes(response.status)) {
    fail(`${options.method ?? "GET"} ${path} answered ${String(response.status)}: ${text}`);
  }
  return { status: response.status, data: text === "" ? null : JSON.parse(text) };
}

const TokenReply = Type.Object({ accessToken: Type.String() });
const AlbumReply = Type.Object({ id: Type.String(), name: Type.String() });
const AlbumsReply = Type.Object({ albums: Type.Array(AlbumReply) });

async function login(username: string, password: string): Promise<string> {
  const { data } = await api("/auth/login", { method: "POST", body: { username, password } });
  if (!Value.Check(TokenReply, data)) fail(`signing in as ${username} did not return a token`);
  return data.accessToken;
}

async function upload(token: string, index: number, owner: number): Promise<string> {
  const { bytes, width, height } = await makePicture(index + owner * 100);
  // Spread over a few months, one picture every five days; fixed hours keep reruns identical.
  const day = new Date(Date.UTC(2026, 3, 3 + index * 5 + owner, 9 + (index % 8)));
  const fields: Record<string, string> = {
    sha256: createHash("sha256").update(bytes).digest("hex"),
    taken_at: day.toISOString(),
    timezone: "Z",
    kind: "photo",
    mime: "image/jpeg",
    width: String(width),
    height: String(height),
    // Invented: originals are reported as 3 times the upload, so the library shows savings
    original_bytes: String(bytes.length * 3),
    preset: "balanced",
  };
  const metadata = Object.entries(fields)
    .map(([key, value]) => `${key} ${Buffer.from(value).toString("base64")}`)
    .join(",");
  const tus = { "tus-resumable": "1.0.0", authorization: `Bearer ${token}` };
  const created = await send(`${serverUrl}/api/v1/uploads`, {
    method: "POST",
    headers: { ...tus, "upload-length": String(bytes.length), "upload-metadata": metadata },
  });
  const location = created.headers.get("location");
  if (created.status !== 201 || location === null) {
    fail(`creating an upload answered ${String(created.status)}: ${await created.text()}`);
  }
  // Only the path of the Location header is used, so the upload (and the token) never goes to
  // another origin, such as the server's configured public address.
  const sent = await send(`${serverUrl}${new URL(location, serverUrl).pathname}`, {
    method: "PATCH",
    headers: { ...tus, "upload-offset": "0", "content-type": "application/offset+octet-stream" },
    body: bytes,
  });
  const mediaId = sent.headers.get("media-id");
  if (sent.status !== 204 || mediaId === null) {
    fail(`sending an upload answered ${String(sent.status)}: ${await sent.text()}`);
  }
  return mediaId;
}

async function main() {
  if (!isLocal && !allowRemote) {
    fail(
      `${serverUrl} is not localhost. Pass --allow-remote if you really want to fill that server.`,
    );
  }
  if (adminUsername === undefined || adminPassword === undefined) {
    fail("set SEED_ADMIN_USERNAME and SEED_ADMIN_PASSWORD (or ADMIN_USERNAME and ADMIN_PASSWORD)");
  }
  if (demoPassword === undefined) {
    fail(
      "set SEED_DEMO_PASSWORD (at least 12 characters) for the demo users on a server that is not local",
    );
  }
  const admin = await login(adminUsername, adminPassword);

  for (const [owner, username] of demoUsers.entries()) {
    const created = await api("/admin/users", {
      method: "POST",
      token: admin,
      body: { username, password: demoPassword },
      allow: [409],
    });
    console.log(`${username}: ${created.status === 409 ? "already exists" : "created"}`);
    const token = await login(username, demoPassword);

    const mediaIds: string[] = [];
    for (let index = 0; index < pictureCount; index += 1) {
      mediaIds.push(await upload(token, index, owner));
    }
    console.log(`${username}: ${String(mediaIds.length)} pictures uploaded`);

    const listed = (await api("/albums", { token })).data;
    if (!Value.Check(AlbumsReply, listed)) fail("the album list has an unexpected shape");
    let albumId = listed.albums.find((album) => album.name === albumName)?.id;
    if (albumId === undefined) {
      const made = (await api("/albums", { method: "POST", token, body: { name: albumName } }))
        .data;
      if (!Value.Check(AlbumReply, made)) fail("the new album has an unexpected shape");
      albumId = made.id;
    }
    await api(`/albums/${albumId}/media`, {
      method: "POST",
      token,
      body: { mediaIds: mediaIds.slice(0, 6) },
      allow: [409],
    });
    console.log(`${username}: album "${albumName}" ready`);
  }
  console.log(`Done. Sign in as ${demoUsers.join(" or ")} with the demo password.`);
}

await main();
