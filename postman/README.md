# CEIBA2 Postman acceptance checks

Import `CEIBA2.postman_collection.json` and `CEIBA2.postman_environment.json` into Postman. Start the local Compose stack from the project root (`docker compose up --build -d`), select **CEIBA2 local**, and set `apiKey` to the same value as `APP_API_KEY` in `.env`. The checked-in environment leaves the key blank because `.env.example` intentionally contains only a placeholder.

Run the whole collection in Collection Runner, in order. It creates one synthetic patient and saves its ID in the environment, then uses that ID for lookup and lifecycle checks. The record persists in the local database; reruns create a new synthetic patient. No request contacts the LLM or sends an alert webhook.

For Newman:

```sh
npx --yes newman run postman/CEIBA2.postman_collection.json \
  -e postman/CEIBA2.postman_environment.json
```

For extra read-only live endpoint checks (authentication on both services, malformed IDs and states, validation/privacy responses, correlation IDs, report contract, and a 25-request/5-concurrent read sample), run `node tests/live-endpoint-smoke.mjs`. It reads `APP_API_KEY` from the project `.env` unless the variable is already exported. Set `CEIBA_BASE_URL` to target another environment. The burst records latency but does not enforce a performance threshold or claim a rate-limit policy.

For actual alert receiver delivery, idempotency, Redis outage/recovery, and persistence checks, run `bash tests/run-alert-receiver-integration.sh`. This starts a separate disposable receiver and AOF-enabled Redis stack on port 28090 and removes only that test stack when finished.

Do not commit real credentials.

## Coverage

The collection checks API-key rejection and acceptance, required correlation IDs, a critical registration and response fields, retrieval, valid consult/discharge transitions, invalid repeated transition conflict, input validation, invalid report window, report shape and ordering, all five urgency count keys, and exact abstention for an unsupported protocol question. It is an API smoke/acceptance layer; database atomicity, concurrent SLA races, Kafka/Redis restart/rebuild behavior, alert retry delivery, provider timeout and deployment resilience remain covered by other tests or require dedicated integration tooling.
