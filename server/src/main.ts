import { buildApp } from "./app.js";

const port = Number(process.env["PORT"] ?? 3000);
const host = process.env["HOST"] ?? "0.0.0.0";

const app = buildApp();
await app.listen({ port, host });
console.log(`Fotobunker server listening on ${host}:${String(port)}`);
