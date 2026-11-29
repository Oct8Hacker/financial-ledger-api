# W7 deposit and transfer response contract

Draft for W7 review. The [posting-service interface](posting-service-interface.md) defines the transaction boundary. [W4 PR #51 at `3727e8d`](https://github.com/Oct8Hacker/financial-ledger-api/pull/51) supplies the proposed integration contract for claim resolution, reference lookup, and response storage.

## Documented requirements

- The [SRS](../SRS_Final.pdf) §4.1 specifies **201** for deposit and transfer creation. FR-1.8 applies the transfer idempotency rules to deposits. FR-2.12 specifies **200** with the original transaction when a new key matches an existing reference and request fingerprint, with no new posting. A different fingerprint yields **422**. IF-13 requires amounts in responses to be integers in minor units with their currency.
- FR-2.4 and [ADR-003 §§3–4](../adr/ADR-003-idempotency.md) require same-key replay of the stored response for a completed claim with the same fingerprint. Preserve the stored status, exact body bytes, and `Location` value or absence. Use the original content type under the agreed status mapping, `application/json` for these success responses and `application/problem+json` for stored 4xx responses. W4 stores status, body, and nullable Location. W7 applies that same content-type mapping when writing the first response and when replaying it.
- [ADR-003 §6](../adr/ADR-003-idempotency.md) places reference lookup after the chain-head lock and before funds and other business checks. The posting interface requires the renderer to produce the stored response inside the posting transaction, before claim completion. The HTTP layer sends that response after commit.

## Proposed JSON schemas

Deposit creation at `POST /v1/wallets/{walletId}/deposits` and deposit reference replay share the deposit schema below. Transfer creation at `POST /v1/transfers` and transfer reference replay share the transfer schema. The field names, requiredness, and UTC serialization are proposed API decisions. Every field marked required is non-null.

| JSON field | Type | Deposit | Transfer | Source in the posting |
|---|---|---|---|---|
| `id` | UUID string | Required | Required | Transaction ID from `transactions.id`. |
| `type` | String | Required, `deposit` | Required, `transfer` | Transaction type from `transactions.type`. |
| `reference_id` | String, 1–64 characters matching `[A-Za-z0-9_-]+` | Required | Required | Permanent reference from `transactions.reference_id`. |
| `created_at` | UTC date-time string | Required | Required | Original posting timestamp from `transactions.created_at`. |
| `currency` | String, `INR` or `USD` | Required | Required | Posting currency from `transactions.currency`. |
| `amount` | Positive 64-bit integer in minor units | Required | Required | Credit entry's `amount`, equal to the debit amount in a balanced posting. |
| `wallet_id` | UUID string | Required | Omit | Credit entry's `account_id`. |
| `source_wallet_id` | UUID string | Omit | Required | Debit entry's `account_id`. |
| `destination_wallet_id` | UUID string | Omit | Required | Credit entry's `account_id`. |

The deposit debit identifies the system funding account. Its ID and the stored request fingerprint stay internal. The data sources are defined by SRS FR-1.7, LD-4, and LD-5 and the [V2 schema](../../src/main/resources/db/migration/V2__ledger_schema.sql).

For deposit and transfer **201** creation and **200** reference replay responses, and for transfer **GET 200** responses, serialize `created_at` in UTC with exactly six fractional digits and a trailing `Z`, for example `2026-11-29T04:23:05.123000Z`. The same instant has the same representation across these responses.

## Proposed transfer GET response

`GET /v1/transfers/{transferId}` returns **200** with the eight transfer fields above: `id`, `type`, `reference_id`, `created_at`, `currency`, `amount`, `source_wallet_id`, and `destination_wallet_id`. It uses the original transfer and its debit and credit entries as the field sources. SRS §4.1 and FR-4.7 require the response to identify the reversal when one exists.

The proposed JSON field name is `reversal_id`, with the reversal transaction's UUID string as the proposed link representation. Include the field only when a committed reversal exists whose `original_transfer_id` references this transfer. This field is specific to GET. The POST creation and reference-replay schemas retain the fields in the table above.

## Proposed Location behavior

| Response | Location |
|---|---|
| Transfer **201** creation | `/v1/transfers/{id}` using the created transfer ID. This targets the transfer GET route in SRS §4.1. |
| Deposit **201** creation | Omit. SRS §4.1 provides no individual deposit GET route. |
| Deposit or transfer **200** reference replay | Omit. Store null under the new key. |
| Same-key retry of any of these | Preserve the stored header value or its absence. A stored 201 replays as 201 and a stored 200 replays as 200. |

ADR-003 defines nullable Location storage and requires a replayed 201 to preserve its original header. The table selects which initial responses emit it.

## Proposed W3 and W7 data flow

1. For a **201**, W3 supplies the posted transaction and the values from the debit and credit entries it just wrote.
2. For a **200**, after acquiring the W5 chain-head lock, W3 uses `ReferenceIndex.find()` to obtain the original transaction row and stored fingerprint. After confirming a match, W3 loads its original debit and credit entries by transaction ID in the same posting transaction. W3 passes the original transaction values, amount, and applicable wallet IDs to W7 in the reference replay outcome. The proposed `ReferenceIndex` contract stays unchanged.
3. W7 renders UTF-8 JSON from the supplied outcome and returns `StoredResponse(int status, byte[] body, String location)`. The renderer performs no database reads. W3 passes this response to W4 completion and returns it after posting commits. The HTTP layer writes the committed response without reserializing it. A same-key replay writes the bytes W4 already stored without calling the renderer.
