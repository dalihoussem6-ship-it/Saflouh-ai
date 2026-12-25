import express from "express";
import path from "node:path";
import { fileURLToPath } from "node:url";
import chatHandler from "./api/chat.js";

const app = express();
const port = Number(process.env.PORT) || 3000;
const here = path.dirname(fileURLToPath(import.meta.url));

app.set("trust proxy", 1);
app.use(express.json({ limit: "100kb" }));
app.use(express.static(here));

app.post("/api/chat", (req, res) => chatHandler(req, res));

app.use((req, res, next) => {
  if (req.method !== "GET" || req.path.startsWith("/api/")) return next();
  return res.sendFile(path.join(here, "index.html"));
});

app.listen(port, "0.0.0.0", () => {
  console.log(`SAFLOUH is listening on port ${port}`);
});
