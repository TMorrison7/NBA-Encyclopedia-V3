// Contract check: every example must be valid against its own schema (and so the envelope).
// Run: npm install, then npm test
import Ajv2020 from "ajv/dist/2020.js";
import addFormats from "ajv-formats";
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative, sep } from "node:path";

const root = new URL("..", import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, "$1");
const walk = (dir) =>
  readdirSync(dir).flatMap((f) => (statSync(join(dir, f)).isDirectory() ? walk(join(dir, f)) : [join(dir, f)]));

const ajv = new Ajv2020({ allErrors: true, strict: false });
addFormats(ajv);
for (const file of walk(join(root, "schemas"))) ajv.addSchema(JSON.parse(readFileSync(file, "utf8")));

let failures = 0;
for (const file of walk(join(root, "examples"))) {
  const [, dir, name] = relative(root, file).split(sep);
  const id = `https://nba-encyclopedia.local/schemas/${dir}/${name.replace(".example.json", ".schema.json")}`;
  const validate = ajv.getSchema(id);
  if (!validate) { console.error(`no schema for ${file}`); failures++; continue; }
  if (validate(JSON.parse(readFileSync(file, "utf8")))) console.log(`ok   ${dir}/${name}`);
  else { failures++; console.error(`FAIL ${dir}/${name}`, validate.errors); }
}
process.exit(failures ? 1 : 0);
