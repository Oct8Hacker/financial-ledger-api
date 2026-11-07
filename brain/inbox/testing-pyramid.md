---
title: "Testing Pyramid"
type: research
author: Taneesh-Bhojawala
created: "2026-11-07"
updated: "2026-11-07"
tags: [testing, test-pyramid, unit-testing, integration-testing, end-to-end-testing]
requirements: [FR-1, FR-2, FR-3, FR-4, FR-5, SE-7, TQ-1, TQ-2, TQ-3, TQ-4, TQ-5, TQ-6, TQ-8]
sources:
  - https://martinfowler.com/bliki/TestPyramid.html
  - https://martinfowler.com/articles/practical-test-pyramid.html
  - brain/resources/Project_2_Financial_Ledger.pdf
status: draft
---

# Testing Pyramid

**Summary.** The testing pyramid organizes automated tests by scope. It favors many focused checks for fast feedback, some checks at component or service boundaries, and a smaller set of broader tests that exercise the system together.

## Key points

- **Balance the suite.** Focused tests give quick feedback. Broader tests exercise behavior that depends on components working together.
- **Slow and fragile UI workflows.** Driving whole workflows through a graphical interface can lengthen builds. Interface changes can break recorded interactions, creating work to record them again.
- **Tooling costs and unreliable failures.** Fowler's record-and-playback examples involved licensing, machine restrictions and difficulty running without a visible window in CI. Broader workflows can still fail intermittently with better tools.
- **Use the middle layer.** A direct service interface such as an API can exercise meaningful behavior with less setup than a graphical workflow.
- **Separate scope from entry point.** A focused UI component test can exercise a small piece of the system. Customer-facing rules can also be checked at several levels.
- **Choose the mix based on cost.** Fast, reliable broad tests that are easy to maintain can justify a different balance.
- **Reproduce failures at a useful boundary.** Fowler recommends focused regression tests for bugs found by broad tests. Keep any interaction the defect depends on.

### Ham Vocke — The Practical Test Pyramid

**Reading progress.** Practical article complete. The notes cover the shared sample, test levels and suite design guidance.

#### Shared sample application

Vocke's Spring Boot service has a fixed greeting, a surname lookup through `PersonRepository`, and a weather endpoint backed by an HTTP client. Later tests reuse the surname lookup at different boundaries.

#### Part 1 — Unit tests

##### What counts as a unit?

Choose a small boundary around the behavior under test. A unit is often a function in functional code and can be a method or an entire class in object-oriented code. The choice depends on the behavior and the code's design. Controllers, domain classes, repositories and other layers can all contain logic worth testing at this scope.

##### Sociable and solitary unit tests

A **collaborator** is another piece of code the unit calls to do its work. The two styles differ in which collaborators the test runs.

| Style | Which collaborators run? | What does that choice give us? |
|---|---|---|
| **Solitary** | Test doubles stand in for all collaborators. | The test can control their responses and isolate the unit's handling of each case. |
| **Sociable** | Some collaborators run normally, while others can be replaced. | A test can exercise real in-process behavior, such as exact amount comparison, with predictable inputs. A failure can also come from one of those collaborators. |

Vocke uses both styles according to setup effort and the confidence the real collaborator adds. Database, filesystem and network calls are common candidates for replacement because they add setup, side effects or variability. A pure accounting calculation can be tested directly with fixed inputs.

##### Mocking and stubbing

A **test double** takes the place of a dependency during a test. A **stub** provides a configured result, such as a known wallet balance. A **mock** checks expected calls when the interaction is part of the behavior being tested. A library object called a mock can serve as a stub when the test uses it only to supply a result, as in Vocke's greeting example. [Fowler's test double terminology](https://martinfowler.com/bliki/TestDouble.html)

The team can use a testing library or supply a small implementation of the dependency's interface. Test doubles also work at other levels, such as a server standing in for an external service. For a unit test, choose the smallest setup that lets you control the relevant case and observe its outcome.

##### What to test

Exercise meaningful success paths, failure paths and edge cases through the unit's public interface. Assertions about observable results protect behavior during refactoring. For example, a test for the total debit and credit amounts can stay valid when the calculation's internal steps change. Simple getters and setters usually add little coverage by themselves.

Use the public behavior to exercise private logic. If testing a meaningful private rule requires substantial unrelated setup, consider whether it belongs in a separate unit with its own interface. Vocke's one-test-class-per-production-class suggestion is a starting convention for his Java example.

##### Test structure

1. **Arrange / Given** — prepare the inputs, starting state and any configured collaborator responses.
2. **Act / When** — invoke the behavior under test.
3. **Assert / Then** — compare the observed result with an independently specified expectation.

This structure also works for broader tests. Vocke discusses test-driven development as a way to use tests to guide design.

##### Worked unit example

JUnit runs two tests. Each arranges a real controller with a stubbed repository, acts by calling `hello("Pan")` directly, and asserts the entire returned string.

| Case | Stub result | Expected controller response |
|---|---|---|
| Record found | Person named Peter Pan | `Hello Peter Pan!` |
| Record missing | Empty result | `Who is this 'Pan' you're talking about?` |

The cases use the same input. Changing the stubbed lookup result lets each assertion isolate how the controller responds to that condition.

A direct method call exercises the controller's logic. A framework helper such as Spring's MockMvc can exercise routing and parameter binding through simulated requests.

#### Part 2 — Integration tests

##### Choose the boundary

Integration tests exercise how code exchanges data with another component, such as a database, filesystem, HTTP service or queue. A narrow test focuses on one boundary and can replace unrelated collaborators. Broader tests involve more components. State which components run and which are replaced. Use controlled dependencies, such as a local database or dedicated test instance, to keep setup and results reproducible.

##### Database integration in the shared example

Spring Data generates the repository implementation from its interface and surname-query method. Vocke's test uses the framework-wired repository with an in-memory H2 database.

| Step | What the test does |
|---|---|
| Arrange | Save Peter Pan through the real repository. |
| Act | Look up the surname `Pan`. |
| Assert | Verify the lookup returns the saved person. |
| Clean up | Remove the sample test records. |

The test exercises repository wiring and query behavior. The article's application profile uses PostgreSQL, so this result describes the H2 configuration. Engine-specific behavior needs evidence from the relevant engine.

##### Integration with a separate service

The real weather client sends an HTTP request to a local WireMock server. Test configuration points the client to that server. The stub matches the request path and returns a JSON fixture with HTTP 200. The test checks that the client parses the expected weather result. Contract checks can help detect divergence between a stub and its provider.

#### Part 3 — Contract tests

##### What the two sides agree on

A **provider** exposes an interface and a **consumer** relies on it. Their contract describes expected interactions across REST, RPC or messaging. In consumer-driven contract testing, the consumer records a starting state, a request and the expected response. The provider runs those expectations against its implementation.

##### How the sample uses Pact

| Side | Worked example |
|---|---|
| Weather consumer | The real weather client calls a Pact stub. The test describes the expected GET and JSON reply, checks that the client reads `Rain`, and produces a shareable JSON contract file. |
| Weather provider | Vocke sketches a hypothetical verification. The provider loads the file, prepares the named forecast state and checks its interface against the recorded interaction. |
| Greeting API provider | The sample loads a separate consumer's contract. It sets up person data with a stubbed repository, then uses MockMvc to exercise the greeting controller against the expected response. |

Teams can share the contract file through version control or an artifact store and run provider verification in CI. This catches drift for the recorded interactions. Vocke uses both WireMock and Pact in the sample to demonstrate the patterns. For overlapping client checks, the choice depends on whether the provider can verify the shared contract.

#### Part 4 — UI tests

Vocke uses *interface* broadly. A browser UI, REST API or command line can be the entry point. Interface tests exercise what happens when a caller provides input, including the resulting action, output and state change.

**Scope and entry point are separate.** A focused browser-component test can run with a backend stub. A browser-driven end-to-end test follows an interaction through the integrated application. Both use an interface, and the components they exercise determine the scope.

For web interfaces, behavioral tests check interactions and resulting state. Visual regression checks compare browser screenshots with a baseline to find layout or appearance changes. Exploratory and usability testing help evaluate whether people can use the interface effectively and how it feels to them.

#### Part 5 — End-to-end tests

##### Scope, cost and coverage

An end-to-end test drives a running application through a public interface and exercises the integrated components involved in the chosen workflow. It can catch wiring and interaction failures across that path. Broader setup, runtime and maintenance make these tests costlier. Browser timing, rendering and pop-ups can cause intermittent failures. Workflows spanning several services also need clear ownership.

Vocke favors a small set of high-value workflows at this level, with detailed cases covered by focused tests. A direct HTTP entry point is practical for an API and avoids browser setup.

##### Browser and REST examples in the sample application

| Example | Setup and action | Assertion |
|---|---|---|
| Browser end-to-end | Start the application on a random port. Selenium drives Chrome to `/hello`. The browser and its driver are part of the test environment. | The visible page body contains the fixed greeting. |
| REST API end-to-end | Start the application, save Peter Pan through the real repository as test setup, and send `GET /hello/Pan` using REST-assured. | The HTTP response has status 200 and contains the expected surname-lookup greeting. |

The REST example exercises the HTTP path through the controller and repository. Seeding the person is setup for the greeting assertion.

#### Part 6 — Acceptance tests

Acceptance tests express the behavior a user should observe when a feature works. Teams may use the name *functional test* for similar scenarios. Agree on a name and state which behavior the test exercises.

Vocke illustrates this with a shopping basket. **Given** a signed-in user with an empty basket and an available bicycle, **when** the user adds the bicycle from its product page, **then** the basket contains it. The expectation describes the user's result.

Behavior-driven development (BDD) can help frame scenarios this way. A normal testing framework and readable helpers can express Given, When and Then. Acceptance describes the test's purpose, while the test level describes its scope. Choose a scope that can establish the expected behavior.

#### Part 7 — Exploratory testing and suite design

- **Explore a running system.** Try unusual interactions and follow what you observe. Look for missing cases, confusing responses, slow behavior and usability problems. Record findings and turn reproducible defects into regressions.
- **Agree on terminology.** Test names vary across teams and scopes form a spectrum. Describe the entry point, components exercised and test doubles so the label has a shared meaning.
- **Order checks for fast feedback.** Run quick checks early and broader, slower checks later. A fast integration test can run alongside unit tests when that gives timely feedback.
- **Keep coverage purposeful.** Reproduce failures at the narrowest scope that can observe them. Retain broader tests where they verify wiring or workflow behavior. Repeated checks add runtime and maintenance cost.
- **Write readable test code.** Give tests the same care as production code. Keep each test centered on one behavior, show setup, action and assertions, and allow simple repeated setup where it aids understanding. Extract shared helpers after a useful pattern emerges.

## How it applies to our project

The project brief sets the coverage we need. The pyramid helps us choose how to distribute that coverage across the suite. See [[financial-ledger-project-requirements]] for the full requirement summary.

### Required testing coverage from the project brief

| Requirement | Evidence the suite needs |
|---|---|
| TQ-1 — Unit | Check accounting calculations, ledger balance assertions and idempotency-key hashing. |
| TQ-2 — Integration | Check database transactions and verify rollback after a simulated transfer failure. |
| TQ-3 — End-to-end | Cover each functional requirement from FR-1 through FR-5 through system tests. |
| TQ-4 — Negative cases | Cover negative-balance attempts, insufficient funds, invalid idempotency payloads, malformed IDs and simultaneous transfers that exercise race safety. |
| TQ-5 — CI environment | Run CI tests on every push against an isolated test database. |
| TQ-6 — Money representation | Verify exact handling with integer minor units or exact decimal types. |

The brief also requires validation of all API parameters and prevention of negative transfer amounts. Place each case at the scope where its behavior can be observed.

### Required simulate-transfer workflow

The product skill exercises this sequence from page 2, section 3 of the brief.

1. Create two test wallets.
2. Record their starting balances.
3. Execute a transfer using an idempotency key.
4. Send two concurrent transfer requests to exercise race prevention.
5. Call reconciliation and summarize the final balances and consistency result.

For this workflow's evidence, record the starting and final balances, the outcomes of both concurrent requests, and the reconciliation result. Choose starting data and expected outcomes from the agreed ledger rules. The TQ-3 coverage plan also includes a repeated-key transfer and a reversal, with separate assertions for each.

### Example unit check for ledger balancing

**Illustrative test design for TQ-1.** Arrange a proposed debit and credit for the same currency using exact amounts. Act by passing the entries to the balancing rule. Assert that a debit and credit of 350 paise balance. In a separate case, assert that a debit of 350 paise and a credit of 349 paise are rejected by that rule. These fixed expectations keep the test independent of the implementation's internal calculation steps.

**Exact-money evidence for TQ-6.** Check the selected representation and exact values at parsing, calculation, persistence and response boundaries. For example, the sum of 0.10 and 0.20 should be exactly 0.30 in an exact-decimal design. An integer minor-unit design can check the corresponding values of 10, 20 and 30 paise. Assert the amount type or storage representation as well as the numeric result because small whole numbers can also be represented exactly by a float. See [[representing-money]].

A calculation can use plain test inputs. If a unit needs a collaborator to supply data, a stub can provide a known result and make the desired case reproducible. For idempotency-key hashing, use a fixed input and expected value from the selected scheme once agreed. Database and API checks can then exercise how the application uses those results in transactions and retries. See [[idempotency-keys]].

**Illustrative isolation choice for TQ-4.** Suppose a transfer validator calls a wallet reader and an amount comparator. Arrange a balance of 350 paise and a request for 351 paise. A solitary test can stub both collaborators to check how the validator handles a known insufficient-funds result. A sociable test can stub the wallet reader and use the real comparator, checking the comparison and the validator's response together. Both assert rejection at the unit's interface. This gives the team a concrete choice about how much code to exercise in one test.

### Example database integration check for transfer rollback

**Illustrative test design for TQ-2 and TQ-5.** The article's save-and-fetch example checks the repository boundary. Our transfer test must also exercise the application's transaction handling and inspect the state after a simulated failure. Use an isolated instance of the team's selected database engine for tests that depend on its transaction or locking behavior. Apply the application schema and prepare each test's starting data independently.

| Step | Proposed ledger check |
|---|---|
| Arrange | Commit the starting state for two wallets, record their balances and relevant ledger entries, and prepare a valid transfer. |
| Act | Run the real transfer path with a controlled failure after a balance update has executed and before commit. Confirm that execution reached the intended failure point. |
| Assert | Check that the operation reports failure. After the application's transaction ends, read the persisted state through a fresh session. Verify that both balances equal their starting values and that the failed transfer left no partial postings. |

Use a separate successful case to verify that the same transfer setup can commit the intended balance changes and matching debit and credit. This makes the rollback case interpretable. If the test runner uses a transaction for cleanup, structure the check so that the application's transaction outcome is observable before that cleanup.

If the scenario also exercises idempotency, check that the failure left no recorded success response. The expected key record depends on the agreed transaction design. [[acid-transactions]] and [[idempotency-keys]] describe the alternatives.

An external-service integration test would have a different boundary. If the ledger later calls an external provider, a local HTTP stub could verify request formatting and response parsing with controlled responses. Its scope should identify the provider behavior the fixture represents.

### Example contract check for a ledger API client

**Illustrative application for FR-2 and SE-7.** The ledger API is the provider. A client used by `simulate-transfer` could be a consumer. Begin with the agreed API documentation and record the specific method, path, `Idempotency-Key` header, payload and response fields that the client uses. Prepare the provider state for the expected outcome, such as an already completed transfer when testing a replay response.

The client-side check would send its request to a stub and exercise response handling. Provider verification would use the same agreed interaction to check the ledger API's request handling and reply. Exact status codes and response fields come from the team's agreed contract. Pact is a tool shown in the source, and shared consumer contracts are an optional design for this boundary.

The replay contract and the money outcome are separate assertions. Use a running API and an isolated database to check that repeated requests leave one transfer's postings and the correct balances. This provides FR-2 evidence alongside the interface checks. See [[idempotency-keys]] and [[sdlc-workflow-requirements]].

### Test the REST API as our interface

**Illustrative application for TQ-4 and SE-7.** A focused request-handling test can submit a malformed wallet identifier through real routing and validation and assert the documented error response. A test that replaces a downstream collaborator can use its configured result to check response mapping. Describe the components that run so the reader can tell what the test establishes.

For an end-to-end scenario under TQ-3, drive a running ledger API and exercise the application and its test database together. A transfer scenario can check the HTTP response and confirm the financial outcome through balance and reconciliation checks. The same HTTP entry point can support either scope.

### Plan ledger API end-to-end coverage

**Illustrative scenarios for TQ-3.** Drive the actual API against an isolated database. Arrange known starting data, perform the operation through HTTP, and check the response and resulting money state. Use the agreed API contract for paths, response codes and fields. The requirement IDs identify what each proposed scenario must exercise.

| Requirement | Scenario and evidence |
|---|---|
| FR-1 — Wallet initialization | Exercise the agreed account and wallet creation flow for a user with distinct currency wallets. Check wallet ownership, currencies, starting state and agreement between each balance and its applicable ledger records. |
| FR-2 — Idempotent transfer | Send a transfer, then retry with the same key and payload. Verify the agreed retry response, exactly one transfer's debit and credit, and balances that reflect a single movement. |
| FR-3 — Concurrent transfers | Arrange and confirm overlap between distinct requests on the same wallet, using different idempotency keys. Cover competing outgoing transfers with insufficient funds for both and a case with an incoming transfer overlapping an outgoing one. Check outcomes, exact balances and postings against the allowed results for each scenario. |
| FR-4 — Reversal and audit history | Reverse a completed transfer through the supported interface. Check the new reversal entries, the resulting balances, and preservation of the original entries. |
| FR-5 — Reconciliation | Call the administrative reconciliation endpoint with known ledger data. Verify the result against the expected debit and credit totals and the wallet balances derived from those entries. |

A workflow can cover multiple requirements when its assertions supply evidence for each. Record which behavior each check establishes so the team can keep broad tests focused while retaining all required coverage. Choose test fixtures that keep balances, amounts and ledger entries independently checkable.

### Express acceptance criteria for a ledger reversal

**Illustrative FR-4 scenario for TQ-3.** This example uses the full-reversal case discussed in [[immutable-ledger-reversals]]. Use the team's agreed eligibility rules and API contract when implementing it.

1. **Given** wallet A started with 10,000 paise and wallet B started with zero, and a completed transfer of 3,000 paise left them with 7,000 and 3,000 paise. The transfer is eligible for a full reversal.
2. **When** the caller requests the reversal through the ledger API.
3. **Then** the operation succeeds under the agreed contract, balances return to 10,000 and zero, and new balanced reversal entries reference the original transfer. The original entries retain their values.

A focused calculation test can exercise the amount and direction of the reversal entries. The end-to-end scenario checks that the integrated API and database produce the required financial outcome and retain the audit history. Each check can use the same behavioral wording at its own scope.

### Maintain the ledger test suite

**Illustrative exploratory session.** In an isolated test environment, submit a transfer and then reuse its key with a changed amount. Compare the observed reply and financial state with the agreed idempotency rules. Record the inputs, starting data and observed outcome so a teammate can reproduce a finding. For a significant defect, add a regression at the scope that can reproduce it, as required by TQ-8. See [[idempotency-keys]] and [[sdlc-workflow-requirements]].

**Proposed pipeline order.** Put quick accounting and validation checks early. Order database and API checks by their setup needs, runtime and feedback value. TQ-5 requires CI tests to use an isolated test database on every push. Choose the eventual stage boundaries when the test suite and its environment are available.

**Keep different evidence visible.** A unit test can exercise many invalid amounts. An API scenario can check that a representative invalid request produces the agreed error and preserves stored money state. A single behavior can need several related assertions, such as the response, balances and postings after a rejected transfer. Preserve end-to-end coverage for every FR under TQ-3 when reviewing overlap between cases.

## Open questions

- Which agreed endpoints and response details will the team use for each proposed end-to-end scenario?
- Which money rules can be exercised in isolation, and which require the real persistence boundary to establish the outcome?
- How will the test harness inject a failure after a write and verify committed state independently of cleanup?
- Which client expectations should we check against the agreed ledger API contract?

## Sources

- Martin Fowler, 2012-05-01, accessed 2026-11-07. [Test Pyramid](https://martinfowler.com/bliki/TestPyramid.html). The key points summarize the overview and its footnotes. The ledger cases apply that guidance to the linked course requirements and project research.
- Ham Vocke, 2018-02-26, accessed 2026-11-07. Reviewed the full article, including the shared examples, test levels and closing guidance on exploratory testing, terminology, pipeline ordering, duplication and maintainability. The ledger cases apply the guidance to the course requirements. [The Practical Test Pyramid](https://martinfowler.com/articles/practical-test-pyramid.html)
- Financial Ledger project brief, page 2, sections 3–4. Used the existing course source to verify the required `simulate-transfer` sequence, TQ-1 through TQ-6 and the security testing scope. [Financial Ledger project brief](../resources/Project_2_Financial_Ledger.pdf)

## Links

- Related: [[financial-ledger-project-requirements]], [[sdlc-workflow-requirements]], [[acid-transactions]], [[idempotency-keys]], [[immutable-ledger-reversals]], [[representing-money]], [[stage-1-requirements]]
