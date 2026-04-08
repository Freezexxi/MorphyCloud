# Case Study 3: Trigonometric Functions

This case study is built only inside this folder and is aligned to the reference files:

- `Face Recognition/examples/src/Trigonometrics.java`
- `Face Recognition/examples/src/TrigonometricsTest.java`

## Files

- `Trigonometrics.java`
- `TrigonometricsTestSpec.java`
- `SimpleTrigonometricsTestSpec.java`
- `Trigonometrics.class`
- `TrigonometricsTestSpec.class`
- `SimpleTrigonometricsTestSpec.class`
- `build-spec.ps1`

## What it tests

The spec evaluates `sin(x)`, `cos(x)`, and `tan(x)` and checks both:

- known special-angle values
- metamorphic trigonometric identities

Examples included from the reference:

- `sin(pi - x) = sin(x)`
- `cos(pi + x) = -cos(x)`
- `sin(pi/2 + x) = cos(x)`
- `sin(-x) = -sin(x)`
- angle sum and difference identities

## Seeds

The case study includes three seed makers aligned to the reference:

- `RandomValue10`
- `RandomValue20`
- `specialValues`

## Datamorphisms

The case study includes these reference-style datamorphisms:

- `PiMinus`
- `TwoPiMinus`
- `HalfPiMinus`
- `HalfPiPlus`
- `TwoPiPlus`
- `negate`
- `PiPlus`
- `sum`
- `diff`
- `Mid`

## Metrics and filters

- test-set metric: `AvgDistance`
- default measure metric: `defaultMetric`
- test-case metric: `Distance`
- test-case filter: `TooClose`
- test-set filter: `sparse`

## Build

From repo root:

```powershell
powershell -ExecutionPolicy Bypass -File "test-cases\case-study-3\build-spec.ps1"
```

## Upload to MorphyCloud

Upload these as `SPEC_CLASS`:

- `test-cases/case-study-3/TrigonometricsTestSpec.class`
- `test-cases/case-study-3/Trigonometrics.class`

If you want a simpler case-study run, upload instead:

- `test-cases/case-study-3/SimpleTrigonometricsTestSpec.class`
- `test-cases/case-study-3/Trigonometrics.class`

No extra data files are required for this case study.

## Suggested MorphyCloud flow

1. `ANALYZE_SPEC`
2. `MAKE_SEEDS`
3. `MUTATE`
4. `FILTER`
5. `EXECUTE`
6. `CHECK_METAMORPHISMS`
7. `MEASURE`

For `MEASURE`, use:

- `defaultMetric`
- or `AvgDistance`

For the simple spec, use:

- seed maker: `specialValues`
- datamorphisms: `PiMinus`, `PiPlus`, `negate`
- metric: `AvgAngle` or `defaultMetric`

## Note

The reference file included GUI-based analysers. For MorphyCloud compatibility, this case study keeps a console-style `statistics` analyser and excludes GUI visualization.
