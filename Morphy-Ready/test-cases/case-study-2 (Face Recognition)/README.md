# Case Study 2: Face Recognition

This folder turns the old `Face Recognition` assets into a MorphyCloud-ready case study without modifying the original source folder.

## What this case study tests

The goal is not to rerun the old Azure, Face++, GPU mutant-generation, or DLL-based pipeline inside MorphyCloud.
Instead, it uses the existing paired face images as a deterministic image-based test workload that demonstrates MorphyCloud's workflow:

- load real seed data
- generate mutants automatically
- execute the test spec
- check metamorphic relations
- collect metrics

## Why this is a good fit for MorphyCloud

The original legacy project depends on:

- external API credentials
- native libraries / DLLs
- older OpenCV bindings
- optional GPU-based mutant generation

Those dependencies make it hard to use as a clean platform demo.
For the case study, we reuse the already prepared image data and encode the metamorphic relation directly in `FaceRecognitionTestSpec.java`.

## Data used from the legacy folder

This case study stages a compact subset from:

- `Face Recognition/FaceTest/picture/Original`
- `Face Recognition/FaceTest/picture/No_Beard`

Each selected filename exists in both folders.
That gives us a clear relation:

- original image = seed
- matching `No_Beard` image = real paired mutant

The spec also creates two extra virtual mutants at runtime:

- mirrored image
- brightened image

## Files in this folder

- `FaceRecognitionTestSpec.java`: MorphyCloud test spec
- `FaceRecognitionTestSpec.class`: compiled spec to upload
- `build-spec.ps1`: stages sample data and recompiles the spec
- `data/original/*.png`: staged seed images
- `data/no_beard/*.png`: staged paired mutants
- `selected-images.txt`: filenames included in the staged subset

## One-time preparation

From the repo root, run:

```powershell
powershell -ExecutionPolicy Bypass -File "test-cases\case-study-2 (Face Recognition)\build-spec.ps1"
```

This will:

- copy 20 matching image pairs into this folder
- generate `selected-images.txt`
- compile `FaceRecognitionTestSpec.java`

## How to use it in MorphyCloud

Upload these items:

- `test-cases/case-study-2 (Face Recognition)/FaceRecognitionTestSpec.class` as `SPEC_CLASS`
- face PNGs as `DATA_FILE`

Recommended upload naming for flat uploads into MorphyCloud:

- original image: `org_12345.png`
- paired no-beard image: `non_bread_12345.png`

The spec pairs files by the shared numeric or text ID after the prefix.
So these are valid examples:

- `org_182638.png` with `non_bread_182638.png`
- `original_userA.png` with `no_beard_userA.png`

If you prefer, the old staged-folder format also still works:

- `data/original/<name>.png`
- `data/no_beard/<name>.png`

Then run these phases in MorphyCloud:

1. `ANALYZE_SPEC`
2. `MAKE_SEEDS`
3. `MUTATE`
4. `EXECUTE`
5. `CHECK_METAMORPHISMS`
6. `MEASURE`

You can also use `EXECUTE` with the automatic recipe if you want a full end-to-end workflow demonstration.

For `MEASURE`, the safest choices are:

- `defaultMetric`
- `AverageOriginSimilarity`
- `MutantRatioPercent`

## What the spec is doing

`SeedOriginalFaces`
- loads up to 20 seed pairs
- first checks MorphyCloud uploaded files under `uploads/data`
- supports flat names like `org_12345.png` and `non_bread_12345.png`
- falls back to the staged `data/original` and `data/no_beard` folders

`ReplaceWithNoBeardVariant`
- maps `org_<id>.png` to `non_bread_<id>.png`
- also supports the folder-based `original/<name>` to `no_beard/<name>` mapping

`MirrorImage`
- generates a mirrored version virtually, without creating another file

`BrightenImage`
- generates a slightly brighter version virtually

`Execute`
- loads the image
- normalizes it to grayscale 64x64
- produces a 16-bin grayscale histogram signature

`Metamorphisms`
- ensure an output signature is produced
- ensure no-beard variants stay similar to the origin
- ensure mirror/brightness variants stay similar to the origin

The current spec also prints similarity values to the worker log, which helps explain why a metamorphic rule passed or failed.

## What to say in the report

You can frame the case study like this:

"The original face-recognition experiment contained useful seed and mutant image data, but relied on external APIs and native dependencies that were unsuitable for a reproducible cloud-platform demonstration. Therefore, I reused the paired image dataset and converted it into a MorphyCloud-compatible metamorphic testing workload. MorphyCloud then handled seed generation, mutant generation, execution, metamorphic checking, and metrics collection using real face-image inputs."

## Important note

This case study is mainly for validating the MorphyCloud platform workflow with realistic face-image data.
It is not intended to reproduce the full legacy recognizer stack exactly as originally implemented.
