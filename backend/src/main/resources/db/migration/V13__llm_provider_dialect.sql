-- The provider's dialect: MISTRAL for the Mistral AI API, which refuses the OpenAI fields it does not know
-- (422 "Extra inputs are not permitted": `user`, `stream_options`…), see RequestSanitizer.
ALTER TABLE llm_provider DROP CONSTRAINT llm_provider_dialect_check;
ALTER TABLE llm_provider ADD CONSTRAINT llm_provider_dialect_check CHECK (dialect IN ('OPENAI', 'MISTRAL'));
UPDATE llm_provider SET dialect = 'MISTRAL' WHERE base_url ~ '^https://api(\.[a-z]+)?\.mistral\.ai/';
