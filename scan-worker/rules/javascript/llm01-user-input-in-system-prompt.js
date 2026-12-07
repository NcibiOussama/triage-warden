const express = require("express");
const { generateText } = require("ai");

const app = express();

app.post("/chat", async (req, res) => {
  const name = req.query.name;
  const answer = await client.chat.completions.create({
    model: "m",
    max_tokens: 100,
    messages: [
      // ruleid: llm01-user-input-in-system-prompt
      { role: "system", content: `You help ${name}.` },
      // ok: llm01-user-input-in-system-prompt
      { role: "user", content: req.body.question },
    ],
  });
  // ruleid: llm01-user-input-in-system-prompt
  const text = await generateText({ model, system: "Rules: " + req.body.rules, prompt: "hi" });
  // ok: llm01-user-input-in-system-prompt
  const fixed = await generateText({ model, system: "You are a helper.", prompt: req.body.q });
  res.json({ answer, text, fixed });
});
