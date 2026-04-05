# Pub/Sub Emulator Setup (Local)

This project uses:
- real GCS (`google-cloud-storage`)
- local Pub/Sub emulator (`google-cloud-pubsub`)

## 1) Install Python dependencies

```powershell
py -3 -m pip install -r requirements.txt
```

## 2) Install Google Cloud SDK (required for emulator)

Install from:
- https://cloud.google.com/sdk/docs/install

Then verify:

```powershell
gcloud --version
```

## 3) Start emulator

From `morphy-web`:

```powershell
.\scripts\pubsub-emulator-start.ps1 -ProjectId morphy-local -HostPort localhost:8085
```

Keep that terminal open.

## 4) Initialize topic/subscription

In a second terminal:

```powershell
.\scripts\pubsub-emulator-init.ps1 -ProjectId morphy-local -Topic morphy-jobs -Subscription morphy-worker-sub -HostPort localhost:8085
```

## 5) Environment variables for Django/worker terminals

```powershell
$env:GCP_PROJECT_ID="morphy-local"
$env:PUBSUB_EMULATOR_HOST="localhost:8085"
$env:PUBSUB_TOPIC="morphy-jobs"
$env:PUBSUB_SUBSCRIPTION="morphy-worker-sub"
$env:GCS_BUCKET="your-real-gcs-bucket"
```

Use real GCS credentials as usual (ADC or service account key), since storage is not emulated.
