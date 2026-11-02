---
title: REST API Design and HTTP Status Codes
type: research
author: Oct8Hacker
created: 2026-11-02
updated: 2026-11-02
tags: [rest, api-design, http, status-codes, error-handling, openapi]
requirements: [FR-1, FR-2, FR-5, TQ-4, SE-7]
sources:
  - https://stackoverflow.blog/2020/03/02/best-practices-for-rest-api-design/
  - https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Status
  - https://www.rfc-editor.org/rfc/rfc9457
  - https://spec.openapis.org/oas/latest.html
status: draft
---

# REST API Design and HTTP Status Codes

**Summary:** A REST API names things with nouns in the URL, lets the HTTP method say what to do with them, and uses the status code to say how it went. When something goes wrong, RFC 9457 gives a standard JSON error body (problem details), and the OpenAPI Specification is the standard way to write all of this down so others can read it and tools can test it.

## Key points

### Resource and URL design (Stack Overflow blog)
- **Nouns in paths, verbs in methods.** The HTTP method already is the verb, so paths name the resource: `GET /articles`, `POST /articles`, `PUT /articles/:id`, `DELETE /articles/:id`. Verbs like `/getArticles` add nothing and vary by developer.
- **Plural collection names** (`/articles`, not `/article`).
- **Nest child resources under their parent**, e.g. `/articles/:articleId/comments`. Stop at about two or three levels; deeper than that, return a link to the related resource instead (e.g. `"author": "/users/:userId"`).
- **Don't mirror the database in the URLs.** The article warns this can give attackers unnecessary information.
- **JSON in and out**, with `Content-Type: application/json` on responses.
- **Filtering, sorting and pagination** through query strings (`?lastName=Smith&age=30`, `?sort=+author,-datepublished`, a `page` parameter) so large collections are not returned in one go.
- **Security:** always TLS; least privilege, so a user can only see their own data.
- **Caching** can speed up reads, but the data may be stale; if used, send `Cache-Control` headers.
- **Versioning** with a prefix such as `/v1/`, so breaking changes go into `/v2/` and old clients keep working.

### HTTP status codes (MDN)
- **Five classes:** 1xx informational, 2xx success, 3xx redirection, 4xx client error, 5xx server error. MDN says the codes it lists are defined by RFC 9110; anything else is non-standard.
- **Success codes we are likely to need:**

| Code | Meaning (MDN, in my words) |
|---|---|
| 200 OK | Request succeeded; the body carries the result |
| 201 Created | Request succeeded and a new resource was created, typically after `POST` |
| 202 Accepted | Received but not processed yet (for async/batch work) |
| 204 No Content | Success with nothing to return in the body |

- **Client-error codes we are likely to need:**

| Code | Meaning (MDN, in my words) |
|---|---|
| 400 Bad Request | The server won't process it because of a client error, e.g. malformed syntax |
| 401 Unauthorized | Really means "unauthenticated": the client has to identify itself |
| 403 Forbidden | The server knows who the client is, but it has no access |
| 404 Not Found | The resource doesn't exist. Servers may also use it **instead of 403 to hide that a resource exists** |
| 405 Method Not Allowed | The method is known but not supported on this resource (e.g. `DELETE`) |
| 409 Conflict | The request conflicts with the **current state** of the server |
| 415 Unsupported Media Type | The body's format isn't supported |
| 422 Unprocessable Content | Well-formed, but cannot be followed because of **semantic errors** |
| 428 Precondition Required | The server requires a conditional request, to prevent the "lost update" problem |
| 429 Too Many Requests | Rate limited |

- **Server-error codes:** 500 is the generic "the server doesn't know how to handle this"; 503 is a temporary condition (overload, maintenance) and should send `Retry-After` when possible, and should usually not be cached.
- The Stack Overflow article adds that a 500 "probably shouldn't be thrown explicitly", and that error messages must help the client fix the problem without giving attackers useful information.

### Error response format: RFC 9457 Problem Details (IETF, July 2023)
- **Why it exists:** a status code alone often isn't enough for a program to act on. RFC 9457 defines one standard JSON format for error details, so each API doesn't invent its own. It replaces RFC 7807.
- **Media type:** `application/problem+json`.
- **Standard members** (all optional):

| Member | What it holds |
|---|---|
| `type` | A URI that identifies the **kind** of problem; the client's primary identifier for it. Defaults to `about:blank` (meaning "nothing beyond the status code"). Absolute URIs recommended |
| `title` | Short human-readable summary of the problem type; should not change between occurrences |
| `status` | The HTTP status code, repeated for convenience. It **must** match the real response status |
| `detail` | Human-readable explanation of **this** occurrence, focused on helping the client fix it. Clients should not parse it |
| `instance` | A URI identifying this specific occurrence (useful for support and logs) |

- **Extension members** carry problem-specific data. The RFC's own example is an "out of credit" error with extra `balance` and `accounts` fields, and a validation error with an `errors` array where each item has a `detail` and a JSON Pointer to the bad field (e.g. `"#/age"`). Clients **must ignore** extensions they don't understand.
- **One problem per response.** If several different problems happen, return the most relevant or urgent one.
- **Defining a new problem type** means documenting its type URI, a short title and the status code it is used with. The type URI should lead to documentation explaining how to fix the problem.
- **Don't use problem details for generic problems** a status code already explains (e.g. a plain 403 on a `PUT`).
- **Security:** problem details are not a debugging tool. Never expose stack dumps or implementation details through them.
- **Status codes used in the RFC's examples:** 403 for "not enough credit" and 422 for request validation errors.

### API documentation: OpenAPI Specification
- **What it is:** a standard, language-agnostic description of an HTTP API, written in JSON or YAML, that both humans and tools can read. Tools can use it to generate documentation, client and server code, and tests.
- **Versioning:** `major.minor.patch`. The `major.minor` part (e.g. 3.2) sets the feature set; patch releases only fix or clarify the text.
- **Main structure of a document:**
  - `openapi` (required): the spec version used.
  - `info` (required): metadata about the API, including its own version.
  - `servers`: base URLs.
  - `paths`: each URL path and its operations (`get`, `post`, ...), parameters, request bodies and responses.
  - `components`: reusable pieces (schemas, responses, parameters, security schemes) referenced with `$ref`.
  - `security`: which authentication methods apply.
- **Responses:** each operation lists responses keyed by status code as a **string** (`"200"`, `"422"`), or ranges like `4XX`, plus an optional `default`. It must list at least one code, and the documentation is expected to cover the success response **and any known errors**. Status codes should come from the IANA registry.
- **Security schemes** it can describe include an API key in a header, HTTP bearer (JWT), mutual TLS and OAuth 2.

## How it applies to our project

- **Proposed resources** (*our proposal from the guidelines above, not from a source; needs team agreement*):

| Method and path | Purpose | Success code | Requirement |
|---|---|---|---|
| `POST /v1/wallets` | Create a wallet | 201 | FR-1 |
| `GET /v1/wallets/{walletId}` | Wallet details and balance | 200 | FR-1 |
| `GET /v1/wallets/{walletId}/transactions` | Ledger entries for one wallet, paginated | 200 | FR-1, FR-4 |
| `POST /v1/transfers` | Transfer money; needs `Idempotency-Key` | 201 | FR-2, FR-3 |
| `GET /v1/transfers/{transferId}` | One transfer | 200 | FR-2 |
| `POST /v1/transfers/{transferId}/reversals` | Correct a transfer with a reversal (no `PUT`/`DELETE` on ledger data) | 201 | FR-4 |
| `GET /v1/reconciliation` | Check credits = debits and balances = ledger sums | 200 | FR-5 |

- **No `PUT` or `DELETE` on transfers or ledger entries.** Ledger rows are never updated or deleted (FR-4, AGENTS.md rule 5), so those methods should return **405**.
- **Error codes** (draft mapping, to be confirmed with the team):
  - **400:** malformed JSON or a missing required header (the IETF idempotency draft also uses 400 for a missing `Idempotency-Key`).
  - **404:** unknown wallet or transfer ID. MDN notes 404 can also hide whether a resource exists, which helps if one client must not learn about another's wallets.
  - **409:** conflict with current state, e.g. the same idempotency key while the first request is still running (FR-2).
  - **422:** well-formed but invalid: a negative or zero amount, mismatched currencies, or an idempotency key reused with a different body (FR-2).
  - **415:** a body that isn't JSON.
  - **500:** only for real unexpected failures, never thrown on purpose.
- **Every error uses RFC 9457** with `Content-Type: application/problem+json`. We define our own `type` URIs (e.g. one for insufficient funds, one for currency mismatch), each documented with its title and status code. The bad field goes in an extension such as an `errors` array with JSON Pointers. No stack traces or SQL in `detail`.
- **Money in JSON** follows TQ-6: amounts as integer minor units, never floats.
- **Caching:** don't cache balances or ledger reads. Stale financial data is worse than a slow response.
- **SE-7 (API documentation):** publish an OpenAPI 3.x document listing every endpoint, its request/response schemas and **every error code it can return**. It also documents the idempotency rules and the admin API-key scheme.
- **TQ-4 (negative tests):** each documented error code needs a test that triggers it and checks both the status and the problem-details body. The OpenAPI file gives the list of cases to test.

## Open questions

- **Insufficient funds: 422, 409 or 403?** RFC 9457's example uses **403** for "not enough credit", but 403 normally means an access-rights problem. 422 ("semantic errors") or 409 ("conflicts with current state") may fit better. Team decision.
- **Is 422 core HTTP or WebDAV-only?** MDN labels 422 "(WebDAV)", but RFC 9457 uses the name "Unprocessable Content" and points to RFC 9110 for status codes. Needs a check against RFC 9110 itself, which has not been ingested yet.
- **Stack Overflow's example returns 400 for "user already exists".** By MDN's definitions, 409 (conflict with current state) seems a better fit. Flagged, since that article is from 2020 and is a blog, not a standard.
- **Pagination style:** page numbers (as in the Stack Overflow article) or cursors? Page numbers can skip or repeat rows when new ledger entries are added while paging. Not answered by these sources.
- **Should `GET /v1/reconciliation` be open to all clients, or only the admin key?** Linked to topic 12 (`input-validation-security`, not written yet).

## Sources
- John Au-Yeung, "Best practices for REST API design", Stack Overflow Blog, 2 March 2020. https://stackoverflow.blog/2020/03/02/best-practices-for-rest-api-design/
- MDN Web Docs, "HTTP response status codes" (last modified 17 Sept 2026). https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Status
- M. Nottingham, E. Wilde, S. Dalal, "Problem Details for HTTP APIs", RFC 9457, IETF, July 2023. https://www.rfc-editor.org/rfc/rfc9457
- OpenAPI Initiative, "OpenAPI Specification v3.2.1", 10 Sept 2026. https://spec.openapis.org/oas/latest.html

## Links
- Project: [[stage-1-requirements]]
- Requirements: [[financial-ledger-project-requirements]] (FR-1 to FR-5, TQ-4, TQ-6), [[sdlc-workflow-requirements]] (SE-7)
- Related, not merged yet: `idempotency-keys` (400/409/422 for the `Idempotency-Key` header, PR #6)
- Planned: `input-validation-security`, `concurrency-testing`
