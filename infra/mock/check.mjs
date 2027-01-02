// Checks every answer of the mock server against the contract (GPW-234). It runs inside the container:
//   docker compose exec mock node /mock/check.mjs
// Each declared status and each example is requested once; the body must match its schema.
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';

const require = createRequire('/usr/src/prism/packages/cli/');
const Ajv = require('ajv').default;
const addFormats = require('ajv-formats').default;

const BASE = 'http://127.0.0.1:4010';
const contract = JSON.parse(readFileSync('/tmp/contract.json', 'utf8'));
const failures = [];
let checks = 0;

/** OpenAPI 3.0 "nullable" is not JSON Schema: null becomes one more accepted type. */
function toJsonSchema(node) {
  if (Array.isArray(node)) return node.map(toJsonSchema);
  if (!node || typeof node !== 'object') return node;
  const { nullable, example, ...rest } = node;
  const schema = Object.fromEntries(Object.entries(rest).map(([key, value]) => [key, toJsonSchema(value)]));
  return nullable === true ? { anyOf: [{ type: 'null' }, schema] } : schema;
}
const ajv = new Ajv({ strict: false, allErrors: true, multipleOfPrecision: 6 });
addFormats(ajv);
ajv.addSchema({ $id: 'contract', components: { schemas: toJsonSchema(contract.components.schemas) } });
const validatorOf = (schema) =>
  ajv.compile(JSON.parse(JSON.stringify(toJsonSchema(schema)).replaceAll('"#/components/', '"contract#/components/')));

const resolve = (node) =>
  node?.$ref ? node.$ref.slice(2).split('/').reduce((at, key) => at[key], contract) : node;

async function check(name, request, expected, validate, value) {
  checks += 1;
  const response = await fetch(BASE + request.path, request.init);
  const text = await response.text();
  const problems = [];
  if (response.status !== expected) problems.push(`status ${response.status}, expected ${expected}`);
  if (validate) {
    let body;
    try {
      body = JSON.parse(text);
      if (!validate(body)) problems.push(ajv.errorsText(validate.errors));
      if (value !== undefined && JSON.stringify(body) !== JSON.stringify(value)) problems.push('another example was sent');
    } catch {
      problems.push('the body is not JSON');
    }
  }
  if (problems.length > 0) failures.push(`${name}: ${problems.join('; ')}`);
}

for (const [template, path] of Object.entries(contract.paths)) {
  for (const [method, operation] of Object.entries(path)) {
    if (!operation?.operationId) continue;
    const id = operation.operationId;
    const [type, content] = Object.entries(operation.requestBody?.content ?? {})[0] ?? [];
    const needsToken = (operation.security ?? contract.security).length > 0;
    const headers = {};
    for (const parameter of (operation.parameters ?? []).map(resolve)) {
      if (parameter.in === 'header' && parameter.required) headers[parameter.name] = parameter.example ?? 'mock';
    }
    const send = (extra = {}, body = content?.example ?? {}) => ({
      path: template.replaceAll(/\{\w+\}/g, 'b0000000-0000-4000-8000-000000000001'),
      init: {
        method: method.toUpperCase(),
        headers: { ...headers, ...(content && { 'Content-Type': type }), ...extra },
        ...(content && { body: type === 'application/json' ? JSON.stringify(body) : 'a file' }),
      },
    });
    const token = needsToken ? { Authorization: 'Bearer mock' } : {};

    for (const [status, reference] of Object.entries(operation.responses)) {
      const media = resolve(reference).content?.['application/json'];
      const validate = media && validatorOf(media.schema);
      const cases = media?.examples
        ? Object.entries(media.examples).map(([name, { value }]) => [`, example=${name}`, value])
        : [['', media?.example]];
      for (const [suffix, value] of cases) {
        const request = send({ ...token, Prefer: `code=${status}${suffix}` });
        await check(`${id} ${status}${suffix}`, request, Number(status), validate, value);
      }
    }
    // Without "Prefer", the server applies the rules of the contract by itself.
    if (needsToken) await check(`${id} without a token`, send(), 401);
    if (content?.schema.$ref) await check(`${id} with an empty body`, send(token, {}), 400);
  }
}

if (failures.length > 0) {
  console.error(`${failures.length} of ${checks} checks failed:\n- ${failures.join('\n- ')}`);
  process.exit(1);
}
console.log(`${checks} checks passed`);
