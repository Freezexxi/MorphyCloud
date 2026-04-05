# Morphy Cloud: Scalable Software Testing Engine

## Overview

Morphy Cloud is a scalable, cloud-native software testing framework. This project modernizes the traditional "Morphy" test-execution engine—originally a stateful, interactive, socket-based legacy application—into a highly available distributed system.

By isolating the core `MorphyTester` engine and wrapping it in a stateless Spring Boot worker orchestrated by a Django backend and Google Cloud Pub/Sub, this project transforms in-memory, single-threaded executions into fully resumable, fault-tolerant cloud jobs.

---

## What is Morphy? (The Core Engine)

At its core, Morphy is an annotation-driven test generation and execution engine. It relies on a user-provided `TestSpec` class to generate seeds, mutate data, execute test cases, and verify correctness using metamorphism.

### 1. The Test-Spec Language

The engine (`MorphyTester`) inspects uploaded `TestSpec` classes via reflection to classify methods and fields based on a strict annotation contract:

- **`@TestSetContainer`**: (Required) Applied to exactly one public field of type `TestPool<,>`, which stores the test set and `TestCase` entries (including input, output, mutant feature, and correctness trail).
- **`@TestExecuter`**: (Required) Marks the method responsible for test execution.
- **`@MakeSeed`**: Designates seed generators to create initial test cases.
- **`@Datamorphism`**: Data transformers (unary/binary/k-ary) used to mutate seeds into first-order, permutation, or combinatorial mutants.
- **`@Metamorphism`**: Correctness relations that evaluate whether a test case passed or failed based on metamorphic relations.
- **Filtering & Metrics**: `@TestCaseFilter`, `@TestSetFilter`, `@TestCaseMetric`, `@TestSetMetric`, and `@Analyser` allow for granular control and scoring.

### 2. Engine Capabilities

The core engine supports complex testing strategies:

- **Test Generation**: Generates seeds and applies datamorphisms to create complete mutant sets.
- **Exploration Strategies**: Includes Directed/Random walk, Random target, and Pareto-style boundary searches.
- **Genetic Algorithms (GA)**: Supports optimization via filter-based reduction, random/weakest-removal evolution, and strongest-selection mutation.
- **Validation**: Iterates through selected metamorphisms to mark each test case's correctness string (`metamorphismName=pass/fail`).

---

## Architectural Evolution

### The Legacy System (Deprecated)

Historically, Morphy relied on `MorphyCMD` to launch an interactive CLI (`MorphyConcurrent`) and communicated via a legacy socket wrapper (`MorphyAgent` listening on TCP port `6129`).

- **Limitations**: File transfers were text-line-based, commands were rigidly whitespace-separated, and session state lived entirely in-memory. A crash meant total data loss.

### The Cloud-Native Architecture

This project replaces the legacy socket layer with a modern, event-driven stack:

1. **Control Plane (Django + React/Frontend)**: The user uploads a packaged `TestSpec` (JAR/artifact) to Google Cloud Storage (GCS). The Django backend validates the request and publishes a job ticket to Pub/Sub.
2. **Message Broker (Pub/Sub)**: Decouples the frontend from the heavy lifting, allowing jobs to be queued and sharded.
3. **Execution Worker (Spring Boot)**: A stateless Java worker pulls the job, dynamically loads the test spec using a custom `URLClassLoader`, and instantiates `MorphyTester` directly.
4. **State Persistence (GCS)**: Outputs (`analysis.json`, `worker.log`) and immutable snapshots (`temp.mts`) are written to GCS after _every_ action.

---

## Key Cloud Features

### 1. Resumable State Machine

To solve the in-memory limitation of the legacy system, the worker executes strategies in distinct, isolated phases:
`INIT` ➔ `LOAD_SPEC` ➔ `MAKE_SEED` ➔ `MUTATE` ➔ `FILTER` ➔ `EXECUTE` ➔ `CHECK_METAMORPHISM` ➔ `MEASURE` ➔ `FINALISE`

After each phase, an immutable step event is emitted (capturing elapsed time, metrics, and generated IDs) and the test pool is snapshotted. If a VM dies, the system can seamlessly resume from the last known `temp.mts` checkpoint.

### 2. Dual Execution Modes

- **Manual Mode**: Allows users to step through the state machine phase-by-phase via the UI, providing deep visibility into mutant generation and filtering before execution.
- **Auto Mode**: Runs a full predefined strategy pipeline (e.g., `FULL_PIPELINE`, `MUTATE_AND_VERIFY`, `EXPLORATION_RANDOM_WALK`).

_Note: `@Metamorphism` validation is enforced as a mandatory final step in both modes to ensure baseline test quality._

---

## Project Structure

- `/morphy-worker`: The Java Spring Boot module containing the `MorphyTester` engine, Pub/Sub consumers, and state-machine logic.
- `/morphy-web`: The Django web application for job routing, user management, and API endpoints.
- `/src/morphy/annotations`: The engine's core annotation library.

---

## Current Cloud Limits and Flow (Showcase Notes)

### Runtime Sharding

- Workers are sharded by Java runtime (`java17`, `java21`, `java24`) using Pub/Sub subscription filters.
- Tickets must include `required_shard` so they are consumed by the matching worker shard.

### Pool-Size Safety and Chunking

- Worker warns when test pool exceeds `warnPoolSize` (default `200000`).
- Worker hard-limits pool growth at `maxPoolSize` (default `300000`) to avoid unbounded memory growth.
- `EXECUTE` runs in chunks for large pools (`MORPHY_WORKER_EXECUTE_CHUNK_SIZE`, currently `25000` in startup scripts).
- Chunked execution records aggregate execution/crash counts in job iteration details.

### Status Payload Limits

To keep `status.json` and API responses manageable:

- `MORPHY_WORKER_STATUS_MAX_ITERATIONS=100`
- `MORPHY_WORKER_STATUS_MAX_PRODUCED_IDS=50`
- `MORPHY_WORKER_STATUS_MAX_FAILURES=50`

### Diagnostics and Logging

- `MORPHY_WORKER_DIAGNOSTICS_ENABLED=true` uploads `worker-diagnostics.json` per job.
- Worker writes engine logs to disk-backed temp files and streams them into `worker.log` (no in-memory log list accumulation).
- Standard artifacts include `analysis.json`, `worker.log`, and `temp.mts` checkpoints in GCS.

### Operational Guidance

- For high mutation breadth/large seeds, memory can still spike in mutation-heavy phases before `EXECUTE`.
- Preferred VM profile for current workload: `n2-highmem-8` (8 vCPU, 64 GB RAM).
- If OOM appears, reduce mutation breadth/iterations or seed volume, then retry.

---
