# Morphy Deployment Runbook (Current)

## 0) Prerequisites

- Project: `morphyplatform`
- Region: `europe-west2`
- Bucket already exists: `gs://morphy_bucket`
- Pub/Sub topic already exists: `morphy-jobs`
- Shard subscriptions exist:
  - `morphy-worker-java17-sub`
  - `morphy-worker-java21-sub`
  - `morphy-worker-java24-sub`
- Compute service account:
  - `178381668039-compute@developer.gserviceaccount.com`

---

## 1) Deploy `morphy-web` to App Engine

```powershell
cd C:\Users\user\Downloads\Morphy-Ready\morphy-web
$PROJECT_ID="morphyplatform"
gcloud config set project $PROJECT_ID
gcloud app deploy app.yaml
```

Verify:

```powershell
gcloud app browse
gcloud app logs tail -s default
```

---

## 2) Build worker jar

```powershell
cd C:\Users\user\Downloads\Morphy-Ready\morphy-worker
mvn clean package -DskipTests
```

---

## 3) Upload worker artifact

```powershell
gsutil cp .\target\morphy-worker-0.0.1-SNAPSHOT.jar gs://morphy_bucket/artifacts/
```

---

## 4) Create new worker templates (example: v10)

```powershell
cd C:\Users\user\Downloads\Morphy-Ready
$PROJECT_ID="morphyplatform"
$REGION="europe-west2"
$MACHINE_TYPE="n2-highmem-8"
$SERVICE_ACCOUNT="178381668039-compute@developer.gserviceaccount.com"
gcloud config set project $PROJECT_ID

gcloud compute instance-templates create morphy-java17-template-v10 `
  --project=$PROJECT_ID `
  --machine-type=$MACHINE_TYPE `
  --image-family=ubuntu-2204-lts `
  --image-project=ubuntu-os-cloud `
  --service-account=$SERVICE_ACCOUNT `
  --scopes=https://www.googleapis.com/auth/cloud-platform `
  --metadata-from-file=startup-script=.\morphy-worker\startup-java17.sh

gcloud compute instance-templates create morphy-java21-template-v10 `
  --project=$PROJECT_ID `
  --machine-type=$MACHINE_TYPE `
  --image-family=ubuntu-2204-lts `
  --image-project=ubuntu-os-cloud `
  --service-account=$SERVICE_ACCOUNT `
  --scopes=https://www.googleapis.com/auth/cloud-platform `
  --metadata-from-file=startup-script=.\morphy-worker\startup-java21.sh

gcloud compute instance-templates create morphy-java24-template-v10 `
  --project=$PROJECT_ID `
  --machine-type=$MACHINE_TYPE `
  --image-family=ubuntu-2204-lts `
  --image-project=ubuntu-os-cloud `
  --service-account=$SERVICE_ACCOUNT `
  --scopes=https://www.googleapis.com/auth/cloud-platform `
  --metadata-from-file=startup-script=.\morphy-worker\startup-java24.sh
```

---

## 5) Roll regional MIGs to new templates

```powershell
gcloud compute instance-groups managed rolling-action start-update morphy-worker-java17-mig `
  --project=$PROJECT_ID --region=$REGION `
  --version=template=morphy-java17-template-v10

gcloud compute instance-groups managed rolling-action start-update morphy-worker-java21-mig `
  --project=$PROJECT_ID --region=$REGION `
  --version=template=morphy-java21-template-v10

gcloud compute instance-groups managed rolling-action start-update morphy-worker-java24-mig `
  --project=$PROJECT_ID --region=$REGION `
  --version=template=morphy-java24-template-v10
```

---

## 6) Verify deployment

Check MIG status:

```powershell
gcloud compute instance-groups managed list --project=$PROJECT_ID `
  --format="table(name,instanceTemplate,targetSize,status.isStable)"
```

Check instances:

```powershell
gcloud compute instance-groups managed list-instances morphy-worker-java17-mig --project=$PROJECT_ID --region=$REGION
gcloud compute instance-groups managed list-instances morphy-worker-java21-mig --project=$PROJECT_ID --region=$REGION
gcloud compute instance-groups managed list-instances morphy-worker-java24-mig --project=$PROJECT_ID --region=$REGION
```

Check service and logs in one VM:

```bash
sudo systemctl is-active morphy-worker
sudo journalctl -u morphy-worker -n 150 --no-pager
cat /etc/morphy-worker.env
```

Expected:

- `event=subscriber.started`
- correct subscription per shard
- `workerId` uses hostname (not `worker-local`)

---

## 7) Current worker config notes

From startup scripts / worker env:

- `MORPHY_WORKER_EXECUTE_CHUNK_SIZE=25000`
- `MORPHY_WORKER_STATUS_MAX_ITERATIONS=100`
- `MORPHY_WORKER_STATUS_MAX_PRODUCED_IDS=50`
- `MORPHY_WORKER_STATUS_MAX_FAILURES=50`
- `MORPHY_WORKER_STATUS_PERSIST_FULL_ITERATIONS=true`
- `MORPHY_WORKER_DIAGNOSTICS_ENABLED=true`

Diagnostics artifact:

- Worker uploads `worker-diagnostics.json` to each job output prefix.
- Worker log buffering is file-backed (not in-memory accumulation).

---

## 8) Quick troubleshooting

- If a VM is old template: run rolling update again with correct `--region`.
- If jobs are shard-mismatch looping: confirm ticket `required_shard` and worker shard subscription/tag match.
- If lock conflict persists after crash/cancel: inspect and remove stale `locks/<jobId>.json` in GCS only if job is not running.
- If OOM occurs:
  - reduce test pool size / mutation breadth
  - increase VM memory/JVM heap
  - rely on execute chunking for large pools
