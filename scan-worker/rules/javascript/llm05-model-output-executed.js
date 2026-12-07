const { exec } = require("child_process");

async function run(client, db, element) {
  const answer = await client.chat.completions.create({ model: "m", messages: [], max_tokens: 50 });
  const code = answer.choices[0].message.content;
  // ruleid: llm05-model-output-executed
  eval(code);
  // ruleid: llm05-model-output-executed
  exec("ls " + code);
  // ruleid: llm05-model-output-executed
  await db.query("SELECT * FROM t WHERE name = '" + code + "'");
  // ok: llm05-model-output-executed
  await db.query("SELECT * FROM t WHERE name = $1", [code]);
  // ruleid: llm05-model-output-executed
  element.innerHTML = code;
  // ok: llm05-model-output-executed
  element.textContent = code;
  // ok: llm05-model-output-executed
  eval("1 + 1");
}

async function Answer({ client }) {
  const reply = await client.messages.create({ model: "m", max_tokens: 50, messages: [] });
  // ruleid: llm05-model-output-executed
  return <div dangerouslySetInnerHTML={{ __html: reply.content[0].text }} />;
}
