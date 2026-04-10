# Case Study 1: Invoice Processing

## Overview

This case study evaluates whether MorphyCloud can apply metamorphic testing to a small invoice-total calculator. The system under test accepts a compact invoice string in the format `unitPrice,quantity,member,couponPercent` and returns a total cost. The case study is useful because invoice calculation is simple enough to explain clearly, but still contains realistic business rules such as quantity changes, membership discounts, coupons, malformed inputs, and duplicate orders.

For this case study, the uploaded artifacts consisted of the compiled `InvoiceTestSpec.class` file, the program `InvoiceSample.jar`, and a CSV data file containing `500` invoice rows. Together, these uploads provided the executable specification, the system under test, and the input dataset used to seed the MorphyCloud workflow.

The invoice case study was executed as MorphyCloud job `54fa4f04-c8cb-49b4-9b82-294326058c3b` on worker `morphy-java24-z32q`. The job was queued at `2026-04-09T21:28:39.775781Z`, started at `2026-04-09T21:28:42.734311965Z`, and finished at `2026-04-09T21:30:46.450923892Z`, giving a total execution time of about `123.7` seconds after the worker started.

## Test Specification

The test specification is implemented in `InvoiceTestSpec.java`. It defines four seed-generation methods:

- `SeedTypicalOrders`
- `SeedBoundaryOrders`
- `SeedMalformedOrders`
- `SeedFromCsvDataFile`

These seed makers combine hand-written examples with a CSV file of invoice data. This provides a mixture of normal orders, boundary cases, and malformed inputs.

The spec defines four datamorphisms:

- `IncreaseQuantity`
- `ToggleMembership`
- `AddCouponFivePercent`
- `BlendOrderPair`

These transformations simulate realistic changes to an invoice. Increasing quantity checks monotonic behaviour, toggling membership checks discount-related behaviour, adding a coupon checks promotion handling, and blending two orders introduces broader input diversity.

The case study uses three metamorphic properties:

- `NonNegativeTotal`
- `QuantityIncreaseNotLower`
- `MembershipShouldNotIncreaseCost`

Together, these properties express key expectations for invoice processing. A valid total should never be negative, increasing quantity should not lower the price, and turning membership on should not make the invoice more expensive.

## MorphyCloud Workflow and Results

The main invoice run completed successfully through six recorded iterations, and the metric was later re-run successfully with the default measure:

1. `MAKE_SEEDS` generated `511` initial test cases.
2. `MUTATE` expanded the pool to `259,591` test cases using one mutation iteration and the `1stOrderComplete` strategy.
3. `FILTER` removed duplicate inputs and reduced the pool to `28,136` executable cases.
4. `EXECUTE` ran all `28,136` test cases successfully with `0` crashes.
5. `MEASURE` was run successfully using `defaultMetric` and returned `5053.105105747745`.
6. `CHECK_METAMORPHISMS` evaluated the metamorphic relations and reported `27,964` passes, `169` failures, and `3` pending outcomes.

This result shows that mutation produced a very large candidate space, expanding the original seed pool by about `508x`. The filtering step then removed a large number of duplicates, retaining about `10.839%` of the mutated pool and discarding about `89.161%`. This indicates that the mutation strategy was effective at exploring the space aggressively, but also generated many repeated or equivalent inputs.

During execution, all `28,136` filtered tests completed without crashing. The execution phase was chunked into two parts because the configured chunk size was `25,000`. This meant MorphyCloud processed the first `25,000` test cases in one chunk and the remaining `3,136` test cases in a second chunk. This is important because it shows that the platform can handle larger test pools in manageable batches rather than requiring the whole workload to run as one monolithic execution step.

The updated measure run used job `ab5dc979-5751-4845-ad47-ad2021ce98f9`, was queued at `2026-04-09T23:23:50.274352Z`, started at `2026-04-09T23:23:53.459107598Z`, and finished at `2026-04-09T23:24:02.008178397Z`. The `MEASURE` phase completed successfully in about `8.5` seconds and produced a `defaultMetric` value of `5053.105105747745`. Since the default metric in `InvoiceTestSpec.java` maps to `AverageTotal()`, this value represents the average invoice total across the measured test pool.

## Metamorphic Analysis

The metamorphic checking stage is the most important outcome of the case study. Out of `28,136` checked cases:

- `27,964` passed
- `169` failed
- `3` remained pending

This corresponds to a pass rate of about `99.389%`, a failure rate of about `0.601%`, and a pending rate of about `0.011%`.

The `169` failures are the strongest evidence of potentially incorrect behaviour in the invoice program or mismatches between the implementation and the expected business logic. In this case study, the most likely sources of failure are:

- invoices where increasing quantity unexpectedly reduced the computed total
- invoices where switching membership on increased the total instead of decreasing or preserving it
- malformed or edge-case values that produced outputs inconsistent with the intended pricing rules

Because the run completed without crashes, the failures are more meaningful than simple execution errors. They point to semantic problems revealed by metamorphic relations rather than infrastructure failure.

## Metric Result

An updated measure run successfully calculated the default test-set metric and returned a value of `5053.105105747745`. In this specification, `defaultMetric()` delegates to `AverageTotal()`, so the reported value is the average invoice total across the executed test set. This strengthens the case study because it shows that MorphyCloud not only generated, filtered, executed, and checked the invoice tests, but also successfully produced a meaningful aggregate metric for the workload.

## Interpretation

This case study demonstrates that MorphyCloud can support a complete metamorphic testing workflow for business-logic software. Starting from only `511` seed inputs, the platform generated and processed tens of thousands of invoice test cases automatically. The absence of crashes shows good execution stability, the successful metric value shows that the platform can also summarise the generated workload quantitatively, and the `169` metamorphic failures show that the generated tests were strong enough to expose suspicious behaviour that would be difficult to cover manually.

The invoice case study is also a useful example because it is easy to understand from a software engineering perspective. Unlike image-based or mathematically specialised systems, invoice processing contains familiar business constraints. That makes the metamorphic relations intuitive and helps explain the value of MorphyCloud in a report: the platform does not only run tests at scale, but can also reveal violations of expected domain rules.

## Suggested Report Paragraph

The invoice case study was used to evaluate MorphyCloud on a business-logic program that computes invoice totals from unit price, quantity, membership status, and coupon percentage. The platform generated `511` seed tests from typical, boundary, malformed, and CSV-based inputs, then expanded them to `259,591` candidates using datamorphisms such as quantity increase, membership toggling, coupon addition, and order blending. After duplicate filtering, `28,136` tests were executed with no crashes. To manage this workload, MorphyCloud split the execution into two chunks: the first chunk contained `25,000` tests and the second contained the remaining `3,136`. Metamorphic checking produced `27,964` passes, `169` failures, and `3` pending cases, showing that MorphyCloud was able to detect violations of key business expectations such as non-negative totals, monotonicity under quantity increase, and discounts for members. A later measure run also completed successfully and produced a `defaultMetric` value of `5053.105105747745`, representing the average total across the test set. Overall, the case study demonstrates that MorphyCloud can automatically generate large business-oriented test suites, execute them reliably, compute aggregate metrics, and expose semantically suspicious behaviour in the system under test.
