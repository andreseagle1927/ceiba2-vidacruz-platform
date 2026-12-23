# ADR-0002: Evidence-constrained protocol answers

- Status: Accepted
- Date: 2026-12-22

## Context

The supplied protocol corpus is small and fixed. The assistant must cite an official section and must abstain when the corpus contains no answer. A model-generated clinical paragraph cannot be trusted merely because it includes a citation.

## Decision

Index the seven supplied sections in a deterministic in-memory lexical retriever. Retrieve at most three relevant sections before the provider call. Spring AI calls the configured OpenAI-compatible endpoint (OpenRouter free router by default) only to select eligible section keys or return `NONE`. Resolve selected keys against the same candidate list and return exact corpus text and citations. The application owns timeout and circuit-breaker handling; provider text never becomes clinical output.

## Consequences

No-match requests avoid provider calls and provider hallucinations cannot change returned protocol text. Lexical retrieval has limited paraphrase recall compared with calibrated embeddings, so held-out Spanish paraphrases must be evaluated before release. The default provider route can change its underlying free model; production deployments should pin and validate a named model.

## Rejected alternatives

Free-form generation risks unsupported advice. Embedding/vector infrastructure adds operational cost for seven short fixed sections and is not required for this bounded corpus. A larger corpus should trigger a new decision and a measured retrieval evaluation.
