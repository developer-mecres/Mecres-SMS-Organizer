// Downloads everything from a running service into a file, one JSON page per line.
//   ADMIN_TOKEN=... node scripts/export.js https://sms-categories.mecres.com votes.ndjson
import { writeFileSync, appendFileSync } from "node:fs";

const [base, file] = process.argv.slice(2);
const token = process.env.ADMIN_TOKEN;
if (!base || !file || !token) throw new Error("usage: ADMIN_TOKEN=... node scripts/export.js <url> <file>");
writeFileSync(file, "");
for (let offset = 0; ; ) {
  const response = await fetch(`${base}/v1/admin/export?offset=${offset}`, { headers: { authorization: `Bearer ${token}` } });
  if (response.status === 429) {
    await new Promise((done) => setTimeout(done, 60_000));
    continue;
  }
  if (!response.ok) throw new Error(`export failed: ${response.status}`);
  const page = await response.json();
  appendFileSync(file, `${JSON.stringify(page)}\n`);
  // The three tables page together; stop once all of them are done.
  const longest = Math.max(page.votes.length, page.formatVotes?.length || 0, page.templates?.length || 0, page.folded?.length || 0);
  offset += 5000;
  if (longest === 0) break;
}
