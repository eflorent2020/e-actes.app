// The Obsidian plugin, emulated over plain HTTP (as curl would): its assistant talks to the AI router with the
// account's `alx_` key, OpenAI-compatible (`/models`, `/chat/completions`), at the base URL the account's
// configuration gives (`GET /api/account/llm/config`).
const AGENT = 'alex-app-obsidian/acceptance';

async function call(url, key, init = {}) {
  const res = await fetch(url, {
    ...init,
    headers: {
      Authorization: `Bearer ${key}`,
      'User-Agent': AGENT,
      'Content-Type': 'application/json',
      ...init.headers,
    },
  });
  const text = await res.text();
  if (!res.ok)
    throw new Error(`${init.method ?? 'GET'} ${url}: ${res.status} ${text.slice(0, 300)}`);
  return JSON.parse(text);
}

/** The models the key may use. */
export async function models(baseUrl, key) {
  return (await call(`${baseUrl}/models`, key)).data ?? [];
}

/** One question to the assistant; returns its answer's text. */
export async function ask(baseUrl, key, model, question) {
  const answer = await call(`${baseUrl}/chat/completions`, key, {
    method: 'POST',
    body: JSON.stringify({
      model,
      messages: [{ role: 'user', content: question }],
      max_tokens: 20,
    }),
  });
  return answer.choices?.[0]?.message?.content ?? '';
}
