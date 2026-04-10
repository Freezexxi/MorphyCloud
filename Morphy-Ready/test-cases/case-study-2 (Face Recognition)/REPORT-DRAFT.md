# Case Study 2: Face Recognition

## Overview

This case study evaluates MorphyCloud on an image-based metamorphic testing workload derived from the legacy face-recognition assets. Instead of reproducing the full original pipeline with external APIs, native libraries, and older OpenCV dependencies, the case study reuses paired face images and expresses the metamorphic expectations directly in a MorphyCloud-compatible test specification. This makes the experiment suitable for a reproducible cloud-platform demonstration while still using realistic data.

For this case study, the uploaded artifacts consisted of the compiled `FaceRecognitionTestSpec.class` file, `10` original face images, and `10` matching no-beard face images. Together, these uploads provided the executable specification and the paired image dataset used to seed and evaluate the MorphyCloud workflow.

The reported run used MorphyCloud job `a2954ee4-708a-449a-9fd7-b827a7e7cc9a` on worker `morphy-java24-z32q`. Based on the final metamorphism-check snapshot, the job was queued at `2026-04-09T23:01:03.689787Z`, started at `2026-04-09T23:01:06.601319260Z`, and finished at `2026-04-09T23:01:25.389054272Z`, giving a runtime of about `18.8` seconds after execution started. A later measure run for the same case study was queued at `2026-04-09T23:35:41.645188Z`, started at `2026-04-09T23:35:43.874563046Z`, and finished at `2026-04-09T23:35:59.785919454Z`, taking about `15.9` seconds to calculate the aggregate similarity metric.

## Test Specification

The test specification is implemented in `FaceRecognitionTestSpec.java`. It defines one seed-generation method:

- `SeedOriginalFaces`

This seed maker loads original face images that have matching no-beard variants. In the reported run, it generated `10` seed inputs.

The specification defines three datamorphisms:

- `ReplaceWithNoBeardVariant`
- `MirrorImage`
- `BrightenImage`

These transformations represent meaningful image-based variations. The first replaces an original face with its paired no-beard version, while the other two create virtual mutants through image mirroring and mild brightness adjustment.

The case study checks four metamorphic properties:

- `SignaturePresent`
- `NoBeardSimilarity`
- `MirrorSimilarity`
- `BrightnessSimilarity`

These relations verify that the executor produces a valid histogram signature and that the generated image variants remain sufficiently similar to the origin according to the thresholds encoded in the specification.

## MorphyCloud Workflow and Results

The JSON outputs you provided show the following workflow progression:

1. `ANALYZE_SPEC` completed successfully and confirmed that the specification could be analysed.
2. `MAKE_SEEDS` generated `10` seed test cases using `SeedOriginalFaces`.
3. `MUTATE` expanded the pool from `10` to `40` test cases using the `1stOrderComplete` strategy and three datamorphisms.
4. `FILTER` applied `RemoveDuplicateInputs`, but the test pool remained at `40`, so no duplicates were removed.
5. `EXECUTE` ran all `40` test cases successfully, and all `40` completed without crashes.
6. `MEASURE` was run successfully using `AverageOriginSimilarity` and returned `0.8791905666666665`.
7. `CHECK_METAMORPHISMS` evaluated `40` test cases and reported `30` passes, `10` failures, and `0` pending cases.

This means the mutation phase produced `30` mutants from `10` original seeds, so the full test pool contained `75%` mutants and only `25%` original seeds. Overall, the mutation process expanded the pool by `4x`, which is smaller than the invoice case study but appropriate for an image-based workload with a deliberately compact seed set.

The filtering phase retained `100%` of the mutated pool. This suggests that the three image transformations produced distinct inputs rather than large numbers of duplicate cases.

After filtering, the execution phase processed all `40` test cases successfully. No crashes were reported, which indicates that the platform handled the staged image inputs and generated image variants reliably during execution.

The updated measure run successfully computed the test-set metric `AverageOriginSimilarity` and returned `0.8791905666666665`. This value represents the average similarity between mutant outputs and their original seed outputs across the measured test pool. Since the score is close to `1.0`, it suggests that, on average, the image transformations preserved a fairly high level of histogram similarity even though some individual cases still failed the metamorphic thresholds.

## Metamorphic Analysis

The metamorphic checking stage reported:

- `30` passes
- `10` failures
- `0` pending

This corresponds to a pass rate of `75%` and a failure rate of `25%`.

This result is significant because the face-recognition case study was intentionally built around similarity-preserving transformations. In principle, replacing a face with its paired no-beard version, mirroring the image, or slightly brightening it should preserve enough visual information for the coarse grayscale histogram signature to remain close to the original. The `10` failures therefore indicate cases where the chosen signature representation or similarity thresholds were not robust enough to preserve the expected relation.

In this case study, the failures are most likely to come from one of three sources:

- some no-beard variants changed the grayscale histogram more than expected
- mirrored images were not as histogram-stable as assumed for the selected data
- brightness adjustment shifted the histogram enough to fall below the required threshold

Because this case study uses a simple 16-bin grayscale histogram rather than a full face-recognition model, these failures should be interpreted carefully. They do not necessarily mean that person identity was lost. Instead, they show that the chosen surrogate representation and thresholds were sensitive enough to flag differences between original and transformed images.

## Metric Result

The successful `MEASURE` run adds an important quantitative summary to the case study. The reported `AverageOriginSimilarity` value of `0.8791905666666665` indicates that the generated mutants remained, on average, reasonably close to their corresponding original images in terms of grayscale histogram overlap. This complements the metamorphic results: although `10` cases failed their threshold-based checks, the aggregate similarity score shows that the overall mutant set still preserved a strong degree of resemblance to the seed images.

## Interpretation

This case study demonstrates that MorphyCloud can apply metamorphic testing to realistic image data without relying on heavyweight external dependencies. Starting from only `10` seed images, the platform generated a compact but meaningful test pool of `40` cases, executed them successfully, computed an aggregate similarity metric, and then checked four metamorphic relations over the resulting signatures.

Unlike the invoice case study, this experiment is not centred on numeric business rules. Its main value is showing that MorphyCloud can support non-trivial media inputs, derive mutants automatically, and evaluate domain-specific relations over transformed outputs. The presence of `10` metamorphic failures is useful from a testing perspective because it shows that the framework is capable of detecting when apparently reasonable image transformations do not preserve the expected similarity constraints.

## Suggested Report Paragraph

The face-recognition case study was used to evaluate MorphyCloud on a realistic image-based workload derived from legacy paired face data. Instead of reproducing the original dependency-heavy pipeline, the experiment reused original and no-beard face-image pairs and encoded the metamorphic relations directly in a MorphyCloud test specification. The platform generated `10` seed tests, expanded them to `40` total cases using three datamorphisms (`ReplaceWithNoBeardVariant`, `MirrorImage`, and `BrightenImage`), and retained all `40` cases after duplicate filtering. All `40` test cases were then executed successfully without crashes. A later measure run produced an `AverageOriginSimilarity` value of `0.8791905666666665`, indicating that the transformed images remained, on average, fairly close to their original counterparts. Metamorphic checking reported `30` passes and `10` failures across four relations: output signature presence, no-beard similarity, mirror similarity, and brightness similarity. These results show that MorphyCloud can handle image-based metamorphic testing, compute meaningful aggregate similarity metrics, and reveal cases where visually related inputs fail to preserve the expected output similarity.
