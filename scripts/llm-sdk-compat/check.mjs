// The official OpenAI Node SDK against the model router: list, complete, stream, a final error without retries.
// BASE_URL (…/llm/v1) and API_KEY (alx_…) come from the environment; prints OK or exits non-zero.
import OpenAI from 'openai';
import assert from 'node:assert/strict';

const client = new OpenAI({ baseURL: process.env.BASE_URL, apiKey: process.env.API_KEY, maxRetries: 2, timeout: 60_000 });

const models = await client.models.list();
assert.ok(models.data.length > 0, 'models listed');
assert.ok(models.data[0].id, 'model id');

const done = await client.chat.completions.create({ model: 'auto', messages: [{ role: 'user', content: 'Bonjour' }] });
assert.equal(done.choices[0].message.content, 'OK');

const stream = await client.chat.completions.create({ model: 'auto', stream: true, messages: [{ role: 'user', content: 'Bonjour' }] });
let text = '';
for await (const chunk of stream) {
  assert.ok(Array.isArray(chunk.choices), 'every chunk has choices');
  text += chunk.choices[0]?.delta?.content ?? '';
}
assert.equal(text, 'Bonjour');

const started = Date.now();
await assert.rejects(
  client.chat.completions.create({ model: 'nope', messages: [{ role: 'user', content: 'x' }] }),
  (e) => e.status === 404 && e.code === 'model_not_found',
);
assert.ok(Date.now() - started < 2_000, 'x-should-retry: false honoured (no retry delay)');
console.log('OK');
