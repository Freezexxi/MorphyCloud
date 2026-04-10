# Case Study 3: Trigonometric Functions

## Overview

This case study evaluates MorphyCloud on a mathematical metamorphic testing workload based on trigonometric identities. The system under test computes the trigonometric values `sin(x)`, `cos(x)`, and `tan(x)` for a given angle, while the test specification checks whether well-known mathematical relations are preserved after input transformations. This makes the case study useful because the expected behaviour is precise, deterministic, and easy to justify analytically.

For this case study, the uploaded artifacts consisted of the compiled `SimpleTrigonometricsTestSpec.class` file and the companion `Trigonometrics.class` file. Together, these uploads provided the executable test specification and the output data type used by the MorphyCloud worker during execution and metamorphic validation.

The reported run used MorphyCloud job `f1519aad-5949-4920-95fa-973d4845ddec` on worker `morphy-java24-8b6g`. The job was queued at `2026-04-10T03:22:03.876089Z`, started at `2026-04-10T03:22:07.541649932Z`, and finished at `2026-04-10T03:22:25.379857094Z`, giving a runtime of about `17.8` seconds after execution started.

## Test Specification

The test specification is implemented in `SimpleTrigonometricsTestSpec.java`. It defines one seed-generation method:

- `specialValues`

This seed maker generates six special-angle inputs:

- `0`
- `pi/6`
- `pi/4`
- `pi/3`
- `pi/2`
- `pi`

These angles were chosen because their trigonometric values are well known and provide a strong basis for metamorphic validation.

The specification defines three datamorphisms:

- `PiMinus`
- `PiPlus`
- `negate`

These transformations generate new inputs from the seeds using standard trigonometric symmetry rules. They correspond to the identities `pi - x`, `pi + x`, and `-x`.

The case study checks ten metamorphic properties:

- `OutputExists`
- `SeedSinZero`
- `SeedCosZero`
- `PiMinusSin`
- `PiMinusCos`
- `PiPlusSin`
- `PiPlusCos`
- `NegateSin`
- `NegateCos`
- `NegateTan`

Together, these metamorphisms verify both basic seed correctness and the preservation of standard trigonometric identities across mutated test cases.

## MorphyCloud Workflow and Results

The run completed successfully through six recorded iterations:

1. `MAKE_SEEDS` generated `6` initial test cases using `specialValues`.
2. `MUTATE` expanded the pool from `6` to `19` test cases using the `1stOrderComplete` strategy and three datamorphisms.
3. `FILTER` applied `defaultFilter`, but the test pool remained at `19`, so no test cases were removed.
4. `EXECUTE` ran all `19` test cases successfully with `0` crashes.
5. `MEASURE` completed successfully and returned `1.5707963267948963`.
6. `CHECK_METAMORPHISMS` evaluated `19` test cases and reported `19` passes, `0` failures, and `0` pending cases.

This means the mutation phase produced `13` mutants from `6` original seeds. As a result, the final test pool consisted of about `68.421%` mutants and `31.579%` seeds. Overall, the mutation process expanded the pool by about `3.167x`.

The filtering phase retained `100%` of the test pool. This indicates that the generated trigonometric inputs were sufficiently distinct and did not trigger removal by the `defaultFilter`.

During execution, all `19` test cases completed successfully. The run used execute chunking, but only one chunk was needed because the pool size was much smaller than the configured chunk size of `25,000`. This means MorphyCloud processed the entire test pool in a single execution batch.

## Metamorphic Analysis

The metamorphic checking stage reported:

- `19` passes
- `0` failures
- `0` pending

This corresponds to a pass rate of `100%`.

This is a strong result because the trigonometry case study is based on exact mathematical identities rather than heuristic expectations. In other words, the metamorphic properties are not merely plausible relations: they are known properties of the trigonometric functions. The fact that all `19` test cases passed indicates that the platform executed the specification correctly and that the transformed inputs preserved the expected relationships between original and mutant outputs.

The result is especially important because the metamorphic checks covered both seed assertions and relation-based checks on mutants. The seeds confirmed expected special-angle values such as `sin(0) = 0` and `cos(0) = 1`, while the mutant checks validated identities such as:

- `sin(pi - x) = sin(x)`
- `cos(pi - x) = -cos(x)`
- `sin(pi + x) = -sin(x)`
- `cos(pi + x) = -cos(x)`
- `sin(-x) = -sin(x)`
- `cos(-x) = cos(x)`
- `tan(-x) = -tan(x)`

Because none of these checks failed, the run provides a clean demonstration that MorphyCloud can support deterministic, mathematically grounded metamorphic testing.

## Metric Result

The `MEASURE` phase returned `1.5707963267948963` using metric name `default`. In `SimpleTrigonometricsTestSpec.java`, the default metric maps to `AvgAngle()`, which calculates the average input angle across the test set. The measured value is therefore the average angle of the `19` test cases after seed generation and mutation.

Interestingly, this value is approximately `pi/2`, which is mathematically meaningful in the context of the selected seed and mutant inputs. This strengthens the interpretation that the test set remained centred around a balanced and symmetric set of trigonometric angles.

## Interpretation

This case study demonstrates that MorphyCloud can handle a precise mathematical metamorphic testing workload from end to end. Starting from only `6` seed inputs, the platform generated `19` total test cases, executed them without crashes, computed an aggregate metric, and validated all applicable metamorphic properties successfully.

Compared with the invoice and face-recognition case studies, the trigonometry case study is the clearest example of expected correctness. The domain rules are exact, the transformations are mathematically justified, and the results are easy to interpret. For this reason, the case study is particularly useful as evidence that MorphyCloud can preserve and evaluate deterministic semantic relations correctly, not just execute a workflow mechanically.

## Suggested Report Paragraph

The trigonometry case study was used to evaluate MorphyCloud on a mathematically precise metamorphic testing workload. Using `SimpleTrigonometricsTestSpec.class` and `Trigonometrics.class`, the platform generated `6` seed tests from special-angle values and expanded them to `19` total cases using three datamorphisms: `PiMinus`, `PiPlus`, and `negate`. After filtering, all `19` test cases were executed successfully without crashes, and the `MEASURE` phase returned `1.5707963267948963`, corresponding to the average input angle in the test set. Metamorphic checking then reported `19` passes, `0` failures, and `0` pending cases across ten properties, including seed correctness checks and standard trigonometric identities such as `sin(pi - x) = sin(x)` and `cos(-x) = cos(x)`. These results show that MorphyCloud can reliably support deterministic mathematical metamorphic testing and correctly preserve exact semantic relations between original and transformed inputs.
