// Loads an export into the Node host's database. Safe to run twice.
//   node scripts/import.js votes.ndjson categories.db
import { readFileSync } from "node:fs";
import { VoteStore } from "../src/core/store.js";
import { sqlite } from "../src/node/db.js";

const [file, path] = process.argv.slice(2);
if (!file || !path) throw new Error("usage: node scripts/import.js <file> <database>");
const db = sqlite(path);
const store = new VoteStore(db);
for (const line of readFileSync(file, "utf8").split("\n")) if (line.trim()) store.importPage(JSON.parse(line));
console.log(`${store.count()} votes, ${store.countFormats()} format votes`);
db.close();
