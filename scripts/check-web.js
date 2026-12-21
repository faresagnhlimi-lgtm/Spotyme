const fs = require('node:fs');
const path = require('node:path');

const htmlPath = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'index.html');
const html = fs.readFileSync(htmlPath, 'utf8');
const scripts = [...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)]
  .filter((match) => !/\bsrc\s*=/.test(match[1]));

if (scripts.length === 0) {
  throw new Error('No inline JavaScript found in the app HTML.');
}

scripts.forEach((match, index) => {
  try {
    // Compile only; do not execute browser code in Node.
    new Function(match[2]);
  } catch (error) {
    throw new Error(`Inline script ${index + 1} has a syntax error: ${error.message}`);
  }
});

console.log(`Validated ${scripts.length} inline JavaScript block(s).`);
