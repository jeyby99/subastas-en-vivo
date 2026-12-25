// Adds the mock data to the contract as named examples, in memory, for the mock server (GPW-234).
// Usage inside the container: node build-contract.mjs <openapi.yaml> <output.json>
import { readFileSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { buildExamples } from './mock-data.mjs';

// The YAML parser that already comes with the Prism image: nothing to install.
const require = createRequire('/usr/src/prism/packages/cli/');
const { parse } = require('@stoplight/yaml');

const [input, output] = process.argv.slice(2);
const contract = parse(readFileSync(input, 'utf8'));
const examples = buildExamples();
const operations = Object.values(contract.paths)
  .flatMap((path) => Object.values(path))
  .filter((operation) => operation?.operationId);

for (const operation of operations) {
  for (const [status, response] of Object.entries(operation.responses)) {
    const media = response.content?.['application/json'];
    if (!status.startsWith('2') || !media) continue;
    const values = examples[operation.operationId]?.[status];
    if (values) {
      delete media.example;
      media.examples = Object.fromEntries(Object.entries(values).map(([name, value]) => [name, { value }]));
    } else if (!media.example && !media.examples) {
      console.warn(`No mock data for ${operation.operationId} ${status}: the answer is generated from its schema`);
    }
  }
}
for (const id of Object.keys(examples)) {
  if (!operations.some((operation) => operation.operationId === id)) {
    console.warn(`The mock data has "${id}", which is not in the contract any more`);
  }
}
writeFileSync(output, JSON.stringify(contract));
console.log(`Mock contract ready: ${operations.length} operations`);
